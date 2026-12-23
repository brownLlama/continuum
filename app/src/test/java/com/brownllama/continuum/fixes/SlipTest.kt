package com.brownllama.continuum.fixes

import com.brownllama.continuum.Prefs
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** One slip in a word otherwise typed precisely (full mode): a letter left out, doubled up, or two the wrong way round. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SlipTest {
    private fun keyboard(language: String = "en") = Keyboard(
        mapOf(Prefs.MODE to "full", Prefs.LAYOUT to "qwertz", Prefs.LANGUAGE to language, Prefs.AUTOCORRECT to true),
    ).also { it.waitReady() }

    private fun Keyboard.typed(before: String, word: String): String {
        focus(text = before); type(word); space(); idle()
        return text.removePrefix(before).trim()
    }

    private fun check(k: Keyboard, vararg cases: Triple<String, String, String>) {
        for ((before, typed, word) in cases) assertEquals("$before[$typed]", word, k.typed(before, typed))
    }

    @Test fun `a letter left out`() = check(
        keyboard(),
        Triple("do you ", "lke", "like"), Triple("for a ", "resaurant", "restaurant"), Triple("i need more ", "mony", "money"),
        Triple("see you ", "laer", "later"), Triple("it was a happy ", "childhoo", "childhood"),
    )

    @Test fun `two letters the wrong way round, also where the letters are near another word's`() = check(
        keyboard(),
        Triple("answer the ", "quesiton", "question"), Triple("my ", "fahter", "father"), Triple("we are ", "cmoing", "coming"),
        Triple("back in ", "londno", "london"), Triple("look at ", "thsi", "this"),
    )

    @Test fun `a letter too many`() = check(
        keyboard(), Triple("we ", "wwaited", "waited"), Triple("come ", "wjith", "with"), Triple("where is my ", "phopne", "phone"),
    )

    @Test fun `the same in German`() = check(
        keyboard("de"), Triple("ich habe ", "gesten", "gestern"), Triple("das ist ", "wihctig", "wichtig"), Triple("wir ", "mssen", "müssen"),
    )

    @Test fun `words that are right stay, also with another one a letter longer`() {
        val k = keyboard()
        for ((before, word) in listOf("she is very " to "thin", "i have a " to "plan", "you can " to "see", "it is a " to "bat", "that is " to "your", "i like the " to "sun")) {
            assertEquals(word, k.typed(before, word))
        }
    }

    @Test fun `a name unlike any word stays as typed`() {
        val k = keyboard()
        for (w in listOf("amaterasu", "izanami", "konohana", "pokhara")) assertEquals(w, k.typed("we met ", w))
    }
}
