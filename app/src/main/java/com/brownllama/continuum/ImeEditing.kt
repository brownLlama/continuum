// What the keys do to the text: typing, backspace, space, enter and suggestions.
package com.brownllama.continuum

import android.os.SystemClock
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.widget.Toast
import androidx.core.content.edit
import com.brownllama.continuum.keyboard.KeyLayout
import com.brownllama.continuum.keyboard.KeyboardView.Shift
import com.brownllama.continuum.prediction.Dictionary
import com.brownllama.continuum.prediction.Language
import com.brownllama.continuum.prediction.Mode
import com.brownllama.continuum.prediction.Tap
import com.brownllama.continuum.stats.TypingStats

/** A tap on the letters: joins the word being typed (or expands a text shortcut). */
internal fun ContinuumIME.handleLetterTap(tap: Tap): Unit = traced("tap") {
    val upper = shift != Shift.OFF
    val t = tap.copy(upper = upper)
    lastExpansion = null
    if (taps.isEmpty() && expandShortcut('a' + nearestLetter(t))) return
    if (!predict) {
        val code = nearestLetter(t)
        val ch = ('a' + code).let { if (upper) it.uppercaseChar() else it }
        editor()?.commitText(ch.toString(), 1)
        autoSpace = false
        if (shift == Shift.ON) setShift(Shift.OFF)
        return
    }
    // A letter picked in the mini zoom in the middle of a word.
    if (t.picked && t.exact >= 0 && taps.isNotEmpty()) {
        val letter = ('a' + t.exact).let { if (upper) it.uppercaseChar() else it }
        return handleText(letter.toString(), insideWord = true)
    }
    deletedSlots = null
    var stem: String? = null
    if (taps.isEmpty()) {
        // One read of the text before serves all that looks at it as a word starts (each read waits for the app).
        freshBefore = editor()?.getTextBeforeCursor(LANGUAGE_WINDOW, 0)
        wordGlue = pendingGlue?.takeIf { textBefore(it.prefix.length)?.toString() == it.prefix }
        pendingGlue = null
        // Right after a word with no space between, that word goes on: its letters are taken up with this one.
        stem = if (wordGlue == null) wordToContinue() else null
        wordStem = stem
        val taken = stem?.length ?: 0
        // The word just finished is read again once this one is (see fixBefore).
        previousCommit = lastCommit?.takeIf { it.spaced && stem == null }
        lastCommit = null
        plainWord = false
        wordStart = if (selStart == selEnd && selEnd >= taken) selEnd - taken else -1
        tapMode = mode
        wordSentenceStart = atSentenceStart(back = taken)
        afterNumber = if (stem == null) ordinalAfterCursor() else null
        refreshContext(skip = taken)
        freshBefore = null
        if (stem != null) taps += stemTaps(stem)
    }
    taps += t
    if (shift == Shift.ON) setShift(Shift.OFF)
    if (stem == null) return redecode()
    // The letters taken up are part of the composing word from now on, not in front of it.
    val ic = editor() ?: return
    ic.beginBatchEdit()
    ic.deleteSurroundingText(stem.length, 0)
    redecode()
    ic.endBatchEdit()
}

/** Types [text] as it is; a German letter or one picked exactly ([insideWord]) joins the word before it. */
internal fun ContinuumIME.handleText(text: String, insideWord: Boolean = false) {
    val ic = editor() ?: return
    lastExpansion = null
    if (taps.isEmpty() && text.length == 1 && !insideWord && expandShortcut(text[0])) return
    val german = insideWord || (text.length == 1 && text[0] in GERMAN_LETTERS)
    if (german) {
        // A German letter, or a letter picked exactly, inside a word ("Gr" + "ü").
        val before = pendingGlue?.takeIf { taps.isEmpty() && ic.getTextBeforeCursor(it.prefix.length, 0)?.toString() == it.prefix }
        if (taps.isNotEmpty()) commitWord(spaced = false, choice = null, keepShown = true)
        val last = lastCommit?.takeIf { !it.spaced }
        pendingGlue = when {
            last != null -> glueAfter(last, text)
            before != null -> Glue(before.prefix + text, before.prevBefore, before.sentenceStart, before.learnedKey, before.prev2Before)
            else -> Glue(text, prevWord, atSentenceStart(), null, prevWord2)
        }
        ic.commitText(text, 1)
        autoSpace = false
        lastCommit = null
        if (shift == Shift.ON) setShift(Shift.OFF)
        updateAutoShift()
        showPredictions()
        return
    }
    if (taps.isNotEmpty()) commitWord(spaced = false, choice = null)
    // "zazzy" + "'": the next word joins this one (see Glue).
    val joined = lastCommit?.takeIf { !it.spaced && text.length == 1 && text[0] in JOINERS }
    pendingGlue = joined?.let { glueAfter(it, text) }
    if (queryEditor == null && text.length == 1 && text[0] in '0'..'9') {
        // Digits go as key presses, like other keyboards do.
        sendDownUpKeyEvents(KeyEvent.KEYCODE_0 + (text[0] - '0'))
        autoSpace = false
    } else if (text.length == 1 && text[0] in ATTACHING_PUNCTUATION && autoSpace) {
        // "word |" + "." → "word. |"
        ic.beginBatchEdit()
        if (ic.getTextBeforeCursor(1, 0) == " ") ic.deleteSurroundingText(1, 0)
        ic.commitText("$text ", 1)
        ic.endBatchEdit()
        autoSpace = true
    } else {
        ic.commitText(text, 1)
        autoSpace = false
    }
    lastCommit = null
    if (text.length == 1 && text[0] in SENTENCE_END) prevWord = null
    updateAutoShift()
    showPredictions()
}

