package com.brownllama.continuum.prediction

import com.brownllama.continuum.keyboard.KeyLayout
import kotlin.math.ln

/**
 * A touch on the letters: [x] and [y] say where, [exact] the letter if it was picked by name (else -1); [picked]: it
 * was picked in the mini zoom (held, then slid onto one letter), the one way to say "this letter, whatever else fits".
 * Mini mode: [x] is the continuous slot position (0..25) along the one-row layout, [y] the height in
 * rows of the stagger (0 top row, 1 home row, 2 bottom row; see [KeyLayout.MINI_ROW_TOP]), which
 * counts once [TouchModel] has learned that this user's taps follow the rows.
 * Full mode: [x], [y] are in key units (see [KeyLayout.fullX]).
 */
data class Tap(val x: Float, val y: Float, val exact: Int = -1, val upper: Boolean = false, val picked: Boolean = false)

enum class Mode { MINI, FULL }

/**
 * A suggested word: [key] is letters-only lowercase, [display] how it's shown, [score] a log-probability.
 * [tentative]: a new word the user has typed only once (see [UserModel.isConfirmed]), offered but
 * the default pick only when it fits the taps far better than any other word. [edited]: a typo correction (the taps spell it only with a missing,
 * extra, swapped or far-off letter).
 */
class Candidate(
    val key: String, val display: String, val score: Float, val emoji: String? = null, val tentative: Boolean = false,
    val edited: Boolean = false,
) {
    fun plus(bonus: Float) = Candidate(key, display, score + bonus, emoji, tentative, edited)
    fun shownAs(form: String) = Candidate(key, form, score, emoji, tentative, edited)
}

/** Everything [Decoder.decode] found for the taps so far. */
class DecodeResult(
    /**
     * Best whole-word matches for exactly as many letters as taps, best first (a tentative one only
     * if it leads the others by far). A typo correction leads instead when it wins by a clear margin.
     */
    val words: List<Candidate>,
    /** Longer words whose beginning matches the taps. */
    val completions: List<Candidate>,
    /** The nearest letter for every tap ("what you literally hit"). */
    val literal: String,
    /** [literal] is in the dictionary or was typed by the user before. */
    val literalIsWord: Boolean,
    /** Score of [literal] on the same scale as the candidates, for autocorrect decisions. */
    val literalScore: Float,
    /**
     * Words the taps spell with a typo ([Candidate.edited]), best first, for the suggestion bar.
     * Among them: two words typed without the space between ("thank you" for "thankyou"), whose
     * display has the space and whose key is both keys joined.
     */
    val corrections: List<Candidate> = emptyList(),
)

/**
 * Probabilistic decoder: score(word) = Σ log P(tap_i | letter_i) + log P(word | previous word)
 * (+ user boosts). This is what lets the one-row layout work: each tap only says "somewhere around
 * here", and how likely each word is, given the word before it, picks the intended word.
 * P(word | previous word) is the word's frequency times the next-word model's lift
 * ([Dictionary.context], weighted by [CONTEXT_WEIGHT]).
 */
class Decoder(private val dict: Dictionary, private val user: UserModel) {

    /**
     * Where this user's taps land ([TouchModel]); null reads every tap against the key centres
     * with the default spread (setting "Learn how you tap" off).
     */
    var touch: TouchModel? = null

