package com.brownllama.continuum.fixes

import com.brownllama.continuum.Prefs
import com.brownllama.continuum.keyboard.KeyLayout
import com.brownllama.continuum.prediction.Decoder
import com.brownllama.continuum.prediction.Dictionary
import com.brownllama.continuum.prediction.Language
import com.brownllama.continuum.prediction.Mode
import com.brownllama.continuum.prediction.NextWordNet
import com.brownllama.continuum.prediction.Tap
import com.brownllama.continuum.prediction.UserModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.math.exp

/** The next-word networks in the app (tools/next_net): sound, read as Python reads them, and used by the keyboard. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NextWordNetTest {

    /** Tests that hold the network's work back put the usual at-once running back. */
    @After fun runAtOnce() {
        Decoder.netExecutor = java.util.concurrent.Executor { it.run() }
    }
    private fun net(l: Language) = File("src/main/assets", l.netAsset).inputStream().use(NextWordNet::read)

    @Test fun `each language's network gives a share to every word, and they add up to one`() {
        for (l in Language.entries) {
            val n = net(l)
            assertTrue(n.vocab.size > 10_000)
            for (words in listOf(emptyList(), listOf("ich", "habe"), listOf("i", "have", "been"), listOf("zorbix"))) {
                val lifts = n.lifts(words)
                val sum = n.vocab.indices.sumOf { exp(n.logProb(lifts, it).toDouble()) }
                assertEquals("$l $words", 1.0, sum, 1e-3)
            }
        }
    }

    @Test fun `what comes next is what a speaker expects`() {
        fun top(l: Language, vararg words: String) = net(l).let { n -> n.likeliest(n.lifts(words.toList()), 10).map { n.vocab[it] } }
        assertTrue(top(Language.DE, "ich", "habe").toString(), "keine" in top(Language.DE, "ich", "habe"))
        assertTrue(top(Language.DE, "wie", "geht").toString(), "es" in top(Language.DE, "wie", "geht"))
        assertTrue(top(Language.EN, "i", "dont").toString(), "know" in top(Language.EN, "i", "dont"))
        assertTrue(top(Language.EN, "thank").toString(), "you" in top(Language.EN, "thank"))
    }

    @Test fun `it reads the sentence off the main thread, ahead of the next word, and drops what is out of date`() {
        val k = Keyboard(mapOf(Prefs.MODE to "mini", Prefs.LAYOUT to "qwertz", Prefs.LANGUAGE to "de")).also { it.waitReady() }
        val queued = ArrayList<Runnable>()
        Decoder.netExecutor = java.util.concurrent.Executor { queued += it }
        val d = k.ime.decoder as Decoder
        val net = d.net!!
        k.focus()
        // An empty field: the network reads ahead for its first word.
        assertTrue(queued.isNotEmpty())
        queued.toList().forEach { it.run() }
        queued.clear()
        k.idle()
        assertNotNull(net.cached(emptyList()))
        k.type("ich"); k.space()
        // The space didn't wait for it: the sentence is queued, then other readings of "ich" (see Decoder.recheck and
        // Decoder.recheckTwo).
        assertTrue(queued.size in 1..1 + Decoder.NET_AFTER_READINGS + Decoder.TWO_READINGS)
        assertEquals(null, net.cached(listOf("ich")))
        // The sentence moves on before it runs: only the newer one is worked out.
        d.sentence = listOf("ich", "habe")
        assertTrue(d.prepare {})
        queued.toList().forEach { it.run() }
        queued.clear()
        k.idle()
        assertEquals("out of date", null, net.cached(listOf("ich")))
        val ready = net.cached(listOf("ich", "habe"))
        assertNotNull(ready)
        assertFalse("nothing left to do", d.prepare {})
        k.focus(text = "ich habe ")
        queued.clear()
        // The next word's taps use it as it is.
        k.type("k")
        assertSame(ready, net.lifts(listOf("ich", "habe")))
        assertTrue(queued.isEmpty())
    }

    @Test fun `the suggestions after a word take the network in once it is ready`() {
        val prefs = mapOf(Prefs.MODE to "mini", Prefs.LAYOUT to "qwertz", Prefs.LANGUAGE to "de")
        val now = Keyboard(prefs).also { it.waitReady() }
        now.focus()
        now.type("ich"); now.space(); now.type("habe"); now.space()
        val later = Keyboard(prefs).also { it.waitReady() }
        val queued = ArrayList<Runnable>()
        Decoder.netExecutor = java.util.concurrent.Executor { queued += it }
        later.focus()
        later.type("ich"); later.space(); later.type("habe"); later.space()
        val before = later.bar
        while (queued.isNotEmpty()) { val q = queued.toList(); queued.clear(); q.forEach { it.run() }; later.idle() }
        assertEquals(now.bar, later.bar)
        assertTrue("the network changes them", before != later.bar)
    }

    @Test fun `after a word followed all sorts of ways the network leads the suggestions, and a habit keeps its place`() {
        val k = Keyboard(mapOf(Prefs.MODE to "mini", Prefs.LAYOUT to "qwertz", Prefs.LANGUAGE to "en")).also { it.waitReady() }
        val d = k.ime.decoder as Decoder
        val u = k.ime.user
        // After "i", six words twice each; after "thanks", the same word every time.
        val scattered = listOf("quilt", "harbor", "meadow", "walrus", "pebble", "lantern")
        repeat(2) { for (w in scattered) u.learn("i", w) }
        repeat(6) { u.learn("thanks", "bro") }
        fun first(prev: String): String? {
            d.sentence = listOf(prev)
            d.net!!.lifts(listOf(prev))
            return d.predict(prev, sentenceStart = false, limit = 3, prev2 = UserModel.START).firstOrNull()?.let(Dictionary::keyOf)
        }
        val kinds = Decoder.PREDICT_KINDS
        try {
            Decoder.PREDICT_KINDS = 0.0
            assertTrue("counted by uses alone, the user's own lead", first("i") in scattered)
        } finally {
            Decoder.PREDICT_KINDS = kinds
        }
        assertFalse(first("i") in scattered)
        assertEquals("bro", first("thanks"))
    }

    @Test fun `the keyboard uses it, and reads the taps with the sentence in mind`() {
        val k = Keyboard(mapOf(Prefs.MODE to "mini", Prefs.LAYOUT to "qwertz", Prefs.LANGUAGE to "de")).also { it.waitReady() }
        val d = k.ime.decoder as Decoder
        assertNotNull(d.net)
        k.focus()
        for (w in listOf("ich", "habe", "heute", "keine")) { k.type(w); k.space() }
        assertEquals(listOf("ich", "habe", "heute", "keine"), d.sentence)
        // Without the network, what follows is told by the last two words alone.
        val layout = KeyLayout.QWERTZ
        val taps = "zeit".map { Tap(layout.miniSlot[it - 'a'].toFloat(), 0f) }
        assertEquals("zeit", d.decode(taps, Mode.MINI, layout, "keine", prev2 = "heute").words.first().key)
        val net = d.net
        val lifts = net!!.lifts(d.sentence)
        assertSame("worked out once", lifts, net.lifts(listOf("ich", "habe", "heute", "keine")))
    }
}