/** Backspace: takes the last letter off the word being typed, else deletes or undoes what came before. */
internal fun ContinuumIME.handleBackspace(): Unit = traced("backspace") {
    val ic = editor() ?: return
    if (taps.isNotEmpty()) {
        rememberDeletedWord()
        val removed = taps.removeAt(taps.lastIndex)
        deletedTaps.putIfAbsent(taps.size, removed)
        wordStem?.takeIf { composingText.length <= it.length }?.let {
            // None of the new letters is left: the word there before gets shorter.
            val left = composingText.dropLast(1)
            wordStem = left
            taps.clear()
            taps += stemTaps(left)
        }
        if (taps.isEmpty()) {
            // The whole word went: what is typed next may be another word altogether.
            deletedTaps.clear()
            fixing = true
            commitShownWord(ic, "")
            result = null
            updateAutoShift()
            showDeletedWord()
        } else {
            // Take the last letter off the word as shown; space then commits what is left.
            val kept = composingText.dropLast(1)
            redecode(forceText = kept.takeIf { s -> s.any { it.isLetter() } })
        }
        return
    }
    if (undoExpansion(ic)) return
    if (reopenLastCommit(ic)) return
    lastCommit = null
    autoSpace = false
    if (!deleteSelected(ic)) deleteBefore(ic)
    updateAutoShift()
    showPredictions()
}

/** Deletes the selected text; false if none is. */
private fun deleteSelected(ic: InputConnection): Boolean {
    if (ic.getSelectedText(0).isNullOrEmpty()) return false
    ic.commitText("", 1)
    return true
}

/** Reopens the word just committed (if it's still right before the cursor) so another suggestion can be picked. */
internal fun ContinuumIME.reopenLastCommit(ic: InputConnection): Boolean {
    val last = lastCommit ?: return false
    val expected = last.text + if (last.spaced) " " else ""
    if (ic.getTextBeforeCursor(expected.length, 0)?.toString() != expected) return false
    // Taken back: its taps don't say where the user's fingers land for those letters.
    pendingTouch = null
    deletedTaps.clear()
    pendingWord?.let { if (it.split) stats.splitUndone(it.mode) }
    pendingWord = null
    fixing = true
    if (learning) unlearn(pairPrev(last.prevBefore, last.sentenceStart), last.learned, last.prevBefore?.let { last.prev2Before })
    prevWord = last.prevBefore
    prevWord2 = last.prev2Before
    ic.beginBatchEdit()
    ic.deleteSurroundingText(expected.length, 0)
    wordStart = if (selStart == selEnd && selEnd >= expected.length) selEnd - expected.length else -1
    afterNumber = ordinalAfterCursor()
    taps.clear()
    taps.addAll(last.taps)
    tapMode = last.mode
    wordGlue = last.glue
    wordStem = last.stem
    lastCommit = null
    autoSpace = false
    redecode(forceText = last.text)
    ic.endBatchEdit()
    return true
}

