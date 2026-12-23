package com.brownllama.continuum.fixes

import com.brownllama.continuum.Prefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Letters typed right after a word already in the field go on with it, and never change what was there. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ContinueWordTest {
    private fun keyboard(mode: String = "mini", language: String = "en", both: Boolean = false) = Keyboard(
        mapOf(Prefs.MODE to mode, Prefs.LAYOUT to "qwertz", Prefs.LANGUAGE to language, Prefs.AUTOCORRECT to true, Prefs.BOTH_LANGUAGES to both),
    ).also { it.waitReady() }

    /** The field after [start] (the cursor at its end), the taps of [rest] and a space. */
    private fun goOn(start: String, rest: String, mode: String = "mini", language: String = "en", both: Boolean = false, dx: Float = 0f): String {
        val k = keyboard(mode, language, both)
        k.focus(text = start)
        k.type(rest, dx = dx); k.space(); k.idle()
        return k.text
    }

    @Test fun `the word goes on in both modes`() {
        for (mode in listOf("mini", "full")) {
            assertEquals("wonderful ", goOn("wonder", "ful", mode))
            assertEquals("played ", goOn("play", "ed", mode))
            assertEquals("understand ", goOn("under", "stand", mode))
            assertEquals("we were playing ", goOn("we were play", "ing", mode))
        }
    }

    @Test fun `rough taps are read with the letters before them`() {
        assertEquals("wonderful ", goOn("wonder", "ful", dx = 1f))
        assertEquals("playing ", goOn("play", "ing", dx = -1f))
    }

    @Test fun `what was there is never changed`() {
        for (stem in listOf("Xyzzy", "iPhone", "WONDER", "Wonder", "qqq", "a", "I")) for (rest in listOf("s", "ed", "ful", "stand")) {
            val out = goOn(stem, rest)
            assertTrue("$stem + $rest: $out", out.startsWith(stem))
        }
        assertEquals("Wonderful ", goOn("Wonder", "ful"))
        assertEquals("iPhones ", goOn("iPhone", "s"))
    }

    @Test fun `German letters stay, and a new noun joins on`() {
        assertEquals("schöner ", goOn("schön", "er", language = "de"))
        assertEquals("größer ", goOn("größ", "er", language = "de"))
        assertEquals("Straßen ", goOn("Straße", "n", language = "de"))
        assertEquals("schöner ", goOn("schön", "er", mode = "full", language = "de"))
        // Not a word of the list: the new letters are a word of their own, joined on in small letters.
        assertEquals("Lieblingsgarten ", goOn("Lieblings", "garten", language = "de"))
    }

    @Test fun `with both languages too`() {
        assertEquals("this is wonderful ", goOn("this is wonder", "ful", both = true))
        assertEquals("das ist schöner ", goOn("das ist schön", "er", both = true))
    }

    @Test fun `the bar shows the whole word`() {
        val k = keyboard()
        k.focus(text = "wonder")
        k.type("ful")
        assertTrue(k.bar.toString(), "wonderful" in k.bar)
        assertEquals("wonderful", k.text)
        k.ime.onSuggestion(k.ime.suggestionSlots.indexOf("wonderful"))
        assertEquals("wonderful ", k.text)
    }

    @Test fun `it is learned as one word, after the word before it`() {
        val k = keyboard("full")
        k.focus(text = "so zorb")
        k.type("ix"); k.space(); k.idle()
        assertEquals("so zorbix ", k.text)
        assertEquals(1, k.ime.learnedCount("zorbix"))
        assertEquals(0, k.ime.learnedCount("ix"))
        assertEquals(1, k.ime.user.bigramCount("so", "zorbix"))
        assertFalse("letters that were there weren't spelled out now", k.ime.user.isConfirmed("zorbix"))
    }

    @Test fun `backspace goes on into the letters that were there`() {
        for (mode in listOf("mini", "full")) {
            val k = keyboard(mode, "de")
            k.focus(text = "die größ")
            k.type("e")
            k.ime.onBackspace(); assertEquals("die größ", k.text)
            k.ime.onBackspace(); assertEquals("die grö", k.text)
            k.ime.onBackspace(); assertEquals("die gr", k.text)
            k.ime.onBackspace(); k.ime.onBackspace()
            assertEquals("die ", k.text)
        }
    }

    @Test fun `taken back by backspace and typed on, it still keeps what was there`() {
        val k = keyboard()
        k.focus(text = "Xyzzy")
        k.type("s"); k.space()
        k.ime.onBackspace()
        k.type("ed"); k.space()
        assertTrue(k.text, k.text.startsWith("Xyzzy"))
    }

    @Test fun `after a switch of modes in the middle of a word it goes on`() {
        val k = keyboard()
        k.focus()
        k.type("wonder"); k.ime.onModeToggle(); k.type("ful", full = true); k.space(); k.idle()
        assertEquals("wonderful ", k.text)
    }

    @Test fun `a new word after a space, a joiner or a number is read as before`() {
        assertEquals("good morning ", goOn("good ", "morning"))
        assertEquals("16th ", goOn("16", "th", mode = "full"))
        val k = keyboard()
        k.focus(text = "it was good")
        // Inside a word the letters after the cursor stay where they are.
        k.moveCursor(9)
        k.type("x")
        assertTrue(k.text, k.text.startsWith("it was go") && k.text.endsWith("od"))
    }

    @Test fun `selected text is typed over, not gone on with`() {
        val k = keyboard("full")
        k.focus(text = "say hello")
        k.edit.setSelection(4, 9)
        k.ime.onUpdateSelection(9, 9, 4, 9, -1, -1)
        k.type("thanks"); k.space(); k.idle()
        assertEquals("say thanks ", k.text)
    }
}
