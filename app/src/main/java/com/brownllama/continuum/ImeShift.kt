// Shift, auto-capitals and reading the text around the cursor.
package com.brownllama.continuum

import android.view.inputmethod.InputConnection
import com.brownllama.continuum.keyboard.KeyboardView.Shift
import com.brownllama.continuum.prediction.Mode
import com.brownllama.continuum.prediction.Tap

/** Sets shift to [s], and the keys show it. */
internal fun ContinuumIME.setShift(s: Shift) {
    shift = s
    view?.shift = s
}

/** Capitalise at the start of a field and after sentence-ending punctuation. */
internal fun ContinuumIME.updateAutoShift(): Unit = traced("autoShift") {
    if (shift == Shift.LOCK) return
    if (!autoCaps || !capsAllowed || taps.isNotEmpty()) {
        if (taps.isEmpty() && shift == Shift.ON && !autoCaps) setShift(Shift.OFF)
        return
    }
    val ic = editor() ?: return
    setShift(if (atSentenceStart(ic)) Shift.ON else Shift.OFF)
}

/** The ordinal ending for the number right before the cursor ("1" → "st", "12" → "th"), or null. */
internal fun ContinuumIME.ordinalAfterCursor(): String? {
    if (!language.english) return null
    val before = editor()?.getTextBeforeCursor(8, 0)?.toString() ?: return null
    val digits = before.takeLastWhile { it.isDigit() }
    if (digits.isEmpty()) return null
    val n = digits.takeLast(2).toInt()
    return when {
        n % 100 in 11..13 -> "th"
        n % 10 == 1 -> "st"
        n % 10 == 2 -> "nd"
        n % 10 == 3 -> "rd"
        else -> "th"
    }
}

/** Swipe-deleting a finished word. */
internal fun ContinuumIME.alternativesFor(word: String): List<String>? {
    val d = decoder ?: return null
    val letters = word.lowercase().filter { it in 'a'..'z' }
    if (letters.isEmpty() || letters.length > 20 || word.any { !it.isLetter() && it !in JOINERS }) return null
    val synthetic = letters.map { c ->
        val i = c - 'a'
        if (mode == Mode.MINI) Tap(layout.miniSlot[i].toFloat(), layout.rowOf[i].toFloat()) else Tap(layout.fullX[i], layout.fullY[i])
    }
    val r = d.decode(synthetic, mode, layout, null, adapt = false)
    val cap = word.first().isUpperCase()
    val alts = (r.words + r.corrections + r.completions).sortedByDescending { it.score }
        .map { c -> plainCase(c.display).let { w -> if (cap) w.replaceFirstChar { it.uppercaseChar() } else w } }
    return (listOf(word) + alts).distinct()
}

/** The cursor, or the place [back] characters before it, is at the start of the field, a line, or a sentence ("Done. |"). */
internal fun ContinuumIME.atSentenceStart(ic: InputConnection? = editor(), back: Int = 0): Boolean {
    val read = if (back == 0 && freshBefore != null) textBefore(3) else ic?.getTextBeforeCursor(3 + back, 0)
    val before = read?.toString()?.dropLast(back) ?: return false
    val trimmed = before.trimEnd(' ')
    return trimmed.isEmpty() && before.length < 3 ||
        trimmed.isNotEmpty() && trimmed.last() in SENTENCE_END && before.endsWith(" ") ||
        before.endsWith("\n")
}
