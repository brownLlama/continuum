package com.brownllama.continuum.prediction

import com.brownllama.continuum.traced
import com.brownllama.continuum.keyboard.KeyLayout
import java.util.concurrent.Executor
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.math.ln

/** A touch on the letters: [x] and [y] say where, [exact] the letter if it was picked by name (else -1). */
data class Tap(val x: Float, val y: Float, val exact: Int = -1, val upper: Boolean = false, val picked: Boolean = false)

enum class Mode { MINI, FULL }

/** A suggested word: [key] is letters-only lowercase, [display] how it's shown, [score] a log-probability. */
class Candidate(
    val key: String, val display: String, val score: Float, val emoji: String? = null, val tentative: Boolean = false,
    val edited: Boolean = false,
    /** The language it was read in, when two are read together ([TwoLanguages]). */
    val language: Language? = null,
    /** Found by how it sounds ([SoundIndex]), not by its letters. */
    val sound: Boolean = false,
) {
    /** This candidate scored [bonus] higher. */
    fun plus(bonus: Float) = Candidate(key, display, score + bonus, emoji, tentative, edited, language, sound)
    /** This candidate shown as [form]. */
    fun shownAs(form: String) = Candidate(key, form, score, emoji, tentative, edited, language, sound)
}

/** Everything [Decoder.decode] found for the taps so far. */
class DecodeResult(
    /** Best whole-word matches for exactly as many letters as taps. */
    val words: List<Candidate>,
    /** Longer words whose beginning matches the taps. */
    val completions: List<Candidate>,
    /** The nearest letter for every tap ("what you literally hit"). */
    val literal: String,
    /** [literal] is in the dictionary or was typed by the user before. */
    val literalIsWord: Boolean,
    /** Score of [literal] on the same scale as the candidates, for autocorrect decisions. */
    val literalScore: Float,
    /** Words the taps spell with a typo ([Candidate.edited]), best first, for the suggestion bar. */
    val corrections: List<Candidate> = emptyList(),
    /** How far from the middle of the nearest keys the taps landed on average (full mode, log scale): 0 is right on them. */
    val sloppiness: Float = 0f,
)

/** Probabilistic decoder: score(word) = Σ log P(tap_i | letter_i) + log P(word | previous word) (+ user boosts). */
class Decoder(internal val dict: Dictionary, internal val user: UserModel) : WordDecoder {

    /** Where this user's taps land ([TouchModel]). */
    override var touch: TouchModel? = null

    /** The next-word network of the list's language ([NextWordNet]); null: the word pairs and triples alone. */
    var net: NextWordNet? = null

    /** How the list's words sound, to find one spelled that way ([bySound]); null: not looked for. */
    var sounds: SoundIndex? = null

    /** The words of the sentence before the cursor (keys), for [net]: it reads all of them, not just the last two. */
    override var sentence: List<String> = emptyList()

    /** What [prepare] last set out to work out: a task for an older sentence is dropped. */
    @Volatile private var wanted: List<String>? = null

    /** The sentences [prepareReadings] asked for: read after the one the next word needs ([prepare]). */
    private var readings: List<List<String>> = emptyList()

    override fun prepare(done: () -> Unit): Boolean = traced("prepare") {
        val n = net ?: return false
        // What [history] gives for the word after the sentence.
        val words = sentence
        wanted = words
        val more = readings
        readings = emptyList()
        val ready = n.cached(words) != null
        if (!ready) {
            netExecutor.execute {
                if (wanted != words) return@execute
                n.lifts(words)
                done()
            }
        }
        for (w in more) if (n.cached(w) == null) netExecutor.execute { n.lifts(w) }
        return !ready
    }

    /** [sentence] is what follows words of another language ([TwoLanguages]): the network reads it as a sentence start. */
    var afterOther = false

    /** The sentence [net] reads before a word typed after [prev] and [prev2]: [sentence] up to them, or just them. */
    private fun history(prev: String?, prev2: String?, start: Boolean): List<String>? {
        if (prev == null) return if (start) emptyList() else null
        val s = sentence
        for (i in s.indices.reversed()) {
            if (s[i] != prev) continue
            val fits = when {
                // Words of the other language came before [sentence]: it starts there.
                i == 0 && afterOther -> true
                else -> when (prev2) {
                null -> true
                UserModel.START -> i == 0
                else -> i > 0 && s[i - 1] == prev2
                }
            }
            if (fits) return s.subList(0, i + 1)
        }
        return if (afterOther && s.isEmpty()) emptyList() else listOfNotNull(prev2?.takeIf { it != UserModel.START }, prev)
    }

    /** The decode in progress: [net]'s lifts for its words, and the word pairs' and triples' context. */
    private var netLifts: FloatArray? = null
    private var netCtx = NextContext.NONE

    /** What [net] adds to [key]'s score in the decode in progress, in place of part of the word pairs' say. */
    private fun netBonus(key: String): Float {
        val l = netLifts ?: return 0f
        val n = net ?: return 0f
        val id = n.id(key)
        val lift = l[if (id >= 0) id else NextWordNet.UNKNOWN].coerceIn(-NET_MOST, NET_MOST)
        val di = dict.indexOf(key)
        return NET_WEIGHT * lift - NET_REPLACES * (if (di >= 0) bonus(netCtx, di) else 0f)
    }

    /** [list] with [netBonus] added to each word's score (a two-word reading's first word stands for it). */
    private fun withNet(list: List<Candidate>): List<Candidate> =
        if (netLifts == null) list else list.map { c -> c.plus(netBonus(Dictionary.keyOf(c.display.substringBefore(' ')) ?: c.key)) }

    override fun knows(key: String) = dict.contains(key)

    override fun lesson(key: String, prev: String?, prev2: String?, start: Boolean, language: Language): NetLesson? {
        val n = net ?: return null
        if (language != dict.language) return null
        val before = history(if (start) null else prev, if (start) null else prev2, start) ?: return null
        return NetLesson(n, before.toList(), key)
    }

    /** Ranks words for [taps]. */
    override fun decode(
        taps: List<Tap>, mode: Mode, layout: KeyLayout, prev: String?, limit: Int, splits: Boolean,
        adapt: Boolean, start: Boolean, prev2: String?,
    ): DecodeResult = traced("decode") { read(taps, mode, layout, prev, limit, splits, adapt, start, prev2, precision = true) }