/** Deletes the word before the cursor, or the selected text (swipe left, or backspace held). */
internal fun ContinuumIME.handleDeleteWord() {
    val ic = editor() ?: return
    if (taps.isEmpty() && deleteSelected(ic)) {
        lastCommit = null
        lastExpansion = null
        autoSpace = false
        updateAutoShift()
        showPredictions()
        return
    }
    // A word just committed is reopened first, so its alternatives can be offered once it's gone.
    if (taps.isEmpty()) reopenLastCommit(ic)
    if (taps.isNotEmpty()) {
        // A word joined by a letter or sign typed from a popup ("mü" + "nchen", "zazzy" + "'" + "s") is one word.
        val glue = wordGlue
        rememberDeletedWord()
        taps.clear()
        deletedTaps.clear()
        fixing = true
        commitShownWord(ic, "")
        if (glue != null && ic.getTextBeforeCursor(glue.prefix.length, 0)?.toString() == glue.prefix) {
            ic.deleteSurroundingText(glue.prefix.length, 0)
        }
        wordGlue = null
        pendingGlue = null
        result = null
        lastCommit = null
        autoSpace = false
        updateAutoShift()
        showDeletedWord()
        return
    }
    val before = ic.getTextBeforeCursor(64, 0)?.toString().orEmpty()
    var end = before.length
    while (end > 0 && before[end - 1].isWhitespace()) end--
    var start = end
    while (start > 0 && !before[start - 1].isWhitespace()) start--
    // Punctuation after a word ("word." or "word?!") goes on its own; the next swipe takes the word.
    var punct = end
    while (punct > start && !before[punct - 1].isLetterOrDigit()) punct--
    if (punct in (start + 1) until end) start = punct
    val n = before.length - start
    val word = before.substring(start, end)
    if (n > 0) ic.deleteSurroundingText(n, 0) else deleteBefore(ic)
    lastCommit = null
    autoSpace = false
    updateAutoShift()
    deletedSlots = if (predict && n > 0) alternativesFor(word) else null
    if (n > 0) fixing = true
    showDeletedWord()
}

/** Space: commits the word being typed, with a space (after a space, may make it a full stop). */
internal fun ContinuumIME.handleSpace(tap: Tap? = null): Unit = traced("space") {
    val ic = editor() ?: return
    lastExpansion = null
    pendingGlue = null
    if (taps.isNotEmpty()) {
        // A space tapped right under the letters may have been meant for one ("nu ber" for "number", see fixBefore).
        val slip = tap?.takeIf { tapMode == Mode.FULL && it.y < KeyLayout.SPACE_TOP + SPACE_SLIP_BAND }
        commitWord(spaced = true, choice = null, spaceTap = slip)
        return
    }
    // A space right after "word " makes it "word. " (not in passwords, emails or numbers).
    val before = ic.getTextBeforeCursor(2, 0)?.toString().orEmpty()
    val doubled = predict && before.length == 2 && before[1] == ' ' &&
        !before[0].isWhitespace() && before[0] !in ATTACHING_PUNCTUATION
    if (doubled) {
        // Double space → ". "
        ic.beginBatchEdit()
        ic.deleteSurroundingText(1, 0)
        ic.commitText(". ", 1)
        ic.endBatchEdit()
        prevWord = null
    } else {
        ic.commitText(" ", 1)
    }
    autoSpace = false
    lastCommit = null
    updateAutoShift()
    showPredictions()
    if (doubled) showPunctuationBar(replacePeriod = true)
}

/** After a double-space period the bar offers other punctuation until a letter is typed. */
internal fun ContinuumIME.showPunctuationBar(replacePeriod: Boolean) {
    punctuationBar = true
    deletedShown = false
    addressBarShown = false
    predictionsShown = false
    this.replacePeriod = replacePeriod
    slots = PUNCTUATION_BAR
    view?.setSuggestions(slots, if (replacePeriod) PUNCTUATION_BAR.indexOf(".") else -1)
}

/** Deletes the character before the cursor (a key event for apps, which some fields need). */
internal fun ContinuumIME.deleteBefore(ic: InputConnection) {
    if (queryEditor != null) ic.deleteSurroundingText(1, 0) else sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
}

/** Enter: commits the word, then runs the field's action or a new line (searching GIFs: shows the results). */
internal fun ContinuumIME.handleEnter() {
    val ic = editor() ?: return
    lastExpansion = null
    if (taps.isNotEmpty()) commitWord(spaced = false, choice = null)
    if (queryEditor != null) {
        // Searching GIFs: show the results in the full grid.
        view?.closeGifSearch()
        onGifSearchClose()
        gifs.search(query.toString())
        return
    }
    val action = currentInputEditorInfo?.let(::enterAction) ?: EditorInfo.IME_ACTION_NONE
    if (action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
        ic.performEditorAction(action)
    } else {
        sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
    }
    autoSpace = false
    lastCommit = null
    prevWord = null
    updateAutoShift()
    showPredictions()
}

/** Shift: off → on → caps lock (a quick second tap) → off. */
internal fun ContinuumIME.handleShift() {
    val now = SystemClock.uptimeMillis()
    setShift(
        when (shift) {
            Shift.OFF -> Shift.ON
            Shift.ON -> if (now - lastShiftTap < DOUBLE_TAP_MS) Shift.LOCK else Shift.OFF
            Shift.LOCK -> Shift.OFF
        },
    )
    lastShiftTap = now
    if (taps.isEmpty() && !punctuationBar) showPredictions()
}

