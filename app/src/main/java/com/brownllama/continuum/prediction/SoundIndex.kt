package com.brownllama.continuum.prediction

/**
 * How every word of an English [dict] sounds, roughly, to find one that was spelled the way it sounds ("nolej" →
 * knowledge, "kwestion" → question). A word is written as its sounds ([sounds]: ph is f, kn is n, -tion is shn), and two
 * words are as far apart as their sounds are ([distance]): one vowel for another hardly counts, s for z a little, k for m a lot.
 */
class SoundIndex(private val dict: Dictionary) {
    /** Entry i's sounds are [codes] from [start] i to [start] i + 1. */
    private val codes: ByteArray
    private val start = IntArray(dict.size + 1)

    init {
        var all = ByteArray(dict.size * 8)
        val word = ByteArray(dict.maxLength)
        val out = ByteArray(dict.maxLength * 2 + 2)
        var end = 0
        for (i in 0 until dict.size) {
            val len = dict.length(i)
            System.arraycopy(dict.letters, dict.offset(i), word, 0, len)
            val n = sounds(word, len, out)
            if (end + n > all.size) all = all.copyOf(all.size * 2)
            System.arraycopy(out, 0, all, end, n)
            end += n
            start[i + 1] = end
        }
        codes = all.copyOf(end)
    }

    /** The sounds of a word as typed, to compare entries with. */
    inner class Typed(word: String) {
        private val said: ByteArray
        private val n: Int
        private var prev: FloatArray
        private var cur: FloatArray

        init {
            val out = ByteArray(word.length * 2 + 2)
            n = sounds(ByteArray(word.length) { (word[it] - 'a').toByte() }, word.length, out)
            said = out
            prev = FloatArray(n + 1)
            cur = FloatArray(n + 1)
        }

        /** How far entry [i] sounds from what was typed; anything over [most] is just [FAR]. */
        fun distance(i: Int, most: Float): Float {
            val from = start[i]
            val len = start[i + 1] - from
            if (kotlin.math.abs(len - n) > MAX_LENGTH_GAP) return FAR
            var before = NONE
            prev[0] = 0f
            for (k in 0 until n) {
                val c = said[k].toInt()
                prev[k + 1] = prev[k] + gap(c, before)
                before = c
            }
            var beforeWord = NONE
            for (j in 0 until len) {
                val w = codes[from + j].toInt()
                val left = gap(w, beforeWord)
                cur[0] = prev[0] + left
                var least = cur[0]
                before = NONE
                for (k in 0 until n) {
                    val c = said[k].toInt()
                    var v = prev[k] + APART[c * SOUNDS + w]
                    v = minOf(v, prev[k + 1] + left)
                    v = minOf(v, cur[k] + gap(c, before))
                    cur[k + 1] = v
                    if (v < least) least = v
                    before = c
                }
                if (least > most) return FAR
                val t = prev; prev = cur; cur = t
                beforeWord = w
            }
            return if (prev[n] > most) FAR else prev[n]
        }
    }

