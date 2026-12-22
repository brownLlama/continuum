package com.brownllama.continuum.fixes

import android.view.inputmethod.EditorInfo
import com.brownllama.continuum.Prefs
import com.brownllama.continuum.prediction.Dictionary
import com.brownllama.continuum.prediction.Language
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Everyday words that film subtitles lack or misspell (tools/words): there, typed as they are, and written properly. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ModernWordsTest {
    /** Types each of [words] in the middle of a sentence, each letter right on its key: they stay, with their capitals. */
    private fun check(language: String, before: String, words: String) {
        val k = Keyboard(
            mapOf(Prefs.MODE to "full", Prefs.LAYOUT to "qwertz", Prefs.AUTOCORRECT to true, Prefs.LANGUAGE to language),
        ).also { it.waitReady() }
        val list = words.trim().split(' ')
        assertEquals(list, list.map { w ->
            // Nothing is learned here, so every word stands on the list alone.
            k.focus(k.info(options = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING), text = "$before ")
            k.type(Dictionary.keyOf(w)!!)
            k.space()
            k.text.removePrefix("$before ").trim()
        })
    }

    @Test fun `English apps, phones and abbreviations are words`() = check(
        "en", "with the", "PayPal WhatsApp ChatGPT screenshot selfie podcast wifi app apps vaccine startup livestream idk tbh pdf url vpn",
    )

    @Test fun `German apps, phones and abbreviations are words`() = check(
        "de", "mit dem", "PayPal WhatsApp ChatGPT Screenshot herunterladen hochladen Homeoffice Ladekabel WLAN bzw usw evtl ggf Weihnachtsmarkt",
    )

    @Test fun `German nouns and names have their capital, other words don't`() = check(
        "de", "mit dem", "Geldwäsche Stichtag Innsbruck Commerzbank Schutzgeld GmbH Datenschutz stammende inhaltlich bundesweit happy",
    )

    @Test fun `new German words have their ß by today's rules`() =
        check("de", "mit dem", "Freistoß Ostpreußen Weinstraße Anschlusstreffer Schlusspfiff Beschlussfassung")

    @Test fun `common typos are not words`() {
        for (w in listOf("vorallem", "warscheinlich", "desweiteren", "vorraus", "koennte")) assertFalse(w, DE.contains(w))
        for (w in listOf("definately", "seperate", "lmpossible")) assertFalse(w, EN.contains(w) && !EN.isMisspelling(EN.indexOf(w)))
    }

    @Test fun `the lists hold no word twice`() {
        for (name in listOf("words.txt", "words_de.txt")) {
            val words = File(ASSETS, name).readLines().filter { !it.startsWith("#") }.map { it.substringBefore(' ') }
            assertTrue("$name: ${words.size}", words.size > 50_000)
            assertEquals(name, emptyList<String>(), words.groupBy { it.lowercase() }.filter { it.value.size > 1 }.keys.toList())
        }
    }

    private companion object {
        val ASSETS = File("src/main/assets")
        val EN: Dictionary = File(ASSETS, "words.txt").inputStream().use {
            Dictionary.loadOpen(it, File(ASSETS, Dictionary.MISSPELLINGS_ASSET).inputStream().use(Dictionary::readMisspellings))
        }
        val DE: Dictionary = File(ASSETS, "words_de.txt").inputStream().use {
            Dictionary.loadOpen(it, emptyMap(), emptyMap(), emptyMap(), Language.DE)
        }.also { it.language = Language.DE }
    }
}