    /**
     * [decode]; without [precision] the taps count just as they landed ([weighPrecision]): so [recheck] weighs a word's
     * readings against what the next word says about them. [netBefore], if given, is the sentence [net] reads before the
     * word, in place of the one [history] finds for [prev].
     */
    private fun read(
        taps: List<Tap>, mode: Mode, layout: KeyLayout, prev: String?, limit: Int, splits: Boolean,
        adapt: Boolean, start: Boolean, prev2: String?, precision: Boolean, netBefore: List<String>? = null,
    ): DecodeResult {
        val n = taps.size
        val ctx = context(prev, start, prev2)
        // What the user typed after this word, or at the start of a sentence (how they begin: "ok").
        val userPrev = prev ?: if (start) UserModel.START else null
        typedTotal = user.total
        prevPairs = user.followers(userPrev)
        lastPrev = userPrev
        lastPrev2 = if (prev != null) prev2 else null
        prevTriples = user.followers2(lastPrev2, prev)
        val shape = if (adapt) touch?.shape(layout, mode) else null
        netLifts = net?.let { n -> (netBefore ?: history(prev, prev2, start))?.let(n::lifts) }
        netCtx = ctx
        // The network may lift a word the pairs left below the first few: more of them are read.
        val keep = if (netLifts != null) maxOf(limit, NET_READINGS) else limit
        val table = Array(n) { i -> spatialRow(taps[i], mode, layout, shape) }
        val sloppiness = if (precision && mode == Mode.FULL) weighPrecision(table, taps) else 0f

        // The most any word can score for the taps: each read as its likeliest letter. A word whose frequency can't make
        // the list even so is passed by, and so is every rarer one: the scans go most frequent first and stop there.
        val best = table.sumOf { row -> row.max().toDouble() }.toFloat()

        val literal = buildString { for (row in table) append('a' + argmax(row)) }
        val literalSpatial = (0 until n).sumOf { i -> table[i][literal[i] - 'a'].toDouble() }.toFloat()

        val words = TopK(keep)
        val completions = TopK(keep)
        val anyBlocked = user.anyBlocked

        if (n <= dict.maxLength) {
            // Every word not in the context gets its backoff.
            val backoff = ctx.backoff
            // Scores dictionary entry [idx] as the whole word, with language score [lm].
            fun word(idx: Int, lm: Float) {
                val s = spatial(dict.letters, dict.offset(idx), table, 0, n, words.floor() - lm)
                if (s != MISS && !(anyBlocked && user.isBlocked(dict.display(idx)))) words.offer(idx, s + lm)
            }
            // Most words fail on their first letter and frequency alone: the best-fitting first letters go first.
            val firsts = firstLetters(table[0])
            // What the other taps add at most (with rounding's room, as the bound is summed in another order).
            val afterFirst = best - table[0][firsts[0]] + REST_SLACK
            traced("words") {
            val byLetter = dict.ofLengthByFirstLetter(n)
            val starts = dict.firstLetterStarts(n)
            for (c in firsts) {
                val bound = afterFirst + table[0][c] + backoff
                for (k in starts[c] until starts[c + 1]) {
                    val idx = byLetter[k]
                    if (dict.logFreq[idx] + bound < words.floor()) break
                    if (!marks[idx]) word(idx, dict.logFreq[idx] + backoff)
                }
            }
            for (idx in ctx.entries) if (dict.length(idx) == n) word(idx, dict.logFreq[idx] + ctx.of(idx))
            }
            val maxLen = minOf(dict.maxLength, n + MAX_COMPLETION_EXTRA)
            traced("completions") {
            for (len in n + 1..maxLen) {
                val penalty = COMPLETION_PENALTY - COMPLETION_PER_LETTER * (len - n)
                // Scores entry [idx] as a completion of the taps so far.
                fun completion(idx: Int, lm: Float) {
                    val s = spatial(dict.letters, dict.offset(idx), table, 0, n, completions.floor() - lm)
                    if (s != MISS && !(anyBlocked && user.isBlocked(dict.display(idx)))) completions.offer(idx, s + lm)
                }
                val byLetter = dict.ofLengthByFirstLetter(len)
                val starts = dict.firstLetterStarts(len)
                for (c in firsts) {
                    val bound = afterFirst + table[0][c] + penalty + backoff
                    for (k in starts[c] until starts[c + 1]) {
                        val idx = byLetter[k]
                        if (dict.logFreq[idx] + bound < completions.floor()) break
                        if (!marks[idx]) completion(idx, dict.logFreq[idx] + penalty + backoff)
                    }
                }
                for (idx in ctx.entries) if (dict.length(idx) == len) completion(idx, dict.logFreq[idx] + penalty + ctx.of(idx))
            }
            }
        }

        val out = withNet(words.toCandidates(dict))
        val comp = withNet(completions.toCandidates(dict))

        // Re-rank with what the user actually types (including words missing from the dictionary).
        val boosted = ArrayList<Candidate>(out)
        val boostedComp = ArrayList<Candidate>(comp)

        // 1. Dictionary words the user has typed get their boost.
        val spelled = spelledKeys(boosted, boostedComp)
        for (list in listOf(boosted, boostedComp)) for (i in list.indices) {
            val c = list[i]
            val count = user.count(c.key)
            if (count == 0 || !isUsersForm(c, spelled)) continue
            val extra = c.key.length - n
            val di = dict.indexOf(c.key)
            // A word the user typed lately is at least as likely as a new word, however rare in the corpus.
            val lift = if (di >= 0) baseFreq(c.key, di) - dict.logFreq[di] else 0f
            var b = c.plus(userLift(c.key, count, baseFreq(c.key, di)) + lift + userPenalty(extra) - dictPenalty(extra))
            // Show the word the way the user writes it ("tero"), not the dictionary's "Tero".
            val form = shownForm(c.key)
            if (form != null && Dictionary.sameWord(b.display, form)) b = b.shownAs(form)
            list[i] = b
        }

        // 1b. Words of the current conversation get theirs.
        if (recent != null) for (list in listOf(boosted, boostedComp)) for (i in list.indices) {
            val c = list[i]
            val di = dict.indexOf(c.key)
            val b = recentBoost(c.key, if (di >= 0) baseFreq(c.key, di) else NEW_WORD_LOG_FREQ)
            if (b > 0f) list[i] = c.plus(b)
        }

        // 2. The user's other words, and the conversation's, join only if they can still reach the top [limit].
        addLearned(n, table, ctx, limit, boosted, boostedComp, anyBlocked)
        boosted.sortByDescending { it.score }
        boostedComp.sortByDescending { it.score }
        // A word typed once wins only when the taps fit it far better than any real word.
        if (boosted.firstOrNull()?.tentative == true) {
            val i = boosted.indexOfFirst { !it.tentative }
            if (i > 0 && boosted[0].score - boosted[i].score < TENTATIVE_MARGIN) boosted.add(0, boosted.removeAt(i))
        }

        val literalIdx = dict.indexOf(literal)
        val literalCount = user.count(literal)
        val literalIsWord = (literalIdx >= 0 && !dict.isMisspelling(literalIdx)) || literalCount > 0
        val literalFreq = if (literalIdx >= 0) dict.logFreq[literalIdx] else Dictionary.UNKNOWN_LOG_FREQ
        val literalLm = literalFreq + (if (literalIdx >= 0) ctx.of(literalIdx) else 0f) +
            userLift(literal, literalCount, literalFreq) + (if (literalIsWord) netBonus(literal) else 0f)

        // Typos: only corrections that come close to the best reading without one.
        var top = boosted.take(limit)
        val unfinished = boostedComp.firstOrNull()?.score ?: MISS
        val fixes = if (n < MIN_CORRECTION_TAPS || taps.any { it.exact >= 0 }) emptyList() else {
            val gate = maxOf(top.firstOrNull()?.score ?: MISS, unfinished) - CORRECTION_WINDOW
            val typos = traced("corrections") { corrections(table, n, userPrev, gate, ctx, minOf(limit, MAX_CORRECTIONS)) }
            val pairs = if (splits) traced("twoWords") { twoWords(table, n, gate, ctx, taps.takeIf { mode == Mode.FULL }) } else emptyList()
            val said = if (mode == Mode.FULL && !literalIsWord) traced("bySound") { bySound(literal, literalSpatial, ctx, gate + CORRECTION_WINDOW - SOUND_WINDOW) } else emptyList()
            // A word that is a typo away and sounds right too is scored by the better of the two, and is as sure as a typo.
            val both = typos.map { t -> said.firstOrNull { it.key == t.key && it.score > t.score }?.let { t.plus(it.score - t.score) } ?: t }
            withNet(both + pairs + said.filter { x -> typos.none { it.key == x.key } }).sortedByDescending { it.score }
        }
        // A correction becomes the default only when it clearly beats the best exact match.
        val first = top.maxByOrNull { it.score }
        val short = if (mode == Mode.FULL && !literalIsWord) 0f else SHORT_WORD_MARGIN * maxOf(0, SHORT_WORD_TAPS - n)
        // One found by its sound alone leads only when it clearly fits better than the letters as typed, and than any typo.
        val slip = fixes.firstOrNull { !it.sound }?.score ?: MISS
        val fix = fixes.firstOrNull { fix ->
            (!fix.sound || fix.score - (literalSpatial + Dictionary.UNKNOWN_LOG_FREQ) >= SOUND_CLEAR && fix.score - slip >= SOUND_MARGIN) &&
            !fix.tentative && fix.score - unfinished > (if (' ' in fix.display) SPLIT_UNFINISHED else CORRECTION_MARGIN) + short &&
                (first == null || fix.score - first.score > correctionMargin(first) + short + splitMargin(fix, first))
        }
        if (fix != null) top = listOf(fix) + top.filter { it.key != fix.key }.take(limit - 1)
        top = corrected(top, userPrev)
        netLifts = null
        return DecodeResult(
            top, boostedComp.take(limit), literal, literalIsWord, literalSpatial + literalLm, fixes, sloppiness,
        )
    }

