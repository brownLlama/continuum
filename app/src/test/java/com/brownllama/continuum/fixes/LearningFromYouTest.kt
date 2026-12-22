package com.brownllama.continuum.fixes

import com.brownllama.continuum.Prefs
import com.brownllama.continuum.keyboard.KeyLayout
import com.brownllama.continuum.prediction.Decoder
import com.brownllama.continuum.prediction.Dictionary
import com.brownllama.continuum.prediction.Mode
import com.brownllama.continuum.prediction.Tap
import com.brownllama.continuum.prediction.UserModel
import com.brownllama.continuum.prediction.UserModel.Companion.START
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** What typing teaches: words spelled out on purpose, the user's corrections, and their own three-word phrases. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LearningFromYouTest {
    private val layout = KeyLayout.QWERTZ

    private fun file() = File.createTempFile("user", ".tsv").also { it.delete() }

    /** Mini mode taps for [word], each [share] of the way to the letter of [other] in its place. */
    private fun mini(word: String, other: String = word, share: Float = 0f) = word.zip(other).map { (a, b) ->
        val from = layout.miniSlot[a - 'a']
        Tap(from + (layout.miniSlot[b - 'a'] - from) * share, 0f)
    }

    // ---- words spelled out ---------------------------------------------------------------------------------------------

    private fun keyboard() = Keyboard(mapOf(Prefs.MODE to "mini", Prefs.LAYOUT to "qwertz")).also { it.waitReady() }

    /** Taps [letters] on the full keyboard's keys. */
    private fun Keyboard.full(letters: String) {
        for (ch in letters) ime.onLetterTap(Tap(layout.fullX[ch - 'a'], layout.fullY[ch - 'a']))
    }

    @Test fun `a new word spelled out in the full keyboard opened for it is the user's own at once`() {
        val k = keyboard()
        assertFalse(DICT.contains("olney"))
        k.focus()
        k.ime.onModeToggle(); k.full("olney"); k.space(); k.ime.onModeToggle()
        assertEquals("olney ", k.text)
        assertTrue(k.ime.user.isConfirmed("olney"))
        // Back in mini mode it comes out even where a real word fits the taps nearly as well.
        k.focus()
        mini("olney", "money", 0.4f).forEach { k.ime.onLetterTap(it) }
        assertEquals("olney", k.ime.composingText)
    }

    @Test fun `a new word typed along in the full keyboard stays a candidate, unless its letters were fixed`() {
        val k = Keyboard(mapOf(Prefs.MODE to "full", Prefs.LAYOUT to "qwertz")).also { it.waitReady() }
        k.focus()
        k.full("hello"); k.space(); k.full("olney"); k.space()
        assertEquals(1, k.ime.user.count("olney"))
        assertFalse("may be a typo kept by mistake", k.ime.user.isConfirmed("olney"))
        k.full("gorz"); k.space(); k.full("gorx"); k.ime.onBackspace(); k.full("z"); k.space()
        assertTrue(k.ime.user.isConfirmed("gorz"))
        // A word the list has is just counted.
        k.full("hello"); k.space()
        assertEquals(2, k.ime.user.count("hello"))
    }

    // ---- corrections ---------------------------------------------------------------------------------------------------

    /** The first reading of [taps] at the start of a sentence. */
    private fun Decoder.first(taps: List<Tap>) = decode(taps, Mode.MINI, layout, null, start = true).words.first().key

    @Test fun `a word taken instead of the keyboard's twice there leads there`() {
        // In mini mode "h" and "n" share a slot: only the words around tell "how" and "now" apart.
        val u = UserModel(file())
        val d = Decoder(DICT, u)
        assertEquals("how", d.first(mini("how")))
        u.corrected(START, "how", "now")
        assertEquals("once is not enough", "how", d.first(mini("how")))
        u.corrected(START, "how", "now")
        assertEquals("now", d.first(mini("how")))
        // Only there: after a word, "how" is still read as before.
        assertEquals(
            Decoder(DICT, UserModel(file())).decode(mini("how"), Mode.MINI, layout, "and").words.first().key,
            d.decode(mini("how"), Mode.MINI, layout, "and").words.first().key,
        )
    }

    @Test fun `a word the user also types there themselves needs more corrections`() {
        val u = UserModel(file())
        val d = Decoder(DICT, u)
        repeat(2) { u.learn(START, "how") }
        repeat(3) { u.corrected(START, "how", "now") }
        assertEquals("how", d.first(mini("how")))
        u.corrected(START, "how", "now")
        assertEquals("now", d.first(mini("how")))
    }

    @Test fun `picked in mini mode instead of the keyboard's word, it is remembered and leads next time`() {
        val k = keyboard()
        k.focus()
        mini("how").forEach { k.ime.onLetterTap(it) }
        assertEquals("how", k.ime.composingText.lowercase())
        k.ime.onSuggestion(k.ime.suggestionSlots.indexOfFirst { it.equals("now", ignoreCase = true) })
        assertEquals("now ", k.text.lowercase())
        assertEquals(1, k.ime.user.correctionsOf(START, "how")?.get("now"))
        k.focus()
        mini("how").forEach { k.ime.onLetterTap(it) }
        assertEquals("now", k.ime.composingText.lowercase())
    }

    @Test fun `a longer word picked before the taps are done is no correction`() {
        val k = keyboard()
        k.focus()
        mini("tomo").forEach { k.ime.onLetterTap(it) }
        val slot = k.ime.suggestionSlots.indexOfFirst { it.equals("tomorrow", ignoreCase = true) }
        assertTrue(k.bar.toString(), slot >= 0)
        k.ime.onSuggestion(slot)
        assertNull(k.ime.user.correctionsOf(START, Dictionary.keyOf(k.ime.suggestionSlots[1]) ?: ""))
        assertTrue(k.text.lowercase().startsWith("tomorrow"))
    }

    @Test fun `corrections are saved, read back, and go with a forgotten word or a clear`() {
        val f = file()
        val u = UserModel(f)
        repeat(2) { u.corrected(START, "how", "now") }
        u.corrected("is", "it", "if")
        u.flush()
        assertTrue(f.readLines().toString(), f.readLines().any { it == "c\t<s>\thow\tnow\t2" })
        val again = UserModel(f)
        assertEquals(2, again.correctionsOf(START, "how")?.get("now"))
        again.forget("now", "now")
        assertNull(again.correctionsOf(START, "how"))
        assertEquals(1, again.correctionsOf("is", "it")?.get("if"))
        again.clear()
        assertNull(again.correctionsOf("is", "it"))
    }

    // ---- the user's phrases --------------------------------------------------------------------------------------------

    @Test fun `the two words before an unclear word decide it by the user's own phrases`() {
        val u = UserModel(file())
        val d = Decoder(DICT, u)
        // Taps a little closer to "day": after "my" the word list's "way" still leads.
        val taps = mini("way", "day", 0.7f)
        val pairs = UserModel(file()).apply { repeat(3) { learn("my", "way"); learn("my", "day") } }
        assertEquals("way", Decoder(DICT, pairs).decode(taps, Mode.MINI, layout, "my", prev2 = "in").words.first().key)
        // After "my" both were typed as often; after "on my" only "way", after "in my" only "day".
        repeat(3) {
            u.learn("my", "way", prev2 = "on")
            u.learn("my", "day", prev2 = "in")
        }
        assertEquals("way", d.decode(taps, Mode.MINI, layout, "my", prev2 = "on").words.first().key)
        assertEquals("day", d.decode(taps, Mode.MINI, layout, "my", prev2 = "in").words.first().key)
    }

    private companion object {
        val ASSETS = File("src/main/assets")
        val DICT: Dictionary = run {
            val wrong = File(ASSETS, Dictionary.MISSPELLINGS_ASSET).inputStream().use(Dictionary::readMisspellings)
            val next = File(ASSETS, Dictionary.NEXT_ASSET).inputStream().use(Dictionary::readNext)
            File(ASSETS, Dictionary.OPEN_ASSET).inputStream().use { Dictionary.loadOpen(it, wrong, emptyMap(), next) }
        }
    }
}
