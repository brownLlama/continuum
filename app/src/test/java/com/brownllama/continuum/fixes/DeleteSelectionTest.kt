package com.brownllama.continuum.fixes

import com.brownllama.continuum.Prefs
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** With text selected, a swipe left deletes it, as backspace does, and not the word before it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DeleteSelectionTest {
    private fun keyboard(text: String, from: Int, to: Int) = Keyboard(mapOf(Prefs.LANGUAGE to "en")).also {
        it.waitReady()
        it.focus(text = text)
        it.edit.setSelection(from, to)
        it.ime.onUpdateSelection(text.length, text.length, from, to, -1, -1)
        it.idle()
    }

    @Test fun `the swipe deletes just the selected text`() {
        val k = keyboard("alpha beta gamma", 6, 10)
        k.swipe(-300f, 0f)
        assertEquals("alpha  gamma", k.text)
        assertEquals(6, k.edit.selectionStart)
        // Nothing is selected any more: the next one takes the word before.
        k.ime.onDeleteWord()
        assertEquals(" gamma", k.text)
    }

    @Test fun `also right after a word was typed`() {
        val k = Keyboard(mapOf(Prefs.LANGUAGE to "en", Prefs.MODE to "full")).also { it.waitReady(); it.focus() }
        k.type("hello"); k.space()
        k.edit.setSelection(0, 5)
        k.ime.onUpdateSelection(6, 6, 0, 5, -1, -1)
        k.ime.onDeleteWord()
        assertEquals(" ", k.text)
    }

    @Test fun `backspace does as before`() {
        val k = keyboard("alpha beta gamma", 6, 10)
        k.ime.onBackspace()
        assertEquals("alpha  gamma", k.text)
    }
}