    companion object {
        /** Further than any two words are compared. */
        const val FAR = Float.POSITIVE_INFINITY
        /** Words with this many sounds more or fewer aren't compared. */
        private const val MAX_LENGTH_GAP = 3

        // Sounds are letters (0..25) and these: sh, ch, j (as in "judge"), th, zh (as in "vision").
        private const val SH = 26
        private const val CH = 27
        private const val J = 28
        private const val TH = 29
        private const val ZH = 30
        private const val SOUNDS = 31
        private const val NONE = -1

        /** Pieces of words where ch is a k, and how far into them it comes ("chemistry", "technology", "psychic"). */
        private val HARD_CH = listOf(
            "chr" to 0, "chl" to 0, "chem" to 0, "chao" to 0, "charac" to 0, "chor" to 0, "chol" to 0, "psych" to 3, "tech" to 2,
            "mechan" to 2, "archi" to 2, "orche" to 2, "echo" to 1, "stomach" to 5, "monarch" to 5,
        )

        private fun of(c: Char) = c - 'a'
        private fun vowel(c: Int) = c == 0 || c == 4 || c == 8 || c == 14 || c == 20 || c == 24
        /** e, i, y: they soften a c or g before them. */
        private fun soft(c: Int) = c == 4 || c == 8 || c == 24

        /** What one sound more or less costs, after the sound [before]: a vowel little, a doubled sound or a vowel's second letter less. */
        private fun gap(c: Int, before: Int): Float = when {
            c == before -> 0.2f
            vowel(c) -> if (before != NONE && vowel(before)) 0.4f else 0.8f
            else -> GAP[c]
        }

        private val GAP = FloatArray(SOUNDS) { 2.4f }.also {
            it[of('h')] = 0.8f; it[of('w')] = 1f; it[of('r')] = 1.4f
            it[of('l')] = 1.6f; it[of('d')] = 1.6f; it[of('t')] = 1.8f; it[of('n')] = 1.8f
        }

        /** What one sound for another costs: [SOUNDS] x [SOUNDS]. */
        private val APART = FloatArray(SOUNDS * SOUNDS) { 3f }.also { t ->
            fun near(cost: Float, vararg group: Int) {
                for (a in group) for (b in group) if (cost < t[a * SOUNDS + b]) t[a * SOUNDS + b] = cost
            }
            val vowels = intArrayOf(0, 4, 8, 14, 20, 24)
            near(0.5f, *vowels)
            for (v in vowels) { near(0.9f, v, of('w')); near(0.9f, v, of('y')) }
            near(0.5f, *vowels)
            near(0.8f, of('s'), of('z'), ZH)
            near(0.8f, SH, CH, J, ZH)
            near(0.8f, of('t'), TH)
            near(1f, of('f'), of('v'))
            near(1f, of('g'), J)
            near(1.2f, of('t'), of('d'))
            near(1.2f, of('k'), of('g'), CH)
            near(1.2f, of('m'), of('n'))
            near(1.2f, of('s'), SH)
            near(1.4f, of('b'), of('p'))
            near(1.4f, of('w'), of('v'))
            for (i in 0 until SOUNDS) t[i * SOUNDS + i] = 0f
        }

        /** Writes how the first [n] letters (0..25) of [w] sound to [out]; returns how many sounds that is. */
        internal fun sounds(w: ByteArray, n: Int, out: ByteArray): Int {
            var m = 0
            fun at(i: Int) = if (i in 0 until n) w[i].toInt() else NONE
            fun isAt(i: Int, s: String): Boolean {
                for (k in s.indices) if (at(i + k) != s[k] - 'a') return false
                return true
            }
            fun say(c: Int) { out[m++] = c.toByte() }
            var i = 0
            // Silent first letters.
            if (isAt(0, "kn") || isAt(0, "gn") || isAt(0, "pn") || isAt(0, "ps") || isAt(0, "wr")) i = 1
            else if (isAt(0, "x")) { say(of('z')); i = 1 }
            while (i < n) {
                val c = at(i)
                val next = at(i + 1)
                // A doubled letter sounds once ("cc" before e or i is two sounds: "accept").
                if (c == next && !(c == of('c') && soft(at(i + 2)))) { i++; continue }
                when (c) {
                    of('c') -> when {
                        next == of('h') -> { say(if (HARD_CH.any { (piece, at) -> isAt(i - at, piece) }) of('k') else CH); i += 2 }
                        next == of('k') -> { say(of('k')); i += 2 }
                        next == of('i') && i > 0 && at(i + 2).let { it == 0 || it == 4 || it == 14 || it == 20 } -> { say(SH); i += 2 }
                        soft(next) -> { say(of('s')); i++ }
                        else -> { say(of('k')); i++ }
                    }
                    of('d') -> if (isAt(i, "dge")) { say(J); i += 2 } else { say(c); i++ }
                    of('g') -> when {
                        next == of('h') -> {
                            // "right", "though": silent; "rough", "laugh", "laughter": f; "ghost": g.
                            if (i == 0) say(c)
                            else if ((isAt(i - 2, "ou") || isAt(i - 2, "au")) && (i + 2 == n || isAt(i - 3, "laugh"))) say(of('f'))
                            i += 2
                        }
                        isAt(i, "gue") && i + 3 == n -> { say(c); i += 3 }
                        next == of('u') && (soft(at(i + 2)) || at(i + 2) == 0) -> { say(c); i += 2 }
                        isAt(i, "gn") && i + 2 == n -> i++
                        soft(next) -> { say(J); i++ }
                        else -> { say(c); i++ }
                    }
                    of('j') -> { say(J); i++ }
                    of('p') -> if (next == of('h')) { say(of('f')); i += 2 } else { say(c); i++ }
                    of('q') -> {
                        say(of('k'))
                        if (isAt(i, "que") && i + 3 == n) i += 3
                        else if (next == of('u')) { say(of('w')); i += 2 } else i++
                    }
                    of('r') -> { say(c); i += if (next == of('h')) 2 else 1 }
                    of('s') -> when {
                        next == of('h') -> { say(SH); i += 2 }
                        isAt(i, "sch") -> { say(c); say(of('k')); i += 3 }
                        next == of('c') && soft(at(i + 2)) -> { say(c); i += 2 }
                        isAt(i, "sion") -> { say(if (i > 0 && at(i - 1) == c) SH else ZH); i += 2 }
                        isAt(i, "stle") || isAt(i, "sten") && i + 4 == n -> { say(c); i += 2 }
                        else -> { say(c); i++ }
                    }
                    of('t') -> when {
                        isAt(i, "tch") -> { say(CH); i += 3 }
                        next == of('h') -> { say(TH); i += 2 }
                        next == of('i') && i > 0 && at(i + 2).let { it == 0 || it == 4 || it == 14 || it == 20 } -> { say(SH); i += 2 }
                        else -> { say(c); i++ }
                    }
                    of('b') -> {
                        // "debt", "subtle", "climb"
                        val silent = isAt(i, "bt") && (i + 2 == n || at(i + 2) == of('l')) || i > 0 && i + 1 == n && at(i - 1) == of('m')
                        if (!silent) say(c)
                        i++
                    }
                    of('n') -> { if (!(i > 0 && i + 1 == n && at(i - 1) == of('m'))) say(c); i++ }
                    of('w') -> { say(c); i += if (next == of('h')) 2 else 1 }
                    of('x') -> { say(of('k')); say(of('s')); i++ }
                    of('z') -> if (next == of('h')) { say(ZH); i += 2 } else { say(c); i++ }
                    // A last e is silent.
                    of('e') -> { if (i + 1 < n || m < 2) say(c); i++ }
                    else -> { say(c); i++ }
                }
            }
            return m
        }
    }
}