    /**
     * The word [committed], typed with [taps] after [prev] and [prev2], seen again now that [next] follows it: a reading
     * of the taps that fits better before [next] (by [margin]), or null. In mini mode, where the letters weren't seen and
     * less is asked for, [next] must also typically follow it. With [net], how well [next] follows is read with the whole
     * sentence too, for the closest few readings ([prepareReadings] has them read ahead).
     */
    override fun recheck(
        taps: List<Tap>, mode: Mode, layout: KeyLayout, prev: String?, start: Boolean, prev2: String?,
        committed: String, next: String, margin: Float, typed: DecodeResult?,
    ): Candidate? = traced("recheck") {
        val nextIdx = dict.indexOf(next)
        // Only a real word is rechecked (a word autocorrect left as typed was kept for a reason), and not a pair the user writes.
        if (nextIdx < 0 || !isWord(committed) || user.bigramCount(committed, next) > 0) return null
        // Mini mode: as it was typed, the taps were read just so (precision counts in full mode only), so that reading serves.
        val r = typed?.takeIf { mode == Mode.MINI } ?: read(taps, mode, layout, prev, READINGS, true, true, start, prev2, precision = false)
        val mine = scoreOf(r, committed) ?: return null
        // The network reads the whole sentence with each reading in it ([netAfter]); null without one.
        val before = if (net != null && NET_AFTER > 0f) history(prev, prev2, start) else null
        val mineNet = before?.let { netAfter(it, committed, next) }
        val keep = if (mineNet != null) 1 - NET_AFTER_REPLACES else 1f
        // Full mode: the letters were seen, so the network only tips a close call, and only toward a reading the next word fits.
        val full = mode == Mode.FULL
        val most = if (full) NET_AFTER_MOST_FULL else 2 * NET_MOST
        var best: Candidate? = null
        var bestTotal = mine + keep * follow(committed, prev, nextIdx) + margin
        val asked = if (mineNet != null) readingsToAsk(r, committed).mapTo(HashSet()) { it.key } else emptySet()
        for (c in (r.words + r.corrections).sortedByDescending { it.score }) {
            if (c.key == committed || c.tentative || ' ' in c.display) continue
            // With the network, only the closest readings are read again (those [prepareReadings] had it read).
            if (mineNet != null && c.key !in asked) continue
            // It was the better reading before [next] was known, too: something else spoke against it, and still does.
            if (mode == Mode.MINI && c.score - mine > ALREADY_AHEAD) continue
            val pairs = follow(c.key, prev, nextIdx)
            var total = c.score + keep * pairs
            // Asked only of a reading that could still win: each costs the network a sentence.
            val lift = if (mineNet != null && total + NET_AFTER * most >= bestTotal) netAfter(before, c.key, next) else null
            if (mineNet != null && lift == null) continue
            // Mini mode: the next word must be typical after it, or at least far likelier after it than after the word typed
            // ("is please": "me please").
            if (mode == Mode.MINI && pairs < TYPICAL_NEXT &&
                (lift == null || mineNet == null || lift < NET_TYPICAL && lift - mineNet < NET_GAIN)
            ) continue
            if (lift != null && mineNet != null) {
                val say = (lift - mineNet).coerceIn(-most, most)
                total += NET_AFTER * if (full && lift < NET_TYPICAL) minOf(say, 0f) else say
            }
            if (total >= bestTotal) {
                best = c
                bestTotal = total
            }
        }
        return best
    }

    /** The readings of a word, other than [committed], that [recheck] asks the network about: the closest few. */
    private fun readingsToAsk(r: DecodeResult, committed: String): List<Candidate> {
        val seen = HashSet<String>()
        return (r.words + r.corrections).sortedByDescending { it.score }
            .filter { it.key != committed && !it.tentative && ' ' !in it.display && seen.add(it.key) }
            .let { if (NET_AFTER_READINGS > 0) it.take(NET_AFTER_READINGS) else it }
    }

    override fun prepareReadings(
        r: DecodeResult, prev: String?, prev2: String?, start: Boolean, committed: String, mini: Boolean,
    ): Unit = traced("prepareReadings") {
        val n = net ?: return
        if (NET_AFTER <= 0f) return
        val before = history(prev, prev2, start) ?: return
        // Two words on, [recheckTwo] reads the next word after each of the closest few readings by their own score.
        val two = if (mini) r.words.take(TWO_READINGS).filter { !it.tentative && ' ' !in it.display } else emptyList()
        readings = (readingsToAsk(r, committed) + two).map { it.key }.filter { it != committed }.distinct()
            .map { before + it }.filter { n.cached(it) == null }
    }

    /** How much likelier [net] finds [next] after [before] then [key] than on the whole (ln, within [NET_MOST]). */
    private fun netAfter(before: List<String>, key: String, next: String): Float? {
        val n = net ?: return null
        val id = n.id(next)
        return n.lifts(before + key)[if (id >= 0) id else NextWordNet.UNKNOWN].coerceIn(-NET_MOST, NET_MOST)
    }

    /**
     * Mini mode: the words [one] and [two], typed with [first] and [second] after [prev] and [prev2], seen again together now
     * that [next] follows them: another reading of [one], with the best reading of [two] after it, that fits better before
     * [next] by [margin], or null. ([recheck] reads [two] again on its own.) [prevOfTwo] is the word before [one] as [two]'s
     * decode knows it.
     */
    override fun recheckTwo(
        first: List<Tap>, second: List<Tap>, layout: KeyLayout, prev: String?, start: Boolean, prev2: String?,
        prevOfTwo: String?, one: String, two: String, next: String, margin: Float, typedOne: DecodeResult?,
    ): Pair<Candidate, Candidate>? = traced("recheckTwo") {
        val nextIdx = dict.indexOf(next)
        if (nextIdx < 0 || !isWord(one) || !isWord(two) || user.bigramCount(one, two) > 0 || user.bigramCount(two, next) > 0) return null
        val r1 = typedOne ?: decode(first, Mode.MINI, layout, prev, start = start, prev2 = prev2)
        val mine1 = scoreOf(r1, one) ?: return null
        // Only a close call is read again (and most aren't: the rest costs a decode per reading).
        val others = r1.words.take(TWO_READINGS).filter {
            it.key != one && !it.tentative && ' ' !in it.display && it.score - mine1 <= ALREADY_AHEAD && mine1 - it.score <= TWO_WITHIN
        }
        if (others.isEmpty()) return null
        val mine2 = scoreOf(decode(second, Mode.MINI, layout, one, prev2 = prevOfTwo), two) ?: return null
        // The network reads the sentence with each other reading of [one] in it: what [prepareReadings] had it read then.
        val before1 = history(prev, prev2, start)
        var best: Pair<Candidate, Candidate>? = null
        var bestTotal = mine1 + mine2 + follow(two, one, nextIdx) + margin
        for (a in others) {
            val r2 = read(second, Mode.MINI, layout, a.key, 8, true, true, false, prevOfTwo, precision = true, netBefore = before1?.plus(a.key))
            for (b in r2.words.take(TWO_READINGS)) {
                if (b.tentative || ' ' in b.display) continue
                val after = follow(b.key, a.key, nextIdx)
                if (after < TYPICAL_NEXT) continue
                val total = a.score + b.score + after
                if (total >= bestTotal) {
                    best = a to b
                    bestTotal = total
                }
            }
        }
        return best
    }

    /** How well entry [nextIdx] follows [key] (with [prev] before it): the next-word models and the user's own pairs. */
    internal fun follow(key: String, prev: String?, nextIdx: Int): Float =
        (dict.context(key, false, CONTEXT_WEIGHT, prev)?.of(nextIdx) ?: 0f) +
            BIGRAM_WEIGHT * ln(1f + user.bigramCount(key, dict.key(nextIdx)))

    /** Words within [MAX_EDITS] edits of the taps (see [edited]) that score at least [gate], best first. */
    private fun corrections(
        table: Array<FloatArray>, n: Int, userPrev: String?, gate: Float, ctx: NextContext, limit: Int,
    ): List<Candidate> {
        val maxEdits = if (n >= TWO_EDIT_TAPS) 2 else 1
        val scratch = EditScratch(n, maxEdits, n >= SUBSTITUTION_TAPS)
        val anyBlocked = user.anyBlocked
        val found = TopK(limit)
        /** Scores dictionary entry [idx] ([len] letters) as a correction. */
        fun tryEntry(idx: Int, len: Int, minCost: Float): Boolean {
            val lm = dict.logFreq[idx] + bonus(ctx, idx)
            val floor = maxOf(found.floor(), gate) - lm
            if (-minCost < floor) return false
            if (table[0][dict.letters[dict.offset(idx)].toInt()] - minCost < floor) return true
            val s = edited(dict.letters, dict.offset(idx), len, table, n, floor, scratch)
            if (s == MISS || dict.isMisspelling(idx)) return true
            if (anyBlocked && user.isBlocked(dict.display(idx))) return true
            found.offer(idx, s + lm)
            return true
        }
        // Most words fail on their first letter (taken as typed, see [edited]) and frequency alone: the best-fitting first
        // letters go first.
        val firsts = firstLetters(table[0])
        for (d in 0..2 * maxEdits) {
            val len = n + if (d % 2 == 0) d / 2 else -(d + 1) / 2
            if (len < 1 || len > dict.maxLength) continue
            val minCost = minCost(len, n)
            val byLetter = dict.ofLengthByFirstLetter(len)
            val starts = dict.firstLetterStarts(len)
            for (c in firsts) {
                // The bound is the word's frequency and its first letter's fit: no unlisted word scores above it.
                val most = minOf(0f, table[0][c]) - minCost
                for (k in starts[c] until starts[c + 1]) {
                    val idx = byLetter[k]
                    if (marks[idx] && ctx.isFollower(idx)) continue
                    if (most < maxOf(found.floor(), gate) - dict.logFreq[idx]) break
                    tryEntry(idx, len, minCost)
                }
            }
            for (idx in ctx.followers) if (dict.length(idx) == len) tryEntry(idx, len, minCost)
        }
        val out = ArrayList<Candidate>()
        val candidates = found.toCandidates(dict)
        val spelled = spelledKeys(candidates)
        for (c in candidates) {
            val count = user.count(c.key)
            if (count == 0 || !isUsersForm(c, spelled)) { out += c.edit(); continue }
            val di = dict.indexOf(c.key)
            val freq = baseFreq(c.key, di)
            var b = c.plus(userLift(c.key, count, freq) + freq - dict.logFreq[di])
            val form = shownForm(c.key)
            if (form != null && Dictionary.sameWord(b.display, form)) b = b.shownAs(form)
            out += b.edit()
        }

        // The user's words, with the same bound-first pruning as in [decode].
        val inOut = HashSet<String>()
        for (c in out) inOut += c.key
        val floor = Floor(limit, out)
        val shared = (if (prevPairs > 0) PAIR_SHARE else 0.0) + (if (prevTriples > 0) TRIPLE_SHARE else 0.0)
        val learned = user.unigrams
        for (w in learnedWords()) {
            val key = w.key
            if (key.length > n + maxEdits) continue
            if (key.length < n - maxEdits) break
            // Its first letter alone rules most out, with the most it could add besides ([restAtMost]).
            val first = table[0][w.codes[0].toInt()] - minCost(key.length, n)
            if (first < maxOf(floor.value, gate) - restAtMost(w, ctx, shared, 0f)) continue
            if (key in inOut) continue
            val count = learned[key] ?: continue
            val di = w.index
            val freq = baseFreq(key, di)
            val rest = freq + (if (di >= 0) bonus(ctx, di) else 0f) + userLift(key, count, freq)
            val min = maxOf(floor.value, gate) - rest
            if (table[0][w.codes[0].toInt()] - minCost(key.length, n) < min) continue
            val s = edited(w.codes, 0, key.length, table, n, min, scratch)
            if (s == MISS) continue
            val display = shownForm(key) ?: dict.displayFor(key)
            if (user.isBlocked(display)) continue
            val tentative = di < 0 && !user.isConfirmed(key)
            out += Candidate(key, display, s + rest, if (di >= 0) dict.emojiFor(di) else null, tentative, edited = true)
            floor.offer(s + rest)
        }
        out.sortByDescending { it.score }
        return out.take(limit)
    }

