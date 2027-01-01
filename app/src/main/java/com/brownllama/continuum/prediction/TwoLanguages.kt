package com.brownllama.continuum.prediction

import com.brownllama.continuum.traced
import com.brownllama.continuum.keyboard.KeyLayout
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.exp
import kotlin.math.ln

/**
 * Two languages read together: both decoders read the same taps, and each word counts by how likely its language is here.
 * That goes by the words before it ([readAfter]): people stay in a language for a while, and switch now and then.
 */
class TwoLanguages(internal val a: Decoder, internal val b: Decoder) : WordDecoder {
    /** How likely the first word of a text is in [a]'s language. */
    var prior = 0.5f

    /** How likely the next word is in [a]'s language, after none, one, two… of the words before it. */
    private var shares = floatArrayOf(prior)

    /** How likely the word being typed is in [language]. */
    fun share(language: Language): Float = shares.last().let { if (language == a.dict.language) it else 1 - it }

    /** The [words] (keys) before the cursor, first to last: what is typed next is likely in their language. */
    fun readAfter(words: List<String>): Unit = traced("readAfter") {
        val out = FloatArray(words.size + 1)
        var p = prior
        out[0] = p
        for ((i, w) in words.withIndex()) {
            // How much likelier the word is in one language than in the other; a word in neither says nothing.
            val x = freq(a, w)
            val y = freq(b, w)
            if (x > UNKNOWN || y > UNKNOWN) {
                val r = exp((x - y).coerceIn(-MOST_TELLING, MOST_TELLING))
                p = p * r / (p * r + 1 - p)
            }
            p = p * (1 - SWITCH) + (1 - p) * SWITCH
            out[i + 1] = p
        }
        shares = out
    }

    /** ln of [d]'s language's weight, [back] words before the one being typed. */
    private fun weight(d: Decoder, back: Int = 0): Float {
        val p = shares[(shares.size - 1 - back).coerceAtLeast(0)]
        return ln(if (d === a) p else 1 - p)
    }

    /** ln of [key]'s share of all words in [d]'s language. */
    private fun freq(d: Decoder, key: String): Float {
        val i = d.dict.indexOf(key)
        return if (i >= 0 && !d.dict.isMisspelling(i)) maxOf(d.dict.logFreq[i], UNKNOWN) else UNKNOWN
    }

    /** The language a word typed here belongs to: the one that has it, or in which it is likelier. */
    fun languageOf(key: String): Language {
        val x = maxOf(freq(a, key), if (a.user.count(key) > 0) USED else UNKNOWN) + weight(a)
        val y = maxOf(freq(b, key), if (b.user.count(key) > 0) USED else UNKNOWN) + weight(b)
        return if (x >= y) a.dict.language else b.dict.language
    }

    override var touch: TouchModel?
        get() = a.touch
        set(value) { a.touch = value; b.touch = value }

    /**
     * Each language's network reads only the words since the sentence last changed into that language: words of the
     * other one would mislead it. After such a word, a word of its own language starts afresh, as at a sentence start.
     */
    override var sentence: List<String> = emptyList()
        set(value) {
            field = value
            for (d in listOf(a, b)) {
                val o = if (d === a) b else a
                var cut = 0
                for ((i, w) in value.withIndex()) if (freq(o, w) > freq(d, w) + MOST_TELLING) cut = i + 1
                d.sentence = value.subList(cut, value.size)
                d.afterOther = cut > 0
            }
        }

    override var recent: ConversationMemory.Recent?
        get() = a.recent
        set(value) { a.recent = value; b.recent = value }

    override fun <T> withoutConversation(block: () -> T): T = a.withoutConversation { b.withoutConversation(block) }

    /** Both languages' networks at once, on two threads; [done] once both are ready. */
    override fun prepare(done: () -> Unit): Boolean {
        val left = AtomicInteger(2)
        val each = { if (left.decrementAndGet() == 0) done() }
        val x = a.prepare(each)
        val y = b.prepare(each)
        if (!x && !y) return false
        if (!x) each()
        if (!y) each()
        return true
    }

    override fun knows(key: String) = a.knows(key) || b.knows(key)

    override fun lesson(key: String, prev: String?, prev2: String?, start: Boolean, language: Language) =
        (if (language == a.dict.language) a else b).lesson(key, prev, prev2, start, language)

