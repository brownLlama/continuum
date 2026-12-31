// Fields that restart the keyboard after every letter (C24 does): the word being typed carries on.
package com.brownllama.continuum

import android.view.inputmethod.EditorInfo

/** Which field this is: its app, id and type. */
internal fun fieldKey(info: EditorInfo) = "${info.packageName}/${info.fieldId}/${info.inputType}"

/** The same field restarted with the cursor where it was: keeps what is being typed and returns true. */
internal fun ContinuumIME.continueAfterRestart(info: EditorInfo, restarting: Boolean): Boolean {
    if (!restarting || fieldKey(info) != currentField) return false
    val at = info.initialSelStart
    if (at < 0 || at != info.initialSelEnd) return false
    // Nothing typed and nothing before the cursor (a chat app sent the message and emptied its field): a new start.
    if (taps.isEmpty() && at == 0) return false
    if (taps.isNotEmpty()) {
        // The word must still end at the cursor; the restart took its composing span away, so it is put back.
        if (wordStart < 0 || at != wordStart + composingText.length) return false
        if (!plainWord) inputConnection()?.setComposingRegion(wordStart, at)
    }
    selStart = at
    selEnd = at
    return true
}
