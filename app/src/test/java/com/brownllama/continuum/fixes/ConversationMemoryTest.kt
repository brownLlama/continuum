package com.brownllama.continuum.fixes

import android.view.inputmethod.EditorInfo
import com.brownllama.continuum.Prefs
import com.brownllama.continuum.keyboard.KeyLayout
import com.brownllama.continuum.prediction.ConversationMemory
import com.brownllama.continuum.prediction.Decoder
import com.brownllama.continuum.prediction.Dictionary
import com.brownllama.continuum.prediction.Mode
import com.brownllama.continuum.prediction.Tap
import com.brownllama.continuum.prediction.UserModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.Random

/**
 * What the conversation in an app is about: the words typed there lately count more, for a while,
 * in memory only, and never from private fields.
 */
@RunWith(RobolectricTestRunner::class)
class ConversationMemoryTest {
    private var clock = 1_000_000L
    private val memory = ConversationMemory { clock }

    @Test fun `words count while the conversation lasts, and fade with more words and with time`() {
        memory.typed("chat", "dentist")
        assertEquals(1f, memory.recent("chat")!!.weight("dentist"), 0.01f)
        repeat(ConversationMemory.WORD_HALF_LIFE.toInt()) { memory.typed("chat", "and") }
        assertEquals(0.5f, memory.recent("chat")!!.weight("dentist"), 0.02f)
        clock += ConversationMemory.TIME_HALF_LIFE_MS.toLong()
        assertEquals(0.25f, memory.recent("chat")!!.weight("dentist"), 0.02f)
        clock += 10 * ConversationMemory.TIME_HALF_LIFE_MS.toLong()
        assertEquals("faded away", 0f, memory.recent("chat")?.weight("dentist") ?: 0f, 0f)
    }

    @Test fun `each app has its own conversation`() {
        memory.typed("chat", "dentist")
        assertNull(memory.recent("mail"))
        assertEquals(0f, memory.recent("chat")!!.weight("concert"), 0f)
    }

    @Test fun `a word taken back leaves the conversation, and the field's words count once however often it opens`() {
        memory.typed("chat", "dennis")
        memory.untyped("chat", "dennis")
        assertNull(memory.recent("chat"))
        repeat(5) { memory.seen("mail", listOf("invoice", "march")) }
        assertEquals(ConversationMemory.FIELD_WEIGHT, memory.recent("mail")!!.weight("invoice"), 0.01f)
    }

    @Test fun `it stays small`() {
        for (i in 0 until ConversationMemory.MAX_WORDS + 100) memory.typed("chat", "w" + i.toString(26).map { 'a' + it.digitToInt(26) }.joinToString(""))
        assertTrue(memory.recent("chat")!!.words.size <= ConversationMemory.MAX_WORDS)
    }

    @Test fun `topic words are read right from sloppy taps more often once they came up`() {
        val layout = KeyLayout.named("qwertz")
        val words = listOf("dentist", "concert", "invoice", "hiking", "sushi", "cousin", "laptop", "garage", "tickets", "printer")
        fun rate(withMemory: Boolean): Int {
            val d = Decoder(DICT, UserModel(File.createTempFile("user", ".tsv").also { it.delete() }))
            val m = ConversationMemory { clock }
            if (withMemory) for (w in words) m.typed("chat", w)
            d.recent = m.recent("chat")
            val rnd = Random(5)
            var ok = 0
            repeat(20) {
                for (w in words) {
                    val taps = w.map { Tap(layout.miniSlot[it - 'a'] + rnd.nextGaussian().toFloat() * 1.1f, 0f) }
                    if (d.decode(taps, Mode.MINI, layout, "the").words.firstOrNull()?.key == w) ok++
                }
            }
            return ok
        }
        val without = rate(false)
        val with = rate(true)
        assertTrue("$without -> $with of 200", with >= without + 20)
    }

    @Test fun `in the keyboard, typing feeds it, backspace takes back, private fields and other apps don't`() {
        val k = Keyboard(mapOf(Prefs.MODE to "full"))
        k.focus()
        k.waitReady()
        for (w in listOf("see", "the", "dentist")) { k.type(w); k.space(); k.idle() }
        assertTrue(k.ime.conversation.recent("test.app")!!.weight("dentist") > 0.9f)
        k.ime.onBackspace(); k.idle()
        assertEquals(0f, k.ime.conversation.recent("test.app")!!.weight("dentist"), 0.01f)
        k.blur()
        // An incognito field adds nothing.
        k.focus(k.info(options = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING))
        for (w in listOf("secret", "plans")) { k.type(w); k.space(); k.idle() }
        assertEquals(0f, k.ime.conversation.recent("test.app")!!.weight("secret"), 0f)
        k.blur()
        // Another app sees none of it.
        k.focus(k.info().apply { packageName = "other.app" })
        assertNull(k.ime.conversation.recent("other.app"))
        k.blur()
        // The words already in a field count.
        k.focus(text = "About the invoice from March ")
        assertTrue(k.ime.conversation.recent("test.app")!!.weight("invoice") >= ConversationMemory.FIELD_WEIGHT - 0.01f)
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