    override fun decode(
        taps: List<Tap>, mode: Mode, layout: KeyLayout, prev: String?, limit: Int, splits: Boolean,
        adapt: Boolean, start: Boolean, prev2: String?,
    ): DecodeResult {
        val x = a.decode(taps, mode, layout, prev, limit, splits, adapt, start, prev2).inLanguage(a, weight(a))
        val y = b.decode(taps, mode, layout, prev, limit, splits, adapt, start, prev2).inLanguage(b, weight(b))
        // Each language's first word may lead for a reason other than its score: the likelier language's first one leads.
        val (first, second) = if (lead(x) >= lead(y)) x to y else y to x
        val words = merged(first.words.drop(1) + second.words, first.words.firstOrNull())
        val userPrev = prev ?: if (start) UserModel.START else null
        val top = words.firstOrNull()?.let { w ->
            val taken = listOf(a, b).mapNotNull { it.user.correctionsOf(userPrev, w.key) }
            if (taken.isEmpty()) return@let null
            val sum = HashMap<String, Int>()
            for (m in taken) for ((k, n) in m) sum[k] = (sum[k] ?: 0) + n
            a.correctedFirst(words, sum, a.user.bigramCount(userPrev, w.key) + b.user.bigramCount(userPrev, w.key))
        } ?: words
        return DecodeResult(
            top.take(limit), merged(x.completions + y.completions).take(limit), x.literal, x.literalIsWord || y.literalIsWord,
            maxOf(x.literalScore, y.literalScore), merged(x.corrections + y.corrections).take(limit), x.sloppiness,
        )
    }

    /** How strongly [r]'s first word stands against the other language's. */
    private fun lead(r: DecodeResult): Float {
        val first = r.words.firstOrNull() ?: return Float.NEGATIVE_INFINITY
        // A typo fix leads only if it clearly beats what the taps spell, in either language.
        if (first.edited) return first.score - Decoder.CORRECTION_MARGIN
        return r.words.maxOf { if (it.tentative && it !== first) Float.NEGATIVE_INFINITY else it.score }
    }

    /** [r] with its words marked as [d]'s language, written as that language is, and weighed by [weight]. */
    private fun DecodeResult.inLanguage(d: Decoder, weight: Float): DecodeResult {
        val l = d.dict.language
        fun of(list: List<Candidate>) = list.map {
            Candidate(it.key, l.plain(it.display), it.score + weight, it.emoji, it.tentative, it.edited, l, it.sound)
        }
        return DecodeResult(of(words), of(completions), literal, literalIsWord, literalScore + weight, of(corrections), sloppiness)
    }

    /** [list] best first after [lead], a word written the same in both languages once, as likely as in both together. */
    private fun merged(list: List<Candidate>, lead: Candidate? = null): List<Candidate> {
        val out = LinkedHashMap<String, Candidate>()
        for (c in list.sortedByDescending { it.score }) {
            val same = out[c.display]
            out[c.display] = same?.plus(ln(1 + exp(c.score - same.score))) ?: c
        }
        val first = lead?.let { l -> out.remove(l.display)?.let { l.plus(ln(1 + exp(it.score - l.score))) } ?: l }
        return listOfNotNull(first) + out.values.sortedByDescending { it.score }
    }

    override fun predict(prev: String?, sentenceStart: Boolean, limit: Int, prev2: String?): List<String> {
        val p = LinkedHashMap<String, Double>()
        for (d in listOf(a, b)) {
            val w = exp(weight(d).toDouble())
            for ((shown, v) in d.likely(prev, sentenceStart, prev2)) p.merge(d.dict.language.plain(shown), v * w, Double::plus)
        }
        val out = ArrayList<String>()
        for ((shown, _) in p.entries.sortedByDescending { it.value }) {
            if (out.size >= limit) break
            if (!a.user.isBlocked(shown) && !b.user.isBlocked(shown) && out.none { it.equals(shown, ignoreCase = true) }) out += shown
        }
        val likelier = if (weight(a) >= weight(b)) a else b
        for (w in likelier.predict(prev, sentenceStart, limit, prev2)) {
            val shown = likelier.dict.language.plain(w)
            if (out.size < limit && out.none { it.equals(shown, ignoreCase = true) }) out += shown
        }
        return out
    }

