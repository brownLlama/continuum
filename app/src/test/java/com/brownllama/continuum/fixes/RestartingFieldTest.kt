package com.brownllama.continuum.fixes

import com.brownllama.continuum.Prefs
import com.brownllama.continuum.keyboard.KeyLayout
import com.brownllama.continuum.prediction.Tap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A field that restarts the keyboard after every letter (C24 does) still gets the decoded word. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RestartingFieldTest {
    private fun keyboard(mode: String) = Keyboard(mapOf(Prefs.MODE to mode, Prefs.LAYOUT to "qwertz")).also { it.waitReady() }

    /** The app's restart, as seen in C24: the composing span goes, then the field starts again with the cursor at the end. */
    private fun Keyboard.restart() {
        ime.ic!!.finishComposingText()
        val at = edit.selectionStart
        val i = info().apply { initialSelStart = at; initialSelEnd = at; fieldId = 7 }
        ime.onStartInput(i, true)
        ime.onStartInputView(i, true)
        idle()
    }

    private fun Keyboard.focusField(text: String) {
        focus(info().apply { initialSelStart = text.length; initialSelEnd = text.length; fieldId = 7 }, text)
    }

    /** Taps [word]'s letters, the app restarting after each (and after space). */
    private fun Keyboard.typeRestarting(word: String, full: Boolean) {
        val layout = KeyLayout.named("qwertz")
        for (ch in word) {
            val c = ch - 'a'
            ime.onLetterTap(if (full) Tap(layout.fullX[c], layout.fullY[c]) else Tap(layout.miniSlot[c].toFloat(), 0f))
            restart()
        }
    }

    private fun normally(mode: String, vararg words: String): String {
        val k = keyboard(mode)
        k.focus(text = "")
        for (w in words) { k.type(w); k.space() }
        return k.text
    }

    @Test fun `full mode keeps an i inside a word small`() {
        val k = keyboard("full")
        k.focusField("")
        k.typeRestarting("bitte", full = true); k.space(); k.restart()
        assertEquals("bitte ", k.text)
    }

    @Test fun `mini mode decodes the word`() {
        val want = normally("mini", "danke", "dir")
        val k = keyboard("mini")
        k.focusField("")
        k.typeRestarting("danke", full = false); k.space(); k.restart()
        k.typeRestarting("dir", full = false); k.space(); k.restart()
        assertEquals(want, k.text)
    }

    @Test fun `backspace still takes one letter off the word`() {
        val k = keyboard("full")
        k.focusField("")
        k.typeRestarting("bitte", full = true)
        k.ime.onBackspace(); k.restart()
        assertEquals("bitt", k.text)
    }

    @Test fun `a chat app sending the message starts the next one afresh`() {
        val want = normally("mini", "dir")
        val k = keyboard("mini")
        k.focusField("")
        k.type("danke"); k.space()
        // Sent: the app empties its field and restarts the keyboard in it.
        k.edit.setText(""); k.restart()
        assertNull("the word sent is not read again", k.ime.lastCommit)
        assertNull(k.ime.prevWord)
        k.type("dir"); k.space()
        assertEquals(want, k.text)
    }

    @Test fun `another field starts a new word`() {
        val k = keyboard("full")
        k.focusField("")
        k.typeRestarting("bi", full = true)
        val other = k.info().apply { initialSelStart = 0; initialSelEnd = 0; fieldId = 8 }
        k.edit.setText(""); k.ime.ic = k.edit.onCreateInputConnection(android.view.inputmethod.EditorInfo())
        k.ime.onStartInput(other, true); k.ime.onStartInputView(other, true)
        k.type("i", full = true); k.space()
        assertEquals("I ", k.text)
    }
}
