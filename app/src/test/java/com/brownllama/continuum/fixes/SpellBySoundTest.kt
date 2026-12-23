package com.brownllama.continuum.fixes

import com.brownllama.continuum.Prefs
import com.brownllama.continuum.prediction.Dictionary
import com.brownllama.continuum.prediction.SoundIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** An English word spelled the way it sounds, in full mode, is found by its sound, however different its letters. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SpellBySoundTest {
    private fun keyboard(vararg more: Pair<String, Any>) = Keyboard(
        mapOf(Prefs.MODE to "full", Prefs.LAYOUT to "qwertz", Prefs.LANGUAGE to "en", Prefs.AUTOCORRECT to true, *more),
    ).also { it.waitReady() }

    private fun Keyboard.typed(before: String, word: String): String {
        focus(text = before); type(word); space(); idle()
        return text.removePrefix(before).trim()
    }

    @Test fun `space writes the word it sounds like`() {
        val k = keyboard()
        for ((typed, word) in listOf(
            "kwestion" to "question", "fotografer" to "photographer", "televizhun" to "television", "explanashun" to "explanation",
            "kwolity" to "quality", "delishus" to "delicious", "enuff" to "enough", "nefew" to "nephew",
        )) assertEquals(word, k.typed("", typed))
    }

    @Test fun `the bar offers it where that is less sure`() {
        val k = keyboard()
        for ((typed, word) in listOf("newmonia" to "pneumonia", "konshense" to "conscience", "sikology" to "psychology", "masheen" to "machine")) {
            k.focus(); k.type(typed)
            assertTrue("$typed: ${k.bar}", word in k.bar.take(3))
        }
    }

    @Test fun `with autocorrect off it is only offered`() {
        val k = keyboard(Prefs.AUTOCORRECT to false)
        k.focus(); k.type("kwestion")
        assertTrue(k.bar.toString(), "question" in k.bar)
        k.space()
        assertEquals("kwestion ", k.text)
    }

    @Test fun `a word that is one stays, however it sounds`() {
        val k = keyboard()
        for (w in listOf("their", "there", "whether", "weather", "principal", "principle", "stationary", "fisher")) assertEquals(w, k.typed("", w))
    }

    @Test fun `a name that sounds like nothing known stays`() {
        val k = keyboard()
        for (w in listOf("konohana", "pachamama", "frappuccino")) assertEquals(w, k.typed("we saw ", w))
    }

    @Test fun `with both languages on it works too`() {
        val k = keyboard(Prefs.BOTH_LANGUAGES to true)
        assertEquals("question", k.typed("this is a good ", "kwestion"))
    }

    @Test fun `spellings of one sound are close, other words are not`() {
        val dict = File("src/main/assets/words.txt").inputStream().use { Dictionary.loadOpen(it, emptyMap(), emptyMap(), emptyMap()) }
        val index = SoundIndex(dict)
        fun apart(typed: String, word: String) = index.Typed(typed).distance(dict.indexOf(word), 9f)
        for ((typed, word) in listOf("nolej" to "knowledge", "nite" to "night", "ruff" to "rough", "sikology" to "psychology", "det" to "debt", "skool" to "school", "kemist" to "chemist", "ofishal" to "official")) {
            assertTrue("$typed / $word: ${apart(typed, word)}", apart(typed, word) <= 1.3f)
        }
        for ((typed, word) in listOf("nolej" to "college", "ruff" to "tough", "kwestion" to "western")) {
            assertTrue("$typed / $word: ${apart(typed, word)}", apart(typed, word) > 1.3f)
        }
    }
}
