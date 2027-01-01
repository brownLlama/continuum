// Composing a word: decoding the taps, committing, learning and the suggestion bar.
package com.brownllama.continuum

import android.os.SystemClock
import com.brownllama.continuum.keyboard.Emoji
import com.brownllama.continuum.keyboard.KeyboardView.Shift
import com.brownllama.continuum.prediction.Candidate
import com.brownllama.continuum.prediction.DecodeResult
import com.brownllama.continuum.prediction.Decoder
import com.brownllama.continuum.prediction.Dictionary
import com.brownllama.continuum.prediction.Language
import com.brownllama.continuum.prediction.Mode
import com.brownllama.continuum.prediction.Tap
import com.brownllama.continuum.prediction.TextContext
import com.brownllama.continuum.prediction.TwoLanguages
import com.brownllama.continuum.prediction.UserModel
import com.brownllama.continuum.stats.TypingStats
import java.util.Locale

// ---- composing ------------------------------------------------------------------------

/** Decodes [taps] and updates the composing text and the suggestion bar. */
internal fun ContinuumIME.redecode(forceText: String? = null): Unit = traced("redecode") {
    val ic = editor() ?: return
    if (taps.isEmpty()) return
    val d = decoder
    d?.recent = recentWords()
    val stem = wordStem
    // The end of a joined word ("zazzy'" + "s") or of a number ("16" + "th") is not two words.
    val r = d?.decode(
        taps, tapMode, layout, prevWord, splits = wordGlue == null && afterNumber == null,
        start = prevWord == null && wordSentenceStart, prev2 = prevWord2,
    )?.let { read -> stem?.let { continuing(d, read, it) } ?: read }
    result = r
    predictionsShown = false
    deletedShown = false
    val literal = r?.literal ?: buildString { for (t in taps) append('a' + nearestLetter(t)) }
    // Fix capitals the word always has ("iphone" → "iPhone"); letters that were there stay as they are ("schön" + "er").
    val spelled = if (stem != null) stem + literal.drop(Dictionary.keyOf(stem).orEmpty().length) else r?.words?.firstOrNull {
        it.key == literal && it.display.length == literal.length && it.display.equals(literal, ignoreCase = true)
    }?.display ?: literal
    val literalText = keepStem(applyCase(spelled))
    val words = r?.words.orEmpty().map { keepStem(applyCase(it.display)) }
    // Typo corrections take their place among the runners-up by score.
    val more = (r?.words.orEmpty().drop(1) + r?.completions.orEmpty() + r?.corrections.orEmpty())
        .sortedByDescending { it.score }
        .map { keepStem(applyCase(it.display)) }

    // Right after a number, its ordinal ending is what these letters most likely are ("16" + "th").
    val ordinal = afterNumber?.let { applyCase(it) }
    val best = if (ordinal != null && taps.size == ordinal.length) ordinal else words.firstOrNull() ?: literalText
    // Letters picked exactly with the zoom spell a word the dictionary may not know.
    val allExact = taps.all { it.exact >= 0 }
    val anyExact = taps.any { it.exact >= 0 }
    val composing = forceText ?: when (tapMode) {
        Mode.MINI -> if (allExact) literalText else best
        Mode.FULL -> literalText
    }
    showWord(ic, composing)
    composingText = composing
    lastEditTime = SystemClock.uptimeMillis()

    // A number spelling of the best word ("someone" → "some1") is offered next to it.
    val english = r?.words?.firstOrNull()?.language?.english ?: language.english
    val speak = if (!english) null else TEXT_SPEAK[best.lowercase()]?.let { v -> if (best.first().isUpperCase()) v.replaceFirstChar { it.uppercaseChar() } else v }
    // A German noun gets its capital without shift ("haus" → "Haus").
    val asTyped = if (!english && stem == null && spelled != literal) applyCase(literal) else null
    val others = (listOfNotNull(best, ordinal, speak, asTyped) + more).distinct().filter { it != composing }
    // The bar shows as many words as fit and scrolls sideways to the rest.
    var list = when {
        // Reopened by backspace: the word as it was, then what else the taps could be.
        forceText != null -> {
            val typed = if (tapMode == Mode.FULL || anyExact) listOf(literalText) else emptyList()
            (listOf(forceText) + typed + others).distinct()
        }
        // Mini: best guess in the middle, runners-up either side, more to the right.
        tapMode == Mode.MINI -> {
            val spelled = if (anyExact && literalText != composing) listOf(literalText) else emptyList()
            val ranked = (listOf(composing) + spelled + others).distinct()
            centerOut(ranked.take(VISIBLE_SLOTS), VISIBLE_SLOTS) + ranked.drop(VISIBLE_SLOTS)
        }
        // Full: what you typed on the left, the autocorrection in the middle.
        else -> {
            val pick = autocorrectPick(r, literalText, words)
            val rest = (listOf(pick) + others).distinct().filter { it != literalText && it != pick }
            if (pick == literalText) listOf(rest.getOrElse(0) { "" }, literalText) + rest.drop(1)
            else listOf(literalText, pick) + rest
        }
    }
    defaultSlot = if (forceText != null) 0 else DEFAULT_SLOT
    // Emoji for the best word (CLDR keywords, if the font can draw it) goes right after it.
    val emojiAfter = if (forceText != null) list.indexOf(best) else DEFAULT_SLOT
    r?.words?.firstOrNull()?.emoji?.takeIf { emojiAfter >= 0 && it in drawableEmoji }?.let { e ->
        list = list.take(emojiAfter + 1) + e + list.drop(emojiAfter + 1)
    }
    slots = pad(list.take(MAX_SUGGESTIONS))
    view?.setSuggestions(slots, defaultSlot)
}

