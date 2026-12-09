package com.brownllama.continuum.fixes

import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import com.brownllama.continuum.Prefs
import com.brownllama.continuum.prediction.Tap
import com.brownllama.continuum.keyboard.KeyLayout
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A field that takes the composing span off the word at once (some banking apps) still gets the decoded word. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PlainWordFieldTest {
    private fun keyboard(mode: String = "mini") = Keyboard(mapOf(Prefs.MODE to mode, Prefs.LAYOUT to "qwerty")).also { it.waitReady() }

    /** Focuses a field that keeps the composing text but drops its span, and tells the keyboard so, as such an app does. */
    private fun Keyboard.focusDropping(text: String = "", readable: Boolean = true) {
        // Apps say where the cursor starts, as a real field does.
        focus(info().apply { initialSelStart = text.length; initialSelEnd = text.length }, text)
        val inner = ime.ic!!
        ime.ic = object : InputConnectionWrapper(inner, true) {
            override fun setComposingText(t: CharSequence?, pos: Int): Boolean {
                val r = super.setComposingText(t, pos)
                super.finishComposingText()
                return r
            }
            // Some apps don't let the keyboard read the field.
            override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence? = if (readable) super.getTextBeforeCursor(n, flags) else null
        }
    }

    /** Taps [word]'s letters one by one, the app reporting after each that nothing is composing. */
    private fun Keyboard.typeSlowly(word: String, full: Boolean = false) {
        val layout = KeyLayout.named("qwerty")
        for (ch in word) {
            val old = edit.selectionStart
            val c = ch - 'a'
            ime.onLetterTap(if (full) Tap(layout.fullX[c], layout.fullY[c]) else Tap(layout.miniSlot[c].toFloat(), 0f))
            shadowOfIdle(500)
            ime.onUpdateSelection(old, old, edit.selectionStart, edit.selectionEnd, -1, -1)
        }
    }

    private fun Keyboard.shadowOfIdle(ms: Long) =
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(ms))

    private fun normally(word: String): String {
        val k = keyboard()
        k.focus(text = "my ")
        k.type(word); k.space()
        return k.text
    }

    @Test fun `the decoded word replaces the letters tapped`() {
        val want = normally("friends")
        val k = keyboard()
        k.focusDropping("my ")
        k.typeSlowly("friends")
        k.space()
        assertEquals(want, k.text)
    }

    @Test fun `two words in a row`() {
        val k = keyboard()
        k.focusDropping("")
        k.typeSlowly("hello"); k.space()
        k.typeSlowly("there"); k.space()
        assertEquals("hello there ", k.text)
    }

    @Test fun `backspace takes one letter off, and the whole word when it is the last`() {
        val k = keyboard()
        k.focusDropping("my ")
        k.typeSlowly("house")
        k.ime.onBackspace()
        assertEquals("my hous", k.text)
        repeat(4) { k.ime.onBackspace() }
        assertEquals("my ", k.text)
    }

    @Test fun `moving the cursor away ends the word where it is`() {
        val k = keyboard()
        k.focusDropping("my ")
        k.typeSlowly("house")
        k.moveCursor(0)
        k.typeSlowly("the")
        assertEquals("themy house", k.text)
    }

    @Test fun `a field that can't be read still gets the decoded word`() {
        val want = normally("friends")
        val k = keyboard()
        k.focusDropping("my ", readable = false)
        k.typeSlowly("friends")
        k.space()
        assertEquals(want, k.text)
    }

    @Test fun `full mode keeps an i inside a word small`() {
        for (readable in listOf(true, false)) {
            val k = keyboard("full")
            k.focusDropping("my ", readable)
            k.typeSlowly("big", full = true)
            k.space()
            assertEquals("my big ", k.text)
        }
    }
}