/** Suggestion [slot] was tapped: it takes the place of the word being typed, or follows the last one. */
internal fun ContinuumIME.handleSuggestion(slot: Int): Unit = traced("suggestion") {
    val word = slots.getOrNull(slot).orEmpty()
    if (word.isEmpty()) return
    val ic = editor() ?: return
    lastExpansion = null
    // The undo of a fix made after the fact ("↶ us"): the words go back to how they were typed.
    if (taps.isEmpty() && word == afterFix?.label && undoAfterFix()) return
    val replaced = if (replacePeriod) ". " else " "
    if (punctuationBar && taps.isEmpty() && ic.getTextBeforeCursor(2, 0)?.toString()?.endsWith(replaced) == true) {
        // Swap the double-space "." for the picked punctuation: "word. " → "word? ".
        ic.beginBatchEdit()
        ic.deleteSurroundingText(replaced.length, 0)
        ic.commitText("$word ", 1)
        ic.endBatchEdit()
        autoSpace = true
        updateAutoShift()
        showPunctuationBar(replacePeriod = false)
        return
    }
    if (addressBarShown && taps.isEmpty()) {
        // "google " + ".com" → "google.com": an ending joins the word before, dropping the space after it.
        ic.beginBatchEdit()
        if (word[0] in ".@" && ic.getTextBeforeCursor(1, 0) == " ") ic.deleteSurroundingText(1, 0)
        ic.commitText(word, 1)
        ic.endBatchEdit()
        autoSpace = false
        lastCommit = null
        prevWord = null
        showPredictions()
        return
    }
    if (taps.isNotEmpty()) {
        // Words and emoji alike replace the word being typed.
        commitWord(spaced = true, choice = word)
    } else if (Dictionary.keyOf(word) == null) {
        // Punctuation predictions attach to the previous word like typed punctuation.
        onText(word)
    } else {
        // A next-word prediction, or a deleted word's alternative put back in its place.
        if (learning) {
            if (deletedShown) stats.word(mode, TypingStats.Outcome.FIXED) else stats.prediction(mode)
        }
        // Right after a word or a full stop it takes a space first; a deleted word goes back exactly where it was.
        val last = if (deletedShown) null else ic.getTextBeforeCursor(1, 0)?.lastOrNull()
        val space = last != null && needsSpace(last) && ic.getSelectedText(0).isNullOrEmpty()
        if (deletedShown) fixing = false
        val sentenceStart = atSentenceStart() || space && last in SENTENCE_END
        ic.commitText(if (space) " $word " else "$word ", 1)
        learn(word, sentenceStart, picked = true)
        lastCommit = null
        autoSpace = true
        updateAutoShift()
        showPredictions()
    }
}

/** Whether a word picked from the bar needs a space between it and [last], the character before the cursor. */
private fun needsSpace(last: Char) = last.isLetterOrDigit() || last in SPACE_AFTER

/** Switches between mini and full mode, and remembers which. */
internal fun ContinuumIME.handleModeToggle() {
    finishComposing()
    val next = if (mode == Mode.MINI) Mode.FULL else Mode.MINI
    prefs.edit { putString(Prefs.MODE, if (next == Mode.FULL) "full" else "mini") }
    prefMode = next
    mode = next
    spellingOut = next == Mode.FULL
    view?.mode = next
    showPredictions()
}

/** Full mode's bar switch: autocorrect on or off, said in a toast. */
internal fun ContinuumIME.handleAutocorrectToggle() {
    autocorrect = !autocorrect
    prefs.edit { putBoolean(Prefs.AUTOCORRECT, autocorrect) }
    view?.autocorrectOn = autocorrect
    Toast.makeText(this, if (autocorrect) R.string.autocorrect_on else R.string.autocorrect_off, Toast.LENGTH_SHORT).show()
    if (taps.isNotEmpty()) redecode()
}

/** Suggestion [slot]'s word is no longer suggested. */
internal fun ContinuumIME.handleForgetSuggestion(slot: Int) {
    val word = slots.getOrNull(slot).orEmpty()
    if (word.isEmpty()) return
    for (u in if (bothLanguages) Language.entries.map(::userFor) else listOf(user)) u.forget(Dictionary.keyOf(word), word)
    if (taps.isNotEmpty()) redecode() else showPredictions()
}

/** Types [emoji] and counts it towards the most used. */
internal fun ContinuumIME.handleEmoji(emoji: String) {
    onText(emoji)
    if (learning) emojiHistory.use(emoji)
    view?.frequentEmoji = emojiHistory.top(FREQUENT_EMOJI)
}

