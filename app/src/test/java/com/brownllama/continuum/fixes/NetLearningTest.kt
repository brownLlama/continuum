package com.brownllama.continuum.fixes

import android.view.inputmethod.EditorInfo
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import com.brownllama.continuum.Prefs
import com.brownllama.continuum.flushNetLessons
import com.brownllama.continuum.prediction.Language
import com.brownllama.continuum.prediction.NextWordNet
import com.brownllama.continuum.unlearn
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

/** The next-word network learns from what the user types, keeps it in a file of its own, and forgets it on request. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NetLearningTest {
    private fun net(l: Language = Language.EN) = File("src/main/assets/${l.netAsset}").inputStream().use(NextWordNet::read)

    private fun chance(n: NextWordNet, words: List<String>, next: String) = n.logProb(n.lifts(words), n.id(next))

    @Test fun `what follows a sentence grows likelier there, and in sentences like it`() {
        val fresh = net()
        val taught = net()
        repeat(20) { taught.learn(listOf("i", "love"), "pizza") }
        assertTrue(chance(taught, listOf("i", "love"), "pizza") > chance(fresh, listOf("i", "love"), "pizza") + 1)
        assertTrue(chance(taught, listOf("we", "love"), "pizza") > chance(fresh, listOf("we", "love"), "pizza"))
        // A word the network doesn't know teaches it nothing.
        val other = net()
        other.learn(listOf("i", "love"), "zzxqv")
        assertEquals(0, other.unsaved)
    }

    @Test fun `what it learned is written and read back, only for the same network, and forgotten`() {
        val taught = net()
        repeat(5) { taught.learn(listOf("see", "you"), "tomorrow") }
        assertEquals(5, taught.unsaved)
        val bytes = ByteArrayOutputStream().also(taught::writeMine).toByteArray()
        assertEquals(0, taught.unsaved)
        val again = net()
        assertTrue(again.readMine(ByteArrayInputStream(bytes)))
        assertArrayEquals(taught.lifts(listOf("see", "you")), again.lifts(listOf("see", "you")), 1e-6f)
        assertFalse("another network's", net(Language.DE).readMine(ByteArrayInputStream(bytes)))
        assertFalse("a broken file", net().readMine(ByteArrayInputStream(bytes.copyOf(100))))
        again.forgetMine()
        assertArrayEquals(net().lifts(listOf("see", "you")), again.lifts(listOf("see", "you")), 1e-6f)
    }

    @Test fun `the keyboard teaches it what is typed, not a word taken back or typed in private, and clears it`() {
        val k = Keyboard(mapOf(Prefs.MODE to "full", Prefs.LANGUAGE to "en")).also { it.waitReady() }
        val ime = k.ime
        val file = File(ime.filesDir, Language.EN.mineFile)
        k.focus(k.info(options = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING))
        k.type("see"); k.space(); k.type("you"); k.space(); k.type("tomorrow"); k.space()
        assertTrue("private", ime.netLessons.isEmpty())
        k.focus()
        k.type("see"); k.space(); k.type("you"); k.space(); k.type("tomorrow"); k.space()
        assertEquals(listOf("see", "you", "tomorrow"), ime.netLessons.map { it.key })
        assertEquals(listOf("see", "you"), ime.netLessons.last().before)
        // Taken back while it waits: never learned.
        ime.unlearn("you", "tomorrow", "see")
        assertEquals(listOf("see", "you"), ime.netLessons.map { it.key })
        ime.flushNetLessons()
        assertTrue(ime.netLessons.isEmpty())
        assertTrue(file.exists())
        val net = ime.nets.getValue(Language.EN)
        assertEquals(0, net.unsaved)
        // A new keyboard reads it back.
        val saved = file.readBytes()
        assertTrue(net().readMine(ByteArrayInputStream(saved)))
        PreferenceManager.getDefaultSharedPreferences(RuntimeEnvironment.getApplication()).edit { putLong(Prefs.CLEAR_LEARNED, 1L) }
        k.idle()
        assertFalse(file.exists())
        assertArrayEquals(net().lifts(listOf("see", "you")), net.lifts(listOf("see", "you")), 1e-6f)
    }

    @Test fun `waiting words are learned once three more follow`() {
        val k = Keyboard(mapOf(Prefs.MODE to "full", Prefs.LANGUAGE to "en")).also { it.waitReady() }
        k.focus()
        for (w in listOf("i", "think", "we", "should", "go")) { k.type(w); k.space() }
        assertEquals(listOf("we", "should", "go"), k.ime.netLessons.map { it.key })
        assertEquals(2, k.ime.nets.getValue(Language.EN).unsaved)
    }
}
