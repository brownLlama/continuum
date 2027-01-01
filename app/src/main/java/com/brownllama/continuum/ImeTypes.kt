// The small records the keyboard service keeps: the last commit, glue, shortcut expansion and so on.
package com.brownllama.continuum

import com.brownllama.continuum.keyboard.KeyLayout
import com.brownllama.continuum.prediction.DecodeResult
import com.brownllama.continuum.prediction.Mode
import com.brownllama.continuum.prediction.Tap
import com.brownllama.continuum.prediction.TouchModel
import com.brownllama.continuum.stats.TypingStats

/** The last committed word's taps, for [touch] once it's clear the word was kept; [hold] is how the phone was held. */
internal class PendingTouch(
    val layout: KeyLayout, val mode: Mode, val taps: List<Tap>, val key: String, val fixed: List<Pair<Tap, Char>>,
    val hold: TouchModel.Hold = TouchModel.Hold.BOTH,
)

/** The last committed word, for [stats] once it's clear it was kept ([flushTouch]) or taken back. */
internal class PendingWord(val mode: Mode, val outcome: TypingStats.Outcome, val split: Boolean)

/** The last word committed by space/suggestion, so backspace can reopen it for correction. */
internal class LastCommit(
    val text: String, val spaced: Boolean, val taps: List<Tap>, val mode: Mode, val prevBefore: String?,
    val learned: String, val glue: Glue?, val sentenceStart: Boolean,
    /** The word before [prevBefore] (see [ContinuumIME.prevWord2]). */
    val prev2Before: String? = null,
    /** Picked from the bar, not typed: not read again once the next word is known ([ContinuumIME.fixBefore]). */
    val picked: Boolean = false,
    /** The space tapped after it when that landed right under the letters: it may have been meant for one. */
    val spaceTap: Tap? = null,
    /** The word typed right before it, as committed, while the two may still be read again together ([ContinuumIME.fixBefore]). */
    var earlier: LastCommit? = null,
    /** The letters it went on from ([ContinuumIME.wordStem]). */
    val stem: String? = null,
    /** What decoding its taps gave as it was typed, after [prevBefore] and [prev2Before], for reading it again. */
    val typed: DecodeResult? = null,
)

/** A word that ended in an apostrophe or hyphen right before the cursor ("zazzy'"). */
internal class Glue(
    val prefix: String, val prevBefore: String?, val sentenceStart: Boolean, val learnedKey: String?,
    /** The word before [prevBefore] (see [ContinuumIME.prevWord2]). */
    val prev2Before: String? = null,
) {
    var absorbed = false
}

/** The shortcut just expanded: [typed] ("##e") became [text]; a backspace right after undoes it. */
internal class Expansion(val typed: String, val text: String)

/** The app field's settings, put back when the search closes. */
internal class FieldState(
    val predict: Boolean, val capsAllowed: Boolean, val learning: Boolean, val prevWord: String?, val textReadable: Boolean?,
)
