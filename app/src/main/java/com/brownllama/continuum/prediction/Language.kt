package com.brownllama.continuum.prediction

import java.util.Locale

/** A language the keyboard types in. */
enum class Language(
    /** The saved setting ([Prefs.LANGUAGE]). */
    val code: String,
    /** How the language is named, in its own words. */
    val label: String,
    val wordsAsset: String,
    val nextAsset: String,
    /** The next-word model after two words ([TripleModel]). */
    val triplesAsset: String,
    /** Lists of common misspellings (English only so far) and of emoji for words. */
    val misspellingsAsset: String?,
    val emojiAsset: String?,
    /** The next-word network ([NextWordNet]). */
    val netAsset: String,
    /** The file the user's learned words of this language are kept in. */
    val userFile: String,
    /** English things: contractions ("don't" for "dont"). */
    val english: Boolean,
    /** What the bar offers at the start of a sentence and after a word, when nothing better is known. */
    val startWords: List<String>,
    val followWords: List<String>,
) {
    EN(
        "en", "English", "words.txt", "next_words.tsv", "next_words3.tsv", "misspellings.txt", "emoji_keywords.tsv", "next_net.bin", "user_model.tsv",
        english = true, startWords = listOf("I", "The", "In", "It", "What"), followWords = listOf("the", "to", "and", "a", "is"),
    ),
    DE(
        "de", "Deutsch", "words_de.txt", "next_words_de.tsv", "next_words3_de.tsv", null, "emoji_keywords_de.tsv", "next_net_de.bin", "user_model_de.tsv",
        english = false, startWords = listOf("ich", "das", "die", "der", "und"), followWords = listOf("die", "der", "und", "ich", "das"),
    );

    /**
     * [text] as it is written when shift wasn't pressed: lowercase but for "I", words with a capital inside, and in German
     * the words the list writes with one (nouns, names).
     */
    fun plain(text: String): String = text.split(' ')
        .joinToString(" ") { w ->
            val keep = w.drop(1).any { it.isUpperCase() } || !english && w.firstOrNull()?.isUpperCase() == true
            if (keep) w else w.lowercase(Locale.ROOT)
        }
        .let { if (english) it.replace(LONE_I, "I") else it }

    /** The file what the next-word network learned from the user is kept in ([NextWordNet.writeMine]). */
    val mineFile: String get() = "personal_$netAsset"

    /** The language a swipe switches to. */
    val other: Language get() = entries[(ordinal + 1) % entries.size]

    companion object {
        /** An "i" on its own. */
        private val LONE_I = Regex("(?<!\\p{L})i(?!\\p{L})")

        /** The language saved as [code], English if none. */
        fun named(code: String?): Language = entries.firstOrNull { it.code == code } ?: EN
    }
}