    /**
     * Words that sound like [typed] was spelled ("nolej" → knowledge, "fonetic" → phonetic), scoring at least [gate]:
     * [spatial] is what the taps cost read as [typed], and the further a word sounds from it, the less likely it was meant.
     */
    private fun bySound(typed: String, spatial: Float, ctx: NextContext, gate: Float): List<Candidate> {
        val index = sounds ?: return emptyList()
        if (typed.length < SOUND_TAPS) return emptyList()
        val said = index.Typed(typed)
        val anyBlocked = user.anyBlocked
        val found = TopK(SOUND_WORDS)
        val base = spatial - SOUND_RARE
        fun tryEntry(idx: Int) {
            val lm = dict.logFreq[idx] + bonus(ctx, idx)
            val room = base + lm - maxOf(found.floor(), gate)
            if (room <= 0f) return
            val d = said.distance(idx, minOf(SOUND_MOST, room / SOUND_COST))
            if (d == SoundIndex.FAR || dict.isMisspelling(idx) || anyBlocked && user.isBlocked(dict.display(idx))) return
            found.offer(idx, base + lm - SOUND_COST * d)
        }
        for (len in maxOf(1, typed.length - SOUND_SHORTER)..minOf(dict.maxLength, typed.length + SOUND_LONGER)) {
            for (idx in dict.ofLengthByFrequency(len)) {
                // The bound is the word's frequency, as in [corrections].
                if (base + dict.logFreq[idx] <= maxOf(found.floor(), gate)) break
                if (!(marks[idx] && ctx.isFollower(idx))) tryEntry(idx)
            }
            for (idx in ctx.followers) if (dict.length(idx) == len) tryEntry(idx)
        }
        return found.toCandidates(dict).map { c ->
            val count = user.count(c.key)
            val di = dict.indexOf(c.key)
            val freq = baseFreq(c.key, di)
            val lift = if (count == 0) 0f else userLift(c.key, count, freq) + freq - dict.logFreq[di]
            Candidate(c.key, c.display, c.score + lift, c.emoji, edited = true, sound = true)
        }
    }

    /**
     * Two words typed without the space between them ("thankyou", "inthe"), scoring at least [gate]; with full mode's
     * [taps], also two words with a letter tapped for that space, low over the space bar ("thebdog").
     */
    private fun twoWords(table: Array<FloatArray>, n: Int, gate: Float, ctx: NextContext, taps: List<Tap>?): List<Candidate> {
        if (n < 2 * MIN_SPLIT_PART) return emptyList()
        val anyBlocked = user.anyBlocked
        val out = ArrayList<Candidate>()
        for (k in MIN_SPLIT_PART..n - MIN_SPLIT_PART) pair(table, k, k, n, SPLIT_COST, gate, ctx, anyBlocked)?.let { out += it }
        if (taps != null) for (k in MIN_SPLIT_PART until n - MIN_SPLIT_PART) {
            val cost = spaceSlipCost(taps[k]) ?: continue
            pair(table, k, k + 1, n, SPLIT_COST + cost, gate, ctx, anyBlocked)?.let { out += it }
        }
        out.sortByDescending { it.score }
        return out.take(MAX_SPLITS)
    }

    /** The best two words for taps 0 until [end1] and [start2] until [n], at [cost], if they score at least [gate]. */
    private fun pair(
        table: Array<FloatArray>, end1: Int, start2: Int, n: Int, cost: Float, gate: Float, ctx: NextContext, anyBlocked: Boolean,
    ): Candidate? {
        // The other word can at best be the most common one, tapped perfectly.
        val a = bestPart(table, 0, end1, gate + cost - dict.maxLogFreq, anyBlocked)
        if (a < 0) return null
        val aScore = partScore
        val b = bestPart(table, start2, n - start2, gate + cost - aScore, anyBlocked)
        if (b < 0) return null
        var score = aScore + partScore - cost
        val aKey = dict.key(a)
        val bKey = dict.key(b)
        score += BIGRAM_WEIGHT * ln(1f + user.bigramCount(aKey, bKey))
        // How likely the first word is after the previous one, and the second after the first.
        score += ctx.of(a) + CONTEXT_WEIGHT * dict.nextBonus(a, b)
        val display = dict.display(a) + " " + dict.display(b)
        if (score < gate || anyBlocked && user.isBlocked(display)) return null
        return Candidate(aKey + bKey, display, score, edited = true)
    }

    /** What [tap] costs read as the space bar, if it landed low over it (full mode key units); null if it can't have been. */
    private fun spaceSlipCost(tap: Tap): Float? {
        if (tap.exact >= 0 || tap.y < SPACE_SLIP_LOW || tap.x <= KeyLayout.SPACE_LEFT || tap.x >= KeyLayout.SPACE_RIGHT) return null
        val d = (KeyLayout.SPACE_TOP - tap.y) / FULL_SIGMA_Y
        return SPACE_SLIP_COST + d * d / 2
    }

    /** Score of the word [bestPart] last returned. */
    private var partScore = 0f

    /** The best dictionary word of [len] letters for the taps from [from], scoring at least [floor]. */
    private fun bestPart(table: Array<FloatArray>, from: Int, len: Int, floor: Float, anyBlocked: Boolean): Int {
        var best = -1
        var bestScore = floor
        for (idx in dict.ofLengthByFrequency(len)) {
            val lm = dict.logFreq[idx]
            if (lm < bestScore) break
            val s = spatial(dict.letters, dict.offset(idx), table, from, len, bestScore - lm)
            if (s == MISS || s + lm <= bestScore && best >= 0) continue
            if (dict.isMisspelling(idx) || dict.key(idx) in FRAGMENTS) continue
            if (anyBlocked && user.isBlocked(dict.display(idx))) continue
            best = idx
            bestScore = s + lm
        }
        partScore = bestScore
        return best
    }

    /** The extra margin a two-word reading needs to replace [exact] when that is a real word. */
    private fun splitMargin(fix: Candidate, exact: Candidate): Float {
        if (' ' !in fix.display) return 0f
        val i = dict.indexOf(exact.key)
        return if (i >= 0 && !dict.isMisspelling(i) || user.count(exact.key) > 0) SPLIT_MARGIN else 0f
    }

    /** How the user writes the word with this [key]. */
    private fun shownForm(key: String): String? {
        val form = user.formOf(key) ?: return null
        val di = dict.indexOf(key)
        val upper = di >= 0 && dict.display(di).firstOrNull()?.isUpperCase() == true ||
            !dict.language.english && form.firstOrNull()?.isUpperCase() == true
        if (form.isEmpty() || form[0].isUpperCase() == upper) return form
        return form.replaceFirstChar { if (upper) it.uppercaseChar() else it.lowercaseChar() }
    }

    /** Keys where one of the candidates is spelled the way the user writes the word ([UserModel.formOf]). */
    private fun spelledKeys(vararg lists: List<Candidate>): Set<String> {
        val out = HashSet<String>()
        for (list in lists) for (c in list) {
            val form = user.formOf(c.key) ?: continue
            if (Dictionary.sameWord(c.display, form)) out += c.key
        }
        return out
    }

    /** Whether the user's history counts for [c]. */
    private fun isUsersForm(c: Candidate, spelled: Set<String>): Boolean {
        if (c.key !in spelled) return true
        return Dictionary.sameWord(c.display, user.formOf(c.key) ?: return true)
    }

