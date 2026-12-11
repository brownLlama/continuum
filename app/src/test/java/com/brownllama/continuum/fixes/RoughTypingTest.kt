package com.brownllama.continuum.fixes

import android.view.inputmethod.EditorInfo
import com.brownllama.continuum.Prefs
import com.brownllama.continuum.UNDO_MARK
import com.brownllama.continuum.keyboard.KeyLayout
import com.brownllama.continuum.prediction.Tap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Full mode: one-letter words, a last letter left out, the word before fixed by the next one, and space-bar slips. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RoughTypingTest {
    private val layout = KeyLayout.QWERTZ

    private fun keyboard() = Keyboard(mapOf(Prefs.MODE to "full", Prefs.LAYOUT to "qwertz", Prefs.AUTOCORRECT to true))
        .also { it.waitReady() }

    /** Taps each letter of [letters] right on its key. */
    private fun Keyboard.keys(letters: String) {
        for (ch in letters) ime.onLetterTap(Tap(layout.fullX[ch - 'a'], layout.fullY[ch - 'a']))
    }

    /** Taps space in the middle of the space bar (or at [x], [y]). */
    private fun Keyboard.spaceAt(x: Float = 5f, y: Float = 3.5f) = ime.onSpace(Tap(x, y))

    /** Types [words], each tapped right on its keys and followed by a space. */
    private fun Keyboard.words(vararg words: String) = words.forEach { keys(it); spaceAt() }

    // ---- one-letter words ------------------------------------------------------------------------------------------

    @Test fun `a letter that is no word is corrected to the one-letter word meant`() {
        val k = keyboard()
        k.focus()
        k.words("have")
        k.keys("s"); k.spaceAt() // next to "a"
        k.words("look")
        assertEquals("have a look ", k.text)
    }

    @Test fun `a one-letter word stays as typed`() {
        val k = keyboard()
        k.focus()
        k.words("have", "a", "look")
        assertEquals("have a look ", k.text)
    }

    // ---- the last letter left out ------------------------------------------------------------------------------------

    @Test fun `a word missing its last letter is finished by space`() {
        val k = keyboard()
        k.focus()
        k.words("see", "you", "tomorro")
        assertEquals("see you tomorrow ", k.text)
    }

    @Test fun `a real word one letter short stays as typed`() {
        val k = keyboard()
        k.focus()
        k.words("it", "is", "thin")
        assertEquals("it is thin ", k.text)
    }

    // ---- the word before, once the next one is known -------------------------------------------------------------------

    @Test fun `the next word fixes the word before`() {
        val k = keyboard()
        k.focus()
        k.words("the", "shop", "us", "closed")
        assertEquals("the shop is closed ", k.text)
        k.words("it", "way", "going")
        assertEquals("the shop is closed it was going ", k.text)
    }

    @Test fun `the fix can be undone from the bar`() {
        val k = keyboard()
        k.focus()
        k.words("the", "shop", "us", "closed")
        assertEquals("the shop is closed ", k.text)
        assertEquals(UNDO_MARK + "us", k.bar.first())
        k.ime.onSuggestion(0)
        assertEquals("the shop us closed ", k.text)
        // Put back, it is learned as the user's way of writing it: not fixed again.
        k.focus()
        k.words("the", "shop", "us", "closed")
        assertEquals("the shop us closed ", k.text)
    }

    @Test fun `words typed right stay as they are`() {
        val k = keyboard()
        k.focus()
        k.words("the", "sun", "is", "up", "so", "we", "go", "out")
        assertEquals("the sun is up so we go out ", k.text)
    }

    @Test fun `a word picked from the bar is not fixed afterwards`() {
        val k = keyboard()
        k.focus()
        k.words("the", "shop")
        k.keys("us")
        k.ime.onSuggestion(k.ime.suggestionSlots.indexOf("us"))
        k.words("closed")
        assertEquals("the shop us closed ", k.text)
    }

    @Test fun `nothing is fixed after the fact in a field without suggestions`() {
        val k = keyboard()
        k.focus(k.info(type = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS))
        k.words("the", "shop", "us", "closed")
        assertEquals("the shop us closed ", k.text)
    }

    // ---- space-bar slips ---------------------------------------------------------------------------------------------

    @Test fun `a space tapped right under a letter is joined back into the word`() {
        val k = keyboard()
        k.focus()
        k.words("call", "this")
        k.keys("num"); k.spaceAt(6f, 3.15f) // the "b", low onto the space bar
        k.keys("er"); k.spaceAt()
        assertEquals("call this number ", k.text)
        assertEquals(UNDO_MARK + "num er", k.bar.first())
    }

    @Test fun `a space tapped low on the space bar is a space`() {
        val k = keyboard()
        k.focus()
        k.keys("call"); k.spaceAt(6f, 3.8f)
        k.keys("her"); k.spaceAt()
        assertEquals("call her ", k.text)
    }

    @Test fun `a letter tapped low over the space bar between two words is the space`() {
        val k = keyboard()
        k.focus()
        k.words("i", "saw")
        k.keys("the")
        k.ime.onLetterTap(Tap(5f, 2.85f)) // low on the "v", over the space bar
        k.keys("dog"); k.spaceAt()
        assertTrue(k.text, k.text.endsWith("the dog "))
    }

    @Test fun `a word read again is set aside and then put back exactly`() {
        val u = com.brownllama.continuum.prediction.UserModel(java.io.File.createTempFile("user", ".tsv").also { it.delete() })
        u.learn("<s>", "the"); u.learn("the", "shop", prev2 = "<s>"); u.learn("shop", "us", prev2 = "the")
        u.learn("<s>", "us")
        val before = listOf(u.count("us"), u.bigramCount("shop", "us"), u.followers("shop"), u.total.toInt(), u.tripleCount("the", "shop", "us"))
        val inside = u.without("shop", "us", "the") {
            listOf(u.count("us"), u.bigramCount("shop", "us"), u.followers("shop"), u.total.toInt(), u.tripleCount("the", "shop", "us"))
        }
        assertEquals(listOf(1, 0, 0, 3, 0), inside)
        assertEquals(before, listOf(u.count("us"), u.bigramCount("shop", "us"), u.followers("shop"), u.total.toInt(), u.tripleCount("the", "shop", "us")))
    }

    @Test fun `in an incognito field the fixes still work`() {
        val k = keyboard()
        k.focus(k.info(options = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING))
        k.words("the", "shop", "us", "closed")
        assertEquals("the shop is closed ", k.text)
    }
}
