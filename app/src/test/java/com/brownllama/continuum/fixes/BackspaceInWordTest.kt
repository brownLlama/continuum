package com.brownllama.continuum.fixes

import com.brownllama.continuum.Prefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Backspace inside a word takes the last letter off the word as it is shown, and space keeps
 * what is left: "themes" becomes "theme", not whatever else the remaining taps could be ("their").
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BackspaceInWordTest {
    private fun keyboard(mode: String) =
        Keyboard(mapOf(Prefs.MODE to mode, Prefs.LAYOUT to "qwertz", Prefs.AUTOCORRECT to true)).also { it.waitReady() }

    @Test fun `mini mode keeps the word shown, less its last letter`() {
        val k = keyboard("mini")
        k.focus(text = "the "); k.type("themes")
        assertEquals("the themes", k.text)
        k.ime.onBackspace()
        assertEquals("the theme", k.text)
        // The taps' other readings are still offered.
        assertTrue(k.bar.toString(), k.bar.first() == "theme" && k.bar.size > 1)
        k.space()
        assertEquals("the theme ", k.text)
        k.focus(text = "so "); k.type("houses"); k.ime.onBackspace(); k.space()
        assertEquals("so house ", k.text)
    }

    @Test fun `each backspace takes one more letter`() {
        val k = keyboard("mini")
        k.focus(text = "her "); k.type("friends")
        repeat(3) { k.ime.onBackspace() }
        assertEquals("her frie", k.text)
        k.space()
        assertEquals("her frie ", k.text)
    }

    @Test fun `a word the list lacks is not autocorrected once a letter is taken off`() {
        val k = keyboard("full")
        k.focus(text = "my "); k.type("blorkens")
        k.ime.onBackspace()
        assertEquals("my blorken", k.text)
        k.space()
        assertEquals("my blorken ", k.text)
    }

    @Test fun `a word reopened after space loses just its last letter`() {
        val k = keyboard("full")
        k.focus(text = "the "); k.type("themes"); k.space()
        assertEquals("the themes ", k.text)
        k.ime.onBackspace() // reopens the word
        assertEquals("the themes", k.text)
        k.ime.onBackspace()
        assertEquals("the theme", k.text)
        k.space()
        assertEquals("the theme ", k.text)
    }

    @Test fun `typing on after a backspace reads the word afresh`() {
        val k = keyboard("full")
        k.focus(text = "the "); k.type("thw"); k.ime.onBackspace(); k.type("e"); k.space()
        assertEquals("the the ", k.text)
    }
}