    /** The least a [len]-letter word can cost in edits against [n] taps. */
    private fun minCost(len: Int, n: Int) = if (len == n) MIN_EDIT_COST else kotlin.math.abs(len - n) * MIN_INDEL_COST

    /** How much better a fix must score than [exact] to replace it (less for a known misspelling). */
    private fun correctionMargin(exact: Candidate): Float = when {
        user.count(exact.key) > 0 -> LEARNED_WORD_MARGIN
        dict.indexOf(exact.key).let { it >= 0 && dict.isMisspelling(it) } -> 0f
        else -> CORRECTION_MARGIN
    }

    /** This candidate, marked as a correction. */
    private fun Candidate.edit() = Candidate(key, display, score, emoji, tentative, edited = true)

    /** Three columns of the edit DP ([edited]), reused for every word of one decode. */
    private class EditScratch(val n: Int, val maxEdits: Int, val substitute: Boolean) {
        val size = (n + 1) * (maxEdits + 1)
        var older = FloatArray(size)
        var prev = FloatArray(size)
        var cur = FloatArray(size)
    }

    /** Best score of the word at [codes] against the taps, allowing edits. */
    private fun edited(
        codes: ByteArray, offset: Int, len: Int, table: Array<FloatArray>, n: Int, floor: Float, x: EditScratch,
    ): Float {
        val maxEdits = x.maxEdits
        val stride = maxEdits + 1
        // Cell i * stride + e: best score having used i taps, the letters so far and e edits.
        var older = x.older
        var prev = x.prev
        var cur = x.cur
        // The first letter is taken as typed (first-letter typos are rare, and allowing them lets almost any word through).
        older.fill(MISS)
        prev.fill(MISS)
        prev[stride] = table[0][codes[offset].toInt()]
        var prevAlive = true
        for (j in 1 until len) {
            val lo = maxOf(0, j + 1 - maxEdits)
            val hi = minOf(n, j + 1 + maxEdits)
            cur.fill(MISS, lo * stride, (hi + 1) * stride)
            val c = codes[offset + j].toInt()
            if (prevAlive) {
                for (i in maxOf(0, j - maxEdits)..minOf(n, j + maxEdits)) for (e in 0..maxEdits) {
                    val v = prev[i * stride + e]
                    if (v == MISS) continue
                    val at = i * stride + e
                    if (i < n) {
                        // Letters after the last tap aren't missing, just not typed yet (completions).
                        if (e < maxEdits) cur[at + 1] = maxOf(cur[at + 1], v - OMISSION_COST)
                        cur[at + stride] = maxOf(cur[at + stride], v + table[i][c])
                        if (e < maxEdits && x.substitute) cur[at + stride + 1] = maxOf(cur[at + stride + 1], v - SUBSTITUTION_COST)
                    }
                }
            }
            if (j > 1) {
                val b = codes[offset + j - 1].toInt()
                if (b != c) for (i in maxOf(0, j - 1 - maxEdits)..minOf(n - 2, j - 1 + maxEdits)) for (e in 0 until maxEdits) {
                    val v = older[i * stride + e]
                    if (v == MISS) continue
                    val to = (i + 2) * stride + e + 1
                    cur[to] = maxOf(cur[to], v + table[i][c] + table[i + 1][b] - TRANSPOSITION_COST)
                }
            }
            for (i in maxOf(1, lo)..hi) {
                val extra = maxOf(-INSERTION_COST, table[i - 1][c] - REPEAT_INSERTION_COST)
                for (e in 1..maxEdits) {
                    val v = cur[(i - 1) * stride + e - 1]
                    if (v != MISS) cur[i * stride + e] = maxOf(cur[i * stride + e], v + extra)
                }
            }
            // Drop cells that can't reach the floor.
            var alive = false
            val lettersLeft = len - j - 1
            for (i in lo..hi) {
                val gap = kotlin.math.abs((n - i) - lettersLeft)
                for (e in 0..maxEdits) {
                    val k = i * stride + e
                    val v = cur[k]
                    if (v == MISS) continue
                    val need = if (gap == 0 && e == 0) MIN_EDIT_COST else gap * MIN_INDEL_COST
                    if (e + gap > maxEdits || v - need < floor) cur[k] = MISS else alive = true
                }
            }
            if (!alive && !prevAlive) return MISS
            prevAlive = alive
            val t = older; older = prev; prev = cur; cur = t
        }
        var best = MISS
        for (e in 1..maxEdits) best = maxOf(best, prev[n * stride + e])
        return if (best < floor || best <= prev[n * stride]) MISS else best
    }

    /** The next-word context for [prev] and [prev2], cached while unchanged. */
    private fun context(prev: String?, start: Boolean, prev2: String? = null): NextContext {
        val s = start && prev == null
        val two = if (prev == null) null else prev2
        if (prev == ctxPrev && s == ctxStart && two == ctxPrev2) return ctxLast
        for (i in ctxLast.entries) marks[i] = false
        ctxPrev = prev
        ctxPrev2 = two
        ctxStart = s
        ctxLast = dict.context(prev, s, CONTEXT_WEIGHT, two) ?: NextContext.NONE
        for (i in ctxLast.entries) marks[i] = true
        return ctxLast
    }

    /** [ctx]'s bonus for entry [idx]: its own if [marks] says it has one, else the backoff. */
    private fun bonus(ctx: NextContext, idx: Int) = if (marks[idx]) ctx.of(idx) else ctx.backoff

    /** The current context's [NextContext.entries], marked by entry, so scans needn't look them up. */
    private val marks = BooleanArray(dict.size)
    private var ctxPrev: String? = null
    private var ctxPrev2: String? = null
    private var ctxStart = false
    private var ctxLast = NextContext.NONE

    /** Whether [key] is a word of the list (not a known misspelling) or one the user has typed. */
    internal fun isWord(key: String) = dict.indexOf(key).let { it >= 0 && !dict.isMisspelling(it) } || user.count(key) > 0

    override fun predict(prev: String?, sentenceStart: Boolean, limit: Int, prev2: String?): List<String> = traced("predict") {
        val out = ArrayList<String>()
        for ((shown, _) in likely(prev, sentenceStart, prev2)) {
            if (out.size >= limit) break
            if (!user.isBlocked(shown) && out.none { Dictionary.sameWord(it, shown) }) out += shown
        }
        val start = sentenceStart || prev == null
        val defaults = if (start) dict.startWords + dict.language.startWords else dict.language.followWords
        val frequent = user.mostUsed(limit).map { shownForm(it) ?: dict.displayFor(it) }
        for (d in defaults + frequent) if (out.size < limit && !user.isBlocked(d) && out.none { Dictionary.sameWord(it, d) }) out += d
        return out
    }

    /** The words that may come next, as they are shown, with their probabilities, likeliest first. */
    internal fun likely(prev: String?, sentenceStart: Boolean, prev2: String?): List<Pair<String, Double>> {
        val start = sentenceStart || prev == null
        val userPrev = prev ?: UserModel.START
        // The network reads the whole sentence. Only if [prepare] has it ready: the suggestions are shown again when it does.
        val nn = net
        val lifts = nn?.let { history(if (start) null else prev, if (start) null else prev2, start)?.let(it::cached) }
        val n = user.followers(userPrev)
        // With the network, the user's pairs after a word they follow all sorts of ways count for less.
        val kinds = if (lifts != null) PREDICT_KINDS * maxOf(0, user.followerKinds(userPrev) - 1) else 0.0
        val lambda = n / (n + PREDICT_TAU + kinds)
        // Key → (probability, how it's shown).
        val p = HashMap<String, Pair<Double, String>>()
        val ctx = dict.context(if (start) null else prev, start, 1f, if (start) null else prev2)
        if (ctx != null) for (idx in ctx.followers) {
            val v = (1 - lambda) * kotlin.math.exp((dict.logFreq[idx] + ctx.of(idx)).toDouble())
            val k = dict.key(idx)
            if (v > (p[k]?.first ?: 0.0)) p[k] = v to dict.display(idx)
        }
        // The network and the word pairs share what the word list's model says.
        if (nn != null && lifts != null) {
            fun q(id: Int) = if (id < 0) 0.0 else kotlin.math.exp(nn.logProb(lifts, id).toDouble())
            for (e in p.entries) e.setValue(((1 - NET_PREDICT) * e.value.first + NET_PREDICT * (1 - lambda) * q(nn.id(e.key))) to e.value.second)
            for (id in nn.likeliest(lifts, NET_PREDICT_WORDS)) {
                val k = nn.vocab[id]
                val di = dict.indexOf(k)
                if (k !in p && di >= 0 && !dict.isMisspelling(di)) p[k] = NET_PREDICT * (1 - lambda) * q(id) to dict.display(di)
            }
        }
        if (n > 0) for (k in user.following(userPrev, USER_FOLLOWERS)) {
            val di = dict.indexOf(k)
            val model = p[k]?.first ?: if (di >= 0) (1 - lambda) * kotlin.math.exp((dict.logFreq[di] + (ctx?.backoff ?: 0f)).toDouble()) else 0.0
            p[k] = model + lambda * user.bigramCount(userPrev, k) / n to (shownForm(k) ?: p[k]?.second ?: dict.displayFor(k))
        }
        val two = if (prev != null && !start) prev2 else null
        val n2 = user.followers2(two, prev)
        if (n2 > 0) {
            val kinds2 = if (lifts != null) PREDICT_KINDS2 * maxOf(0, user.followerKinds2(two, prev) - 1) else 0.0
            val mu = n2 / (n2 + PREDICT_TAU2 + kinds2)
            for (e in p.entries) e.setValue((1 - mu) * e.value.first to e.value.second)
            for (k in user.following2(two, prev, USER_FOLLOWERS)) {
                val before = p[k]?.first ?: run {
                    val di = dict.indexOf(k)
                    val model = if (di >= 0) (1 - lambda) * kotlin.math.exp((dict.logFreq[di] + (ctx?.backoff ?: 0f)).toDouble()) else 0.0
                    (1 - mu) * (model + lambda * user.bigramCount(userPrev, k) / maxOf(n, 1))
                }
                p[k] = before + mu * user.tripleCount(two, prev, k) / n2 to (shownForm(k) ?: p[k]?.second ?: dict.displayFor(k))
            }
        }
        // The conversation going on: words that fit here anyway count more for being part of it ([recentBoost]).
        if (recent != null) for (e in p.entries) {
            val di = dict.indexOf(e.key)
            val b = recentBoost(e.key, if (di >= 0) dict.logFreq[di] else NEW_WORD_LOG_FREQ)
            if (b > 0f) e.setValue(e.value.first * kotlin.math.exp(b.toDouble()) to e.value.second)
        }
        return p.values.sortedByDescending { it.first }.map { (v, shown) -> shown to v }
    }

