// Fields that drop the composing word (some banking apps): the word is shown as plain text and swapped by hand.
package com.brownllama.continuum

import android.view.inputmethod.InputConnection

/** Shows [text] as the word being typed, in place of what it showed before. */
internal fun ContinuumIME.showWord(ic: InputConnection, text: String) {
    if (plainWord) replacePlain(ic, text) else ic.setComposingText(text, 1)
}

/** Puts [text] (the word and maybe a space) in the field for good, in place of the word being typed. */
internal fun ContinuumIME.commitShownWord(ic: InputConnection, text: String) {
    if (plainWord) replacePlain(ic, text) else ic.commitText(text, 1)
    plainWord = false
}

/** Changes the plain word before the cursor into [text], touching only the letters that differ. */
private fun ContinuumIME.replacePlain(ic: InputConnection, text: String) {
    val old = composingText
    val same = old.commonPrefixWith(text).length
    ic.beginBatchEdit()
    // If the field did keep a composing span after all, commitText would replace it: drop it first.
    ic.finishComposingText()
    if (old.length > same) ic.deleteSurroundingText(old.length - same, 0)
    if (text.length > same) ic.commitText(text.substring(same), 1)
    ic.endBatchEdit()
}

/** The word shown is still right before the cursor, with nothing selected (by position, as some apps can't be read). */
internal fun ContinuumIME.wordBeforeCursor(selStart: Int, selEnd: Int): Boolean =
    selStart == selEnd && composingText.isNotEmpty() && (
        wordStart >= 0 && selEnd == wordStart + composingText.length ||
            editor()?.getTextBeforeCursor(composingText.length, 0)?.toString() == composingText
        )
