package com.brownllama.continuum.prediction

import kotlin.math.exp

/**
 * What the current conversation is about: the words typed lately in each app (and in the text
 * already in its field), so that a topic's words (a name, "dentist", "Friday") come easily while
 * it lasts. Words count less with every word typed after them ([WORD_HALF_LIFE]) and with time
 * ([TIME_HALF_LIFE_MS]), so an old topic fades and the next takes over.
 *
 * Kept in memory only, never written anywhere: it is gone when the keyboard service stops. The
 * IME feeds it only from fields it may learn from (not passwords, numbers or incognito fields).
 * [now] is the clock in ms, replaceable for tests.
 */
class ConversationMemory(private val now: () -> Long = { System.currentTimeMillis() }) {
    /** One app's recent words: key → weight, and the sum of the weights. */
    class Recent internal constructor() {
        internal val weights = HashMap<String, Float>()
        internal var total = 0f
        internal var lastAt = 0L

        /** How much [key] has been part of this conversation (0: not at all). */
        fun weight(key: String): Float = weights[key] ?: 0f

        /** Every recent word and its weight. */
        val words: Map<String, Float> get() = weights
    }

    private val apps = HashMap<String, Recent>()

    /** The recent words of the app [pkg], faded to now; null if it has none. */
    fun recent(pkg: String?): Recent? {
        val r = apps[pkg ?: return null] ?: return null
        fade(r, 0)
        return r.takeIf { it.weights.isNotEmpty() }
    }

    /** [key] was typed in [pkg]. */
    fun typed(pkg: String?, key: String) {
        val r = apps.getOrPut(pkg ?: return) { Recent() }
        fade(r, 1)
        add(r, key, 1f)
        trim(r)
    }

    /** Takes back one [typed] of [key] in [pkg] (the word was taken back, or was a misreading). */
    fun untyped(pkg: String?, key: String) {
        val r = apps[pkg ?: return] ?: return
        val w = r.weight(key)
        if (w <= 0f) return
        val left = w - 1f
        if (left < MIN_WEIGHT) r.weights.remove(key) else r.weights[key] = left
        r.total = (r.total - minOf(w, 1f)).coerceAtLeast(0f)
    }

    /**
     * The field in [pkg] already holds these words (an email being answered, a note): each counts
     * at least [FIELD_WEIGHT], however often the field is opened again.
     */
    fun seen(pkg: String?, keys: Collection<String>) {
        if (keys.isEmpty()) return
        val r = apps.getOrPut(pkg ?: return) { Recent() }
        fade(r, 0)
        for (k in keys) {
            val w = r.weight(k)
            if (w < FIELD_WEIGHT) add(r, k, FIELD_WEIGHT - w)
        }
        trim(r)
    }

    /** Forgets everything (with the learned words, see Settings → Clear learned words). */
    fun clear() = apps.clear()

    private fun add(r: Recent, key: String, w: Float) {
        r.weights[key] = r.weight(key) + w
        r.total += w
    }

    /** Fades [r]'s words for the time since it was last used and for [words] words typed now. */
    private fun fade(r: Recent, words: Int) {
        val t = now()
        val idle = if (r.lastAt == 0L) 0L else (t - r.lastAt).coerceAtLeast(0L)
        r.lastAt = t
        val f = exp(-LN2 * (idle.toDouble() / TIME_HALF_LIFE_MS + words.toDouble() / WORD_HALF_LIFE)).toFloat()
        if (f >= 1f) return
        var total = 0f
        val it = r.weights.entries.iterator()
        while (it.hasNext()) {
            val e = it.next()
            val w = e.value * f
            if (w < MIN_WEIGHT) it.remove() else {
                e.setValue(w)
                total += w
            }
        }
        r.total = total
    }

    /** Keeps at most [MAX_WORDS] words per app: the faintest go. */
    private fun trim(r: Recent) {
        if (r.weights.size <= MAX_WORDS) return
        val keep = r.weights.entries.sortedByDescending { it.value }.take(MAX_WORDS).associate { it.key to it.value }
        r.weights.clear()
        r.weights.putAll(keep)
        r.total = keep.values.sum()
    }

    companion object {
        private const val LN2 = 0.6931471805599453
        /** A word counts half as much once this many more words were typed in the app. */
        const val WORD_HALF_LIFE = 150.0
        /** …and half as much after this long without typing there. */
        const val TIME_HALF_LIFE_MS = 2.0 * 60 * 60 * 1000
        const val MAX_WORDS = 400
        private const val MIN_WEIGHT = 0.05f
        /** What a word already in the field counts as (as if typed once). */
        const val FIELD_WEIGHT = 1f
    }
}
