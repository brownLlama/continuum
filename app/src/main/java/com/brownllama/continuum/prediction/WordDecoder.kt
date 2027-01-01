package com.brownllama.continuum.prediction

import com.brownllama.continuum.keyboard.KeyLayout

/** Reads taps as words and predicts the next one: in one language ([Decoder]), or in two at once ([TwoLanguages]). */
interface WordDecoder {
    /** Where this user's taps land ([TouchModel]). */
    var touch: TouchModel?
    /** The current conversation's words (set by the IME for the app being typed in). */
    var recent: ConversationMemory.Recent?

    /** Ranks words for [taps]. */
    fun decode(
        taps: List<Tap>, mode: Mode, layout: KeyLayout, prev: String?, limit: Int = 8, splits: Boolean = true,
        adapt: Boolean = true, start: Boolean = false, prev2: String? = null,
    ): DecodeResult

    /** Next-word suggestions when nothing is being typed, likeliest first. */
    fun predict(prev: String?, sentenceStart: Boolean, limit: Int = 3, prev2: String? = null): List<String>

    /**
     * [committed] read again now that [next] follows it (see [Decoder.recheck]); [typed] is what decoding its taps gave as
     * it was typed, with the same words before, if known.
     */
    fun recheck(
        taps: List<Tap>, mode: Mode, layout: KeyLayout, prev: String?, start: Boolean, prev2: String?,
        committed: String, next: String, margin: Float, typed: DecodeResult? = null,
    ): Candidate?

    /** [one] and [two] read again together now that [next] follows them (see [Decoder.recheckTwo]). */
    fun recheckTwo(
        first: List<Tap>, second: List<Tap>, layout: KeyLayout, prev: String?, start: Boolean, prev2: String?,
        prevOfTwo: String?, one: String, two: String, next: String, margin: Float, typedOne: DecodeResult? = null,
    ): Pair<Candidate, Candidate>?

    /** Runs [block] without [recent]: a word just typed is part of the conversation, and mustn't vouch for itself. */
    fun <T> withoutConversation(block: () -> T): T

    /** The words of the sentence before the cursor (keys), for the next-word network ([Decoder.net]). */
    var sentence: List<String>

    /**
     * Starts working out what the next-word network says after [sentence], on another thread, so the next word's first
     * tap and the suggestions needn't wait for it; [done] runs there when it is ready. False if there was nothing to do.
     */
    fun prepare(done: () -> Unit): Boolean

    /**
     * [committed] was just typed after [prev] and [prev2], read as [r]: has the next-word network read the sentence with
     * each close reading of it in its place, on another thread right after the next [prepare], so [recheck] finds them
     * ready once the next word is known; typed in [mini] mode, also those [recheckTwo] reads the word after with.
     */
    fun prepareReadings(r: DecodeResult, prev: String?, prev2: String?, start: Boolean, committed: String, mini: Boolean = false) {}

    /**
     * What a next-word network should learn from [key] typed after [prev] and [prev2] ([start]: as a sentence's first
     * word), in [language]: the network of that language and the words of the sentence before the key. Null without one.
     */
    fun lesson(key: String, prev: String?, prev2: String?, start: Boolean, language: Language): NetLesson?

    /** Whether a word list has the word with this [key]. */
    fun knows(key: String): Boolean
}
