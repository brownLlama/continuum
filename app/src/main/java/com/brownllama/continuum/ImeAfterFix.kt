// Fixing the word before once the next one is known: a better reading of it ("us closed" → "is closed"), or a space
// tapped for a letter between the two ("nu ber" → "number"). The bar then offers the words as typed back.
package com.brownllama.continuum

import android.view.inputmethod.InputConnection
import com.brownllama.continuum.prediction.Decoder
import com.brownllama.continuum.prediction.Dictionary
import com.brownllama.continuum.prediction.Mode

/** A fix made after the fact: [typed] became [fixed] right before the cursor; the bar shows [label] to undo it. */
internal class AfterFix(
    val typed: String, val fixed: String, val label: String,
    /** The words before the fix and whether a sentence started there, to learn [typed]'s words back on undo. */
    val prev: String?, val prev2: String?, val sentenceStart: Boolean,
)

/**
 * [text] was just committed after [prev], with [spaced] a space after it and [choice] if it was picked from the bar.
 * Fixes the word before if [text] shows it was misread; returns the one word both became if they were joined, else null.
 */
internal fun ContinuumIME.fixBefore(ic: InputConnection, prev: LastCommit, text: String, spaced: Boolean, choice: String?): String? = traced("fixBefore") {
    if (exactField || queryEditor != null || !predict || wordGlue != null || afterNumber != null) return null
    if (prev.picked || prev.glue != null || ' ' in prev.text || prev.taps.isEmpty() || prev.taps.any { it.exact >= 0 }) return null
    if (prev.mode == Mode.FULL && !autocorrect) return null
    val after = if (spaced) " " else ""
    joinSlip(ic, prev, text, after, choice)?.let { return it }
    if (!recheckTwoBefore(ic, prev, text, after)) recheckBefore(ic, prev, text, after)
    return null
}

/**
 * Runs [block] as if [prev]'s word hadn't been typed yet: its own count, word pair and place in the conversation, all
 * learned a moment ago, mustn't vouch for it when it is read again. Everything is as before afterwards.
 */
private fun <T> ContinuumIME.asIfUntyped(prev: LastCommit, block: () -> T): T {
    val d = decoder
    val run = { if (d != null) d.withoutConversation(block) else block() }
    val key = Dictionary.keyOf(prev.learned)
    if (!learning || key == null) return run()
    return userOf(key).without(pairPrev(prev.prevBefore, prev.sentenceStart), key, prev.prevBefore?.let { prev.prev2Before }, run)
}

/** A space tapped for a letter between [prev] and [text]: the two as one word, if that reads much better (see [JOIN_MARGIN]). */
private fun ContinuumIME.joinSlip(ic: InputConnection, prev: LastCommit, text: String, after: String, choice: String?): String? = traced("joinSlip") {
    val space = prev.spaceTap ?: return null
    val d = decoder ?: return null
    if (choice != null || prev.mode != Mode.FULL || tapMode != Mode.FULL || taps.any { it.exact >= 0 }) return null
    val firstKey = Dictionary.keyOf(prev.text) ?: return null
    val secondKey = Dictionary.keyOf(text) ?: return null
    val start = prev.sentenceStart && prev.prevBefore == null
    val joined = prev.taps + space + taps
    val one = asIfUntyped(prev) {
        val first = d.decode(prev.taps, prev.mode, layout, prev.prevBefore, start = start, prev2 = prev.prev2Before)
        val second = d.decode(taps, tapMode, layout, firstKey, prev2 = prev.prevBefore)
        val apart = (Decoder.scoreOf(first, firstKey) ?: return@asIfUntyped null) + (Decoder.scoreOf(second, secondKey) ?: return@asIfUntyped null)
        val r = d.decode(joined, Mode.FULL, layout, prev.prevBefore, splits = false, start = start, prev2 = prev.prev2Before)
        r.words.firstOrNull()?.takeIf {
            !it.tentative && ' ' !in it.display && it.key.length >= JOIN_MIN_LETTERS && it.score - apart >= JOIN_MARGIN
        }
    } ?: return null
    val word = applyCase(one.display, joined)
    val typed = prev.text + " " + text + after
    if (!replaceBefore(ic, typed, word + after)) return null
    // The first piece was learned on its own: the joined word is learned in its place (by commitWord).
    if (learning) unlearn(pairPrev(prev.prevBefore, prev.sentenceStart), prev.learned, prev.prevBefore?.let { prev.prev2Before })
    prevWord = prev.prevBefore
    prevWord2 = prev.prev2Before
    wordSentenceStart = prev.sentenceStart
    taps.clear()
    taps.addAll(joined)
    pendingTouch = null
    pendingWord = null
    afterFix = AfterFix(typed, word + after, UNDO_MARK + prev.text + " " + text, prev.prevBefore, prev.prev2Before, prev.sentenceStart)
    return word
}

