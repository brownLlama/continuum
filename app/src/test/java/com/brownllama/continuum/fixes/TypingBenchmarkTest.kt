package com.brownllama.continuum.fixes

import android.view.inputmethod.EditorInfo
import com.brownllama.continuum.Prefs
import com.brownllama.continuum.keyboard.KeyLayout
import com.brownllama.continuum.prediction.Dictionary
import com.brownllama.continuum.prediction.Tap
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.Random

/**
 * Everyday sentences typed roughly through the whole keyboard (decoder, autocorrect, fixes after the next word), and
 * the field's text compared with what was meant. Taps land around their keys; in full mode a tap low on c, v, b or n
 * can hit space, and a space tapped high can hit a letter. The numbers go to build/typing-benchmark.txt.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TypingBenchmarkTest {
    private val layout = KeyLayout.QWERTZ
    private val report = StringBuilder()

    private fun keyboard(full: Boolean, language: String = "en") = Keyboard(
        mapOf(Prefs.MODE to if (full) "full" else "mini", Prefs.LAYOUT to "qwertz", Prefs.AUTOCORRECT to true, Prefs.LANGUAGE to language),
    ).also { it.waitReady() }

    /** A field that learns nothing, so each sentence is typed as if for the first time. */
    private fun Keyboard.fresh() = focus(info(options = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING))

    private fun Random.g() = nextGaussian().toFloat()

    /** Full mode: a tap meant for [ch], [sigma] keys off on average; low under c..n it lands on space. */
    private fun Keyboard.key(ch: Char, sigma: Float, rnd: Random) {
        val c = ch - 'a'
        val x = (layout.fullX[c] + rnd.g() * sigma).coerceIn(0.02f, 9.98f)
        var y = (layout.fullY[c] + rnd.g() * sigma).coerceAtLeast(0.02f)
        if (y >= 3f) {
            if (x > 2.5f && x < 7.5f) return ime.onSpace(Tap(x, y))
            y = 2.98f
        }
        ime.onLetterTap(Tap(x, y))
    }

    /** Full mode: a tap meant for space; tapped high it lands on the letter above. */
    private fun Keyboard.space(sigma: Float, rnd: Random) {
        val x = (5f + rnd.g() * 1.2f).coerceIn(2.6f, 7.4f)
        val y = 3.5f + rnd.g() * sigma * 0.7f
        if (y < 3f) ime.onLetterTap(Tap(x, y)) else ime.onSpace(Tap(x, y))
    }

    /** The words of [text] as keys (letters only, lower case). */
    private fun keys(text: String) = text.split(' ', '\n').mapNotNull { Dictionary.keyOf(it) }

    /** Which of [want]'s words [got] has, in order (longest common subsequence). */
    private fun matched(got: List<String>, want: List<String>): BooleanArray {
        val t = Array(got.size + 1) { IntArray(want.size + 1) }
        for (i in got.indices.reversed()) for (j in want.indices.reversed()) {
            t[i][j] = if (got[i] == want[j]) t[i + 1][j + 1] + 1 else maxOf(t[i + 1][j], t[i][j + 1])
        }
        val hit = BooleanArray(want.size)
        var i = 0
        var j = 0
        while (i < got.size && j < want.size) {
            when {
                got[i] == want[j] -> { hit[j] = true; i++; j++ }
                t[i + 1][j] >= t[i][j + 1] -> i++
                else -> j++
            }
        }
        return hit
    }

    /** Share of words that come out right, typing every sentence in full mode with [sigma] noise. */
    private fun full(k: Keyboard, ss: List<List<String>>, sigma: Float, seed: Long): Double {
        val rnd = Random(seed)
        var n = 0
        var ok = 0
        for (s in ss) {
            k.fresh()
            for (w in s) { for (ch in w) k.key(ch, sigma, rnd); k.space(sigma, rnd) }
            n += s.size
            ok += matched(keys(k.text), s).count { it }
        }
        return ok * 100.0 / n
    }

    /** The same in mini mode (space is a swipe there). */
    private fun mini(k: Keyboard, ss: List<List<String>>, sigma: Float, seed: Long): Double {
        val rnd = Random(seed)
        var n = 0
        var ok = 0
        for (s in ss) {
            k.fresh()
            for (w in s) {
                for (ch in w) k.ime.onLetterTap(Tap(layout.miniSlot[ch - 'a'] + rnd.g() * sigma, 0f))
                k.ime.onSpace()
            }
            n += s.size
            ok += matched(keys(k.text), s).count { it }
        }
        return ok * 100.0 / n
    }

    /** One slip ([slip] makes the letters typed) in one word of 4+ letters per sentence: how often that word comes out right. */
    private fun slips(k: Keyboard, ss: List<List<String>>, seed: Long, slip: (String, Random) -> String?): Pair<Double, Int> {
        val rnd = Random(seed)
        var n = 0
        var ok = 0
        for (s in ss) {
            val at = s.indices.filter { s[it].length >= 4 }.randomOrNull(kotlin.random.Random(rnd.nextLong())) ?: continue
            val typed = slip(s[at], rnd) ?: continue
            k.fresh()
            for ((i, w) in s.withIndex()) { for (ch in if (i == at) typed else w) k.key(ch, 0.15f, rnd); k.space(0.15f, rnd) }
            n++
            if (matched(keys(k.text), s)[at]) ok++
        }
        return ok * 100.0 / n to n
    }

    /** Next-word predictions, typing carefully: how often the next word is the first one shown, or among the first three. */
    private fun predictions(k: Keyboard, ss: List<List<String>>): Pair<Double, Double> {
        val rnd = Random(3)
        var n = 0
        var top1 = 0
        var top3 = 0
        for (s in ss) {
            k.fresh()
            for (w in s) {
                val bar = k.bar.mapNotNull { Dictionary.keyOf(it) }
                n++
                if (bar.firstOrNull() == w) top1++
                if (w in bar.take(3)) top3++
                for (ch in w) k.key(ch, 0.1f, rnd)
                k.space(0.1f, rnd)
            }
        }
        return top1 * 100.0 / n to top3 * 100.0 / n
    }

    /** Real but less common words typed carefully, five to a field: how many come out changed. */
    private fun rareChanged(k: Keyboard): Pair<Int, Int> {
        val rare = File("src/main/assets/words.txt").readLines().filter { !it.startsWith("#") }.map { it.substringBefore(' ') }
            .filter { w -> w.length in 2..8 && w.all { it in 'a'..'z' } }.let { it.subList(2000, minOf(it.size, 30000)) }
            .filterIndexed { i, _ -> i % 28 == 0 }
        val rnd = Random(4)
        var changed = 0
        for (group in rare.chunked(5)) {
            k.fresh()
            for (w in group) { for (ch in w) k.key(ch, 0.1f, rnd); k.space(0.1f, rnd) }
            changed += matched(keys(k.text), group).count { !it }
        }
        return changed to rare.size
    }

    private fun sentences(name: String) = File("src/test/java/com/brownllama/continuum/fixes/$name").readLines()
        .filter { it.isNotBlank() && !it.startsWith("#") }.map { s -> s.split(' ').mapNotNull { Dictionary.keyOf(it) } }

    private fun line(s: String) { report.append(s).append('\n') }

    @Test fun `rough typing comes out right`() {
        val en = sentences("sentences.txt") + sentences("benchmark_sentences.txt")
        val de = sentences("sentences_de.txt") + sentences("benchmark_sentences_de.txt")
        val k = keyboard(full = true)
        line("Words right, full mode (English, ${en.sumOf { it.size }} words):")
        val careful = full(k, en, 0.15f, 7)
        val normal = full(k, en, 0.3f, 7)
        val rough = full(k, en, 0.45f, 7)
        line("  careful %.1f%%, normal %.1f%%, rough %.1f%%".format(careful, normal, rough))
        val slipKinds = listOf<Pair<String, (String, Random) -> String?>>(
            "middle letter left out" to { w, r -> (1 + r.nextInt(w.length - 2)).let { p -> w.removeRange(p, p + 1) } },
            "last letter left out" to { w, _ -> w.dropLast(1) },
            "letter doubled" to { w, r -> (1 + r.nextInt(w.length - 1)).let { p -> w.substring(0, p + 1) + w.substring(p) } },
            "two letters swapped" to { w, r ->
                (1 + r.nextInt(w.length - 2)).let { p -> if (w[p] == w[p + 1]) null else w.substring(0, p) + w[p + 1] + w[p] + w.substring(p + 2) }
            },
        )
        val slipResults = slipKinds.map { (name, slip) -> name to slips(k, en, 5, slip) }
        for ((name, r) in slipResults) line("  $name: %.1f%% fixed (%d words)".format(r.first, r.second))
        val (changed, rareCount) = rareChanged(k)
        line("  rare words typed carefully, changed: $changed of $rareCount")
        val (p1, p3) = predictions(k, en)
        line("  next word: first shown %.1f%%, in first three %.1f%%".format(p1, p3))
        val modernEn = sentences("modern_sentences.txt")
        val enCareful = full(k, modernEn, 0.15f, 7)
        val enNormal = full(k, modernEn, 0.3f, 7)
        // Every keyboard shares the settings, so all of full mode comes before this one.
        val m = keyboard(full = false)
        val miniRough = mini(m, en, 1.0f, 7)
        line("Words right, mini mode (English): rough %.1f%%".format(miniRough))
        // Words film subtitles lack: apps, phones, abbreviations (tools/words).
        line("Modern messages (English): careful %.1f%%, normal %.1f%%, mini mode rough %.1f%%"
            .format(enCareful, enNormal, mini(m, modernEn, 1.0f, 7)))
        // From here on every keyboard is German: they share their settings.
        val g = keyboard(full = true, language = "de")
        val modernDe = sentences("modern_sentences_de.txt")
        val deCareful = full(g, modernDe, 0.15f, 7)
        val deModern = full(g, modernDe, 0.3f, 7)
        line("Modern messages (German): careful %.1f%%, normal %.1f%%".format(deCareful, deModern))
        val deNormal = full(g, de, 0.3f, 7)
        val deRough = full(g, de, 0.45f, 7)
        val (dp1, dp3) = predictions(g, de)
        line("Words right, full mode (German, ${de.sumOf { it.size }} words): normal %.1f%%, rough %.1f%%".format(deNormal, deRough))
        line("  next word: first shown %.1f%%, in first three %.1f%%".format(dp1, dp3))
        File("build/typing-benchmark.txt").writeText(report.toString())
        println(report)

        // Floors a little under what the keyboard does now, so a change that makes typing worse shows up.
        val r = report.toString()
        assertTrue(r, careful >= 99.5 && normal >= 96.5 && rough >= 89.5)
        val fixed = slipResults.associate { it.first to it.second.first }
        assertTrue(r, fixed.getValue("middle letter left out") >= 62.0 && fixed.getValue("last letter left out") >= 20.0)
        assertTrue(r, fixed.getValue("letter doubled") >= 91.0 && fixed.getValue("two letters swapped") >= 70.0)
        assertTrue(r, changed <= 20)
        assertTrue(r, p3 >= 37.0 && dp3 >= 37.0)
        assertTrue(r, miniRough >= 94.5 && deNormal >= 96.0 && deRough >= 87.0)
        assertTrue(r, enCareful >= 98.5 && enNormal >= 93.0 && deCareful >= 97.5 && deModern >= 93.0)
    }
}
