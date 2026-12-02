package com.brownllama.continuum.fixes

import com.brownllama.continuum.Prefs
import com.brownllama.continuum.prediction.Decoder
import com.brownllama.continuum.prediction.Dictionary
import com.brownllama.continuum.prediction.TextContext
import com.brownllama.continuum.prediction.UserModel
import com.brownllama.continuum.prediction.UserModel.Companion.START
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * What the user typed after two words in a row ("go home" → "now", "at home" → "today"): learned,
 * predicted, taken back with the word, kept in the file, and forgotten with it.
 */
@RunWith(RobolectricTestRunner::class)
class TwoWordMemoryTest {
    private fun file() = File.createTempFile("user", ".tsv").also { it.delete() }

    @Test fun `the two words before decide what follows, where one word can't`() {
        val u = UserModel(file())
        val d = Decoder(DICT, u)
        repeat(3) {
            u.learn("home", "now", prev2 = "go")
            u.learn("home", "today", prev2 = "at")
        }
        // After "home" alone the two are tied; after "go home" and "at home" each leads.
        val afterGo = d.predict("home", false, 3, prev2 = "go")
        val afterAt = d.predict("home", false, 3, prev2 = "at")
        assertTrue(afterGo.toString(), afterGo.indexOf("now") in 0 until afterGo.indexOf("today").let { if (it < 0) 3 else it })
        assertTrue(afterAt.toString(), afterAt.indexOf("today") in 0 until afterAt.indexOf("now").let { if (it < 0) 3 else it })
        assertEquals("now", afterGo.first())
        assertEquals("today", afterAt.first())
    }

    @Test fun `without the word two back predictions are as before`() {
        val u = UserModel(file())
        repeat(5) { u.learn("home", "today", prev2 = "at") }
        val v = UserModel(file())
        repeat(5) { v.learn("home", "today") }
        assertEquals(Decoder(DICT, v).predict("home", false, 3), Decoder(DICT, u).predict("home", false, 3))
    }

    @Test fun `a word taken back takes its triple with it`() {
        val u = UserModel(file())
        u.learn("my", "way", prev2 = "on")
        assertEquals(1, u.tripleCount("on", "my", "way"))
        u.unlearn("my", "way", prev2 = "on")
        assertEquals(0, u.tripleCount("on", "my", "way"))
        assertEquals(0, u.followers2("on", "my"))
    }

    @Test fun `nothing is learned after the sentence start as a pair, and unknown words learn no triple`() {
        val u = UserModel(file())
        u.learn(START, "hi", prev2 = "x")
        u.learn("there", "friend", prev2 = null)
        u.learn(null, "alone", prev2 = "x")
        assertEquals(0, u.followers2("x", START))
        assertEquals(0, u.followers2(null, "there"))
        assertEquals(0, u.followers2("x", null))
    }

    @Test fun `triples are saved, read back, and older files without them still load`() {
        val f = file()
        val u = UserModel(f)
        repeat(2) { u.learn("my", "way", prev2 = "on") }
        u.flush()
        assertTrue(f.readLines().any { it == "t\ton\tmy\tway\t2" })
        assertEquals(2, UserModel(f).tripleCount("on", "my", "way"))
        // A file written before triples existed.
        val today = System.currentTimeMillis() / (24L * 60 * 60 * 1000)
        val old = file().apply { writeText("u\tway\t3\t$today\nb\tmy\tway\t3\n") }
        val o = UserModel(old)
        assertEquals(3, o.count("way"))
        assertEquals(0, o.followers2("on", "my"))
    }

    @Test fun `forgetting a word drops every triple it is in, and clearing drops them all`() {
        val u = UserModel(file())
        u.learn("my", "way", prev2 = "on")
        u.learn("way", "home", prev2 = "my")
        u.learn("my", "car", prev2 = "on")
        u.forget("way", "way")
        assertEquals(0, u.tripleCount("on", "my", "way"))
        assertEquals(0, u.followers2("my", "way"))
        assertEquals(1, u.tripleCount("on", "my", "car"))
        u.clear()
        assertEquals(0, u.followers2("on", "my"))
    }

    @Test fun `the last two words are read from the text`() {
        assertEquals("my" to "on", TextContext.previousWords("I'm on my "))
        assertEquals("im" to START, TextContext.previousWords("I'm "))
        assertEquals("im" to START, TextContext.previousWords("Done. I'm "))
        assertEquals("im" to START, TextContext.previousWords("ok\nI'm "))
        assertEquals("im" to null, TextContext.previousWords("2 I'm "))
        assertEquals("my" to "on", TextContext.previousWords("on, my "))
        assertEquals(null to null, TextContext.previousWords("Done. "))
        // Cut off by the window: the word before can't be known.
        val long = "x".repeat(TextContext.WINDOW - 3) + " hi"
        assertEquals("hi" to null, TextContext.previousWords(long.takeLast(TextContext.WINDOW)))
    }

    @Test fun `typed in the keyboard, a phrase comes back after its first two words`() {
        val k = Keyboard(mapOf(Prefs.MODE to "full"))
        k.focus()
        k.waitReady()
        fun say(vararg words: String) {
            for (w in words) { k.type(w); k.space(); k.idle() }
        }
        repeat(3) {
            say("we", "go", "home", "now")
            say("we", "are", "at", "home", "today")
        }
        k.blur()
        k.focus(text = "so we go home ")
        assertEquals(k.bar.toString(), "now", k.bar.firstOrNull { it == "now" || it == "today" })
        k.blur()
        k.focus(text = "so we are at home ")
        assertEquals(k.bar.toString(), "today", k.bar.firstOrNull { it == "now" || it == "today" })
    }

    @Test fun `a word taken back with backspace takes back its triple too`() {
        val k = Keyboard(mapOf(Prefs.MODE to "full"))
        k.focus()
        k.waitReady()
        for (w in listOf("on", "my", "way")) { k.type(w); k.space(); k.idle() }
        assertEquals(1, k.ime.user.tripleCount("on", "my", "way"))
        k.ime.onBackspace()
        k.idle()
        assertEquals(0, k.ime.user.tripleCount("on", "my", "way"))
        assertFalse(k.text, k.text.endsWith("way "))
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
