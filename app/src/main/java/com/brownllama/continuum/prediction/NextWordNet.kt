package com.brownllama.continuum.prediction

import com.brownllama.continuum.traced
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.CheckedInputStream
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.tanh

/**
 * A small next-word network (tools/next_net): word embeddings, one GRU layer that reads the sentence so far, and the
 * embeddings again to score every word of its vocabulary. Weights are int8 with a scale per row, and stay that way in
 * memory; one sentence's scores are worked out once and kept ([lifts]).
 *
 * It learns from the person typing ([learn]): a correction to its last layer, which maps what it read of the sentence
 * to the words it expects, is nudged towards the word they typed. It is kept apart from the weights, in a file of its
 * own ([writeMine]), and is forgotten with everything else learned.
 */
class NextWordNet private constructor(
    val vocab: Array<String>, private val e: Int, private val h: Int,
    private val emb: ByteArray, private val embScale: FloatArray,
    private val wx: ByteArray, private val wxScale: FloatArray,
    private val wh: ByteArray, private val whScale: FloatArray,
    private val proj: ByteArray, private val projScale: FloatArray,
    private val wxBias: FloatArray, private val bn: FloatArray, private val projBias: FloatArray,
    private val bias: FloatArray, private val unigram: FloatArray,
) {
    private val index = HashMap<String, Int>(vocab.size * 2).also { m -> vocab.forEachIndexed { i, w -> m[w] = i } }

    /** CRC-32 of the file it was read from: what was learned for one network means nothing to another. */
    var fingerprint = 0
        private set

    /** What it learned from the person typing ([learn]): added to the last layer, [e]×[h] and [e]; null before anything. */
    @Volatile private var mine: Pair<FloatArray, FloatArray>? = null
    /** One [learn] at a time. */
    private val learning = Any()

    /** Words learned since [writeMine] last ran. */
    @Volatile var unsaved = 0
        private set

    /** The id of the word with [key], or -1 for one the network doesn't know. */
    fun id(key: String): Int = index[key] ?: -1

    /** Guards [recent] and [pending]; never held while a sentence is worked out, so [cached] doesn't wait. */
    private val lock = Any()
    /** Sentences being worked out now, by another thread too: whoever needs one meanwhile waits for it. */
    private val pending = HashMap<List<String>, java.util.concurrent.CountDownLatch>()

    /**
     * The last few sentences asked about, and their [lifts]: the word typed, the readings of the last two words that the
     * next one may fix ([Decoder.recheck], [Decoder.recheckTwo]) and the sentences before them. By their last [MAX_WORDS]
     * words, all that is read of them.
     */
    private val recent = object : LinkedHashMap<List<String>, FloatArray>(KEEP, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<List<String>, FloatArray>?) = size > KEEP
    }

    /** What the GRU had read after each start of the last few sentences ([state]): a word more is one step. */
    private val states = object : LinkedHashMap<List<String>, FloatArray>(KEEP_STATES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<List<String>, FloatArray>?) = size > KEEP_STATES
    }

    /**
     * How much likelier each word of the vocabulary is next after [words] (keys, from the start of the sentence) than it
     * is on the whole (ln), by [id]; a word it doesn't know gets what unknown words share.
     */
    fun lifts(words: List<String>): FloatArray {
        val key = words.takeLast(MAX_WORDS)
        while (true) {
            val other = synchronized(lock) {
                recent[key]?.let { return it }
                pending[key].also { if (it == null) pending[key] = java.util.concurrent.CountDownLatch(1) }
            }
            if (other == null) break
            traced("netWait") { other.await() }
        }
        try {
            val out = traced("netWork") { work(key) }
            synchronized(lock) { recent[key] = out }
            return out
        } finally {
            synchronized(lock) { pending.remove(key)?.countDown() }
        }
    }

    /** Works out [lifts] for [words]: reads only the weights, so any thread may. */
    private fun work(words: List<String>): FloatArray {
        val p = project(state(words))
        val out = FloatArray(vocab.size)
        var max = Float.NEGATIVE_INFINITY
        for (v in out.indices) {
            var s = 0f
            val o = v * e
            for (k in 0 until e) s += emb[o + k] * p[k]
            val x = s * embScale[v] + bias[v]
            out[v] = x
            if (x > max) max = x
        }
        var sum = 0.0
        for (x in out) sum += exp((x - max).toDouble())
        val norm = max + ln(sum).toFloat()
        for (v in out.indices) out[v] = out[v] - norm - unigram[v]
        return out
    }

    /** What the GRU has read of [words]: from the state after the longest start of them read lately ([states]). */
    private fun state(words: List<String>): FloatArray {
        val w = words.takeLast(MAX_WORDS)
        var n = w.size
        var found: FloatArray? = null
        synchronized(lock) {
            while (found == null && n >= 0) {
                found = states[w.subList(0, n)]
                if (found == null) n--
            }
        }
        var state = found ?: step(FloatArray(h), START).also { n = 0; keepState(emptyList(), it) }
        for (i in n until w.size) {
            state = step(state, id(w[i]).let { if (it < 0) UNKNOWN else it })
            keepState(w.subList(0, i + 1).toList(), state)
        }
        return state
    }

    /** Keeps [state], what the GRU had read after [words], for [state]. */
    private fun keepState(words: List<String>, state: FloatArray) {
        synchronized(lock) { states[words] = state }
    }

    /** The last layer: [state] as a point among the word embeddings, with what was learned from the person added. */
    private fun project(state: FloatArray): FloatArray {
        val m = mine
        val p = FloatArray(e)
        for (i in 0 until e) {
            var s = 0f
            val o = i * h
            for (k in 0 until h) s += proj[o + k] * state[k]
            p[i] = s * projScale[i] + projBias[i]
            if (m != null) {
                var t = m.second[i]
                for (k in 0 until h) t += m.first[o + k] * state[k]
                p[i] += t
            }
        }
        return p
    }

    /**
     * Learns that [next] followed [words] (keys, from the start of the sentence): one step of gradient descent on the
     * correction to the last layer, which also fades a little each time ([FORGET]). Sentences worked out already keep
     * their [lifts]; the next ones have it.
     */
    fun learn(words: List<String>, next: String) {
        val y = id(next)
        if (y <= START) return
        synchronized(learning) {
            val s = state(words)
            val p = project(s)
            // The embedding the network expects, weighed by how likely it finds each word, against the one typed.
            val x = FloatArray(vocab.size)
            var max = Float.NEGATIVE_INFINITY
            for (v in x.indices) {
                var t = 0f
                val o = v * e
                for (k in 0 until e) t += emb[o + k] * p[k]
                x[v] = t * embScale[v] + bias[v]
                if (x[v] > max) max = x[v]
            }
            val expected = FloatArray(e)
            var sum = 0f
            for (v in x.indices) {
                val w = exp(x[v] - max)
                sum += w
                val f = w * embScale[v]
                val o = v * e
                for (k in 0 until e) expected[k] += f * emb[o + k]
            }
            val (a0, c0) = mine ?: (FloatArray(e * h) to FloatArray(e))
            val a = FloatArray(e * h)
            val c = FloatArray(e)
            val keep = 1 - FORGET
            for (i in 0 until e) {
                val g = expected[i] / sum - emb[y * e + i] * embScale[y]
                c[i] = c0[i] * keep - LEARN * g
                val o = i * h
                for (k in 0 until h) a[o + k] = a0[o + k] * keep - LEARN * g * s[k]
            }
            if (a.all { it.isFinite() } && c.all { it.isFinite() }) {
                mine = a to c
                unsaved++
            }
        }
    }

    /** Writes what was learned from the person ([learn]), for [readMine]. */
    fun writeMine(out: OutputStream) {
        val (a, c) = mine ?: (FloatArray(e * h) to FloatArray(e))
        unsaved = 0
        val d = DataOutputStream(out.buffered())
        d.writeBytes(MINE)
        d.writeInt(1)
        d.writeInt(fingerprint)
        d.writeInt(e)
        d.writeInt(h)
        for (x in a) d.writeFloat(x)
        for (x in c) d.writeFloat(x)
        d.flush()
    }

    /** What [writeMine] wrote never reached its file: [words] are unsaved after all. */
    fun notWritten(words: Int) {
        unsaved += words
    }

    /** Reads what [writeMine] wrote for this network; false (and nothing taken in) if it was for another. */
    fun readMine(input: InputStream): Boolean = runCatching {
        val d = DataInputStream(input.buffered())
        val magic = ByteArray(4).also { d.readFully(it) }
        if (String(magic) != MINE || d.readInt() != 1 || d.readInt() != fingerprint || d.readInt() != e || d.readInt() != h) return false
        val a = FloatArray(e * h) { d.readFloat() }
        val c = FloatArray(e) { d.readFloat() }
        if (!a.all { it.isFinite() } || !c.all { it.isFinite() }) return false
        synchronized(learning) { mine = a to c }
        true
    }.getOrDefault(false)

    /** Forgets what was learned from the person. */
    fun forgetMine() {
        synchronized(learning) {
            mine = null
            unsaved = 0
        }
        synchronized(lock) { recent.clear() }
    }

    /** The [lifts] after [words] if they were worked out already (by another thread too), else null: never waits. */
    fun cached(words: List<String>): FloatArray? = words.takeLast(MAX_WORDS).let { key -> synchronized(lock) { recent[key] } }

    /** How likely word [id] is after the sentence [lifts] were worked out for (ln). */
    fun logProb(lifts: FloatArray, id: Int): Float = lifts[id] + unigram[id]

    /** The ids of the [n] words likeliest after the sentence [lifts] were worked out for, likeliest first. */
    fun likeliest(lifts: FloatArray, n: Int): List<Int> {
        val best = java.util.PriorityQueue<Int>(n + 1, compareBy { logProb(lifts, it) })
        for (i in 2 until lifts.size) {
            if (best.size < n) best.add(i) else if (logProb(lifts, i) > logProb(lifts, best.peek()!!)) { best.poll(); best.add(i) }
        }
        return best.sortedByDescending { logProb(lifts, it) }
    }

    /** The GRU's state after word [id] in [state]. */
    private fun step(state: FloatArray, id: Int): FloatArray {
        val g = FloatArray(3 * h)
        val eo = id * e
        val es = embScale[id]
        for (r in 0 until 3 * h) {
            var s = 0f
            val o = r * e
            for (k in 0 until e) s += wx[o + k] * emb[eo + k]
            g[r] = s * wxScale[r] * es + wxBias[r]
        }
        val gh = FloatArray(3 * h)
        for (r in 0 until 3 * h) {
            var s = 0f
            val o = r * h
            for (k in 0 until h) s += wh[o + k] * state[k]
            gh[r] = s * whScale[r]
        }
        val out = FloatArray(h)
        for (i in 0 until h) {
            val reset = sigmoid(g[i] + gh[i])
            val keep = sigmoid(g[h + i] + gh[h + i])
            val n = tanh(g[2 * h + i] + reset * (gh[2 * h + i] + bn[i]))
            out[i] = (1 - keep) * n + keep * state[i]
        }
        return out
    }

    private fun sigmoid(x: Float) = 1f / (1f + exp(-x))

    companion object {
        /** The word ids for an unknown word and the start of a sentence. */
        const val UNKNOWN = 0
        const val START = 1
        /** Of a long sentence, only its last words are read. */
        const val MAX_WORDS = 24
        /** Sentences whose lifts are kept: what the last few words asked for, about four each (120 KB each). */
        private const val KEEP = 16
        /** Starts of sentences whose GRU state is kept ([states]; 1.3 KB each). */
        private const val KEEP_STATES = 64
        /** How far one word typed moves the correction learned from the person ([learn]). */
        @JvmField var LEARN = 0.005f
        /** How much of the correction fades with each word learned: half of it is gone after about 30,000 words. */
        @JvmField var FORGET = 0.000025f
        private const val MINE = "CNXP"

        /** Reads a network written by tools/next_net. */
        fun read(input: InputStream): NextWordNet {
            val crc = CheckedInputStream(input.buffered(), CRC32())
            val d = DataInputStream(crc)
            val magic = ByteArray(4).also { d.readFully(it) }
            require(String(magic) == "CNXT") { "not a next-word network" }
            require(d.readInt() == 1) { "unknown version" }
            val v = d.readInt()
            val e = d.readInt()
            val h = d.readInt()
            val words = ByteArray(d.readInt()).also { d.readFully(it) }.toString(Charsets.UTF_8).split('\n').toTypedArray()
            require(words.size == v)
            // A matrix of [rows] × [cols]: the rows' scales, then the int8 values.
            fun matrix(rows: Int, cols: Int): Pair<ByteArray, FloatArray> {
                val scale = FloatArray(rows) { d.readFloat() }
                return ByteArray(rows * cols).also { d.readFully(it) } to scale
            }
            fun floats(n: Int) = FloatArray(n) { d.readFloat() }
            val (emb, embScale) = matrix(v, e)
            val (wx, wxScale) = matrix(3 * h, e)
            val (wh, whScale) = matrix(3 * h, h)
            val (proj, projScale) = matrix(e, h)
            return NextWordNet(
                words, e, h, emb, embScale, wx, wxScale, wh, whScale, proj, projScale,
                floats(3 * h), floats(h), floats(e), floats(v), floats(v),
            ).also { it.fingerprint = crc.checksum.value.toInt() }
        }
    }
}
