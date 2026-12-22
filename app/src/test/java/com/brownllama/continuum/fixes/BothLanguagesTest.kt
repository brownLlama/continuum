package com.brownllama.continuum.fixes

import android.view.inputmethod.EditorInfo
import com.brownllama.continuum.Prefs
import com.brownllama.continuum.keyboard.KeyLayout
import com.brownllama.continuum.prediction.Decoder
import com.brownllama.continuum.prediction.Dictionary
import com.brownllama.continuum.prediction.Language
import com.brownllama.continuum.prediction.Mode
import com.brownllama.continuum.prediction.Tap
import com.brownllama.continuum.prediction.TextContext
import com.brownllama.continuum.prediction.TwoLanguages
import com.brownllama.continuum.userFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** "German and English together": both word lists read the same taps, each word in its own language. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BothLanguagesTest {

    /** Tests that hold the network's work back put the usual at-once running back. */
    @After fun runAtOnce() {
        Decoder.netExecutor = java.util.concurrent.Executor { it.run() }
    }
    private val layout = KeyLayout.QWERTZ

    private fun keyboard(main: String = "en", both: Boolean = true, mode: String = "mini") = Keyboard(
        mapOf(Prefs.MODE to mode, Prefs.LAYOUT to "qwertz", Prefs.LANGUAGE to main, Prefs.BOTH_LANGUAGES to both, Prefs.AUTOCORRECT to true),
    ).also { it.waitReady() }

    /** Types [text] with its plain letters, right on the keys. */
    private fun Keyboard.write(text: String) = text.split(' ').forEach { w ->
        type(Dictionary.keyOf(w)!!)
        space()
    }

    @Test fun `both languages come out whichever is the main one, each written its own way`() {
        for (main in listOf("en", "de")) {
            val k = keyboard(main)
            for (text in listOf("ich habe keine Zeit", "I have no time", "wir gehen morgen ins Kino", "we don't know what happened")) {
                k.focus()
                k.write(text)
                assertEquals("main $main", text, k.text.trim())
            }
        }
    }

    @Test fun `the language can change in the middle of a text`() {
        val k = keyboard()
        k.focus()
        k.write("I am at the station")
        k.write("kannst du mich bitte abholen")
        k.write("thank you so much")
        assertEquals("I am at the station kannst du mich bitte abholen thank you so much", k.text.trim())
    }

    @Test fun `the words before tell the language of what fits both`() {
        val k = keyboard()
        val d = k.ime.decoder as TwoLanguages
        d.prior = 0.5f
        d.readAfter(listOf("ich", "habe", "das"))
        assertTrue("${d.share(Language.DE)}", d.share(Language.DE) > 0.9f)
        d.readAfter(listOf("ich", "habe", "das", "they", "have", "been"))
        assertTrue("${d.share(Language.EN)}", d.share(Language.EN) > 0.9f)
        // A name in neither list changes little, and one loanword isn't a switch yet.
        d.readAfter(listOf("ich", "habe", "das", "zorbix"))
        assertTrue(d.share(Language.DE) > 0.85f)
        assertEquals(1f, d.share(Language.DE) + d.share(Language.EN), 1e-5f)
    }

    @Test fun `each word is learned in its own language, and taken back from there`() {
        val k = keyboard()
        k.focus()
        k.write("wir brauchen ein neues Haus")
        assertEquals(1, k.ime.userFor(Language.DE).count("haus"))
        assertEquals(0, k.ime.userFor(Language.EN).count("haus"))
        k.focus()
        k.write("we need a new house")
        assertEquals(1, k.ime.userFor(Language.EN).count("house"))
        assertEquals(0, k.ime.userFor(Language.DE).count("house"))
        k.ime.onBackspace()
        assertEquals("reopened: taken back", 0, k.ime.userFor(Language.EN).count("house"))
    }

    @Test fun `a new word learned in one language comes back in a text of the other`() {
        val k = keyboard(mode = "full")
        k.focus()
        k.write("ich fahre nach")
        k.ime.onModeToggle(); k.ime.onModeToggle()
        // Spelled out in the full keyboard, as typed.
        k.type("pokhara"); k.ime.onSuggestion(k.ime.suggestionSlots.indexOf("pokhara"))
        k.focus()
        k.write("we are going to")
        k.type("pokhara")
        k.space()
        assertEquals("we are going to pokhara", k.text.trim())
    }

    @Test fun `the next word tells which language the one before was in`() {
        val k = keyboard(main = "en")
        k.focus()
        // Between "die" and "due", at the start of an English keyboard's text.
        for ((a, b) in "die".zip("due")) {
            val from = layout.miniSlot[a - 'a']
            k.ime.onLetterTap(Tap(from + (layout.miniSlot[b - 'a'] - from) * 0.6f, 0f))
        }
        k.space()
        k.write("Frau")
        assertEquals("die Frau", k.text.trim())
    }

    @Test fun `the next text in an app starts in the language last typed there`() {
        val k = keyboard()
        val d = k.ime.decoder as TwoLanguages
        k.focus()
        assertTrue(d.share(Language.EN) > 0.7f)
        k.write("ich komme heute etwas später")
        k.blur()
        k.focus()
        assertTrue("${d.share(Language.DE)}", d.share(Language.DE) > 0.7f)
        // The swipe chooses afresh.
        k.swipeUpLeft()
        k.swipeUpLeft()
        k.focus()
        assertTrue("${d.share(Language.EN)}", d.share(Language.EN) > 0.7f)
        // A private field leaves no trace of its language.
        k.focus(k.info(options = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING))
        k.write("ich komme heute etwas später")
        k.blur()
        k.focus()
        assertTrue("${d.share(Language.EN)}", d.share(Language.EN) > 0.7f)
    }

    @Test fun `switched off, one language is read as before`() {
        val k = keyboard(both = false)
        assertFalse(k.ime.decoder is TwoLanguages)
        k.focus()
        k.write("I have no time")
        assertEquals("I have no time", k.text.trim())
        assertEquals(1, k.ime.userFor(Language.EN).count("time"))
    }

    @Test fun `each language's network reads only the words since the sentence came into its language`() {
        val d = keyboard().ime.decoder as TwoLanguages
        d.sentence = listOf("ich", "habe", "keine", "time", "for", "this")
        assertEquals(listOf("time", "for", "this"), d.a.sentence)
        assertTrue(d.a.afterOther)
        // The German network starts afresh after English words, as at a sentence start.
        assertEquals(emptyList<String>(), d.b.sentence)
        assertTrue(d.b.afterOther)
        d.sentence = listOf("ich", "habe", "das")
        assertEquals(listOf("ich", "habe", "das"), d.b.sentence)
        assertFalse(d.b.afterOther)
        // What the decoder reads before the next word is what was worked out ahead: no wait on the first tap.
        d.sentence = listOf("ich", "habe", "the")
        assertEquals(listOf("the"), d.a.sentence)
        val queued = ArrayList<Runnable>()
        Decoder.netExecutor = java.util.concurrent.Executor { queued += it }
        d.prepare {}
        queued.forEach { it.run() }
        assertNotNull(d.a.net!!.cached(listOf("the")))
        d.decode(listOf(Tap(KeyLayout.QWERTZ.miniSlot['a' - 'a'].toFloat(), 0f)), Mode.MINI, KeyLayout.QWERTZ, "the", 8, true, true, false, "habe")
        assertEquals("not read again with the German word", null, d.a.net!!.cached(listOf("habe", "the")))
    }

    @Test fun `the sentence the cursor is in is read from its start`() {
        assertEquals(listOf("we", "are", "at"), TextContext.sentence("Done. We are at ", whole = true))
        assertEquals(listOf("so", "we"), TextContext.sentence("ok!\nso we ", whole = true))
        assertEquals(emptyList<String>(), TextContext.sentence("Done. ", whole = true))
        // Cut off by the window: its end still counts, from two words on.
        assertEquals(listOf("at", "home"), TextContext.sentence("ing at home ", whole = false))
        assertEquals(emptyList<String>(), TextContext.sentence("ing home ", whole = false))
    }

    @Test fun `the words of a text are read first to last`() {
        assertEquals(listOf("im", "at", "uber", "home"), TextContext.words("I'm at 5, über home ", whole = true))
        // A cut-off first word is left out.
        assertEquals(listOf("at", "home"), TextContext.words("ing at home. ", whole = false))
        assertEquals(emptyList<String>(), TextContext.words("", whole = true))
        assertEquals(listOf("ok"), TextContext.words("… ok! 🙂", whole = true))
    }
}
