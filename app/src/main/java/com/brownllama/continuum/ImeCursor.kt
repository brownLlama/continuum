// Cursor mode: moving the cursor by characters and lines.
package com.brownllama.continuum

import android.os.SystemClock
import android.view.KeyEvent
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection

/** The selection as (start, end), start <= end; null if unknown. */
internal fun ContinuumIME.selectionOf(ic: InputConnection): Pair<Int, Int>? {
    // Prefer what the app last told us: no round trip.
    if (selStart >= 0 && selEnd >= 0) return minOf(selStart, selEnd) to maxOf(selStart, selEnd)
    val ex = ic.getExtractedText(ExtractedTextRequest().apply { hintMaxChars = 2000 }, 0)
    if (ex != null && ex.selectionStart >= 0 && ex.selectionEnd >= 0) {
        val a = ex.startOffset + ex.selectionStart
        val b = ex.startOffset + ex.selectionEnd
        return minOf(a, b) to maxOf(a, b)
    }
    return if (selStart >= 0 && selEnd >= 0) minOf(selStart, selEnd) to maxOf(selStart, selEnd) else null
}

/** Moves the cursor [steps] characters, or stretches the selection. */
internal fun ContinuumIME.handleCursorMove(steps: Int) {
    if (queryEditor != null || steps == 0) return
    val ic = editor() ?: return
    finishComposing()
    lastCommit = null
    lastExpansion = null
    autoSpace = false
    deletedSlots = null
    if (selecting) return stretchSelection(steps)
    val left = steps < 0
    val n = kotlin.math.abs(steps)
    val span = selectionOf(ic)
    if (span != null && span.first != span.second) {
        val (s, e) = span
        val room = if (left) e - s else ic.getTextAfterCursor(n, 0)?.length ?: n
        val to = if (left) e - minOf(n, room) else e + minOf(n, room)
        ic.setSelection(s, to)
        selStart = s
        selEnd = to
        return
    }
    if (span != null) {
        // Just a cursor, and we know where: put it there, so it never leaves the text.
        val room = if (left) span.first else ic.getTextAfterCursor(n, 0)?.length ?: n
        val to = if (left) span.first - minOf(n, room) else span.first + minOf(n, room)
        ic.setSelection(to, to)
        // Counted at once, not when the app says so: the next move of a fast drag starts from here.
        selStart = to
        selEnd = to
        return
    }
    // The app doesn't say where the cursor is: arrow keys, with shift held if text is selected.
    val selected = ic.getSelectedText(0)?.length ?: 0
    val room = if (left) (ic.getTextBeforeCursor(n, 0)?.length ?: n) + selected else ic.getTextAfterCursor(n, 0)?.length ?: n
    val key = if (left) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
    val meta = if (selected > 0) KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON else 0
    val now = SystemClock.uptimeMillis()
    repeat(minOf(n, room)) {
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, key, 0, meta))
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, key, 0, meta))
    }
}

/** Moves the cursor [lines] lines, never out of the text. */
internal fun ContinuumIME.handleCursorLines(lines: Int) {
    if (queryEditor != null || lines == 0) return
    val ic = editor() ?: return
    finishComposing()
    lastCommit = null
    lastExpansion = null
    autoSpace = false
    deletedSlots = null
    if (selecting) return stretchLines(ic, lines)
    val up = lines < 0
    val key = if (up) KeyEvent.KEYCODE_DPAD_UP else KeyEvent.KEYCODE_DPAD_DOWN
    repeat(kotlin.math.abs(lines)) {
        val room = if (up) ic.getTextBeforeCursor(1, 0) else ic.getTextAfterCursor(1, 0)
        if (room.isNullOrEmpty()) return@repeat
        val now = SystemClock.uptimeMillis()
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, key, 0))
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, key, 0))
    }
}