    /** Log-likelihood of each letter a..z given one tap: a Gaussian around where that letter's taps land. */
    private fun spatialRow(tap: Tap, mode: Mode, layout: KeyLayout, shape: TouchModel.Shape?): FloatArray {
        val row = FloatArray(26)
        if (tap.exact >= 0) {
            for (c in 0 until 26) row[c] = if (c == tap.exact) 0f else EXACT_MISS
            return row
        }
        when (mode) {
            Mode.MINI -> {
                // How high the tap landed counts once the user's rows have been learned (see TouchModel).
                val rowY = shape?.rowY
                val spread = shape?.rowSpread ?: 1f
                val sigma = MINI_SIGMA * (shape?.spread ?: 1f)
                for (c in 0 until 26) {
                    val d = tap.x - layout.miniSlot[c] - (shape?.dx?.get(c) ?: 0f)
                    row[c] = -(d * d) / (2 * sigma * sigma)
                    if (rowY != null) {
                        val e = (tap.y - rowY[layout.rowOf[c]]) / spread
                        row[c] -= e * e / 2
                    }
                }
            }
            Mode.FULL -> for (c in 0 until 26) {
                val dx = (tap.x - layout.fullX[c] - (shape?.dx?.get(c) ?: 0f)) / FULL_SIGMA_X
                val dy = (tap.y - layout.fullY[c] - (shape?.dy?.get(c) ?: 0f)) / FULL_SIGMA_Y
                row[c] = -(dx * dx + dy * dy) / 2
            }
        }
        return row
    }

    /** Sum of spatial log-likelihoods of [n] letter codes at [codes] from [offset] for the taps from [from]. */
    private fun spatial(codes: ByteArray, offset: Int, table: Array<FloatArray>, from: Int, n: Int, floor: Float): Float {
        var s = 0f
        for (i in 0 until n) {
            s += table[from + i][codes[offset + i].toInt()]
            if (s < floor) return MISS
        }
        return s
    }

    /**
     * Weighs [table] by how precisely the word was tapped (full mode): when every tap landed near the middle of a key, a
     * letter next to it is a less likely reading than one slip ("quesiton" is question, not winston). Returns how far off
     * the taps were ([DecodeResult.sloppiness]).
     */
    private fun weighPrecision(table: Array<FloatArray>, taps: List<Tap>): Float {
        var off = 0f
        var seen = 0
        for (i in table.indices) if (taps[i].exact < 0) { off -= table[i].max(); seen++ }
        val spread = maxOf(PRECISION_LEAST, (PRECISION_TAPS + off) / (PRECISION_TAPS + seen))
        if (spread < 1f) for (i in table.indices) if (taps[i].exact < 0) for (c in 0 until 26) table[i][c] /= spread
        return if (seen == 0) 0f else off / seen
    }

    /** The letter (0..25) [row] scores highest. */
    private fun argmax(row: FloatArray): Int {
        var best = 0
        for (c in 1 until 26) if (row[c] > row[best]) best = c
        return best
    }

    override var recent: ConversationMemory.Recent? = null

    override fun <T> withoutConversation(block: () -> T): T {
        val r = recent
        recent = null
        try {
            return block()
        } finally {
            recent = r
        }
    }

    /** The lift for [key] from being used in this conversation (none for short words). */
    private fun recentBoost(key: String, freq: Float): Float {
        val r = recent ?: return 0f
        // Short words ("ok", "im") are what taps confuse most and hardly ever a topic: none for them.
        if (key.length < RECENT_MIN_LENGTH) return 0f
        val w = r.weight(key)
        if (w <= 0f) return 0f
        val x = RECENT_SHARE * w / (r.total + RECENT_PRIOR) / kotlin.math.exp(freq.toDouble())
        return minOf(kotlin.math.ln(1.0 + x).toFloat(), RECENT_MAX)
    }

    /** [userBoost] for [key], typed [count] times, in the decode in progress (its words before). */
    private fun userLift(key: String, count: Int, freq: Float): Float = userBoost(
        count, user.bigramCount(lastPrev, key), freq, if (prevTriples > 0) user.tripleCount(lastPrev2, lastPrev, key) else 0,
    )

    /** The lift for a word the user has typed [count] times, [bigram] of them after the word before and [triple] after both. */
    private fun userBoost(count: Int, bigram: Int, freq: Float, triple: Int = 0): Float {
        val p = kotlin.math.exp(freq.toDouble())
        var r = 0.0
        if (count > 0) r += USER_SHARE * count / (typedTotal + USER_PRIOR) / p
        if (bigram > 0) r += PAIR_SHARE * bigram / (prevPairs + PAIR_PRIOR) / p
        if (triple > 0) r += TRIPLE_SHARE * triple / (prevTriples + TRIPLE_PRIOR) / p
        return kotlin.math.ln(1.0 + r).toFloat()
    }

    /**
     * [top] with the word the user took instead of its first one after [prev] in the lead, if they did so at least
     * [MIN_CORRECTED] times and more often (by [CORRECTED_MARGIN]) than they typed that first word there themselves.
     */
    private fun corrected(top: List<Candidate>, prev: String?): List<Candidate> {
        val first = top.firstOrNull() ?: return top
        val taken = user.correctionsOf(prev, first.key) ?: return top
        return correctedFirst(top, taken, user.bigramCount(prev, first.key))
    }

    /** [corrected], with what the user [taken] instead of the first word, and how often they [kept] it. */
    internal fun correctedFirst(top: List<Candidate>, taken: Map<String, Int>, kept: Int): List<Candidate> {
        var best = -1
        var most = 0
        for (i in 1 until top.size) {
            val n = taken[top[i].key] ?: continue
            if (n >= MIN_CORRECTED && n > kept + CORRECTED_MARGIN && n > most) {
                best = i
                most = n
            }
        }
        if (best < 0) return top
        return listOf(top[best]) + top.filterIndexed { i, _ -> i != best }
    }

    /** The log-frequency a word the user typed is scored from. */
    private fun baseFreq(key: String, di: Int): Float = when {
        di < 0 -> NEW_WORD_LOG_FREQ
        user.isRecent(key) -> maxOf(dict.logFreq[di], NEW_WORD_LOG_FREQ)
        else -> dict.logFreq[di]
    }

    /** The letters by how well they fit a tap's [row], best first. */
    private fun firstLetters(row: FloatArray): IntArray {
        val order = IntArray(Dictionary.LETTERS) { it }
        // Insertion sort: 26 letters, no boxing.
        for (i in 1 until order.size) {
            val c = order[i]
            var j = i - 1
            while (j >= 0 && row[order[j]] < row[c]) {
                order[j + 1] = order[j]
                j--
            }
            order[j + 1] = c
        }
        return order
    }

