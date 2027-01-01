package com.brownllama.continuum.fixes

import android.view.inputmethod.EditorInfo
import com.brownllama.continuum.Prefs
import com.brownllama.continuum.keyboard.KeyLayout
import com.brownllama.continuum.prediction.Candidate
import com.brownllama.continuum.prediction.DecodeResult
import com.brownllama.continuum.prediction.Decoder
import com.brownllama.continuum.prediction.Dictionary
import com.brownllama.continuum.prediction.Mode
import com.brownllama.continuum.prediction.Tap
import com.brownllama.continuum.prediction.WordDecoder
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.Executor

/** The word before read again once the next is known, with the next-word network reading the whole sentence. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NextWordAfterTest {
    private val layout = KeyLayout.QWERTZ
    private val weight = Decoder.NET_AFTER
    private val gain = Decoder.NET_GAIN

    @After fun restore() {
        Decoder.NET_AFTER = weight
        Decoder.NET_GAIN = gain
        Decoder.netExecutor = Executor { it.run() }
    }

    private fun mini(language: String) =
        Keyboard(mapOf(Prefs.MODE to "mini", Prefs.LAYOUT to "qwertz", Prefs.LANGUAGE to language)).also { it.waitReady() }

    /** Types [word] in mini mode, each tap [share] of the way to the letter of [other] in its place, and a space. */
    private fun Keyboard.between(word: String, other: String = word, share: Float = 0.6f) {
        for ((a, b) in word.zip(other)) {
            val from = layout.miniSlot[a - 'a']
            ime.onLetterTap(Tap(from + (layout.miniSlot[b - 'a'] - from) * share, 0f))
        }
        ime.onSpace()
    }

    /** Types [before], [meant] tapped toward [read], and [next], in a fresh field: the words as they stand then. */
    private fun Keyboard.typed(before: List<String>, meant: String, read: String, next: String): List<String?> {
        focus(info(options = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING))
        before.forEach { between(it) }
        between(meant, read)
        between(next)
        return text.trim().split(' ').map { Dictionary.keyOf(it) }
    }

    @Test fun `the next word, read with the whole sentence, tells short look-alikes apart`() {
        for ((language, cases) in listOf(
            "de" to listOf(listOf("bringen") to Triple("wir", "sir", "sie")),
            "en" to listOf(listOf("what", "a") to Triple("soft", "sort", "hand"), listOf("honey", "id", "better") to Triple("go", "to", "change")),
        )) {
            val k = mini(language)
            for ((before, c) in cases) {
                val (meant, read, next) = c
                Decoder.NET_AFTER = 0f
                assertNotEquals("the word pairs alone leave it: $before $read $next", meant, k.typed(before, meant, read, next)[before.size])
                Decoder.NET_AFTER = weight
                assertEquals(before + meant + next, k.typed(before, meant, read, next))
            }
        }
    }

    @Test fun `in mini mode the words before are read again from how their taps were read as they were typed`() {
        val k = mini("en")
        val real = k.ime.decoder!!
        val decoded = ArrayList<DecodeResult>()
        val given = ArrayList<DecodeResult?>()
        val givenOne = ArrayList<DecodeResult?>()
        k.ime.decoder = object : WordDecoder by real {
            override fun decode(
                taps: List<Tap>, mode: Mode, layout: KeyLayout, prev: String?, limit: Int, splits: Boolean,
                adapt: Boolean, start: Boolean, prev2: String?,
            ) = real.decode(taps, mode, layout, prev, limit, splits, adapt, start, prev2).also { decoded += it }
            override fun recheck(
                taps: List<Tap>, mode: Mode, layout: KeyLayout, prev: String?, start: Boolean, prev2: String?,
                committed: String, next: String, margin: Float, typed: DecodeResult?,
            ) = real.recheck(taps, mode, layout, prev, start, prev2, committed, next, margin, typed).also { given += typed }
            override fun recheckTwo(
                first: List<Tap>, second: List<Tap>, layout: KeyLayout, prev: String?, start: Boolean, prev2: String?,
                prevOfTwo: String?, one: String, two: String, next: String, margin: Float, typedOne: DecodeResult?,
            ) = real.recheckTwo(first, second, layout, prev, start, prev2, prevOfTwo, one, two, next, margin, typedOne)
                .also { givenOne += typedOne }
        }
        // "what a soft hand": "soft" is fixed from "sort" once "hand" is known, as before.
        assertEquals(listOf("what", "a", "soft", "hand"), k.typed(listOf("what", "a"), "soft", "sort", "hand"))
        // Each word read again came with the reading its last tap got, no new one.
        assertEquals(3, given.size)
        for (r in given + givenOne) assertNotNull(r)
        for (r in given + givenOne) assertTrue(decoded.any { it === r })
        assertTrue(givenOne.isNotEmpty())
    }

    @Test fun `a reading the next word is far likelier after than after the word typed is weighed, though not typical before it`() {
        val k = mini("en")
        for ((before, c) in listOf(
            emptyList<String>() to Triple("me", "me", "please"),
            listOf("whats", "the") to Triple("difference", "difference", "between"),
        )) {
            val (meant, read, next) = c
            Decoder.NET_GAIN = Float.POSITIVE_INFINITY
            val strict = k.typed(before, meant, read, next)
            Decoder.NET_GAIN = gain
            val now = k.typed(before, meant, read, next)
            if (meant == "me") assertNotEquals("only a typical reading is weighed: $strict", meant, strict[before.size])
            assertEquals(before + meant + next, now)
        }
    }

    @Test fun `a word's other readings are read in the background, after the sentence the next word needs`() {
        val k = mini("en")
        k.focus(k.info(options = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING))
        k.between("what"); k.between("a")
        val queued = ArrayList<Runnable>()
        Decoder.netExecutor = Executor { queued += it }
        k.between("soft", "sort")
        assertEquals("what a sort ", k.text)
        val net = (k.ime.decoder as Decoder).net!!
        // First the sentence the next word is read after, then the readings of "sort".
        queued.removeAt(0).run()
        assertNotNull(net.cached(listOf("what", "a", "sort")))
        assertNull(net.cached(listOf("what", "a", "soft")))
        queued.forEach { it.run() }
        assertNotNull(net.cached(listOf("what", "a", "soft")))
        Decoder.netExecutor = Executor { it.run() }
        k.between("hand")
        assertEquals("what a soft hand ", k.text)
    }

    @Test fun `in mini mode the readings the two words are read again with are read ahead too`() {
        val k = mini("en")
        val d = k.ime.decoder as Decoder
        val net = d.net!!
        fun c(w: String, score: Float, edited: Boolean = false) = Candidate(w, w, score, edited = edited)
        // Typos that score close take the places of the readings Decoder.recheck weighs; Decoder.recheckTwo goes by the
        // words alone, two words on.
        val r = DecodeResult(
            listOf(c("sort", -1f), c("soft", -2f), c("sore", -3f), c("dora", -4f)), emptyList(), "sort", true, -1f,
            corrections = listOf(c("short", -1.1f, true), c("sorts", -1.2f, true), c("snort", -1.3f, true)),
        )
        val queued = ArrayList<Runnable>()
        Decoder.netExecutor = Executor { queued += it }
        d.sentence = listOf("what", "a")
        d.prepareReadings(r, "a", "what", false, "sort", mini = true)
        d.prepare {}
        queued.forEach { it.run() }
        Decoder.netExecutor = Executor { it.run() }
        for (w in listOf("short", "sorts", "snort", "soft", "sore", "dora")) assertNotNull(w, net.cached(listOf("what", "a", w)))
    }
}
