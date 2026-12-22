package com.brownllama.continuum.prediction

/** Works out the previous word from the text before the cursor. */
object TextContext {
    /** How many characters before the cursor are looked at: room for a long word and what follows it. */
    const val WINDOW = 48

    /** The key of the word the next word follows, or null if it starts afresh. */
    fun previousWord(before: CharSequence): String? = word(before, before.length).key

    /** The previous word ([previousWord]) and the one before it. */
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

    /** The keys of the plain words in [before], first to last; [whole] if it is the text from its very start. */
    fun words(before: CharSequence, whole: Boolean): List<String> {
        val out = ArrayList<String>()
        var from = before.length
        while (from > 0) {
            val w = word(before, from)
            // A word at the very start may be the end of a longer one.
            if (w.key != null && (whole || w.start > 0)) out += w.key
            from = if (w.start == w.end) w.start - 1 else w.start
        }
        return out.asReversed()
    }

    /** The keys of the words of the sentence the cursor is in, first to last (none if it can't be told where it starts). */
    fun sentence(before: CharSequence, whole: Boolean): List<String> {
        var start = before.length
        while (start > 0 && before[start - 1] !in SENTENCE_BREAKS) start--
        // The window cut the sentence off: its first words are missing, and the rest may still say a lot.
        val begins = start > 0 || whole
        return words(before.subSequence(start, before.length), whole = begins).takeIf { begins || it.size >= 2 }.orEmpty()
    }

    /** The word that ends at or before [from] ([key] null if there is none, or it isn't plain), and where it is. */
    private class Found(val key: String?, val start: Int, val end: Int)

    /** Finds the word that ends at or before [from] in [before]. */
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

    /** Letters, digits and the joiners inside a word (' ’ -). */
    private fun isWordChar(c: Char) = c.isLetterOrDigit() || c in JOINERS

    /** Spaces and the punctuation that doesn't end a sentence (, ; : quotes, brackets). */
    private fun isBetweenWords(c: Char) = c == ' ' || c == '\t' || c in SOFT_PUNCTUATION

    /** Characters that are part of a word ("don't", "self-aware"). */
    private const val JOINERS = "'’-"
    /** German letters count as the letters they are typed with ([Dictionary.keyOf]). */
    private const val GERMAN_LETTERS = "äöüÄÖÜß"
    /** Punctuation that doesn't end the sentence. */
    private const val SOFT_PUNCTUATION = ",;:\"“”„()[]{}"
}