/** The word before [text] ([prev]), read again with [text] after it; rewritten if another reading fits much better. */
private fun ContinuumIME.recheckBefore(ic: InputConnection, prev: LastCommit, text: String, after: String): Unit = traced("recheckBefore") {
    val d = decoder ?: return
    val committed = Dictionary.keyOf(prev.text) ?: return
    val next = Dictionary.keyOf(text) ?: return
    val start = prev.sentenceStart && prev.prevBefore == null
    val margin = if (prev.mode == Mode.MINI) AFTER_FIX_MARGIN_MINI else AFTER_FIX_MARGIN
    val c = asIfUntyped(prev) {
        d.recheck(prev.taps, prev.mode, layout, prev.prevBefore, start, prev.prev2Before, committed, next, margin, prev.typed)
    } ?: return
    val word = applyCase(c.display, prev.taps)
    val typed = prev.text + " " + text + after
    val fixed = word + " " + text + after
    if (!replaceBefore(ic, typed, fixed)) return
    // It was learned as typed: now as fixed, and [text] is learned after it (by commitWord).
    if (learning) unlearn(pairPrev(prev.prevBefore, prev.sentenceStart), prev.learned, prev.prevBefore?.let { prev.prev2Before })
    prevWord = prev.prevBefore
    prevWord2 = prev.prev2Before
    learn(word, prev.sentenceStart, readIn = c.language)
    pendingTouch = null
    afterFix = AfterFix(typed, fixed, UNDO_MARK + prev.text, prev.prevBefore, prev.prev2Before, prev.sentenceStart)
}

/**
 * Mini mode: the two words before [text] ([prev] and the one before it), read again together with [text] after them; both
 * rewritten if another reading of the two fits better (see [Decoder.recheckTwo]). True if they were.
 */
private fun ContinuumIME.recheckTwoBefore(ic: InputConnection, prev: LastCommit, text: String, after: String): Boolean = traced("recheckTwoBefore") {
    val first = prev.earlier ?: return false
    if (prev.mode != Mode.MINI || first.mode != Mode.MINI || first.picked || first.glue != null || ' ' in first.text) return false
    if (first.taps.isEmpty() || first.taps.any { it.exact >= 0 }) return false
    val d = decoder ?: return false
    val one = Dictionary.keyOf(first.text) ?: return false
    val two = Dictionary.keyOf(prev.text) ?: return false
    val next = Dictionary.keyOf(text) ?: return false
    val start = first.sentenceStart && first.prevBefore == null
    val (a, b) = asIfUntyped(prev) {
        asIfUntyped(first) {
            d.recheckTwo(
                first.taps, prev.taps, layout, first.prevBefore, start, first.prev2Before, prev.prev2Before, one, two, next,
                AFTER_FIX_MARGIN_TWO, first.typed,
            )
        }
    } ?: return false
    val wordA = applyCase(a.display, first.taps)
    val wordB = applyCase(b.display, prev.taps)
    val typed = first.text + " " + prev.text + " " + text + after
    val fixed = wordA + " " + wordB + " " + text + after
    if (!replaceBefore(ic, typed, fixed)) return false
    // Both were learned as typed: now as fixed, and [text] is learned after them (by commitWord).
    if (learning) {
        unlearn(pairPrev(prev.prevBefore, prev.sentenceStart), prev.learned, prev.prevBefore?.let { prev.prev2Before })
        unlearn(pairPrev(first.prevBefore, first.sentenceStart), first.learned, first.prevBefore?.let { first.prev2Before })
    }
    prevWord = first.prevBefore
    prevWord2 = first.prev2Before
    learn(wordA, first.sentenceStart, readIn = a.language)
    learn(wordB, prev.sentenceStart, readIn = b.language)
    pendingTouch = null
    afterFix = AfterFix(typed, fixed, UNDO_MARK + first.text + " " + prev.text, first.prevBefore, first.prev2Before, first.sentenceStart)
    return true
}

/** Replaces [typed], right before the cursor, with [fixed]; false if the text there isn't [typed]. */
private fun ContinuumIME.replaceBefore(ic: InputConnection, typed: String, fixed: String): Boolean {
    if (ic.getTextBeforeCursor(typed.length, 0)?.toString() != typed) return false
    // What was read right after the word's edit, changed as this changes the field: read again, it would wait (textBefore).
    freshBefore = freshBefore?.let { fresh ->
        val now = fresh.dropLast(typed.length).toString() + fixed
        // A full read made shorter would pass for all the text there is.
        now.takeIf { fresh.endsWith(typed) && (fresh.length < LANGUAGE_WINDOW || now.length >= LANGUAGE_WINDOW) }
    }
    ic.beginBatchEdit()
    ic.deleteSurroundingText(typed.length, 0)
    ic.commitText(fixed, 1)
    ic.endBatchEdit()
    return true
}

/** The last fix, if the text it made is still right before the cursor (else it can no longer be undone). */
internal fun ContinuumIME.standingFix(): AfterFix? {
    val f = afterFix ?: return null
    if (textBefore(f.fixed.length)?.toString() == f.fixed) return f
    afterFix = null
    return null
}

/** The bar's undo was tapped: the words go back to how they were typed, and are learned that way. */
internal fun ContinuumIME.undoAfterFix(): Boolean {
    val f = standingFix() ?: return false
    val ic = editor() ?: return false
    afterFix = null
    if (!replaceBefore(ic, f.fixed, f.typed)) return false
    if (learning) unlearn(pairPrev(f.prev, f.sentenceStart), f.fixed.trim(), f.prev?.let { f.prev2 })
    prevWord = f.prev
    prevWord2 = f.prev2
    learn(f.typed.trim(), f.sentenceStart, picked = true)
    lastCommit = null
    previousCommit = null
    autoSpace = f.typed.endsWith(' ')
    updateAutoShift()
    showPredictions()
    return true
}
