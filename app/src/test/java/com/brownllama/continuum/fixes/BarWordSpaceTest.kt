package com.brownllama.continuum.fixes

import com.brownllama.continuum.Prefs
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A next word picked from the bar right after a word gets a space first ("good|" + luck: "good luck", not "goodluck"). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BarWordSpaceTest {
    private fun keyboard(vararg more: Pair<String, Any>) =
        Keyboard(mapOf(Prefs.LAYOUT to "qwertz", Prefs.LANGUAGE to "en", *more)).also { it.waitReady() }

    private fun Keyboard.pickFirst(): String {
        val word = bar.first()
        ime.onSuggestion(ime.suggestionSlots.indexOf(word)); idle()
        return word
    }

    @Test fun `right after a word`() {
        val k = keyboard()
        k.focus(text = "good")
        val w = k.pickFirst()
        assertEquals("good $w ", k.text)
        assertEquals(1, k.ime.user.bigramCount("good", w))
    }

    @Test fun `after a switch of modes in the middle of a word`() {
        val k = keyboard()
        k.focus()
        k.type("good"); k.ime.onModeToggle()
        assertEquals("good ${k.pickFirst()} ", k.text)
    }

    @Test fun `after a full stop, but not after a space, a quote or a bracket`() {
        for ((before, space) in listOf("Done." to " ", "Well," to " ", "good " to "", "he said \"" to "", "(" to "", "" to "")) {
            val k = keyboard()
            k.focus(text = before)
            assertEquals("$before$space${k.pickFirst()} ", k.text)
        }
    }

    @Test fun `a deleted word goes back right where it was`() {
        val k = keyboard(Prefs.MODE to "full")
        k.focus(text = "(good")
        k.ime.onDeleteWord()
        k.ime.onSuggestion(k.ime.suggestionSlots.indexOf(k.bar.first())); k.idle()
        val once = k.text
        assertEquals("no space of its own in front: '$once'", once.trimStart(), once)
    }
}
