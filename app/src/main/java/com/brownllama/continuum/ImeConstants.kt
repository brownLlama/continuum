// Times, limits and tables used by the keyboard service's files.
package com.brownllama.continuum

import android.content.ClipDescription
import android.text.InputType

/** ClipDescription.EXTRA_IS_SENSITIVE (Android 13); the same key works as a plain extra before it. */
internal const val EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"
internal const val VISIBLE_SLOTS = 3
/** The middle slot holds the word space will commit. */
internal const val DEFAULT_SLOT = 1
internal const val MAX_SUGGESTIONS = 12
/** Four rows of the emoji panel's "frequently used" section. */
internal const val FREQUENT_EMOJI = 32
/** Two shift taps within this time turn on caps lock. */
internal const val DOUBLE_TAP_MS = 350L
/** Full-mode autocorrect keeps a real typed word unless a correction scores this much better (log). */
internal const val KEEP_REAL_WORD_MARGIN = 4f
/**
 * ...and a word it doesn't know, unless a correction scores as well (log), less this for how far off the taps were
 * ([com.brownllama.continuum.prediction.DecodeResult.sloppiness]): a name typed with care isn't swapped for a word unlike it.
 */
internal const val UNKNOWN_WORD_SLACK = 40f
/** A word one letter longer than the taps is committed only if it beats the best word of their length by this (log). */
internal const val FINISH_MARGIN = 0f
/** ...and the taps themselves, if they are no word, by this; if they are one, by [KEEP_REAL_WORD_MARGIN]. */
internal const val FINISH_UNKNOWN_MARGIN = -2f
/** ...and only for words of this many taps or more ("becaus", not "th"). */
internal const val FINISH_MIN_TAPS = 3
/**
 * The word before is rewritten once the next is known only if another reading fits this much better (log). In mini mode the
 * word was the keyboard's own guess, so less is asked for than against letters tapped one by one.
 */
internal const val AFTER_FIX_MARGIN = 5f
internal const val AFTER_FIX_MARGIN_MINI = 1f
/** Mini mode: the two words before are rewritten together only if another reading of both fits this much better (log). */
internal const val AFTER_FIX_MARGIN_TWO = 1f
/** A space tapped this close under the letters (in rows) may have been meant for a letter ("nu ber" for "number"). */
internal const val SPACE_SLIP_BAND = 0.4f
/** Two pieces are joined into one word only if it reads this much better than the two (log), and has this many letters. */
internal const val JOIN_MARGIN = 3f
internal const val JOIN_MIN_LETTERS = 3
/**
 * Going on with a word already in the field ([continuing]): a word that goes on from it is taken unless the letters as
 * tapped score this much better (log); and new letters are read as a word of their own from this many on.
 */
internal const val STEM_MARGIN = 5f
internal const val STEM_JOIN_TAPS = 3
/** Marks the bar's undo of a fix made after the fact ("↶ us"). */
internal const val UNDO_MARK = "↶ "
internal const val STALE_UPDATE_MS = 300L
/** How long the cursor must rest before the bar's predictions are redone for its new place. */
internal const val FOLLOW_CURSOR_MS = 150L
internal const val HOUR_MS = 60L * 60 * 1000
/** A newly learned word is saved this long after the last one, so typing a few new words is one write. */
internal const val SAVE_DELAY_MS = 3_000L
/** Everything learned is saved once typing has stopped this long (and when the keyboard closes). */
internal const val SAVE_IDLE_MS = 30_000L


/** How much of a field's text, before the cursor, counts as the conversation when the keyboard opens for it. */
internal const val FIELD_TEXT_CHARS = 1_000
/** GIF search: how long typing must pause before the results update. */
internal const val LIVE_SEARCH_MS = 600L
/** Punctuation that sticks to the previous word, taking the space before it. */
internal const val ATTACHING_PUNCTUATION = ".,!?;:"
internal const val SENTENCE_END = ".!?"
/** After these (or a letter or digit) a word picked from the bar needs a space first ([needsSpace]). */
internal const val SPACE_AFTER = "$ATTACHING_PUNCTUATION)]}…"
/** German and English together: how much text before the cursor tells the language, and how likely a new text is in the main one. */
internal const val LANGUAGE_WINDOW = 240
internal const val MAIN_LANGUAGE_SHARE = 0.8f
/** The most the language last typed in an app says about the next text there. */
internal const val APP_LANGUAGE_SHARE = 0.9f
/** Words a word waits before the next-word network learns it ([teachNet]): one taken back by then is never learned. */
internal const val NET_LESSON_DELAY = 3
/** Words the next-word network learns between saves of what it learned (it saves when the field is left, too). */
internal const val NET_SAVE_EVERY = 100
/** The words whose language is remembered, to take back what they taught ([ContinuumIME.userOf]). */
internal const val LEARNED_IN_WORDS = 64
/** Characters that join two parts into one word ("zazzy's", "self-aware"). */
internal const val JOINERS = "'’-"
/** Number spellings offered next to a word ("someone" → "some1"). */
internal val TEXT_SPEAK = mapOf(
    "someone" to "some1", "anyone" to "any1", "everyone" to "every1", "noone" to "no1",
    "today" to "2day", "tonight" to "2nite", "tomorrow" to "2moro", "before" to "b4",
    "forever" to "4ever", "great" to "gr8", "later" to "l8r", "wait" to "w8", "mate" to "m8",
)
/** Typed from a longer hold on a, o, u or s; they join the word around them (see onText). */
internal const val GERMAN_LETTERS = "äöüÄÖÜß"
/** Shown after a double-space period, "." (last, nearest the right thumb) highlighted; all six fit, no scrolling. */
internal val PUNCTUATION_BAR = listOf("/", ":", "!", "?", ",", ".")
/** The empty bar in a web address field (a browser's address bar), the most used in the middle. */
internal val URL_BAR = listOf("https://", ".com", "www.", ".de", ".org", ".net", ".io", "@gmail.com")
/** The empty bar in an email address field. */
internal val EMAIL_BAR = listOf(".com", "@gmail.com", "@outlook.com", "@icloud.com", "@yahoo.com", "@gmx.de", "@web.de", ".de")

internal val PASSWORD_VARIATIONS = setOf(
    InputType.TYPE_TEXT_VARIATION_PASSWORD,
    InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
    InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
)
internal val EMAIL_VARIATIONS = setOf(
    InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
    InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
)
internal val ADDRESS_VARIATIONS = setOf(
    InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
    InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
    InputType.TYPE_TEXT_VARIATION_URI,
)
