package com.brownllama.continuum.prediction

import com.brownllama.continuum.DiskIo
import com.brownllama.continuum.Loading
import java.io.File
import java.util.concurrent.Future
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Words and word pairs the user has typed, persisted as a small TSV file. */
class UserModel(
    private val file: File,
    private val today: () -> Int = { (System.currentTimeMillis() / DAY_MS).toInt() },
    background: Boolean = false,
) {
    /** How often each word was typed, by key. */
    private val words = HashMap<String, Int>()
    val unigrams: HashMap<String, Int>
        get() {
            loading.await()
            return words
        }
    /**
     * Goes up whenever a word is added or its count goes up, and when words are dropped (not when [without] or [unlearn]
     * takes a count back). A copy of [unigrams] made at one value has each word's count at least as high as now while it stays.
     */
    val wordsVersion: Int
        get() {
            loading.await()
            return version
        }
    /** [wordsVersion] without waiting: loading the file moves it too. */
    private var version = 0
    private val bigrams = HashMap<String, HashMap<String, Int>>()
    /** Sum of [words]' counts. */
    private var wordTotal = 0L
    /** Sum of each word's [bigrams] counts, by the first word. */
    private val pairTotals = HashMap<String, Int>()
    /** Words typed after two words in a row, by [tripleKey] of those two. */
    private val trigrams = HashMap<String, HashMap<String, Int>>()
    /** Sum of each [trigrams] row's counts. */
    private val tripleTotals = HashMap<String, Int>()
    /** The word the keyboard offered and the one the user took instead, by [tripleKey] of the word before and the offered one. */
    private val fixes = HashMap<String, HashMap<String, Int>>()
    private val blocked = HashSet<String>()
    private val forms = HashMap<String, String>()
    /** Day (since 1970) each word was last typed. */
    private val lastUsed = HashMap<String, Int>()
    private var dirty = 0

    /** Changes not written yet. */
    internal val unsaved: Int get() = dirty
    /** Lets the owner batch saving brand-new words. */
    var onNewWord: (() -> Unit)? = null
    /** The last write handed to [WRITER], so [flush] can wait for it. */
    @Volatile private var pending: Future<*>? = null

    /** The read of [file]. */
    private val loading = Loading(if (background) WRITER else null) {
        load()
        recountAll()
        if (prune()) dirty++
    }

    /** How often [key] has been typed. */
    fun count(key: String): Int {
        loading.await()
        return words[key] ?: 0
    }

    /** How often [key] has been typed after [prev]. */
    fun bigramCount(prev: String?, key: String): Int {
        if (prev == null) return 0
        loading.await()
        return bigrams[prev]?.get(key) ?: 0
    }

    /** How many words the user has typed in all (each use of each word, as kept). */
    val total: Long
        get() {
            loading.await()
            return wordTotal
        }

    /** How many word pairs start with [prev] (the uses of the words typed after it). */
    fun followers(prev: String?): Int {
        if (prev == null) return 0
        loading.await()
        return pairTotals[prev] ?: 0
    }

    /** How many different words were typed after [prev]. */
    fun followerKinds(prev: String?): Int {
        if (prev == null) return 0
        loading.await()
        return bigrams[prev]?.size ?: 0
    }

    /** How many different words were typed after [prev2] then [prev]. */
    fun followerKinds2(prev2: String?, prev: String?): Int {
        if (prev2 == null || prev == null) return 0
        loading.await()
        return trigrams[tripleKey(prev2, prev)]?.size ?: 0
    }

    /** How many words were typed after [prev2] then [prev] (0 when either is unknown). */
    fun followers2(prev2: String?, prev: String?): Int {
        if (prev2 == null || prev == null) return 0
        loading.await()
        return tripleTotals[tripleKey(prev2, prev)] ?: 0
    }

    /** How often [key] was typed right after [prev2] then [prev]. */
    fun tripleCount(prev2: String?, prev: String?, key: String): Int {
        if (prev2 == null || prev == null) return 0
        loading.await()
        return trigrams[tripleKey(prev2, prev)]?.get(key) ?: 0
    }

    /** The words typed most often after [prev2] then [prev], most first. */
    fun following2(prev2: String?, prev: String?, limit: Int): List<String> {
        if (prev2 == null || prev == null) return emptyList()
        loading.await()
        val m = trigrams[tripleKey(prev2, prev)] ?: return emptyList()
        return m.entries.sortedByDescending { it.value }.take(limit).map { it.key }
    }

    /** Typed within the last [RECENT_DAYS] days: likely to be typed again soon, whatever its count. */
    fun isRecent(key: String): Boolean {
        loading.await()
        val day = lastUsed[key] ?: return false
        return today() - day <= RECENT_DAYS
    }

    /** How the user writes the word with this key, if they have typed it. */
    fun formOf(key: String): String? {
        loading.await()
        return forms[key]
    }

    /** Typed twice, or picked from the suggestion bar: a word of the user's own, not just a candidate. */
    fun isConfirmed(key: String): Boolean = count(key) >= CONFIRMED_COUNT

    /** The user typed [key] after [prev] (null: unknown; [START]: at the start of a sentence). */
    fun learn(prev: String?, key: String, form: String? = null, prev2: String? = null) {
        loading.await()
        if (form != null && Dictionary.keyOf(form) == key) forms[key] = form
        val count = (words[key] ?: 0) + 1
        words[key] = count
        version++
        wordTotal++
        lastUsed[key] = today()
        if (prev != null) {
            val m = bigrams.getOrPut(prev) { HashMap() }
            m[key] = (m[key] ?: 0) + 1
            pairTotals[prev] = (pairTotals[prev] ?: 0) + 1
            if (prev2 != null && prev != START) {
                val t = tripleKey(prev2, prev)
                val r = trigrams.getOrPut(t) { HashMap() }
                r[key] = (r[key] ?: 0) + 1
                tripleTotals[t] = (tripleTotals[t] ?: 0) + 1
            }
        }
        if (words.size > MAX_WORDS * COMPACT_AT || pairCount() > MAX_PAIRS * COMPACT_AT ||
            tripleCount() > MAX_TRIPLES * COMPACT_AT) prune()
        // Save a brand-new word soon, so it survives the keyboard being killed; the rest when typing stops (the
        // keyboard's doing) or at the latest every SAVE_EVERY words: each save writes the whole file.
        dirty++
        if (dirty >= SAVE_EVERY) save()
        else if (count == 1) onNewWord?.invoke() ?: save()
    }

    /** After [prev], the keyboard offered [offered] and the user took [taken] instead. */
    fun corrected(prev: String?, offered: String, taken: String) {
        if (prev == null || offered == taken) return
        loading.await()
        val m = fixes.getOrPut(tripleKey(prev, offered)) { HashMap() }
        m[taken] = (m[taken] ?: 0) + 1
        if (fixes.values.sumOf { it.size } > MAX_FIXES * COMPACT_AT) pruneFixes()
        dirty++
    }

    /** What the user took instead of [offered] after [prev], and how often ([corrected]); null if never. */
    fun correctionsOf(prev: String?, offered: String): Map<String, Int>? {
        if (prev == null) return null
        loading.await()
        return fixes[tripleKey(prev, offered)]
    }

    /** The user picked the word from the suggestion bar: that's as good as typing it a second time. */
    fun confirm(key: String) {
        loading.await()
        val c = words[key] ?: return
        if (c < CONFIRMED_COUNT) {
            words[key] = CONFIRMED_COUNT
            version++
            wordTotal += CONFIRMED_COUNT - c
            dirty++
        }
    }

    /** Whether [display] was removed from the suggestions. */
    fun isBlocked(display: String): Boolean {
        loading.await()
        return blocked.isNotEmpty() && display.lowercase() in blocked
    }

    /** Whether any word is blocked at all (lets the decoder skip building display forms). */
    val anyBlocked: Boolean
        get() {
            loading.await()
            return blocked.isNotEmpty()
        }

    /** Removes a word from suggestions: forgets what was learned about it and hides it from now on. */
    fun forget(key: String?, display: String) {
        loading.await()
        if (key != null) remove(setOf(key))
        blocked += display.lowercase()
        dirty++
        save()
    }

    /** The user typed [display] on purpose, so it may be suggested again. */
    fun unblock(display: String) {
        loading.await()
        if (blocked.remove(display.lowercase())) dirty++
    }

    /**
     * Runs [block] as if the last [learn] of [key] after [prev] (and [prev2]) hadn't happened, then puts every count
     * back exactly as it was: a word just typed mustn't vouch for itself when it is read again ([Decoder.recheck]).
     */
    fun <T> without(prev: String?, key: String, prev2: String?, block: () -> T): T {
        loading.await()
        val word = words[key]
        val used = lastUsed[key]
        val total = wordTotal
        val pairs = prev?.let { bigrams[it] }
        val pair = pairs?.get(key)
        val pairTotal = prev?.let { pairTotals[it] }
        val t = if (prev != null && prev2 != null) tripleKey(prev2, prev) else null
        val triples = t?.let { trigrams[it] }
        val triple = triples?.get(key)
        val tripleTotal = t?.let { tripleTotals[it] }
        val wasDirty = dirty
        val before = version
        takeBack(prev, key, prev2)
        try {
            return block()
        } finally {
            if (word != null) words[key] = word
            // A copy made meanwhile has the lower count.
            if (version != before) version++
            if (used != null) lastUsed[key] = used
            wordTotal = total
            if (prev != null && pairs != null && pair != null) {
                bigrams[prev] = pairs
                pairs[key] = pair
                if (pairTotal != null) pairTotals[prev] = pairTotal
            }
            if (t != null && triples != null && triple != null) {
                trigrams[t] = triples
                triples[key] = triple
                if (tripleTotal != null) tripleTotals[t] = tripleTotal
            }
            dirty = wasDirty
        }
    }

    /** Undoes one [learn] (e.g. a wrong autocorrection the user went back to fix), with the same words before. */
    fun unlearn(prev: String?, key: String, prev2: String? = null) {
        loading.await()
        takeBack(prev, key, prev2)
        // Never typed after all: how it was spelled goes too.
        if (key !in words) forms.remove(key)
    }

    /** The counts' part of [unlearn] (its spelling stays, for [without]). */
    private fun takeBack(prev: String?, key: String, prev2: String?) {
        val c = words[key] ?: return
        if (c <= 1) {
            words.remove(key)
            lastUsed.remove(key)
        } else {
            words[key] = c - 1
        }
        wordTotal--
        if (prev != null) {
            val m = bigrams[prev]
            val b = m?.get(key)
            if (m != null && b != null) {
                if (b <= 1) m.remove(key) else m[key] = b - 1
                if (m.isEmpty()) bigrams.remove(prev)
                recount(prev)
            }
            if (prev2 != null) {
                val t = tripleKey(prev2, prev)
                val r = trigrams[t]
                val c3 = r?.get(key)
                if (r != null && c3 != null) {
                    if (c3 <= 1) r.remove(key) else r[key] = c3 - 1
                    if (r.isEmpty()) trigrams.remove(t)
                    recountTriple(t)
                }
            }
        }
        dirty++
    }

    /** Most frequent words the user typed after [prev]. */
    fun following(prev: String?, limit: Int): List<String> {
        loading.await()
        val m = prev?.let { bigrams[it] } ?: return emptyList()
        return m.entries.sortedByDescending { it.value }.take(limit).map { it.key }
    }

    /** The [limit] words typed most often, most first. */
    fun mostUsed(limit: Int): List<String> {
        if (limit <= 0) return emptyList()
        loading.await()
        val top = ArrayList<Map.Entry<String, Int>>(limit + 1)
        for (e in words.entries) {
            if (top.size == limit && e.value <= top[limit - 1].value) continue
            var i = top.size
            while (i > 0 && top[i - 1].value < e.value) i--
            top.add(i, e)
            if (top.size > limit) top.removeAt(limit)
        }
        return top.map { it.key }
    }

    /** A learned word as the settings list it: its [key], how it is written, and how often it was typed. */
    class Learned(val key: String, val form: String?, val count: Int)

    /** Every learned word, the most typed first. */
    fun all(): List<Learned> {
        loading.await()
        return words.entries.map { (k, c) -> Learned(k, forms[k], c) }.sortedWith(compareBy({ -it.count }, { it.key }))
    }

    /** The words taken out of the suggestions ([forget]), in alphabetical order. */
    fun hidden(): List<String> {
        loading.await()
        return blocked.sorted()
    }

    /** Forgets what was learned about [key]; unlike [forget], a word of the word list is still suggested. */
    fun delete(key: String) {
        loading.await()
        remove(setOf(key))
        dirty++
        save()
    }

    /** Teaches a word written as [form] without its being typed, as the user's own. */
    fun teach(form: String): Boolean {
        val key = Dictionary.keyOf(form) ?: return false
        unblock(form)
        if (count(key) == 0) learn(null, key, form) else forms[key] = form
        confirm(key)
        dirty++
        save()
        return true
    }

    /** The word [key] is written [form] from now on: as often typed as before, though with other letters it starts without pairs. */
    fun rewrite(key: String, form: String): Boolean {
        val to = Dictionary.keyOf(form) ?: return false
        val typed = count(key)
        if (to != key) {
            remove(setOf(key))
            words[to] = maxOf(words[to] ?: 0, typed, CONFIRMED_COUNT)
            version++
            lastUsed[to] = today()
            recountAll()
        }
        return teach(form)
    }

    /** Forgets everything learned, and deletes the file. */
    fun clear() {
        loading.await()
        words.clear()
        version++
        bigrams.clear()
        wordTotal = 0
        pairTotals.clear()
        trigrams.clear()
        tripleTotals.clear()
        fixes.clear()
        blocked.clear()
        forms.clear()
        lastUsed.clear()
        dirty = 0
        // After any write still queued, so that can't bring the words back.
        pending = WRITER.submit { file.delete() }
    }

    /** Keeps the vocabulary bounded. */
    internal fun compact(): Boolean {
        loading.await()
        return prune()
    }

    /** [compact] without waiting for the file: it is also part of reading it. */
    private fun prune(): Boolean {
        val now = today()
        val gone = words.keys.filter { k ->
            val idle = now - (lastUsed[k] ?: now)
            idle > FORGET_DAYS || idle > CANDIDATE_DAYS && (words[k] ?: 0) < CONFIRMED_COUNT
        }.toMutableList()
        val left = words.size - gone.size
        if (left > MAX_WORDS) {
            val goneSet = gone.toHashSet()
            gone += words.keys.asSequence().filter { it !in goneSet }
                .sortedWith(compareBy<String>({ lastUsed[it] ?: now }, { words[it] ?: 0 }))
                .take(left - MAX_WORDS)
        }
        remove(gone.toHashSet())
        var pruned = gone.isNotEmpty()
        val pairs = pairCount()
        if (pairs > MAX_PAIRS) {
            val all = ArrayList<Triple<String, String, Int>>(pairs)
            for ((p, m) in bigrams) for ((k, c) in m) all += Triple(p, k, c)
            all.sortWith(compareBy({ it.third }, { lastUsed[it.second] ?: now }))
            for (i in 0 until pairs - MAX_PAIRS) {
                val (p, k, _) = all[i]
                val m = bigrams[p] ?: continue
                m.remove(k)
                if (m.isEmpty()) bigrams.remove(p)
            }
            pruned = true
        }
        val triples = tripleCount()
        if (triples > MAX_TRIPLES) {
            val all = ArrayList<Triple<String, String, Int>>(triples)
            for ((t, m) in trigrams) for ((k, c) in m) all += Triple(t, k, c)
            all.sortWith(compareBy({ it.third }, { lastUsed[it.second] ?: now }))
            for (i in 0 until triples - MAX_TRIPLES) {
                val (t, k, _) = all[i]
                val m = trigrams[t] ?: continue
                m.remove(k)
                if (m.isEmpty()) trigrams.remove(t)
            }
            pruned = true
        }
        if (pruneFixes()) pruned = true
        if (pruned) recountAll()
        return pruned
    }

    /** Keeps at most [MAX_FIXES] corrections: those made least often go first. */
    private fun pruneFixes(): Boolean {
        val all = ArrayList<Triple<String, String, Int>>()
        for ((t, m) in fixes) for ((k, c) in m) all += Triple(t, k, c)
        if (all.size <= MAX_FIXES) return false
        all.sortBy { it.third }
        for (i in 0 until all.size - MAX_FIXES) {
            val (t, k, _) = all[i]
            val m = fixes[t] ?: continue
            m.remove(k)
            if (m.isEmpty()) fixes.remove(t)
        }
        return true
    }

    /** How many word pairs are kept. */
    private fun pairCount() = bigrams.values.sumOf { it.size }

    /** How many word triples are kept. */
    private fun tripleCount() = trigrams.values.sumOf { it.size }

    /** Drops words and every pair they are part of (one pass over the pairs). */
    private fun remove(keys: Set<String>) {
        if (keys.isEmpty()) return
        version++
        for (k in keys) {
            words.remove(k)
            forms.remove(k)
            lastUsed.remove(k)
            bigrams.remove(k)
        }
        val empty = ArrayList<String>()
        for ((p, m) in bigrams) if (m.keys.removeAll(keys) && m.isEmpty()) empty += p
        empty.forEach(bigrams::remove)
        // Triples with the word anywhere in them: before, or after.
        trigrams.keys.removeAll { t -> t.split(' ').any { it in keys } }
        val emptyRows = ArrayList<String>()
        for ((t, m) in trigrams) if (m.keys.removeAll(keys) && m.isEmpty()) emptyRows += t
        emptyRows.forEach(trigrams::remove)
        // Corrections to or from the word.
        fixes.keys.removeAll { t -> t.split(' ').any { it in keys } }
        fixes.values.forEach { it.keys.removeAll(keys) }
        fixes.values.removeAll { it.isEmpty() }
        recountAll()
    }

    /** Works [tripleTotals] out again for the row [t]. */
    private fun recountTriple(t: String) {
        val m = trigrams[t]
        if (m == null) tripleTotals.remove(t) else tripleTotals[t] = m.values.sum()
    }

    /** Works [pairTotals] out again for [prev]. */
    private fun recount(prev: String) {
        val m = bigrams[prev]
        if (m == null) pairTotals.remove(prev) else pairTotals[prev] = m.values.sum()
    }

    /** Works [wordTotal] and [pairTotals] out again from the tables (after loading or dropping words). */
    private fun recountAll() {
        wordTotal = words.values.sumOf { it.toLong() }
        pairTotals.clear()
        for ((p, m) in bigrams) pairTotals[p] = m.values.sum()
        tripleTotals.clear()
        for ((t, m) in trigrams) tripleTotals[t] = m.values.sum()
    }

    /** Saves in the background: the tables are copied here. */
    fun save() {
        loading.await()
        if (dirty == 0) return
        dirty = 0
        val words = HashMap(this.words)
        val pairs = HashMap<String, HashMap<String, Int>>(bigrams.size * 2)
        for ((p, m) in bigrams) pairs[p] = HashMap(m)
        val triples = HashMap<String, HashMap<String, Int>>(trigrams.size * 2)
        for ((t, m) in trigrams) triples[t] = HashMap(m)
        val corrections = HashMap<String, HashMap<String, Int>>(fixes.size * 2)
        for ((t, m) in fixes) corrections[t] = HashMap(m)
        val hidden = HashSet(blocked)
        val spellings = HashMap(forms)
        val used = HashMap(lastUsed)
        val day = today()
        pending = WRITER.submit { write(words, pairs, triples, corrections, hidden, spellings, used, day) }
    }

    /** Saves and waits for the write to finish (when the keyboard service is going away). */
    fun flush() {
        save()
        awaitSaved()
    }

    /** Waits (a few seconds at most) for the last [save] to reach the file; any thread may wait. */
    fun awaitSaved() {
        runCatching { pending?.get(FLUSH_TIMEOUT_S, TimeUnit.SECONDS) }
    }

    /** Writes the copies taken by [save] to the file (on [WRITER]). */
    private fun write(
        words: Map<String, Int>, pairs: Map<String, Map<String, Int>>, triples: Map<String, Map<String, Int>>,
        corrections: Map<String, Map<String, Int>>, hidden: Set<String>, spellings: Map<String, String>, used: Map<String, Int>, day: Int,
    ) {
        DiskIo.replace(file) { out ->
            out.bufferedWriter().let { w ->
                for ((k, c) in words) {
                    w.append("u\t").append(k).append('\t').append(c.toString()).append('\t')
                        .append((used[k] ?: day).toString()).append('\n')
                }
                for ((p, m) in pairs) for ((k, c) in m) {
                    w.append("b\t").append(p).append('\t').append(k).append('\t').append(c.toString()).append('\n')
                }
                // Older versions of the app skip these lines (they read only the kinds they know).
                for ((t, m) in triples) {
                    val (p2, p1) = t.split(' ', limit = 2)
                    for ((k, c) in m) {
                        w.append("t\t").append(p2).append('\t').append(p1).append('\t').append(k).append('\t')
                            .append(c.toString()).append('\n')
                    }
                }
                for ((t, m) in corrections) {
                    val (p, o) = t.split(' ', limit = 2)
                    for ((k, c) in m) {
                        w.append("c\t").append(p).append('\t').append(o).append('\t').append(k).append('\t')
                            .append(c.toString()).append('\n')
                    }
                }
                for (d in hidden) w.append("x\t").append(d).append('\n')
                for ((k, f) in spellings) w.append("f\t").append(k).append('\t').append(f).append('\n')
                w.flush()
            }
        }
    }

    /** Reads what was learned before. */
    private fun load() {
        if (!file.exists()) return
        runCatching {
            val now = today()
            file.forEachLine { line ->
                val p = line.split('\t')
                when {
                    p.size == 4 && p[0] == "u" -> {
                        words[p[1]] = p[2].toIntOrNull() ?: 0
                        lastUsed[p[1]] = p[3].toIntOrNull() ?: now
                    }
                    // Files from before candidates and last-used days.
                    p.size == 3 && p[0] == "u" -> {
                        words[p[1]] = maxOf(p[2].toIntOrNull() ?: 0, CONFIRMED_COUNT)
                        lastUsed[p[1]] = now
                        dirty++
                    }
                    p.size == 2 && p[0] == "x" -> blocked += p[1]
                    p.size == 3 && p[0] == "f" -> forms[p[1]] = p[2]
                    p.size == 4 && p[0] == "b" -> bigrams.getOrPut(p[1]) { HashMap() }[p[2]] = p[3].toIntOrNull() ?: 0
                    p.size == 5 && p[0] == "t" -> trigrams.getOrPut(tripleKey(p[1], p[2])) { HashMap() }[p[3]] = p[4].toIntOrNull() ?: 0
                    p.size == 5 && p[0] == "c" -> fixes.getOrPut(tripleKey(p[1], p[2])) { HashMap() }[p[3]] = p[4].toIntOrNull() ?: 0
                }
            }
        }
        // Older versions left the spelling of a word that was taken back.
        if (forms.keys.retainAll(words.keys)) dirty++
    }

    companion object {
        private const val DAY_MS = 24L * 60 * 60 * 1000
        private const val FLUSH_TIMEOUT_S = 2L
        /** One background thread for every save, so writes never overlap or run out of order; it ends when idle. */
        /** Words learned between saves while typing goes on. */
        const val SAVE_EVERY = 100
        private val WRITER = ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS, LinkedBlockingQueue()) { r ->
            Thread(r, "user-model").apply { isDaemon = true }
        }.apply { allowCoreThreadTimeOut(true) }
        /** Stands for the start of a sentence in word pairs. */
        const val START = "<s>"

        /** The row of [trigrams] for [prev2] then [prev]: keys are letters only (and [START]), so a space can't clash. */
        private fun tripleKey(prev2: String, prev: String) = "$prev2 $prev"
        /** Uses after which a word is the user's own rather than a candidate (see [isConfirmed]). */
        const val CONFIRMED_COUNT = 2
        /** Caps, as in AOSP's keyboard; pruning starts once a table is [COMPACT_AT] times over. */
        const val MAX_WORDS = 10_000
        const val MAX_PAIRS = 30_000
        /** Word triples kept at most (the rarest go first, see [compact]). */
        const val MAX_TRIPLES = 30_000
        /** Corrections kept at most ([corrected]; the rarest go first). */
        const val MAX_FIXES = 3_000
        private const val COMPACT_AT = 1.2
        /** Unused words are forgotten after this many days; candidates sooner. */
        const val FORGET_DAYS = 300
        const val CANDIDATE_DAYS = 60
        /** A word typed within this many days counts as at least a common word ([isRecent], see Decoder). */
        const val RECENT_DAYS = 7
    }
}