/** At least [VISIBLE_SLOTS] entries, so the bar's fixed slots always line up. */
internal fun ContinuumIME.pad(list: List<String>) = list + List(maxOf(0, VISIBLE_SLOTS - list.size)) { "" }

/** Place ranked words so the best is in the middle slot, then alternating left / right. */
internal fun ContinuumIME.centerOut(ranked: List<String>, n: Int): List<String> {
    val out = MutableList(n) { "" }
    val c = n / 2
    for (rank in 0 until minOf(n, ranked.size)) {
        val off = (rank + 1) / 2
        out[if (rank % 2 == 1) c - off else c + off] = ranked[rank]
    }
    return out
}

/** Full mode: the word space will commit. */
internal fun ContinuumIME.autocorrectPick(r: DecodeResult?, literalText: String, words: List<String>): String {
    // The end of a joined word ("zazzy'" + "s") is typed as is.
    if (exactField && queryEditor == null) return literalText
    if (!autocorrect || r == null || wordGlue != null || afterNumber != null || taps.any { it.exact >= 0 }) return literalText
    val best = r.words.firstOrNull()
    // The last letter left out ("tomorro"): the word one letter longer, when it clearly beats every reading of the taps.
    finishedWord(r, best)?.let { return applyCase(it.display) }
    if (best == null) return literalText
    if (best.key == r.literal) {
        // The same letters with an apostrophe, hyphen or space.
        val typedIsWord = r.literalIsWord &&
            r.words.any { it.key == r.literal && it.display.equals(r.literal, ignoreCase = true) }
        val respelled = best.display.any { !it.isLetter() || it in GERMAN_LETTERS }
        return if (!typedIsWord && respelled) words.first() else literalText
    }
    if (r.literalIsWord && best.score - r.literalScore < KEEP_REAL_WORD_MARGIN) return literalText
    // One tap: a letter that is a word ("a", "I") stays; one that isn't ("u" for "I") is corrected when that is clear.
    if (taps.size == 1 && (r.literalIsWord || best.score - r.literalScore < KEEP_REAL_WORD_MARGIN)) return literalText
    // Tapped with care, and nothing comes close: a name or a new word, which stays as typed.
    if (!r.literalIsWord && best.score - r.literalScore < -UNKNOWN_WORD_SLACK * r.sloppiness) return literalText
    return words.first()
}

/** Full mode: the word one letter longer than the taps that space commits instead of them, or null (see [FINISH_MARGIN]). */
internal fun ContinuumIME.finishedWord(r: DecodeResult, best: Candidate?): Candidate? {
    if (taps.size < FINISH_MIN_TAPS) return null
    val c = r.completions.firstOrNull { it.key.length == taps.size + 1 } ?: return null
    if (c.tentative || ' ' in c.display) return null
    if (best != null && c.score < best.score + FINISH_MARGIN) return null
    return c.takeIf { it.score - r.literalScore >= if (r.literalIsWord) KEEP_REAL_WORD_MARGIN else FINISH_UNKNOWN_MARGIN }
}

/**
 * Commits [choice], or the default suggestion, in place of the composing text, and learns it; [spaceTap] is the space
 * that ended it if that landed right under the letters.
 */
