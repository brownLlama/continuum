// Going on with a word already in the field ("wonder|" + "ful"): its letters are read with the new ones, and stay as they are.
package com.brownllama.continuum

import com.brownllama.continuum.prediction.Candidate
import com.brownllama.continuum.prediction.DecodeResult
import com.brownllama.continuum.prediction.Dictionary
import com.brownllama.continuum.prediction.Mode
import com.brownllama.continuum.prediction.Tap
import com.brownllama.continuum.prediction.TextContext
import com.brownllama.continuum.prediction.WordDecoder

/** Marks that belong to a word: letters after one are not a word of their own ("don't|"). */
private const val APOSTROPHES = "'’"

/** The letters right before the cursor that a letter typed now goes on with, or null if it starts a word of its own. */
internal fun ContinuumIME.wordToContinue(): String? = traced("wordToContinue") {
    val ic = editor() ?: return null
    val before = ic.getTextBeforeCursor(TextContext.WINDOW, 0) ?: return null
    val stem = before.takeLastWhile { it in 'a'..'z' || it in 'A'..'Z' || it in GERMAN_LETTERS }.toString()
    if (stem.isEmpty()) return null
    val ahead = before.getOrNull(before.length - stem.length - 1)
    // Part of something else: a word longer than the window, "16th", "don't", or letters the keyboard has no taps for ("café").
    if (ahead == null && before.length >= TextContext.WINDOW) return null
    if (ahead != null && (ahead.isLetterOrDigit() || ahead in APOSTROPHES || ahead.category == CharCategory.NON_SPACING_MARK)) return null
    // Selected text is typed over, and inside a word the letters after the cursor would have to fit too.
    if (!ic.getSelectedText(0).isNullOrEmpty()) return null
    if (ic.getTextAfterCursor(1, 0)?.firstOrNull()?.isLetter() == true) return null
    return stem
}

/** [stem]'s letters as taps, each exactly on its key. */
internal fun ContinuumIME.stemTaps(stem: String): List<Tap> = stem.flatMap { ch ->
    Dictionary.keyOf(ch.toString()).orEmpty().map {
        val c = it - 'a'
        val x = if (mode == Mode.MINI) layout.miniSlot[c].toFloat() else layout.fullX[c]
        val y = if (mode == Mode.MINI) layout.rowOf[c].toFloat() else layout.fullY[c]
        Tap(x, y, exact = c, upper = ch.isUpperCase())
    }
}

/** [word] with the letters that were there before ([ContinuumIME.wordStem]) written as they were. */
internal fun ContinuumIME.keepStem(word: String): String {
    val stem = wordStem ?: return word
    return if (word.startsWith(stem, ignoreCase = true)) stem + word.substring(stem.length) else word
}

/**
 * [r], read from all the taps, with only the words that go on from [stem]. If none does, the new letters are read as a word
 * of their own joined to it, as German does ("Garten" + "zaun").
 */
internal fun ContinuumIME.continuing(d: WordDecoder, r: DecodeResult, stem: String): DecodeResult {
    fun goesOn(c: Candidate) = c.display.startsWith(stem, ignoreCase = true)
    val least = r.literalScore - STEM_MARGIN
    val whole = r.words.filter { goesOn(it) && it.score >= least }
    val key = Dictionary.keyOf(stem).orEmpty()
    val own = taps.drop(key.length)
    val words = if (whole.isNotEmpty() || own.size < STEM_JOIN_TAPS) whole else {
        d.decode(own, tapMode, layout, null, splits = false).words.filter { ' ' !in it.display }.map {
            Candidate(key + it.key, stem + it.display.lowercase(), it.score, tentative = it.tentative, language = it.language)
        }
    }
    return DecodeResult(words, r.completions.filter(::goesOn), r.literal, r.literalIsWord, r.literalScore, emptyList())
}
