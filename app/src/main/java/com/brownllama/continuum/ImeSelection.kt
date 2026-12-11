// Cursor mode selection: select a word or everything, stretch it, copy or cut.
package com.brownllama.continuum

import android.os.SystemClock
import android.view.KeyEvent
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection

/** Selecting a word: how many characters each side of the cursor are looked at. */
private const val WORD_SCAN = 60

/** Whether [c] is part of a word for selecting it: letters, digits, apostrophes and hyphens. */
private fun inWord(c: Char) = c.isLetterOrDigit() || c == '\'' || c == '\u2019' || c == '-'

/** A double tap in the cursor mode. */
internal fun ContinuumIME.handleSelectWord(): Boolean {
    if (queryEditor != null) return false
    val ic = editor() ?: return false
    finishComposing()
    lastCommit = null
    lastExpansion = null
    autoSpace = false
    deletedSlots = null
    val span = selectionOf(ic) ?: return false
    val at = span.second
    // Where the cursor was, the word's letters before and after it.
    var before = ic.getTextBeforeCursor(WORD_SCAN, 0)?.toString().orEmpty()
    var back = before.takeLastWhile(::inWord).length
    val ahead = ic.getTextAfterCursor(WORD_SCAN, 0)?.takeWhile(::inWord)?.length ?: 0
    var start = at - back
    var end = at + ahead
    if (back + ahead == 0) {
        // Between words: the one before it.
        val skipped = before.trimEnd { !inWord(it) }
        back = skipped.takeLastWhile(::inWord).length
        if (back == 0) return false
        end = at - (before.length - skipped.length)
        start = end - back
    }
    setBase(ic, start, end)
    selecting = true
    return true
}

/** The selection is [start]..[end] and is the base that stretching starts from. */
private fun ContinuumIME.setBase(ic: InputConnection, start: Int, end: Int) {
    ic.setSelection(start, end)
    selBaseStart = start
    selBaseEnd = end
    selOff = 0
    selStart = start
    selEnd = end
}

/** A triple tap in the cursor mode: selects everything. */
internal fun ContinuumIME.handleSelectAll() {
    if (queryEditor != null) return
    val ic = editor() ?: return
    finishComposing()
    lastCommit = null
    autoSpace = false
    ic.performContextMenuAction(android.R.id.selectAll)
    selecting = true
    selUp = 0
    selDown = 0
    resyncSelection(ic)
}

/** Takes the selection the field says it has as the new base (nothing is stretched yet from it), if it says. */
private fun ContinuumIME.resyncSelection(ic: InputConnection) {
    val ex = ic.getExtractedText(ExtractedTextRequest().apply { hintMaxChars = 2000 }, 0)
    if (ex != null && ex.selectionStart >= 0 && ex.selectionEnd >= 0) {
        val a = ex.startOffset + ex.selectionStart
        val b = ex.startOffset + ex.selectionEnd
        selBaseStart = minOf(a, b)
        selBaseEnd = maxOf(a, b)
        selStart = selBaseStart
        selEnd = selBaseEnd
        selOff = 0
    }
}

/** Sliding sideways while selecting. */
private fun ContinuumIME.stretchSelection(ic: InputConnection, steps: Int) {
    if (selBaseStart < 0 || selBaseEnd < 0) return
    // The selection's start and end with the finger [off] characters from where selecting began.
    fun lo(off: Int) = if (off >= 0) selBaseStart else selBaseStart + off
    fun hi(off: Int) = if (off >= 0) selBaseEnd + off else selBaseEnd
    val off = selOff + steps
    var newLo = lo(off)
    var newHi = hi(off)
    val curLo = lo(selOff)
    val curHi = hi(selOff)
    // Not out of the text: only as many characters as there are past either end of what is selected now.
    if (newHi > curHi) newHi = curHi + (ic.getTextAfterCursor(newHi - curHi, 0)?.length ?: (newHi - curHi))
    if (newLo < curLo) newLo = curLo - (ic.getTextBeforeCursor(curLo - newLo, 0)?.length ?: (curLo - newLo))
    selOff = if (off >= 0) newHi - selBaseEnd else newLo - selBaseStart
    if (newLo == curLo && newHi == curHi) return
    ic.setSelection(newLo, newHi)
    selStart = newLo
    selEnd = newHi
}