internal fun ContinuumIME.commitWord(spaced: Boolean, choice: String?, keepShown: Boolean = false, spaceTap: Tap? = null): Unit = traced("commitWord") {
    val ic = editor() ?: return
    // The words before as the taps were last decoded after ([result]): a fix to them below changes that.
    val decodedAfter = prevWord
    val decodedAfter2 = prevWord2
    var text = if (keepShown && composingText.isNotEmpty()) composingText
        else choice ?: slots.getOrNull(defaultSlot)?.takeIf { it.isNotEmpty() }
            ?: applyCase(result?.literal ?: "")
    // The text before is read before the word goes in, while the app is idle: read after, it would wait for the app to
    // take the word in first (a few ms at every space).
    val shown = composingText
    val read = predict || autoCaps
    val pre = if (read) ic.getTextBeforeCursor(LANGUAGE_WINDOW + shown.length, 0) else null
    val written = if (keepShown) shown else text + if (spaced) " " else ""
    if (keepShown) { if (!plainWord) ic.finishComposingText() } else commitShownWord(ic, written)
    freshBefore = if (read) textAfterCommit(pre, shown, written) ?: ic.getTextBeforeCursor(LANGUAGE_WINDOW, 0) else null
    plainWord = false
    // The word before, read again now that this one is known: fixed, or joined with it into one.
    val before = previousCommit
    previousCommit = null
    afterFix = null
    if (before != null && !keepShown) fixBefore(ic, before, text, spaced, choice)?.let { text = it }
    // The word before can be read again with this one once the next is known, if it still stands as committed.
    val earlier = before?.takeIf { afterFix == null && !keepShown }
    before?.earlier = null
    // A joined word replaces what was learned for its first part: "zazzy" + "'s" → "zazzy's".
    val g = wordGlue?.takeIf { Dictionary.keyOf(text) != null }
    if (g != null && !g.absorbed) {
        if (learning) g.learnedKey?.let {
            userOf(it).unlearn(pairPrev(g.prevBefore, g.sentenceStart), it, g.prevBefore?.let { g.prev2Before })
            conversation.untyped(currentPackage, it)
        }
        g.absorbed = true
    }
    if (g != null) {
        prevWord = g.prevBefore
        prevWord2 = g.prev2Before
    }
    val learned = if (g != null) g.prefix + text else text
    val prevBefore = prevWord
    val prev2Before = prevWord2
    // Another reading of the taps picked than the one the keyboard offered: remembered, so it can lead next time (see
    // Decoder.corrected). A longer word picked before the taps were done says nothing about how they were read.
    if (choice != null && learning && g == null && (tapMode == Mode.MINI || autocorrect)) {
        val offered = slots.getOrNull(defaultSlot)?.takeIf { ' ' !in it }?.let { Dictionary.keyOf(it) }
        val taken = Dictionary.keyOf(choice)?.takeIf { ' ' !in choice && it.length == taps.size }
        if (offered != null && taken != null && offered != taken) userFor(languageOf(choice, taken)).corrected(pairPrev(prevBefore, wordSentenceStart), offered, taken)
    }
    // An ordinal ending ("th" after "16") isn't a word of its own to learn.
    if (afterNumber == null) learn(learned, g?.sentenceStart ?: wordSentenceStart, picked = choice != null || spelledOut(text))
    if (tapMode == Mode.FULL) spellingOut = false
    // Where the taps landed counts once this word is kept (see flushTouch).
    flushTouch()
    val typedKey = Dictionary.keyOf(text)
    // What became of the word counts once the next one starts (see flushTouch).
    if (learning) {
        val outcome = when {
            fixing || deletedTaps.isNotEmpty() -> TypingStats.Outcome.FIXED
            choice != null -> TypingStats.Outcome.PICKED
            else -> TypingStats.Outcome.KEPT
        }
        pendingWord = PendingWord(tapMode, outcome, ' ' in text)
    }
    fixing = false
    if (learning && touchOn && typedKey != null) {
        // A tap deleted while typing was meant for the letter the word has there now.
        val fixed = if (typedKey.length != taps.size) emptyList() else
            deletedTaps.mapNotNull { (at, tap) -> typedKey.getOrNull(at)?.let { tap to it } }
        pendingTouch = PendingTouch(layout, tapMode, ArrayList(taps), typedKey, fixed, touch.hold)
    }
    deletedTaps.clear()
    // The word may be read again once the next is known (see fixBefore): the network reads its other readings meanwhile.
    val r = result
    val key = Dictionary.keyOf(text)
    val readable = r != null && key != null && choice == null && g == null && wordStem == null && taps.isNotEmpty() && predict
    if (r != null && key != null && readable) {
        val start = wordSentenceStart && prevBefore == null
        decoder?.prepareReadings(r, prevBefore, prev2Before, start, key, mini = tapMode == Mode.MINI)
    }
    // Kept for reading the word again (see fixBefore), if it was decoded after the words it now stands after.
    val typed = r.takeIf { readable && prevBefore == decodedAfter && prev2Before == decodedAfter2 }
    lastCommit = LastCommit(
        text, spaced, ArrayList(taps), tapMode, prevBefore, learned, g, g?.sentenceStart ?: wordSentenceStart, prev2Before,
        picked = choice != null, spaceTap = spaceTap, earlier = earlier, stem = wordStem, typed = typed,
    )
    wordGlue = null
    wordStem = null
    taps.clear()
    result = null
    autoSpace = spaced
    updateAutoShift()
    showPredictions()
    freshBefore = null
}

