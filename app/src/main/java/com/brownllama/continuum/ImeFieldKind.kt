// What kind of field has focus: password, number, private, and its enter action.
package com.brownllama.continuum

import android.text.InputType
import android.view.accessibility.AccessibilityManager
import android.view.inputmethod.EditorInfo

/** A password field (text or numeric). */
internal fun ContinuumIME.isPassword(info: EditorInfo): Boolean {
    val cls = info.inputType and InputType.TYPE_MASK_CLASS
    val variation = info.inputType and InputType.TYPE_MASK_VARIATION
    return cls == InputType.TYPE_CLASS_TEXT && variation in PASSWORD_VARIATIONS ||
        cls == InputType.TYPE_CLASS_NUMBER && variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
}

/** A number, phone number or date field. */
internal fun ContinuumIME.isNumeric(info: EditorInfo): Boolean {
    val cls = info.inputType and InputType.TYPE_MASK_CLASS
    return cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE || cls == InputType.TYPE_CLASS_DATETIME
}

/** A field whose content is private: a password, a number (codes, card numbers) or an incognito field. */
internal fun ContinuumIME.isPrivate(info: EditorInfo): Boolean =
    isPassword(info) || isNumeric(info) || (info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0

/** Whether a screen reader (TalkBack) is exploring the screen by touch. */
internal fun ContinuumIME.touchExploring(): Boolean =
    getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true

/** The field's enter action (drawn on the enter key and run by [onEnter]), or NONE for a newline. */
internal fun ContinuumIME.enterAction(info: EditorInfo): Int {
    if (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) return EditorInfo.IME_ACTION_NONE
    if (info.inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0) return EditorInfo.IME_ACTION_NONE
    return info.imeOptions and EditorInfo.IME_MASK_ACTION
}