/** Sliding sideways in the cursor mode: from the selected word if selecting ([stretchSelection]). */
internal fun ContinuumIME.stretchSelection(steps: Int) {
    val ic = editor() ?: return
    stretchSelection(ic, steps)
}

/** Sliding up or down while selecting. */
internal fun ContinuumIME.stretchLines(ic: InputConnection, lines: Int) {
    if (selStart < 0 || selEnd < 0) return
    val up = lines < 0
    var n = kotlin.math.abs(lines)
    if (!up) {
        val shrink = minOf(n, selUp)
        if (shrink > 0) { shiftArrows(ic, focusAtStart = true, key = KeyEvent.KEYCODE_DPAD_DOWN, times = shrink); selUp -= shrink; n -= shrink }
        if (n > 0) { shiftArrows(ic, focusAtStart = false, key = KeyEvent.KEYCODE_DPAD_DOWN, times = n); selDown += n }
    } else {
        val shrink = minOf(n, selDown)
        if (shrink > 0) { shiftArrows(ic, focusAtStart = false, key = KeyEvent.KEYCODE_DPAD_UP, times = shrink); selDown -= shrink; n -= shrink }
        if (n > 0) { shiftArrows(ic, focusAtStart = true, key = KeyEvent.KEYCODE_DPAD_UP, times = n); selUp += n }
    }
    resyncSelection(ic)
}

/** Presses shift+[key] [times] times, moving the selection's start if [focusAtStart], else its end. */
private fun ContinuumIME.shiftArrows(ic: InputConnection, focusAtStart: Boolean, key: Int, times: Int) {
    val lo = minOf(selStart, selEnd)
    val hi = maxOf(selStart, selEnd)
    if (focusAtStart) ic.setSelection(hi, lo) else ic.setSelection(lo, hi)
    val up = key == KeyEvent.KEYCODE_DPAD_UP
    val meta = KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON
    var now = SystemClock.uptimeMillis()
    ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SHIFT_LEFT, 0, meta))
    repeat(times) {
        // Not out of the text: an arrow key at its first or last line can leave the field for another one.
        val room = if (up) ic.getTextBeforeCursor(1, 0) else ic.getTextAfterCursor(1, 0)
        if (room.isNullOrEmpty()) return@repeat
        now = SystemClock.uptimeMillis()
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, key, 0, meta))
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, key, 0, meta))
    }
    now = SystemClock.uptimeMillis()
    ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_SHIFT_LEFT, 0, meta))
}

/** Copy or cut: the selected text goes to the clipboard (not from a password or private field), and the selecting ends. */
internal fun ContinuumIME.handleSelectionAction(cut: Boolean) {
    val ic = editor() ?: return
    if (!privateField) {
        val text = ic.getSelectedText(0)
        if (!text.isNullOrEmpty()) {
            getSystemService(android.content.ClipboardManager::class.java)
                ?.setPrimaryClip(android.content.ClipData.newPlainText(null, text))
            if (cut) ic.commitText("", 1)
        }
    }
    handleSelectionEnd(collapse = !cut)
}

/** Selecting is over; the selection is dropped, the cursor at its end, if [collapse]. */
internal fun ContinuumIME.handleSelectionEnd(collapse: Boolean) {
    val wasSelecting = selecting
    selecting = false
    if (collapse && wasSelecting) {
        val ic = editor() ?: return
        val end = maxOf(selStart, selEnd)
        if (end >= 0) {
            ic.setSelection(end, end)
            selStart = end
            selEnd = end
        }
    }
    selBaseStart = -1
    selBaseEnd = -1
    selOff = 0
    selUp = 0
    selDown = 0
}