/**
 * The last [LANGUAGE_WINDOW] characters before the cursor once [written] took the place of [shown], from [pre], read
 * before ([LANGUAGE_WINDOW] + [shown]'s length of them); null if [pre] doesn't end with [shown] as expected.
 */
internal fun textAfterCommit(pre: CharSequence?, shown: String, written: String): String? {
    if (pre == null || !pre.endsWith(shown)) return null
    val now = pre.substring(0, pre.length - shown.length) + written
    // A full read stays one: no shorter than what a read would give, or it would pass for all the text there is.
    val full = pre.length >= LANGUAGE_WINDOW + shown.length
    return if (full || now.length > LANGUAGE_WINDOW) now.takeLast(LANGUAGE_WINDOW).takeIf { it.length == LANGUAGE_WINDOW } else now
}

/** Up to [n] characters before the cursor: of [freshBefore] while it stands, else read from the field. */
internal fun ContinuumIME.textBefore(n: Int): CharSequence? {
    val fresh = freshBefore
    // Shorter than asked for, it is all there is.
    if (fresh != null && (fresh.length >= n || fresh.length < LANGUAGE_WINDOW)) return fresh.takeLast(n)
    return editor()?.getTextBeforeCursor(n, 0)
}

/**
 * Whether [text], about to be committed, is a new word spelled out on purpose: letter by letter in the full keyboard opened
 * for it from mini mode, or with letters fixed along the way, or picked letter by letter in mini mode's zoom. Such a word is
 * the user's own at once, not a candidate that might be a typo kept by mistake (see [UserModel.isConfirmed]).
 */
internal fun ContinuumIME.spelledOut(text: String): Boolean {
    val key = Dictionary.keyOf(text) ?: return false
    // Letters that were in the field already weren't spelled out now.
    if (wordStem != null || key != result?.literal || decoder?.knows(key) != false) return false
    return when (tapMode) {
        Mode.FULL -> spellingOut || fixing || deletedTaps.isNotEmpty()
        Mode.MINI -> taps.all { it.exact >= 0 }
    }
}

/** Commits a word in progress as it stands (when the keyboard closes or switches mode). */
internal fun ContinuumIME.finishComposing(keepShown: Boolean = false) {
    if (taps.isEmpty()) return
    commitWord(spaced = false, choice = null, keepShown = keepShown)
    lastCommit = null
}

/** Records a committed word, and how the user spells it; [readIn] is its language, if known (see [languageOf]). */
internal fun ContinuumIME.learn(word: String, sentenceStart: Boolean, picked: Boolean = false, readIn: Language? = null): Unit = traced("learn") {
    // Two words typed as one ("thank you" for "thankyou") are learned one after the other.
    if (' ' in word) {
        word.split(' ').filter { it.isNotEmpty() }.forEachIndexed { i, w -> learn(w, sentenceStart && i == 0, readIn = readIn) }
        return
    }
    // An emoji (or anything without letters) is not learned, and the word before it no longer counts.
    val key = Dictionary.keyOf(word)?.takeIf { word.none { it.isDigit() } } ?: run { prevWord = null; return }
    // The words before this one, which it becomes the first of.
    val before = pairPrev(prevWord, sentenceStart)
    val before2 = if (prevWord != null) prevWord2 else null
    // Fields that teach nothing (incognito, email and web addresses) only track the previous words, for predictions.
    if (!learning) {
        prevWord = key
        prevWord2 = before
        return
    }
    val l = if (bothLanguages) readIn ?: languageOf(word, key) else language
    if (bothLanguages) learnedIn[key] = l
    val user = userFor(l)
    user.unblock(word)
    // null keeps the spelling learned before (or the dictionary's).
    val form = when {
        word.none { it.isUpperCase() } -> word
        // All caps is caps lock (or emphasis): capitals only ever come from shift.
        word.count { it.isLetter() } > 1 && word.none { it.isLowerCase() } -> null
        sentenceStart && word.drop(1).none { it.isUpperCase() } -> null
        else -> word
    }
    user.learn(before, key, form, before2)
    teachNet(l, key, prevWord, prevWord2, sentenceStart)
    main.removeCallbacks(saveIdle)
    main.postDelayed(saveIdle, SAVE_IDLE_MS)
    conversation.typed(currentPackage, key)
    // Picking a new word from the bar confirms it, as typing it a second time would.
    if (picked) user.confirm(key)
    prevWord = key
    prevWord2 = before
}