    /**
     * Ranks words for [taps]. [prev] is the previous word's key (for bigrams and next-word bonuses).
     * Dictionary words are scored by brute force over the words of the right length, pruned as soon
     * as a word can't beat the current top [limit]; the user's own words are then rescored on top.
     * With [splits] off, two-word readings ("thank you" for "thankyou") are not looked for: for a
     * word that is only the end of another ("zazzy'" + "s") or follows a number. With [adapt]
     * off, the taps are read against the key centres even if [touch] has learned otherwise (for
     * taps made up from a word's letters, which are on the centres). [start]: the word starts a
     * sentence (with no [prev]), which the next-word model also knows about.
     */
    fun decode(
        taps: List<Tap>, mode: Mode, layout: KeyLayout, prev: String?, limit: Int = 8, splits: Boolean = true,
        adapt: Boolean = true, start: Boolean = false, prev2: String? = null,
    ): DecodeResult {
        val n = taps.size
        val ctx = context(prev, start, prev2)
        // What the user typed after this word, or at the start of a sentence (how they begin: "ok").
        val userPrev = prev ?: if (start) UserModel.START else null
        typedTotal = user.total
        prevPairs = user.followers(userPrev)
        val shape = if (adapt) touch?.shape(layout, mode) else null
        val table = Array(n) { i -> spatialRow(taps[i], mode, layout, shape) }

        val literal = buildString { for (row in table) append('a' + argmax(row)) }
        val literalSpatial = (0 until n).sumOf { i -> table[i][literal[i] - 'a'].toDouble() }.toFloat()

        val words = TopK(limit)
        val completions = TopK(limit)
        val anyBlocked = user.anyBlocked

        if (n <= dict.maxLength) {
            // Every word not in the context gets its backoff; the few that are ([marks]) are scored
            // after, with their own bonus, so the long scan does no lookups.
            val backoff = ctx.backoff
            fun word(idx: Int, lm: Float) {
                val s = spatial(dict.letters, dict.offset(idx), table, 0, n, words.floor() - lm)
                if (s != MISS && !(anyBlocked && user.isBlocked(dict.display(idx)))) words.offer(idx, s + lm)
            }
            for (idx in dict.ofLength(n)) if (!marks[idx]) word(idx, dict.logFreq[idx] + backoff)
            for (idx in ctx.entries) if (dict.length(idx) == n) word(idx, dict.logFreq[idx] + ctx.of(idx))
            val maxLen = minOf(dict.maxLength, n + MAX_COMPLETION_EXTRA)
            for (len in n + 1..maxLen) {
                val penalty = COMPLETION_PENALTY - COMPLETION_PER_LETTER * (len - n)
                fun completion(idx: Int, lm: Float) {
                    val s = spatial(dict.letters, dict.offset(idx), table, 0, n, completions.floor() - lm)
                    if (s != MISS && !(anyBlocked && user.isBlocked(dict.display(idx)))) completions.offer(idx, s + lm)
                }
                for (idx in dict.ofLength(len)) if (!marks[idx]) completion(idx, dict.logFreq[idx] + penalty + backoff)
                for (idx in ctx.entries) if (dict.length(idx) == len) completion(idx, dict.logFreq[idx] + penalty + ctx.of(idx))
            }
        }

        val out = words.toCandidates(dict)
        val comp = completions.toCandidates(dict)

        // Re-rank with what the user actually types (including words missing from the dictionary).
        val boosted = ArrayList<Candidate>(out)
        val boostedComp = ArrayList<Candidate>(comp)

        // 1. Dictionary candidates the user has typed get their boost (only these few are looked at).
        val spelled = spelledKeys(boosted, boostedComp)
        for (list in listOf(boosted, boostedComp)) for (i in list.indices) {
            val c = list[i]
            val count = user.count(c.key)
            if (count == 0 || !isUsersForm(c, spelled)) continue
            val extra = c.key.length - n
            val di = dict.indexOf(c.key)
            // A word the user typed lately is at least as likely as a new word, however rare in the corpus.
            val lift = if (di >= 0) baseFreq(c.key, di) - dict.logFreq[di] else 0f
            var b = c.plus(userBoost(count, user.bigramCount(userPrev, c.key), baseFreq(c.key, di)) + lift + userPenalty(extra) - dictPenalty(extra))
            // Show the word the way the user writes it ("tero"), not the dictionary's "Tero".
            val form = shownForm(c.key)
            if (form != null && Dictionary.sameWord(b.display, form)) b = b.shownAs(form)
            list[i] = b
        }

        // 1b. Words of the conversation going on ([recent]) get theirs, whoever's words they are.
        if (recent != null) for (list in listOf(boosted, boostedComp)) for (i in list.indices) {
            val c = list[i]
            val di = dict.indexOf(c.key)
            val b = recentBoost(c.key, if (di >= 0) baseFreq(c.key, di) else NEW_WORD_LOG_FREQ)
            if (b > 0f) list[i] = c.plus(b)
        }

        // 2. The user's other words join only if they can still reach the top [limit]: the bound is
        // checked before any letters are scored, and scoring stops as soon as a word falls below it.
        // (Scores only ever rise while merging, so a word below the current floor stays out.)
        val learned = user.unigrams
        // Words since forgotten (or cleared) leave the cache too, so it can't outgrow the vocabulary.
        if (userWords.size > learned.size + USER_WORD_SLACK) userWords.keys.retainAll(learned.keys)
        val inLists = HashSet<String>()
        for (c in boosted) inLists += c.key
        for (c in boostedComp) inLists += c.key
        val floors = arrayOf(Floor(limit, boosted), Floor(limit, boostedComp))
        for ((key, count) in learned) {
            if (key.length < n || key in inLists) continue
            val extra = key.length - n
            val floor = floors[if (extra == 0) 0 else 1]
            val w = userWord(key)
            val di = w.index
            // A word the dictionary lacks has no next-word data: neither lift nor backoff.
            val freq = baseFreq(key, di)
            val base = freq + if (di >= 0) bonus(ctx, di) else 0f
            // Words the user has typed are completed much more eagerly than dictionary words.
            val rest = base + userBoost(count, user.bigramCount(userPrev, key), freq) + recentBoost(key, freq) + userPenalty(extra)
            if (rest < floor.value) continue
            val s = spatial(w.codes, 0, table, 0, n, floor.value - rest)
            if (s == MISS) continue
            val form = shownForm(key)
            val display = form ?: dict.displayFor(key)
            if (user.isBlocked(display)) continue
            val tentative = di < 0 && !user.isConfirmed(key)
            val c = Candidate(key, display, s + rest, if (di >= 0) dict.emojiFor(di) else null, tentative)
            if (extra == 0) boosted += c else boostedComp += c
            floor.offer(c.score)
        }
        // 2b. So do the conversation's dictionary words, the same way ("dentist" once it came up).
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
                val c = Candidate(key, display, s + rest, dict.emojiFor(di), false)
                if (extra == 0) boosted += c else boostedComp += c
                floor.offer(c.score)
            }
        }
        boosted.sortByDescending { it.score }
        boostedComp.sortByDescending { it.score }
        // A candidate (new word typed once) is the default only when the taps fit it far better
        // than any real word ("nepali" over "nelson"); otherwise the best real word goes first, so
        // space doesn't commit what may have been a typo ("caot" when "coat" was meant).
        if (boosted.firstOrNull()?.tentative == true) {
            val i = boosted.indexOfFirst { !it.tentative }
            if (i > 0 && boosted[0].score - boosted[i].score < TENTATIVE_MARGIN) boosted.add(0, boosted.removeAt(i))
        }

        val literalIdx = dict.indexOf(literal)
        val literalCount = user.count(literal)
        val literalIsWord = (literalIdx >= 0 && !dict.isMisspelling(literalIdx)) || literalCount > 0
        val literalFreq = if (literalIdx >= 0) dict.logFreq[literalIdx] else Dictionary.UNKNOWN_LOG_FREQ
        val literalLm = literalFreq + (if (literalIdx >= 0) ctx.of(literalIdx) else 0f) +
            userBoost(literalCount, user.bigramCount(userPrev, literal), literalFreq)

        // Typos: only corrections that come close to the best reading without one (an exact match, or
        // a word still being typed) are worth finding. Letters picked exactly (zoom / long-press) are
        // spelled on purpose, so they aren't corrected.
        var top = boosted.take(limit)
        val unfinished = boostedComp.firstOrNull()?.score ?: MISS
        val fixes = if (n < MIN_CORRECTION_TAPS || taps.any { it.exact >= 0 }) emptyList() else {
            val gate = maxOf(top.firstOrNull()?.score ?: MISS, unfinished) - CORRECTION_WINDOW
            val typos = corrections(table, n, userPrev, gate, boosted.mapTo(HashSet()) { it.key }, ctx, minOf(limit, MAX_CORRECTIONS))
            val pairs = if (splits) twoWords(table, n, gate, ctx) else emptyList()
            if (pairs.isEmpty()) typos else (typos + pairs).sortedByDescending { it.score }
        }
        // A correction becomes the default only when it clearly beats the best exact match (even a
        // tentative one), by more still if that's one of the user's own words (and simply by beating
        // a known misspelling), and the taps don't read better as the start of a longer word. Short
        // words need a wider margin, unless full mode's typed letters aren't a word at all ("teh").
        // Splitting a real word in two ("tome" → "to me") needs a wider margin still; where a
        // two-word reading falls short of it, the best typo correction that qualifies leads instead.
        val first = top.maxByOrNull { it.score }
        val short = if (mode == Mode.FULL && !literalIsWord) 0f else SHORT_WORD_MARGIN * maxOf(0, SHORT_WORD_TAPS - n)
        val fix = fixes.firstOrNull { fix ->
            !fix.tentative && fix.score - unfinished > CORRECTION_MARGIN + short &&
                (first == null || fix.score - first.score > correctionMargin(first) + short + splitMargin(fix, first))
        }
        if (fix != null) top = listOf(fix) + top.take(limit - 1)
        return DecodeResult(
            top, boostedComp.take(limit), literal, literalIsWord, literalSpatial + literalLm, fixes,
        )
    }

    /**
     * Words within [MAX_EDITS] edits of the taps (see [edited]) that score at least [gate], best
     * first: dictionary words of nearby lengths, then the user's words, boosted as in [decode].
     * Keys in [skip] are already offered as exact matches.
     */
    private fun corrections(
        table: Array<FloatArray>, n: Int, userPrev: String?, gate: Float, skip: Set<String>,
        ctx: NextContext, limit: Int,
    ): List<Candidate> {
        val maxEdits = if (n >= TWO_EDIT_TAPS) 2 else 1
        val scratch = EditScratch(n, maxEdits, n >= SUBSTITUTION_TAPS)
        val anyBlocked = user.anyBlocked
        val found = TopK(limit)
        /** Scores dictionary entry [idx] ([len] letters) as a correction; false once it can't reach the floor on frequency alone. */
        fun tryEntry(idx: Int, len: Int, minCost: Float): Boolean {
            val lm = dict.logFreq[idx] + bonus(ctx, idx)
            val floor = maxOf(found.floor(), gate) - lm
            if (-minCost < floor) return false
            if (table[0][dict.letters[dict.offset(idx)].toInt()] - minCost < floor) return true
            val s = edited(dict.letters, dict.offset(idx), len, table, n, floor, scratch)
            if (s == MISS || dict.isMisspelling(idx) || dict.key(idx) in skip) return true
            if (anyBlocked && user.isBlocked(dict.display(idx))) return true
            found.offer(idx, s + lm)
            return true
        }
        // Most words fail on frequency alone: even the cheapest edits leave them under the floor, and
        // so does every rarer word after them (the next-word model only lowers words it doesn't
        // list, so that still holds; the ones it lists are tried on their own). Lengths nearest the
        // taps go first: they need the fewest edits, so they raise the floor soonest.
        for (d in 0..2 * maxEdits) {
            val len = n + if (d % 2 == 0) d / 2 else -(d + 1) / 2
            if (len < 1 || len > dict.maxLength) continue
            val minCost = minCost(len, n)
            for (idx in dict.ofLengthByFrequency(len)) {
                if (marks[idx] && ctx.isFollower(idx)) continue
                // The bound is the word's frequency: no unlisted word scores above it.
                if (-minCost < maxOf(found.floor(), gate) - dict.logFreq[idx]) break
                tryEntry(idx, len, minCost)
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
            var b = c.plus(userBoost(count, user.bigramCount(userPrev, c.key), freq) + freq - dict.logFreq[di])
            val form = shownForm(c.key)
            if (form != null && Dictionary.sameWord(b.display, form)) b = b.shownAs(form)
            out += b.edit()
        }

        // The user's words, with the same bound-first pruning as in [decode].
        val inOut = HashSet<String>()
        for (c in out) inOut += c.key
        val floor = Floor(limit, out)
        for ((key, count) in user.unigrams) {
            if (key.length < n - maxEdits || key.length > n + maxEdits || key in skip || key in inOut) continue
            val w = userWord(key)
            val di = w.index
            val freq = baseFreq(key, di)
            val rest = freq + (if (di >= 0) bonus(ctx, di) else 0f) + userBoost(count, user.bigramCount(userPrev, key), freq)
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
     * Two words typed without the space between them ("thankyou", "inthe"), scoring at least
     * [gate]: for every place the space could have been, the best dictionary word for the taps
     * before it and the best for the taps after it, their scores added, minus [SPLIT_COST] for
     * the missed space bar. Best first, at most [MAX_SPLITS].
     *
     * Only the dictionary's frequencies count for the two words, plus how often the user typed
     * the second after the first: the user's word counts would make any two favourite words
     * outweigh the single word they happen to spell together. Each bucket is read most frequent
     * first and left as soon as its words are too rare to reach the gate.
     */
    private fun twoWords(table: Array<FloatArray>, n: Int, gate: Float, ctx: NextContext): List<Candidate> {
        if (n < 2 * MIN_SPLIT_PART) return emptyList()
        val anyBlocked = user.anyBlocked
        val out = ArrayList<Candidate>()
        for (k in MIN_SPLIT_PART..n - MIN_SPLIT_PART) {
            // The other word can at best be the most common one, tapped perfectly.
            val a = bestPart(table, 0, k, gate + SPLIT_COST - dict.maxLogFreq, anyBlocked)
            if (a < 0) continue
            val aScore = partScore
            val b = bestPart(table, k, n - k, gate + SPLIT_COST - aScore, anyBlocked)
            if (b < 0) continue
            var score = aScore + partScore - SPLIT_COST
            val aKey = dict.key(a)
            val bKey = dict.key(b)
            score += BIGRAM_WEIGHT * ln(1f + user.bigramCount(aKey, bKey))
            // How likely the first word is after the previous one, and the second after the first.
            score += ctx.of(a) + CONTEXT_WEIGHT * dict.nextBonus(a, b)
            val display = dict.display(a) + " " + dict.display(b)
            if (score < gate || anyBlocked && user.isBlocked(display)) continue
            out += Candidate(aKey + bKey, display, score, edited = true)
        }
        out.sortByDescending { it.score }
        return out.take(MAX_SPLITS)
    }

    /** Score of the word [bestPart] last returned. */
    private var partScore = 0f

    /**
     * The best dictionary word of [len] letters for the taps from [from], scoring at least [floor]:
     * its index (its score in [partScore]), or -1. Not a known misspelling, a blocked word, or a
     * leftover half of a contraction ("don", "ll"), which word lists made from text are full of.
     */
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

    /**
     * How the user writes the word with this [key] ([UserModel.formOf]), with its first letter as
     * the dictionary has it (lowercase for a word it lacks): a capital there comes from shift each
     * time, never from the spelling, so "iPhone" typed with shift at a sentence start ("IPhone")
     * doesn't become "IPhone" for good. The dictionary's own capital stays ("I'm"). In German a
     * capital the user typed is kept as well ("Sie", a noun the list lacks): only one typed inside
     * a sentence is learned (see ContinuumIME.learn), and German capitalises nouns.
     */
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

    /**
     * Whether the user's history counts for [c]: the user's counts are per key, so when a key has
     * several spellings only the one the user writes gets them ("I'll", not "ill").
     */
    private fun isUsersForm(c: Candidate, spelled: Set<String>): Boolean {
        if (c.key !in spelled) return true
        return Dictionary.sameWord(c.display, user.formOf(c.key) ?: return true)
    }

    /** The least a [len]-letter word can cost in edits against [n] taps. */
    private fun minCost(len: Int, n: Int) = if (len == n) MIN_EDIT_COST else kotlin.math.abs(len - n) * MIN_INDEL_COST

    private fun correctionMargin(exact: Candidate): Float = when {
        user.count(exact.key) > 0 -> LEARNED_WORD_MARGIN
        dict.indexOf(exact.key).let { it >= 0 && dict.isMisspelling(it) } -> 0f
        else -> CORRECTION_MARGIN
    }

    private fun Candidate.edit() = Candidate(key, display, score, emoji, tentative, edited = true)

    /** Three columns of the edit DP ([edited]), reused for every word of one decode. */
    private class EditScratch(val n: Int, val maxEdits: Int, val substitute: Boolean) {
        val size = (n + 1) * (maxEdits + 1)
        var older = FloatArray(size)
        var prev = FloatArray(size)
        var cur = FloatArray(size)
    }

    /**
     * Best score of the word at [codes] from [offset] ([len] letters, the first matched to the first
     * tap) against the taps with at least one edit (at most [EditScratch.maxEdits]): Σ spatial log-likelihood of the letters matched to
     * taps, minus a cost per edit. The edits are a letter with no tap before a later one
     * ([OMISSION_COST], less for a doubled letter), a tap with no letter ([INSERTION_COST], less for a repeat of the letter just
     * typed), two neighbouring letters tapped the other way round ([TRANSPOSITION_COST] plus both
     * swapped spatial terms) and a tap anywhere for a letter ([SUBSTITUTION_COST], for a letter far
     * from where it was tapped). [MISS] if the word falls below [floor] (checked after each letter,
     * as every step only lowers the score) or reads at least as well with no edit at all.
     */
    private fun edited(
        codes: ByteArray, offset: Int, len: Int, table: Array<FloatArray>, n: Int, floor: Float, x: EditScratch,
    ): Float {
        val maxEdits = x.maxEdits
        val stride = maxEdits + 1
        // Cell i * stride + e: best score having used i taps, the letters so far and e edits. Only
        // the band |i - letters| <= maxEdits is ever read or written.
        var older = x.older
        var prev = x.prev
        var cur = x.cur
        // The first letter is taken as typed (first-letter typos are rare, and allowing them lets
        // almost any word through): it must match the first tap.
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
                val omit = if (codes[offset + j - 1].toInt() == c) DOUBLE_OMISSION_COST else OMISSION_COST
                for (i in maxOf(0, j - maxEdits)..minOf(n, j + maxEdits)) for (e in 0..maxEdits) {
                    val v = prev[i * stride + e]
                    if (v == MISS) continue
                    val at = i * stride + e
                    if (i < n) {
                        // Letters after the last tap aren't missing, just not typed yet (completions).
                        if (e < maxEdits) cur[at + 1] = maxOf(cur[at + 1], v - omit)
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
            // Drop cells that can't reach the floor: the score only falls from here, a mismatch
            // between taps and letters left needs that many more insertions / omissions, and a word
            // read without any edit still needs one.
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

    /**
     * The next-word context for [prev] (and the word before it, [prev2]; or a sentence's [start]),
     * kept while it stays the same: decode runs on every tap.
     */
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

    /**
     * Next-word suggestions when nothing is being typed, likeliest first: the next-word model's
     * P(w | previous word) (the word's frequency times its lift) mixed with the share of the words
     * the user typed after it, λ·P_user + (1 − λ)·P_model with λ = n / (n + [PREDICT_TAU]), n the
     * pairs the user typed after that word. The more the user has typed after a word, the more their
     * own habits decide, so a pair typed once doesn't push out the model's likeliest words. (Before,
     * every word the user had typed after it came first: in simulation that made a light user's
     * predictions worse than none, 25.3% of next words shown against 28.5%; mixed, 28.7%.)
     * With no word before, the words that start a sentence (and the user's: "ok", "hi").
     *
     * Where the word before [prev] is known too ([prev2]; [UserModel.START] when [prev] began the
     * sentence), what the user typed after those two words is mixed in the same way on top:
     * μ·P_user2 + (1 − μ)·P, μ = n₂ / (n₂ + [PREDICT_TAU2]). "i" is followed by many words, "i will"
     * by few, so the user's own phrases come back ("on my" → "way").
     */
    fun predict(prev: String?, sentenceStart: Boolean, limit: Int = 3, prev2: String? = null): List<String> {
        val start = sentenceStart || prev == null
        val userPrev = prev ?: UserModel.START
        val n = user.followers(userPrev)
        val lambda = n / (n + PREDICT_TAU)
        // Key → (probability, how it's shown).
        val p = HashMap<String, Pair<Double, String>>()
        val ctx = dict.context(if (start) null else prev, start, 1f, if (start) null else prev2)
        if (ctx != null) for (idx in ctx.followers) {
            val v = (1 - lambda) * kotlin.math.exp((dict.logFreq[idx] + ctx.of(idx)).toDouble())
            val k = dict.key(idx)
            if (v > (p[k]?.first ?: 0.0)) p[k] = v to dict.display(idx)
        }
        if (n > 0) for (k in user.following(userPrev, USER_FOLLOWERS)) {
            val di = dict.indexOf(k)
            val model = p[k]?.first ?: if (di >= 0) (1 - lambda) * kotlin.math.exp((dict.logFreq[di] + (ctx?.backoff ?: 0f)).toDouble()) else 0.0
            p[k] = model + lambda * user.bigramCount(userPrev, k) / n to (shownForm(k) ?: p[k]?.second ?: dict.displayFor(k))
        }
        val two = if (prev != null && !start) prev2 else null
        val n2 = user.followers2(two, prev)
        if (n2 > 0) {
            val mu = n2 / (n2 + PREDICT_TAU2)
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
        // The conversation going on: words that fit here anyway count more for being part of it
        // ([recentBoost]); its other words aren't brought in (out of context, they only crowd the bar).
        if (recent != null) for (e in p.entries) {
            val di = dict.indexOf(e.key)
            val b = recentBoost(e.key, if (di >= 0) dict.logFreq[di] else NEW_WORD_LOG_FREQ)
            if (b > 0f) e.setValue(e.value.first * kotlin.math.exp(b.toDouble()) to e.value.second)
        }
        val out = ArrayList<String>()
        for ((_, e) in p.entries.sortedByDescending { it.value.first }) {
            if (out.size >= limit) break
            if (!user.isBlocked(e.second) && out.none { Dictionary.sameWord(it, e.second) }) out += e.second
        }
        val defaults = if (start) dict.startWords + dict.language.startWords else dict.language.followWords
        val frequent = user.mostUsed(limit).map { shownForm(it) ?: dict.displayFor(it) }
        for (d in defaults + frequent) if (out.size < limit && !user.isBlocked(d) && out.none { Dictionary.sameWord(it, d) }) out += d
        return out
    }

    /**
     * Log-likelihood of each letter a..z given one tap: a Gaussian around where that letter's taps
     * land. Without [shape] that is the key's centre; with it, the centre moved by the letter's
     * learned offset ([TouchModel]), and in mini mode also the height its row's taps land at.
     */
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
                for (c in 0 until 26) {
                    val d = tap.x - layout.miniSlot[c] - (shape?.dx?.get(c) ?: 0f)
                    row[c] = -(d * d) / (2 * MINI_SIGMA * MINI_SIGMA)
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

    /**
     * Sum of spatial log-likelihoods of [n] letter codes at [codes] from [offset] for the taps
     * from [from], or [MISS] once it drops below [floor].
     */
    private fun spatial(codes: ByteArray, offset: Int, table: Array<FloatArray>, from: Int, n: Int, floor: Float): Float {
        var s = 0f
        for (i in 0 until n) {
            s += table[from + i][codes[offset + i].toInt()]
            if (s < floor) return MISS
        }
        return s
    }

    private fun argmax(row: FloatArray): Int {
        var best = 0
        for (c in 1 until 26) if (row[c] > row[best]) best = c
        return best
    }

    /**
     * What the user's history adds to a word scored from log-frequency [freq]: the user's own
     * likelihood of it mixed in, ln(1 + κ·P_user(w)/P(w) + κ₂·P_user(w | previous word)/P(w)),
     * where P_user is the word's share of all words the user typed ([UserModel.total]) and of those
     * typed after the previous word ([UserModel.followers]), each with [USER_PRIOR] / [PAIR_PRIOR]
     * words more in the total, so that a short history doesn't make its few words certain (one word
     * typed once isn't all the user will ever type). Shares, not counts: a word typed as
     * often as the word list expects gains about the same however much the user has typed, and only
     * words the user types more often than that gain much. (Raw counts grew with every word typed:
     * in simulation a long-time user's words crowded out every other word, from 89% of words right
     * with no history to 86%, and words not yet typed from 89% to 39%; with shares it stays at 89%.)
     */
    /**
     * The current conversation's words ([recent]; set by the IME for the app being typed in):
     * like [userBoost], how much likelier [key] is for its share of the conversation's words than
     * its frequency [freq] says, at most [RECENT_MAX] (ln). 0 for words not in it, and for
     * words shorter than [RECENT_MIN_LENGTH].
     */
    var recent: ConversationMemory.Recent? = null

    private fun recentBoost(key: String, freq: Float): Float {
        val r = recent ?: return 0f
        // Short words ("ok", "im") are what taps confuse most and hardly ever a topic: none for them.
        if (key.length < RECENT_MIN_LENGTH) return 0f
        val w = r.weight(key)
        if (w <= 0f) return 0f
        val x = RECENT_SHARE * w / (r.total + RECENT_PRIOR) / kotlin.math.exp(freq.toDouble())
        return minOf(kotlin.math.ln(1.0 + x).toFloat(), RECENT_MAX)
    }

    private fun userBoost(count: Int, bigram: Int, freq: Float): Float {
        val p = kotlin.math.exp(freq.toDouble())
        var r = 0.0
        if (count > 0) r += USER_SHARE * count / (typedTotal + USER_PRIOR) / p
        if (bigram > 0) r += PAIR_SHARE * bigram / (prevPairs + PAIR_PRIOR) / p
        return kotlin.math.ln(1.0 + r).toFloat()
    }

    /**
     * The log-frequency a word the user typed is scored from: its corpus frequency, but at least
     * [NEW_WORD_LOG_FREQ] when typed lately ([UserModel.isRecent]; always for a word the dictionary
     * lacks, which has nothing else).
     */
    private fun baseFreq(key: String, di: Int): Float = when {
        di < 0 -> NEW_WORD_LOG_FREQ
        user.isRecent(key) -> maxOf(dict.logFreq[di], NEW_WORD_LOG_FREQ)
        else -> dict.logFreq[di]
    }

    /** The user's totals for the decode in progress (see [userBoost]). */
    private var typedTotal = 0L
    private var prevPairs = 0

    /** Log penalty for completing a dictionary word / a user's word [extra] letters past the taps. */
    private fun dictPenalty(extra: Int) = if (extra == 0) 0f else COMPLETION_PENALTY - COMPLETION_PER_LETTER * extra
    private fun userPenalty(extra: Int) = if (extra == 0) 0f else USER_COMPLETION_PENALTY - USER_COMPLETION_PER_LETTER * extra

    /** A user's word's letter codes and dictionary entry (-1 if none), worked out once, not on every tap. */
    private class UserWord(val codes: ByteArray, val index: Int)
    private val userWords = HashMap<String, UserWord>()

    private fun userWord(key: String) = userWords.getOrPut(key) {
        UserWord(ByteArray(key.length) { (key[it] - 'a').toByte() }, dict.indexOf(key))
    }

    /** The [k]-th best score so far in a candidate list (a min-heap of the best [k]); -∞ until it holds k. */
    private class Floor(private val k: Int, initial: List<Candidate>) {
        private val heap = java.util.PriorityQueue<Float>(k + 1)

        init {
            for (c in initial) offer(c.score)
        }

        val value: Float get() = if (heap.size < k) Float.NEGATIVE_INFINITY else heap.peek()!!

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

        fun floor(): Float = if (size < k) Float.NEGATIVE_INFINITY else score[size - 1]

        fun offer(i: Int, s: Float) {
            if (size == k && s <= score[size - 1]) return
            var p = if (size < k) size++ else k - 1
            while (p > 0 && score[p - 1] < s) {
                idx[p] = idx[p - 1]; score[p] = score[p - 1]; p--
            }
            idx[p] = i; score[p] = s
        }

        fun toCandidates(dict: Dictionary) = (0 until size).map {
            Candidate(dict.key(idx[it]), dict.display(idx[it]), score[it], dict.emojiFor(idx[it]))
        }
    }

    companion object {
        private const val MISS = Float.NEGATIVE_INFINITY

        /** The spread of taps around a key's centre, across and (full mode) down; see [TouchModel]. */
        internal fun sigmaX(mode: Mode) = if (mode == Mode.MINI) MINI_SIGMA else FULL_SIGMA_X
        internal fun sigmaY(mode: Mode) = if (mode == Mode.MINI) 1f else FULL_SIGMA_Y
        /** [userWords] is trimmed once it holds this many more words than the user's vocabulary. */
        private const val USER_WORD_SLACK = 256

        /** Std-dev of a tap around a letter, in mini slots. ~1.4 slots ≈ "this letter or its neighbours". */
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
        /**
         * How much the user's own word shares count against the word list's ([userBoost]); tuned on
         * simulated users with 2,000 to 300,000 words of history (1 kept the most words right; 3 a
         * little fewer).
         */
        private const val USER_SHARE = 1.0
        private const val PAIR_SHARE = 1.0
        /**
         * Words added to the totals in [userBoost]: with a short history a word counts about as it
         * did with raw counts (a new word typed once came back as the default 79% of the time in
         * simulation, 77.5% before); with a long one, by its share. 1,000 did best among 0 to 3,000.
         */
        private const val USER_PRIOR = 1000.0
        private const val PAIR_PRIOR = 10.0
        /** Weight of ln(1 + times the second word was typed after the first), for two words typed as one. */
        private const val BIGRAM_WEIGHT = 1.5f
        /**
         * How much the next-word model counts: 1 takes its probabilities as they are; less trusts
         * them less (its word pairs come from books, not from messages). Tuned by typing 196
         * everyday sentences with noisy taps: 0.75 to 1 do best in both modes (mini mode 92.1% of
         * words right without the model, 94.6% with it), 0.5 and 1.25 a little worse.
         */
        const val CONTEXT_WEIGHT = 0.8f
        /**
         * Starting score for words the user typed that the dictionary lacks: as likely as a common
         * word (about the 1,500th most frequent), so a word typed once on purpose comes back even
         * from short, sloppy mini-mode taps.
         */
        private const val NEW_WORD_LOG_FREQ = -7.5f
        /** Like [COMPLETION_PENALTY], but much milder for words the user has typed. */
        private const val USER_COMPLETION_PENALTY = -0.8f
        private const val USER_COMPLETION_PER_LETTER = 0.1f

        /**
         * Typo costs (log scale), in the proportions of AOSP LatinIME's (substitution 0.38,
         * omission 0.47, doubled-letter omission 0.35, transposition 0.56, insertion 0.72), with
         * one omission about as unlikely as a tap two neighbours off in full mode.
         */
        private const val SUBSTITUTION_COST = 3.3f
        private const val OMISSION_COST = 4.0f
        private const val DOUBLE_OMISSION_COST = 3.0f
        private const val TRANSPOSITION_COST = 4.8f
        private const val INSERTION_COST = 6.2f
        /** A tap with no letter that lands on the letter just typed ("helllo"). */
        private const val REPEAT_INSERTION_COST = 4.0f
        private const val MIN_EDIT_COST = 3.0f
        private const val MIN_INDEL_COST = 3.0f
        /**
         * Words this short aren't corrected; a far-off letter is only corrected from
         * [SUBSTITUTION_TAPS] taps (in a short word it leaves too few letters to go by), and from
         * [TWO_EDIT_TAPS] taps two edits are allowed.
         */
        private const val MIN_CORRECTION_TAPS = 3
        private const val SUBSTITUTION_TAPS = 6
        private const val TWO_EDIT_TAPS = 7
        /** Corrections are offered when they score at most this far below the best exact match. */
        private const val CORRECTION_WINDOW = 1.5f
        /** How much a correction must beat the best exact match (a dictionary / the user's word) to lead. */
        private const val CORRECTION_MARGIN = 2.5f
        private const val LEARNED_WORD_MARGIN = 5f
        /**
         * How much a new word typed only once must beat the best other word to be the default.
         * Tuned on simulated typing: 400 words left out of the word list, typed once and then
         * again with noisy taps, and 400 typos of common words ("caot"), kept once, then the
         * real word typed. At 6 the new word comes back as the default 77–82% of the time in mini
         * mode (0.3% when it never led) and 87–93% in full mode, while no real word turned into
         * a kept typo more often than before; at 5 a few did (0.1–0.6%), at 3 up to 10%.
         */
        private const val TENTATIVE_MARGIN = 6f
        /** Corrections kept for the bar (it shows about three at a time). */
        private const val MAX_CORRECTIONS = 4
        /**
         * Two words for one run of taps ([twoWords]): what a missed space bar costs, the shortest
         * either word may be ("I", "a"), how many readings are kept, and how much further one must
         * lead to replace a real word ([splitMargin]).
         *
         * Tuned on the open word list: every word tapped exactly, and 12,000 words tapped with
         * noise, keep their default in both modes, while pairs like "thankyou", "ofthe" and
         * "toyou" split. A narrower margin (1.0) starts splitting real words ("youths" → "you
         * the"); a lower cost (1.5) splits little more and guesses more at unknown words.
         */
        private const val SPLIT_COST = 2.0f
        private const val MIN_SPLIT_PART = 1
        private const val MAX_SPLITS = 2
        private const val SPLIT_MARGIN = 2.5f
        /** Halves of contractions that word lists count as words; never one of two split words. */
        private val FRAGMENTS = setOf(
            "ll", "re", "ve", "don", "didn", "doesn", "isn", "wasn", "aren", "couldn", "wouldn", "shouldn",
            "hasn", "haven", "hadn", "weren", "ain", "mustn", "needn", "shan",
        )
        /** Extra margin per tap under [SHORT_WORD_TAPS]: a short word's taps fit many words. */
        private const val SHORT_WORD_MARGIN = 1.5f
        private const val SHORT_WORD_TAPS = 5

        /**
         * Next-word predictions ([predict]): pairs the user must have typed after a word before their
         * own habits count half, and how many of the words they typed after it are looked at. Tuned
         * on the typing benchmark's sentences, half of them typed first: 3 to 10 do about equally well.
         */
        private const val PREDICT_TAU = 10.0
        /** How much the conversation's words count (see [recentBoost], [predict]). */
        private const val RECENT_SHARE = 0.3
        private const val RECENT_PRIOR = 20.0
        private const val RECENT_MAX = 3f
        private const val RECENT_MIN_LENGTH = 3
        /** As [PREDICT_TAU], for what the user typed after two words in a row (see [predict]). */
        private const val PREDICT_TAU2 = 2.0
        private const val USER_FOLLOWERS = 50
    }
}