    /**
     * As [Decoder.recheck], with the languages told apart by [next] too: "due" + "Frau" was "die", though "due" is a word.
     * The words before are those of the last [readAfter], [committed] the last of them.
     */
    override fun recheck(
        taps: List<Tap>, mode: Mode, layout: KeyLayout, prev: String?, start: Boolean, prev2: String?,
        committed: String, next: String, margin: Float, typed: DecodeResult?,
    ): Candidate? {
        // [typed] mixes both languages: each reads the taps again on its own.
        if (!a.dict.contains(next) && !b.dict.contains(next) || !a.isWord(committed) && !b.isWord(committed)) return null
        if (a.user.bigramCount(committed, next) > 0 || b.user.bigramCount(committed, next) > 0) return null
        val read = listOf(a, b).map { d ->
            d to d.decode(taps, mode, layout, prev, start = start, prev2 = prev2).inLanguage(d, weight(d, back = 1))
        }
        // The word as it stands: its score before [next] was known, what [next] adds, and both, in its likelier language.
        var before = Float.NEGATIVE_INFINITY
        var added = Float.NEGATIVE_INFINITY
        var mine = Float.NEGATIVE_INFINITY
        for ((d, r) in read) {
            val s = Decoder.scoreOf(r, committed) ?: continue
            val f = after(d, committed, prev, next)
            before = maxOf(before, s)
            if (s + f > mine) {
                mine = s + f
                added = f
            }
        }
        if (mine == Float.NEGATIVE_INFINITY) return null
        var best: Candidate? = null
        var bestTotal = mine + margin
        for ((d, r) in read) for (c in r.words + r.corrections) {
            if (c.key == committed || c.tentative || ' ' in c.display) continue
            val f = after(d, c.key, prev, next)
            if (mode == Mode.MINI) {
                if (c.score - before > Decoder.ALREADY_AHEAD) continue
                val i = d.dict.indexOf(next)
                val typical = i >= 0 && d.follow(c.key, prev, i) >= Decoder.TYPICAL_NEXT
                if (!typical && f - added < Decoder.TYPICAL_NEXT) continue
            }
            if (c.score + f >= bestTotal) {
                best = c
                bestTotal = c.score + f
            }
        }
        return best
    }

    /** How likely [next] is after [key] in [d]'s language: in the same language, or the other after a switch. */
    private fun after(d: Decoder, key: String, prev: String?, next: String): Float {
        var best = Float.NEGATIVE_INFINITY
        for (n in listOf(a, b)) {
            val i = n.dict.indexOf(next)
            val f = freq(n, next) + if (i >= 0) n.follow(key, prev, i) else 0f
            best = maxOf(best, f + if (n === d) STAY_LN else SWITCH_LN)
        }
        return best
    }

    /** As [Decoder.recheckTwo], in the language [next] is likelier in. */
    override fun recheckTwo(
        first: List<Tap>, second: List<Tap>, layout: KeyLayout, prev: String?, start: Boolean, prev2: String?,
        prevOfTwo: String?, one: String, two: String, next: String, margin: Float, typedOne: DecodeResult?,
    ): Pair<Candidate, Candidate>? {
        // [typedOne] mixes both languages: the one that reads the two again decodes them on its own.
        val d = if (freq(a, next) + weight(a) >= freq(b, next) + weight(b)) a else b
        // Words of the other language are no misreadings of this one.
        val o = if (d === a) b else a
        if (freq(o, one) > freq(d, one) + MOST_TELLING || freq(o, two) > freq(d, two) + MOST_TELLING) return null
        val (x, y) = d.recheckTwo(first, second, layout, prev, start, prev2, prevOfTwo, one, two, next, margin) ?: return null
        val l = d.dict.language
        fun Candidate.here() = Candidate(key, l.plain(display), score, emoji, tentative, edited, l)
        return x.here() to y.here()
    }

    companion object {
        /** How often the language changes from one word to the next. */
        private const val SWITCH = 0.05f
        private val SWITCH_LN = ln(SWITCH)
        private val STAY_LN = ln(1 - SWITCH)
        /** ln of the share of a word that isn't in a word list, and of one that isn't but the user has typed. */
        private const val UNKNOWN = -16f
        private const val USED = -12f
        /** The most one word can say about the language (ln): a name or a loanword isn't a switch yet. */
        private const val MOST_TELLING = 4f
    }
}
