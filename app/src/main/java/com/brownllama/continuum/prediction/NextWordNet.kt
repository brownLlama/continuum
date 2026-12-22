package com.brownllama.continuum.prediction

import java.io.DataInputStream
import java.io.InputStream
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.tanh

/**
 * A small next-word network (tools/next_net): word embeddings, one GRU layer that reads the sentence so far, and the
 * embeddings again to score every word of its vocabulary. Weights are int8 with a scale per row, and stay that way in
 * memory; one sentence's scores are worked out once and kept ([lifts]).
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

    /** The id of the word with [key], or -1 for one the network doesn't know. */
    fun id(key: String): Int = index[key] ?: -1

    /** Guards [recent] and [pending]; never held while a sentence is worked out, so [cached] doesn't wait. */
    private val lock = Any()
    /** Sentences being worked out now, by another thread too: whoever needs one meanwhile waits for it. */
    private val pending = HashMap<List<String>, java.util.concurrent.CountDownLatch>()

    /** The last few sentences asked about (the word typed, and the one before when it is read again), and their [lifts]. */
    private val recent = object : LinkedHashMap<List<String>, FloatArray>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<List<String>, FloatArray>?) = size > KEEP
    }

    /**
     * How much likelier each word of the vocabulary is next after [words] (keys, from the start of the sentence) than it
     * is on the whole (ln), by [id]; a word it doesn't know gets what unknown words share.
     */
    fun lifts(words: List<String>): FloatArray {
        val key = words.toList()
        while (true) {
            val other = synchronized(lock) {
                recent[key]?.let { return it }
                pending[key].also { if (it == null) pending[key] = java.util.concurrent.CountDownLatch(1) }
            }
            if (other == null) break
            other.await()
        }
        try {
            val out = work(key)
            synchronized(lock) { recent[key] = out }
            return out
        } finally {
            synchronized(lock) { pending.remove(key)?.countDown() }
        }
    }

    /** Works out [lifts] for [words]: reads only the weights, so any thread may. */
    private fun work(words: List<String>): FloatArray {
        var state = FloatArray(h)
        state = step(state, START)
        for (w in words.takeLast(MAX_WORDS)) state = step(state, id(w).let { if (it < 0) UNKNOWN else it })
        val p = FloatArray(e)
        for (i in 0 until e) {
            var s = 0f
            val o = i * h
            for (k in 0 until h) s += proj[o + k] * state[k]
            p[i] = s * projScale[i] + projBias[i]
        }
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

    /** The [lifts] after [words] if they were worked out already (by another thread too), else null: never waits. */
    fun cached(words: List<String>): FloatArray? = synchronized(lock) { recent[words] }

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
        /** Sentences whose lifts are kept. */
        private const val KEEP = 4

        /** Reads a network written by tools/next_net. */
        fun read(input: InputStream): NextWordNet {
            val d = DataInputStream(input.buffered())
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
            )
        }
    }
}