    /**
     * [read]'s second step: the user's words, then the conversation's dictionary words, join [boosted] (words of [n]
     * letters) or [boostedComp] (longer ones, as completions) only if they can still reach their top [limit].
     * Its own method, so [read] stays small enough for the JIT to compile.
     */
    private fun addLearned(
        n: Int, table: Array<FloatArray>, ctx: NextContext, limit: Int,
        boosted: MutableList<Candidate>, boostedComp: MutableList<Candidate>, anyBlocked: Boolean,
    ) {
        val learned = user.unigrams
        val inLists = HashSet<String>()
        for (c in boosted) inLists += c.key
        for (c in boostedComp) inLists += c.key
        val floors = arrayOf(Floor(limit, boosted), Floor(limit, boostedComp))
        // What the word pairs and triples could add at most (see [restAtMost]).
        val pairsAtMost = if (prevPairs > 0) PAIR_SHARE else 0.0
        val triplesAtMost = if (prevTriples > 0) TRIPLE_SHARE else 0.0
        val recentAtMost = if (recent != null) RECENT_MAX else 0f
        traced("userWords") {
            for (w in learnedWords()) {
                val key = w.key
                if (key.length < n) break
                val extra = key.length - n
                val floor = floors[if (extra == 0) 0 else 1]
                // Most of the user's words don't fit the taps at all: found out before what they add is looked up.
                val most = restAtMost(w, ctx, pairsAtMost + triplesAtMost, recentAtMost) + userPenalty(extra)
                if (most < floor.value || spatial(w.codes, 0, table, 0, n, floor.value - most) == MISS) continue
                if (key in inLists) continue
                val count = learned[key] ?: continue
                val di = w.index
                // A word the dictionary lacks has no next-word data: neither lift nor backoff.
                val freq = baseFreq(key, di)
                val base = freq + if (di >= 0) bonus(ctx, di) else 0f
                // Words the user has typed are completed much more eagerly than dictionary words.
                val rest = base + userLift(key, count, freq) + recentBoost(key, freq) + userPenalty(extra)
                if (rest < floor.value) continue
                val s = spatial(w.codes, 0, table, 0, n, floor.value - rest)
                if (s == MISS) continue
                val form = shownForm(key)
                val display = form ?: dict.displayFor(key)
                if (user.isBlocked(display)) continue
                val tentative = di < 0 && !user.isConfirmed(key)
                val c = Candidate(key, display, s + rest + netBonus(key), if (di >= 0) dict.emojiFor(di) else null, tentative)
                if (extra == 0) boosted += c else boostedComp += c
                floor.offer(c.score)
            }
        }
        // 2b. So do the conversation's dictionary words.
        recent?.let { r ->
            for (key in r.words.keys) {
                if (key.length < n || key in inLists || key in learned) continue
                val di = dict.indexOf(key)
                if (di < 0 || dict.isMisspelling(di)) continue
                val extra = key.length - n
                val floor = floors[if (extra == 0) 0 else 1]
                val freq = dict.logFreq[di]
                val rest = freq + bonus(ctx, di) + recentBoost(key, freq) + dictPenalty(extra)
                if (rest < floor.value) continue
                val s = spatial(userWord(key).codes, 0, table, 0, n, floor.value - rest)
                if (s == MISS) continue
                val display = dict.display(di)
                if (anyBlocked && user.isBlocked(display)) continue
                val c = Candidate(key, display, s + rest + netBonus(key), dict.emojiFor(di), false)
                if (extra == 0) boosted += c else boostedComp += c
                floor.offer(c.score)
            }
        }
    }

    /**
     * The most a word of the user's can get besides its taps in the scans of their words: its frequency, the context's say,
     * [userLift] with its count from [learnedWords] (as high as now, or higher) and every pair and triple as its own
     * ([shared]: the shares they could add), and the conversation's [recentBoost] at its most ([recentAtMost]). Frequency
     * and the lift come to ln(e^freq + share), which only grows with the frequency, so the likeliest frequency stands for it.
     */
    private fun restAtMost(w: UserWord, ctx: NextContext, shared: Double, recentAtMost: Float): Float {
        val share = USER_SHARE * w.count / (typedTotal + USER_PRIOR) + shared
        val lifted = kotlin.math.ln(w.chance + share).toFloat()
        return lifted + (if (w.index >= 0) bonus(ctx, w.index) else 0f) + recentAtMost + REST_SLACK
    }

    /** The user's totals for the decode in progress, and its words before (see [userBoost], [userLift]). */
    private var typedTotal = 0L
    private var prevPairs = 0
    private var prevTriples = 0
    private var lastPrev: String? = null
    private var lastPrev2: String? = null

    /** Log penalty for completing a dictionary word / a user's word [extra] letters past the taps. */
    private fun dictPenalty(extra: Int) = if (extra == 0) 0f else COMPLETION_PENALTY - COMPLETION_PER_LETTER * extra
    /** What completing [extra] more letters of a learned word costs. */
    private fun userPenalty(extra: Int) = if (extra == 0) 0f else USER_COMPLETION_PENALTY - USER_COMPLETION_PER_LETTER * extra

    /**
     * A word of the user's: its letter codes, dictionary index (or -1), e to the likeliest frequency it can have and its
     * count as [learnedWords] last took it ([restAtMost]).
     */
    private class UserWord(val key: String, val codes: ByteArray, val index: Int, val chance: Double) {
        var count = 0
    }
    private val userWords = HashMap<String, UserWord>()

    /** [key]'s letter codes and dictionary index, worked out once. */
    private fun userWord(key: String) = userWords.getOrPut(key) {
        val di = dict.indexOf(key)
        val freq = if (di >= 0) maxOf(dict.logFreq[di], NEW_WORD_LOG_FREQ) else NEW_WORD_LOG_FREQ
        UserWord(key, ByteArray(key.length) { (key[it] - 'a').toByte() }, di, kotlin.math.exp(freq.toDouble()))
    }

    /** The user's words, longest first, as of [learnedVersion]: walking them needn't walk a map on every tap. */
    private var learned: Array<UserWord> = emptyArray()
    private var learnedVersion = -1

    /**
     * The user's words, longest first, with their counts: taken again only once [UserModel.wordsVersion] moves, so about
     * once a word typed; meanwhile a count can only have gone down (a word may even be gone: look it up before using it).
     */
    private fun learnedWords(): Array<UserWord> {
        val version = user.wordsVersion
        if (version == learnedVersion) return learned
        val words = user.unigrams
        // Words since forgotten (or cleared) leave the cache too, so it can't outgrow the vocabulary.
        if (userWords.size > words.size + USER_WORD_SLACK) userWords.keys.retainAll(words.keys)
        val list = ArrayList<UserWord>(words.size)
        for ((key, count) in words) list += userWord(key).also { it.count = count }
        list.sortByDescending { it.key.length }
        learned = list.toTypedArray()
        learnedVersion = version
        return learned
    }

    /** The [k]-th best score so far in a candidate list (a min-heap of the best [k]); -∞ until it holds k. */
    private class Floor(private val k: Int, initial: List<Candidate>) {
        private val heap = java.util.PriorityQueue<Float>(k + 1)

        init {
            for (c in initial) offer(c.score)
        }

        val value: Float get() = if (heap.size < k) Float.NEGATIVE_INFINITY else heap.peek()!!

        /** Takes [score] into the best k. */
        fun offer(score: Float) {
            if (heap.size < k) heap.add(score)
            else if (score > heap.peek()!!) {
                heap.poll()
                heap.add(score)
            }
        }
    }

    /** Fixed-size best-k list of dictionary indices. */
    private class TopK(val k: Int) {
        val idx = IntArray(k)
        val score = FloatArray(k)
        var size = 0

        /** The lowest score still in, or -∞ until there are k. */
        fun floor(): Float = if (size < k) Float.NEGATIVE_INFINITY else score[size - 1]

        /** Takes entry [i] with score [s] in, in order, if it beats the lowest. */
        fun offer(i: Int, s: Float) {
            if (size == k && s <= score[size - 1]) return
            var p = if (size < k) size++ else k - 1
            while (p > 0 && score[p - 1] < s) {
                idx[p] = idx[p - 1]; score[p] = score[p - 1]; p--
            }
            idx[p] = i; score[p] = s
        }

        /** The entries kept, best first. */
        fun toCandidates(dict: Dictionary) = (0 until size).map {
            Candidate(dict.key(idx[it]), dict.display(idx[it]), score[it], dict.emojiFor(idx[it]))
        }
    }