/** The word a word is learned after. */
internal fun ContinuumIME.pairPrev(prev: String?, sentenceStart: Boolean) = prev ?: if (sentenceStart) UserModel.START else null

/** Takes back what [learn] taught for [text] typed after [prev], and before it [prev2] (each word of it, if it is two). */
internal fun ContinuumIME.unlearn(prev: String?, text: String, prev2: String? = null) {
    var before = prev
    var before2 = prev2
    for (word in text.split(' ')) {
        val key = Dictionary.keyOf(word) ?: continue
        userOf(key).unlearn(before, key, before2)
        forgetNetLesson(key)
        conversation.untyped(currentPackage, key)
        before2 = before
        before = key
    }
}

/** The words of the conversation going on in this app, for the decoder. */
internal fun ContinuumIME.recentWords() =
    if (learning && queryEditor == null) conversation.recent(currentPackage) else null

/** The words already in the field when the keyboard opens for it. */
internal fun ContinuumIME.noteFieldText(): Unit = traced("noteFieldText") {
    if (!learning) return
    val before = inputConnection()?.getTextBeforeCursor(FIELD_TEXT_CHARS, 0) ?: return
    val keys = before.split(' ', '\n', '\t').mapNotNullTo(HashSet()) { w ->
        w.takeIf { it.none(Char::isDigit) }?.let { Dictionary.keyOf(it) }?.takeIf { it.length >= 2 }
    }
    conversation.seen(currentPackage, keys)
}

/** The glue for a joiner or German letter typed right after the commit [last]. */
internal fun ContinuumIME.glueAfter(last: LastCommit, text: String): Glue {
    val words = last.learned.split(' ')
    if (words.size < 2) return Glue(last.learned + text, last.prevBefore, wordSentenceStart, Dictionary.keyOf(last.learned), last.prev2Before)
    val before2 = if (words.size >= 3) Dictionary.keyOf(words[words.size - 3]) else pairPrev(last.prevBefore, last.sentenceStart)
    return Glue(words.last() + text, Dictionary.keyOf(words[words.size - 2]), false, Dictionary.keyOf(words.last()), before2)
}

/** Sets [prevWord] from the text before the cursor ([TextContext]), but for its last [skip] characters. */
internal fun ContinuumIME.refreshContext(skip: Int = 0): Unit = traced("refreshContext") {
    if (textReadable == false) {
        // Only the last two words are known.
        val known = listOfNotNull(prevWord2, prevWord).filter { it != UserModel.START }
        decoder?.sentence = known
        (decoder as? TwoLanguages)?.readAfter(known)
        prepareNext()
        return
    }
    // One read for both windows: a second one this soon after our own edit would wait for the app's next frame.
    val text = (if (skip == 0) textBefore(LANGUAGE_WINDOW) else editor()?.getTextBeforeCursor(LANGUAGE_WINDOW + skip, 0))?.dropLast(skip) ?: return
    val before = text.takeLast(TextContext.WINDOW)
    if (skip > 0 || before.isNotEmpty()) textReadable = true else if (textReadable == null) {
        // An empty field (or one that hides its text): the first word starts a sentence, and the network reads ahead for it.
        decoder?.sentence = emptyList()
        return prepareNext()
    }
    val (w1, w2) = TextContext.previousWords(before)
    prevWord = w1
    prevWord2 = w2
    val d = decoder ?: return
    val whole = text.length < LANGUAGE_WINDOW
    d.sentence = TextContext.sentence(text, whole)
    (d as? TwoLanguages)?.readAfter(TextContext.words(text, whole))
    prepareNext()
}

