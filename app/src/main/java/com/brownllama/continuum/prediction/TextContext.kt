package com.brownllama.continuum.prediction

/**
 * Works out the previous word from the text before the cursor, so predictions and the decoder go
 * by what is actually there (after the cursor was moved, a word deleted, or in a field that
 * already had text) rather than by what was typed last.
 */
object TextContext {
    /** How many characters before the cursor are looked at: room for a long word and what follows it. */
    const val WINDOW = 48

    /**
     * The key of the word the next word follows, or null if it starts afresh: at the start of the
     * text or a line, after a sentence end, or after something that isn't a plain word (a number,
     * an emoji, a word with letters outside a-z and the German ä ö ü ß, which has no usable key).
     *
     * Spaces, commas, brackets, quotes and dashes between the two words are looked past:
     * in "hello, (wor" the word before "wor" is still "hello".
     */
    fun previousWord(before: CharSequence): String? = word(before, before.length).key

    /**
     * The previous word ([previousWord]) and the one before it: [UserModel.START] when the previous
     * word begins the sentence, null when that can't be told (a number or emoji before it, or
     * text cut off by [WINDOW]).
     */
    fun previousWords(before: CharSequence): Pair<String?, String?> {
        val last = word(before, before.length)
        val prev = last.key ?: return null to null
        val second = word(before, last.start)
        val prev2 = when {
            // A word at the very start of a full window may be the end of a longer one.
            second.key != null -> second.key.takeUnless { second.start == 0 && before.length >= WINDOW }
            // Nothing word-like before it: the sentence (or the whole text) starts with it.
            second.start == second.end && second.end == 0 -> if (before.length < WINDOW) UserModel.START else null
            second.start == second.end && before[second.end - 1] in SENTENCE_BREAKS -> UserModel.START
            else -> null
        }
        return prev to prev2
    }

    /** The word that ends at or before [from] ([key] null if there is none, or it isn't plain), and where it is. */
    private class Found(val key: String?, val start: Int, val end: Int)

    private fun word(before: CharSequence, from: Int): Found {
        var end = from
        while (true) {
            while (end > 0 && isBetweenWords(before[end - 1])) end--
            var start = end
            while (start > 0 && isWordChar(before[start - 1])) start--
            // Nothing word-like here: the start of the text, ".", "!", "?", a line break, an emoji…
            if (start == end) return Found(null, start, end)
            val token = before.subSequence(start, end)
            if (token.any { it.isLetterOrDigit() }) {
                val plain = token.all { it in 'a'..'z' || it in 'A'..'Z' || it in GERMAN_LETTERS || it in JOINERS }
                return Found(if (plain) Dictionary.keyOf(token.toString()) else null, start, end)
            }
            // A dash or quote standing on its own ("word - next"): look past it.
            end = start
        }
    }

    /** What ends a sentence before a word, so that word starts one. */
    private const val SENTENCE_BREAKS = ".!?\n"

    private fun isWordChar(c: Char) = c.isLetterOrDigit() || c in JOINERS

    private fun isBetweenWords(c: Char) = c == ' ' || c == '\t' || c in SOFT_PUNCTUATION

    /** Characters that are part of a word ("don't", "self-aware"). */
    private const val JOINERS = "'’-"
    /** German letters count as the letters they are typed with ([Dictionary.keyOf]). */
    private const val GERMAN_LETTERS = "äöüÄÖÜß"
    /** Punctuation that doesn't end the sentence. */
    private const val SOFT_PUNCTUATION = ",;:\"“”„()[]{}"
}
