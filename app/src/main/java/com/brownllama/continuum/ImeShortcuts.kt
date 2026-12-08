// Text shortcuts: "##" then a key types the text saved for it.
package com.brownllama.continuum

import android.view.inputmethod.InputConnection
import com.brownllama.continuum.keyboard.KeyboardView.Shift

/** "##" right before the cursor and a shortcut saved for [key] (a letter or digit, either case). */
internal fun ContinuumIME.expandShortcut(key: Char): Boolean {
    if (!predict || key !in Prefs.SHORTCUT_KEYS) return false
    val text = prefs.getString(Prefs.shortcut(key), null)
    if (text.isNullOrEmpty()) return false
    val ic = editor() ?: return false
    val trigger = Prefs.SHORTCUT_TRIGGER
    if (ic.getTextBeforeCursor(trigger.length, 0)?.toString() != trigger) return false
    ic.beginBatchEdit()
    ic.deleteSurroundingText(trigger.length, 0)
    ic.commitText(text, 1)
    ic.endBatchEdit()
    lastExpansion = Expansion(trigger + key, text)
    lastCommit = null
    pendingGlue = null
    deletedSlots = null
    autoSpace = false
    if (shift == Shift.ON) setShift(Shift.OFF)
    updateAutoShift()
    showPredictions()
    return true
}

/** Backspace right after [expandShortcut]: puts back the "##e" that was typed. */
internal fun ContinuumIME.undoExpansion(ic: InputConnection): Boolean {
    val last = lastExpansion ?: return false
    lastExpansion = null
    if (ic.getTextBeforeCursor(last.text.length, 0)?.toString() != last.text) return false
    ic.beginBatchEdit()
    ic.deleteSurroundingText(last.text.length, 0)
    ic.commitText(last.typed, 1)
    ic.endBatchEdit()
    updateAutoShift()
    showPredictions()
    return true
}