/**
 * Has the next-word network read the sentence ahead of the next word; once it has, next-word suggestions still on
 * the bar take it in. Anything else there (the punctuation bar, a word's alternatives, a deleted word) stays.
 */
private fun ContinuumIME.prepareNext() {
    val d = decoder ?: return
    d.prepare {
        main.post {
            if (decoder === d && taps.isEmpty() && predict && predictionsShown && !punctuationBar && !deletedShown) showPredictions()
        }
    }
}

/** Snapshots the word and its alternatives before the first deletion of a run (see [deletedSlots]). */
internal fun ContinuumIME.rememberDeletedWord() {
    if (deletedSlots != null || composingText.isEmpty()) return
    deletedSlots = (listOf(composingText) + slots.filter { it.isNotEmpty() }).distinct()
}

/** The word was deleted: offer it again, then its alternatives (nothing is the default). */
internal fun ContinuumIME.showDeletedWord() {
    val list = deletedSlots
    deletedSlots = null
    if (list == null || !predict) return showPredictions()
    punctuationBar = false
    predictionsShown = false
    addressBarShown = false
    deletedShown = true
    slots = pad(list.take(MAX_SUGGESTIONS))
    view?.setSuggestions(slots, -1)
}

/** Next-word predictions for the empty bar (does nothing while a word is being typed). */
internal fun ContinuumIME.showPredictions(): Unit = traced("showPredictions") {
    punctuationBar = false
    deletedShown = false
    if (taps.isNotEmpty()) return
    predictionsShown = false
    addressBarShown = false
    if (predict) refreshContext()
    val v = view ?: return
    if (predict && addressBar.isNotEmpty() && queryEditor == null) {
        addressBarShown = true
        slots = addressBar
        v.setSuggestions(slots, -1)
        return
    }
    val d = decoder
    d?.recent = recentWords()
    if (!predict || d == null) {
        slots = listOf("", "", "")
        v.setSuggestions(slots, -1)
        return
    }
    predictionsShown = true
    // A fix of the words before (see fixBefore) is offered back first, while it stands.
    val undo = standingFix()?.label
    // Lowercase unless shift is on, like typed words (see applyCase).
    val words = listOfNotNull(undo) + d.predict(prevWord, sentenceStart = shift != Shift.OFF, limit = MAX_SUGGESTIONS, prev2 = prevWord2).map {
        val plain = plainCase(it)
        when (shift) {
            Shift.OFF -> plain
            Shift.ON -> plain.replaceFirstChar { c -> c.uppercaseChar() }
            Shift.LOCK -> plain.uppercase(Locale.ROOT)
        }
    }
    // Left to right by likelihood ("the | I | in").
    slots = pad(words)
    v.setSuggestions(slots, -1)
}

/** Applies the shift state of [with] (the word being typed's taps) to a suggestion. */
internal fun ContinuumIME.applyCase(word: String, with: List<Tap> = taps): String {
    if (word.isEmpty() || with.isEmpty()) return word
    val plain = plainCase(word)
    if (with.size > 1 && with.all { it.upper }) return plain.uppercase(Locale.ROOT)
    if (plain.count { it.isLetter() } == with.size) {
        var t = 0
        return String(CharArray(plain.length) { i ->
            val ch = plain[i]
            if (ch.isLetter() && with[t++].upper) ch.uppercaseChar() else ch
        })
    }
    return if (with[0].upper) plain.replaceFirstChar { it.uppercaseChar() } else plain
}

/** How a word is spelled when shift wasn't pressed. */
internal fun ContinuumIME.plainCase(word: String): String =
    // With both languages each word comes written as its own language is ([TwoLanguages]).
    if (decoder is TwoLanguages) word else language.plain(word)

/** The letter (0..25) closest to a tap, ignoring word likelihood. */
internal fun ContinuumIME.nearestLetter(t: Tap): Int {
    if (t.exact >= 0) return t.exact
    var best = 0
    var bestD = Float.MAX_VALUE
    for (c in 0 until 26) {
        val d = when (mode) {
            Mode.MINI -> (t.x - layout.miniSlot[c]).let { it * it }
            Mode.FULL -> (t.x - layout.fullX[c]).let { it * it } + (t.y - layout.fullY[c]).let { it * it }
        }
        if (d < bestD) {
            bestD = d
            best = c
        }
    }
    return best
}
