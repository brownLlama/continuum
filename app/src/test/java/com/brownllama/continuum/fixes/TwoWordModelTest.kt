package com.brownllama.continuum.fixes

import com.brownllama.continuum.keyboard.KeyLayout
import com.brownllama.continuum.prediction.Decoder
import com.brownllama.continuum.prediction.Dictionary
import com.brownllama.continuum.prediction.Language
import com.brownllama.continuum.prediction.Mode
import com.brownllama.continuum.prediction.Tap
import com.brownllama.continuum.prediction.TripleModel
import com.brownllama.continuum.prediction.UserModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Random

/**
 * The built-in next-word model after two words (assets/next_words3*.tsv, see TripleModel): read
 * and kept right, it sharpens the one-word model where it knows the two words and changes nothing
 * elsewhere, and the everyday sentences come out right more often with it.
 */
class TwoWordModelTest {
    private val layout = KeyLayout.named("qwertz")
    private fun decoder(d: Dictionary) = Decoder(d, UserModel(File.createTempFile("user", ".tsv").also { it.delete() }))

    @Test fun `both languages' rows load, and survive the binary copy`() {
        assertTrue("en rows ${EN.triples!!.size}", EN.triples!!.size > 20_000)
        assertTrue("de rows ${DE.triples!!.size}", DE.triples!!.size > 10_000)
        val copy = TripleModel.fromBytes(EN.triples!!.toBytes())
        val way = EN.indexOf("way")
        val a = EN.context("my", false, 1f, "on")!!
        val saved = EN.triples
        EN.triples = copy
        val b = EN.context("my", false, 1f, "on")!!
        EN.triples = saved
        assertEquals(a.of(way), b.of(way), 0f)
        assertEquals(a.backoff, b.backoff, 0f)
    }

    @Test fun `two words make the likely next word likelier, and the rest less likely`() {
        val way = EN.indexOf("way")
        val one = EN.context("my", false, 1f)!!
        val two = EN.context("my", false, 1f, "on")!!
        assertTrue("${one.of(way)} -> ${two.of(way)}", two.of(way) > one.of(way) + 1f)
        assertTrue(two.backoff < one.backoff)
        // "<s> i": after a sentence that begins with "I".
        assertTrue(EN.context("i", false, 1f, UserModel.START) != null)
    }

    @Test fun `without a known word before, or a row for the two, nothing changes`() {
        val way = EN.indexOf("way")
        val one = EN.context("my", false, 1f)!!
        for (two in listOf(EN.context("my", false, 1f, null)!!, EN.context("my", false, 1f, "zzzqx")!!)) {
            assertEquals(one.of(way), two.of(way), 0f)
            assertEquals(one.backoff, two.backoff, 0f)
        }
    }

    @Test fun `no names from the sentences`() {
        for (f in listOf("next_words3.tsv", "next_words3_de.tsv")) {
            val words = File(ASSETS, f).readLines().filter { !it.startsWith("#") }.flatMap { line ->
                val (pair, _, rest) = line.split('\t')
                pair.split(' ') + rest.split(' ').filterIndexed { i, _ -> i % 2 == 0 }
            }.toSet()
            for (name in listOf("tom", "mary", "john", "maria")) assertFalse("$f has $name", name in words)
        }
    }

    @Test fun `everyday sentences are predicted and read right more often`() {
        val plain = Dictionary.fromBytes(EN.toBytes()).also { it.triples = null }
        fun run(d: Dictionary): Pair<Int, Int> {
            val dec = decoder(d)
            val rnd = Random(11)
            var predicted = 0
            var read = 0
            for (s in SENTENCES) {
                var prev: String? = null
                var prev2: String? = null
                for ((i, w) in s.withIndex()) {
                    val key = Dictionary.keyOf(w) ?: continue
                    if (dec.predict(prev, i == 0, 3, prev2).any { Dictionary.keyOf(it) == key }) predicted++
                    val taps = key.map { Tap(layout.miniSlot[it - 'a'] + rnd.nextGaussian().toFloat() * 1.1f, 0f) }
                    val r = dec.decode(taps, Mode.MINI, layout, prev, start = i == 0, prev2 = prev2)
                    if (Dictionary.keyOf(r.words.firstOrNull()?.display ?: r.literal) == key) read++
                    prev2 = prev ?: if (i == 0) UserModel.START else null
                    prev = key
                }
            }
            return predicted to read
        }
        val (p1, r1) = run(plain)
        val (p2, r2) = run(EN)
        val words = SENTENCES.sumOf { it.size }
        // Measured: next word in the bar 30% -> 42%; sloppy mini taps read right 95% -> 96%.
        assertTrue("predicted $p1 -> $p2 of $words", p2 >= p1 + words / 12)
        assertTrue("read $r1 -> $r2 of $words", r2 >= r1)
    }

    private companion object {
        val ASSETS = File("src/main/assets")
        val SENTENCES: List<List<String>> = File("src/test/java/com/brownllama/continuum/fixes/sentences.txt").readLines()
            .filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split(' ') }

        fun load(language: Language, words: String, next: String, wrong: String?): Dictionary {
            val misspellings = wrong?.let { w -> File(ASSETS, w).inputStream().use(Dictionary::readMisspellings) }.orEmpty()
            val nextRows = File(ASSETS, next).inputStream().use(Dictionary::readNext)
            val d = File(ASSETS, words).inputStream().use { Dictionary.loadOpen(it, misspellings, emptyMap(), nextRows, language) }
            d.language = language
            d.triples = File(ASSETS, language.triplesAsset).inputStream().use { TripleModel.read(it, d) }
            return d
        }

        val EN = load(Language.EN, "words.txt", "next_words.tsv", "misspellings.txt")
        val DE = load(Language.DE, "words_de.txt", "next_words_de.tsv", null)
    }
}