    companion object {
        /** The score [r] gives the word with this [key] (a candidate's, or the literal's), or null if it has none. */
        fun scoreOf(r: DecodeResult, key: String): Float? =
            (r.words + r.completions + r.corrections).filter { it.key == key }.maxOfOrNull { it.score } ?: r.literalScore.takeIf { key == r.literal }

        private const val MISS = Float.NEGATIVE_INFINITY

        /** The spread of taps around a key's centre, across and (full mode) down; see [TouchModel]. */
        internal fun sigmaX(mode: Mode) = if (mode == Mode.MINI) MINI_SIGMA else FULL_SIGMA_X
        /** See [sigmaX]. */
        internal fun sigmaY(mode: Mode) = if (mode == Mode.MINI) 1f else FULL_SIGMA_Y
        /** [userWords] is trimmed once it holds this many more words than the user's vocabulary. */
        private const val USER_WORD_SLACK = 256

        /** Std-dev of a tap around a letter, in mini slots. */
        private const val MINI_SIGMA = 1.4f
        /** Std-dev of a full-mode tap around a key centre, in key widths / row heights. */
        private const val FULL_SIGMA_X = 0.55f
        private const val FULL_SIGMA_Y = 0.6f
        /** Log-likelihood of any other letter for a tap picked exactly (zoom / long-press). */
        private const val EXACT_MISS = -14f

        /** Completions are words up to this many letters longer than what's been typed. */
        private const val MAX_COMPLETION_EXTRA = 8
        /** Log penalty for offering a longer word: a flat part plus a part per missing letter. */
        private const val COMPLETION_PENALTY = -2.0f
        private const val COMPLETION_PER_LETTER = 0.25f
        /** How much the user's own word shares count against the word list's ([userBoost]). */
        private const val USER_SHARE = 1.0
        private const val PAIR_SHARE = 1.0
        private const val TRIPLE_SHARE = 1.0
        /** Words added to the totals in [userBoost]. */
        private const val USER_PRIOR = 1000.0
        private const val PAIR_PRIOR = 10.0
        private const val TRIPLE_PRIOR = 5.0
        /** [corrected]: how often the user must have taken another word, and how much more often than the first one. */
        private const val MIN_CORRECTED = 2
        private const val CORRECTED_MARGIN = 1
        /** Weight of ln(1 + times the second word was typed after the first), for two words typed as one. */
        private const val BIGRAM_WEIGHT = 1.5f
        /** How much the next-word model counts. */
        const val CONTEXT_WEIGHT = 0.8f
        /** Starting score for words the user typed that the dictionary lacks. */
        private const val NEW_WORD_LOG_FREQ = -7.5f
        /** Rounding's room in bounds ([restAtMost], [read]'s scans): a bound a hair too tight would drop a word the full sum keeps. */
        private const val REST_SLACK = 1e-3f
        /** Like [COMPLETION_PENALTY], but much milder for words the user has typed. */
        private const val USER_COMPLETION_PENALTY = -0.8f
        private const val USER_COMPLETION_PER_LETTER = 0.1f

        /** Typo costs (log scale), measured on words of everyday sentences with one slip each (TypingBenchmarkTest, SlipTest). */
        private const val SUBSTITUTION_COST = 3.3f
        private const val OMISSION_COST = 1.5f
        private const val TRANSPOSITION_COST = 3.0f
        private const val INSERTION_COST = 4.5f
        /** A tap with no letter that lands on the letter just typed ("helllo"). */
        private const val REPEAT_INSERTION_COST = 4.0f
        private const val MIN_EDIT_COST = 1.5f
        private const val MIN_INDEL_COST = 1.5f
        /** Words this short aren't corrected. */
        private const val MIN_CORRECTION_TAPS = 3
        private const val SUBSTITUTION_TAPS = 6
        private const val TWO_EDIT_TAPS = 7
        /** Corrections are offered when they score at most this far below the best exact match. */
        private const val CORRECTION_WINDOW = 1.5f
        /** How much a correction must beat the best exact match (a dictionary / the user's word) to lead. */
        internal const val CORRECTION_MARGIN = 2.0f
        private const val LEARNED_WORD_MARGIN = 5f
        /** How much a new word typed only once must beat the best other word to be the default. */
        private const val TENTATIVE_MARGIN = 6f
        /** Corrections kept for the bar (it shows about three at a time). */
        private const val MAX_CORRECTIONS = 4
        /**
         * How precisely a word was tapped ([weighPrecision]): as if this many taps with the usual spread came before it, and
         * its spread is never taken for less than this share of the usual one (squared).
         */
        private const val PRECISION_TAPS = 4f
        private const val PRECISION_LEAST = 0.25f
        /**
         * Words found by their sound ([bySound]), for this many taps or more: what a unit of distance costs, and spelling by
         * sound at all; how far a word may sound from the taps, and how far below the best other reading it may score.
         */
        private const val SOUND_TAPS = 5
        private const val SOUND_COST = 3f
        private const val SOUND_RARE = 1f
        private const val SOUND_MOST = 4.5f
        private const val SOUND_WINDOW = 5f
        /** One leads only if it beats an unknown word spelled just as typed by this, and every plain typo by this. */
        private const val SOUND_CLEAR = 1f
        private const val SOUND_MARGIN = 0.5f
        /** How many of them are kept, and how many letters shorter or longer than typed they may be. */
        private const val SOUND_WORDS = 4
        private const val SOUND_SHORTER = 3
        private const val SOUND_LONGER = 5
        /** Two words for one run of taps ([twoWords]). */
        private const val SPLIT_COST = 2.0f
        private const val MIN_SPLIT_PART = 1
        private const val MAX_SPLITS = 2
        private const val SPLIT_MARGIN = 3.0f
        /** How much two words must beat the best longer word by ([CORRECTION_MARGIN] for a typo). */
        private const val SPLIT_UNFINISHED = 2.5f
        /** A letter tapped for the space: only a tap this low in the bottom row (key units), at this extra cost. */
        private const val SPACE_SLIP_LOW = 2.55f
        private const val SPACE_SLIP_COST = 2.0f
        /** Halves of contractions that word lists count as words; never one of two split words. */
        private val FRAGMENTS = setOf(
            "ll", "re", "ve", "don", "didn", "doesn", "isn", "wasn", "aren", "couldn", "wouldn", "shouldn",
            "hasn", "haven", "hadn", "weren", "ain", "mustn", "needn", "shan",
        )
        /** Extra margin per tap under [SHORT_WORD_TAPS]: a short word's taps fit many words. */
        private const val SHORT_WORD_MARGIN = 0.75f
        private const val SHORT_WORD_TAPS = 5

        /** [recheck] in mini mode: how likely the next word must be after a reading (log, against its usual share), and see there. */
        internal const val TYPICAL_NEXT = 1f
        internal const val ALREADY_AHEAD = 0.5f
        /** [recheckTwo]: the readings of each word tried, and how far below the first word's its others may be (log). */
        internal const val TWO_READINGS = 4
        /** [recheck] looks at this many readings of the word, as [decode] gives by default. */
        private const val READINGS = 8
        private const val TWO_WITHIN = 3f

        /**
         * [net]: how much its lift counts (ln), how much of the word pairs' and triples' it takes the place of, the most it
         * says about one word, and the readings it chooses from.
         */
        @JvmField var NET_WEIGHT = 0.6f
        @JvmField var NET_REPLACES = 0.8f
        private const val NET_MOST = 8f
        @JvmField var NET_READINGS = 10
        /**
         * A word read again once the next is known ([recheck]): how much the network's say on the next word counts, how
         * much of the word pairs' say it takes, and how much likelier than usual (ln) it must find the next word after
         * another reading to speak for it (in mini mode, where the pairs alone ask for [TYPICAL_NEXT], to let it stand), or
         * how much likelier than after the word typed.
         */
        @JvmField var NET_AFTER = 0.6f
        @JvmField var NET_AFTER_REPLACES = 0.5f
        @JvmField var NET_TYPICAL = 1f
        @JvmField var NET_GAIN = 2f
        /** How many readings besides the word typed [recheck] asks the network about (0: all). */
        @JvmField var NET_AFTER_READINGS = 3
        /** Full mode: the most the network's say on the next word may count between two readings of a word (ln). */
        private const val NET_AFTER_MOST_FULL = 3f
        /** Where [prepare] has the network's work done: up to two threads (one per language), which end when idle. */
        @JvmField var netExecutor: Executor = ThreadPoolExecutor(2, 2, 10, TimeUnit.SECONDS, LinkedBlockingQueue()) { r ->
            Thread(r, "next-word").apply { isDaemon = true }
        }.apply { allowCoreThreadTimeOut(true) }

        /** Next-word predictions: [net]'s share of what the word list's model says, and the words it adds. */
        @JvmField var NET_PREDICT = 0.8
        private const val NET_PREDICT_WORDS = 20

        /**
         * Next-word predictions ([predict]): how many words the user has typed after a word before their own pairs count half,
         * and, once the network has read the sentence, how many more for each different word after the first they typed
         * after it. A word they always follow the same way is theirs as soon as before; after one followed by all sorts, the
         * network leads.
         */
        private const val PREDICT_TAU = 10.0
        @JvmField var PREDICT_KINDS = 20.0
        /** How much the conversation's words count (see [recentBoost], [predict]). */
        private const val RECENT_SHARE = 0.3
        private const val RECENT_PRIOR = 20.0
        private const val RECENT_MAX = 3f
        private const val RECENT_MIN_LENGTH = 3
        /** As [PREDICT_TAU] and [PREDICT_KINDS], for what the user typed after two words in a row (see [predict]). */
        private const val PREDICT_TAU2 = 2.0
        private const val PREDICT_KINDS2 = 6.0
        private const val USER_FOLLOWERS = 50
    }
}
