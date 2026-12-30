package com.brownllama.continuum.fixes

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Looper
import com.brownllama.continuum.Prefs
import com.brownllama.continuum.keyboard.KEY_TEXT
import com.brownllama.continuum.keyboard.KeyboardView
import com.brownllama.continuum.keyboard.MINI_SUGGESTIONS
import com.brownllama.continuum.keyboard.MODE_SWITCH_MS
import com.brownllama.continuum.keyboard.letterSpots
import com.brownllama.continuum.keyboard.switchEdge
import com.brownllama.continuum.prediction.Mode
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** From full to mini mode and back: the letters glide, the height follows, and the text on the keys goes by the suggestions' size. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ModeSwitchTest {
    private fun keyboard(mode: String, shown: Boolean = true): Keyboard {
        val k = Keyboard(mapOf(Prefs.MODE to mode, Prefs.SEASONS to false))
        k.waitReady(); k.focus()
        if (shown) Robolectric.buildActivity(Activity::class.java).setup().get().setContentView(k.view)
        k.idle(); k.layoutView()
        return k
    }

    private fun Keyboard.frame(after: Long = 0) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(after))
        layoutView()
        view.draw(Canvas(Bitmap.createBitmap(1080, view.height, Bitmap.Config.ARGB_8888)))
    }

    /** The letters' places with y from the keyboard's bottom edge, which does not move. */
    private fun KeyboardView.fromBottom(spots: FloatArray) = FloatArray(spots.size) { if (it % 2 == 0) spots[it] else spots[it] - keyboardHeight }
    private fun KeyboardView.below(top: Float) = height - top

    @Test fun `the letters start where they were and end where they belong`() {
        for ((from, to) in listOf("full" to Mode.MINI, "mini" to Mode.FULL)) {
            val k = keyboard(from)
            val v = k.view
            val before = v.fromBottom(v.letterSpots()!!)
            val tall = v.keyboardHeight
            k.ime.onModeToggle()
            assertEquals(to, v.mode)
            k.frame()
            assertArrayEquals("$from: no jump", before, v.fromBottom(v.switching!!.now!!), 1.5f)
            assertEquals("$from: as tall as it was", tall, v.keyboardHeight + v.switchEdge, 1.5f)
            k.frame(MODE_SWITCH_MS / 3)
            val mid = v.keyboardHeight + v.switchEdge
            assertTrue("$from: on its way", mid > minOf(tall, v.keyboardHeight) && mid < maxOf(tall, v.keyboardHeight))
            val s = v.switching!!
            k.frame(MODE_SWITCH_MS)
            val last = v.fromBottom(s.now!!)
            k.frame(20)
            assertNull("$from: over", v.switching)
            assertArrayEquals("$from: in place", v.fromBottom(v.letterSpots()!!), last, 1.5f)
        }
    }

    @Test fun `the app above moves once, never leaving a gap`() {
        for (from in listOf("full", "mini")) {
            val k = keyboard(from)
            val v = k.view
            val a = v.below(v.insetTop)
            k.ime.onModeToggle()
            k.frame(60)
            assertNotNull(v.switching)
            val during = v.below(v.insetTop)
            k.frame(MODE_SWITCH_MS); k.frame(20)
            val b = v.below(v.insetTop)
            assertEquals("$from: the smaller of the two while it moves", minOf(a, b), during, 1.5f)
        }
    }

    @Test fun `turned back midway, it goes on from where it is`() {
        val k = keyboard("full")
        val v = k.view
        k.ime.onModeToggle()
        k.frame(); k.frame(80)
        val at = v.fromBottom(v.switching!!.now!!)
        k.ime.onModeToggle()
        k.frame()
        assertEquals(Mode.FULL, v.mode)
        assertArrayEquals(at, v.fromBottom(v.switching!!.now!!), 1.5f)
    }

    @Test fun `a panel opened meanwhile, or the keyboard put away, ends it`() {
        val k = keyboard("full")
        k.ime.onModeToggle()
        assertNotNull(k.view.switching)
        k.view.showPanel(KeyboardView.Panel.SYMBOLS)
        assertNull(k.view.switching)
        k.view.showPanel(KeyboardView.Panel.LETTERS)
        k.ime.onModeToggle()
        k.view.showPanel(KeyboardView.Panel.EMOJI)
        assertNull("no letters glide to a panel", k.view.switching?.from)
        k.view.showPanel(KeyboardView.Panel.LETTERS)
        k.frame(MODE_SWITCH_MS); k.frame(20)
        k.ime.onModeToggle()
        assertNotNull(k.view.switching)
        k.view.keyboardHidden()
        assertNull(k.view.switching)
    }

    @Test fun `off screen it switches at once`() {
        val k = keyboard("full", shown = false)
        k.ime.onModeToggle()
        assertEquals(Mode.MINI, k.view.mode)
        assertNull(k.view.switching)
    }

    @Test fun `the keys' text is the same in both modes, a little larger than the suggestions, which are smaller in mini`() {
        val all = HashSet<Float>()
        for (mode in listOf("full", "mini")) for (panel in listOf(KeyboardView.Panel.LETTERS, KeyboardView.Panel.SYMBOLS)) {
            val k = keyboard(mode, shown = false)
            k.view.showPanel(panel); k.layoutView()
            val sizes = HashMap<String, Float>()
            k.view.draw(object : Canvas(Bitmap.createBitmap(1080, k.view.height, Bitmap.Config.ARGB_8888)) {
                override fun drawText(text: String, x: Float, y: Float, paint: Paint) {
                    sizes[text] = maxOf(sizes[text] ?: 0f, paint.textSize)
                }
            })
            val word = k.bar.first { it.length > 1 }
            val keys = if (panel == KeyboardView.Panel.LETTERS) listOf("q", "g", "m") else listOf("1", "5", "0")
            val bar = sizes.getValue(word) / if (mode == "mini") MINI_SUGGESTIONS else 1f
            for (key in keys) assertEquals("$mode $panel $key by $word", bar * KEY_TEXT, sizes.getValue(key), 0.01f)
            all += keys.map { sizes.getValue(it) }
            // Named by digits, which are as tall as capitals.
            if (mode == "full" && panel == KeyboardView.Panel.LETTERS) assertTrue(sizes.getValue("123") < sizes.getValue("q"))
        }
        assertEquals("one size: $all", all.min(), all.max(), 0.01f)
    }
}
