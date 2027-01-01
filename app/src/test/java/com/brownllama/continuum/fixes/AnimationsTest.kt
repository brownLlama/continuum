package com.brownllama.continuum.fixes

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import com.brownllama.continuum.Prefs
import com.brownllama.continuum.keyboard.DOCK_SLIDE_MS
import com.brownllama.continuum.keyboard.ENTRANCE_MS
import com.brownllama.continuum.keyboard.FOG_COMES_MS
import com.brownllama.continuum.keyboard.FOG_LIFTS_AT_MS
import com.brownllama.continuum.keyboard.FOG_MS
import com.brownllama.continuum.keyboard.Haze
import com.brownllama.continuum.keyboard.KeyboardView
import com.brownllama.continuum.keyboard.KeyboardView.Dock
import com.brownllama.continuum.keyboard.KeyboardView.Panel
import com.brownllama.continuum.keyboard.Kind
import com.brownllama.continuum.keyboard.MODE_SWITCH_MS
import com.brownllama.continuum.keyboard.Wind
import com.brownllama.continuum.keyboard.cardProgress
import com.brownllama.continuum.keyboard.emojiScale
import com.brownllama.continuum.keyboard.fitMarkers
import com.brownllama.continuum.keyboard.grassHeight
import com.brownllama.continuum.keyboard.grassTop
import com.brownllama.continuum.keyboard.letterSpots
import com.brownllama.continuum.keyboard.pressOf
import com.brownllama.continuum.keyboard.switchEdge
import com.brownllama.continuum.keyboard.tintAt
import com.brownllama.continuum.keyboard.washAt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

/** What moves on a swipe, when a panel opens and when the keyboard goes to a side: it starts, it ends, and nothing is typed differently. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-420dpi") // as wide as the keyboard is laid out: 1080 px
class AnimationsTest {
    private fun keyboard(mode: String, shown: Boolean = true): Keyboard {
        val k = Keyboard(mapOf(Prefs.MODE to mode, Prefs.SEASONS to false, Prefs.DOCK to "none"))
        k.waitReady(); k.focus()
        if (shown) Robolectric.buildActivity(Activity::class.java).setup().get().setContentView(k.view)
        k.idle(); k.layoutView()
        return k
    }

    private fun hold(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    /** Draws a frame [after] ms. */
    private fun Keyboard.frame(after: Long = 0) {
        hold(after)
        layoutView()
        view.draw(Canvas(Bitmap.createBitmap(1080, view.height, Bitmap.Config.ARGB_8888)))
    }

    private fun Keyboard.tapLetter(c: Char) {
        val i = 2 * (c - 'a')
        val spots = view.letterSpots()!!
        touch(MotionEvent.ACTION_DOWN, spots[i], spots[i + 1])
        touch(MotionEvent.ACTION_UP, spots[i], spots[i + 1])
    }

    private fun Keyboard.touch(action: Int, x: Float, y: Float) {
        val t = SystemClock.uptimeMillis()
        val e = MotionEvent.obtain(t, t, action, x, view.overlayH + y, 0)
        view.onTouchEvent(e)
        e.recycle()
    }

    /** A swipe along the letters from [from] to [to] (px); left down if not [lift]. */
    private fun Keyboard.sweep(from: Float, to: Float, lift: Boolean = true) {
        val y = view.letterSpots()!!.let { spots -> spots[2 * ('f' - 'a') + 1] }
        touch(MotionEvent.ACTION_DOWN, from, y)
        for (i in 1..6) { hold(10); touch(MotionEvent.ACTION_MOVE, from + (to - from) * i / 6, y) }
        if (lift) touch(MotionEvent.ACTION_UP, to, y)
    }

    @Test fun `a swipe changes the letters it passes and no others, the grass leans, and the word is deleted as ever`() {
        for (mode in listOf("mini", "full")) {
            val k = keyboard(mode)
            k.focus(text = "hello world")
            k.sweep(700f, 400f, lift = false)
            k.frame()
            assertEquals("$mode: one swipe", 1, k.view.breezes.size)
            val y = k.view.letterSpots()!![2 * ('f' - 'a') + 1]
            assertTrue("$mode: paled", k.view.washAt(480f, y, left = true) > 0.2f)
            assertEquals("$mode: not ahead of the finger", 0f, k.view.washAt(300f, y, left = true), 0f)
            assertEquals("$mode: nor behind where it landed", 0f, k.view.washAt(800f, y, left = true), 0f)
            assertEquals("$mode: and none tinted", 0f, k.view.washAt(480f, y, left = false), 0f)
            k.touch(MotionEvent.ACTION_UP, 400f, k.view.letterSpots()!![2 * ('f' - 'a') + 1])
            k.idle()
            assertEquals("$mode: deleted", "hello ", k.text)
            assertTrue("$mode: the grass leans", Wind.blowing(SystemClock.uptimeMillis()))
            k.frame(); k.frame(450)
            assertTrue("$mode: it is over", k.view.breezes.isEmpty())
            assertTrue("$mode: and so is the tap's tint", k.view.glows.isEmpty())
        }
    }

    @Test fun `a swipe right tints the letters one after the other and types a space as ever`() {
        for (mode in listOf("mini", "full")) {
            val k = keyboard(mode)
            k.focus(text = "hello")
            k.sweep(400f, 700f)
            k.frame()
            val y = k.view.letterSpots()!![2 * ('f' - 'a') + 1]
            k.frame(150)
            val (first, last) = k.view.tintAt(450f, y) to k.view.tintAt(680f, y)
            assertTrue("$mode: the first fades first: $first, $last", first in 0.01f..last)
            k.frame(450)
            assertEquals("$mode: all as ever", 0f, k.view.tintAt(680f, y), 0f)
            k.idle()
            assertEquals("$mode: typed", "hello ", k.text)
        }
    }

    @Test fun `a finger that rests after a sweep keeps nothing moving`() {
        val k = keyboard("full")
        k.sweep(500f, 560f, lift = false)
        k.frame(1_000)
        assertFalse(k.view.breezes.single().moves(SystemClock.uptimeMillis()))
        k.touch(MotionEvent.ACTION_UP, 560f, k.view.letterSpots()!![2 * ('f' - 'a') + 1])
        k.frame()
        assertTrue(k.view.breezes.isEmpty())
    }

    @Test fun `a tap tints its letter however quick it is, goes out by itself, and types as ever`() {
        for (mode in listOf("mini", "full")) {
            val k = keyboard(mode)
            k.focus(text = "")
            val v = k.view
            val x = v.letterSpots()!![2 * ('g' - 'a')]
            val y = v.letterSpots()!![2 * ('g' - 'a') + 1]
            k.tapLetter('g')
            k.frame(); k.frame(70)
            assertEquals("$mode: tinted", 1f, v.tintAt(x, y), 0.05f)
            assertEquals("$mode: not one far away", 0f, v.tintAt(x + 400f, y), 0.01f)
            assertTrue("$mode: no swipe", v.breezes.isEmpty())
            k.frame(100)
            assertTrue("$mode: on its way back", v.tintAt(x, y) in 0.1f..0.9f)
            k.frame(300)
            assertTrue("$mode: out", v.glows.isEmpty())
            k.idle()
            // Mini mode may read a lone letter as a word: "I".
            assertEquals("$mode: typed", 1, k.text.trim().length)
        }
    }

    @Test fun `the other keys' pressed shade fades once the finger lifts, and hiding the keyboard ends it`() {
        val k = keyboard("full")
        k.focus(text = "hello")
        for (kind in listOf(Kind.SPACE, Kind.SHIFT, Kind.BACKSPACE)) {
            val key = k.view.keys.first { it.kind == kind }
            k.touch(MotionEvent.ACTION_DOWN, key.face.centerX(), key.face.centerY())
            k.frame(); k.frame(90)
            assertEquals("$kind: pressed", 1f, k.view.pressOf(key), 0.01f)
            k.touch(MotionEvent.ACTION_UP, key.face.centerX(), key.face.centerY())
            k.frame(); k.frame(120)
            assertTrue("$kind: fading", k.view.pressOf(key) in 0.1f..0.9f)
            k.view.keyboardHidden()
            assertEquals("$kind: over", 0f, k.view.pressOf(key), 0f)
        }
    }

    @Test fun `off screen a tap's tint is gone with the finger`() {
        for (mode in listOf("mini", "full")) {
            val k = keyboard(mode, shown = false)
            k.tapLetter('g')
            k.view.draw(Canvas(Bitmap.createBitmap(1080, 1200, Bitmap.Config.ARGB_8888)))
            assertTrue(mode, k.view.glows.isEmpty())
        }
    }

    @Test fun `off screen nothing moves`() {
        val k = keyboard("mini", shown = false)
        k.sweep(700f, 400f)
        assertTrue(k.view.breezes.isEmpty())
        k.view.showPanel(Panel.EMOJI)
        assertNull(k.view.entrance)
        assertNull(k.view.switching)
        k.view.dock = Dock.LEFT
        assertEquals(k.view.dockedWidth, k.view.kbWidth, 0.5f)
    }

    @Test fun `the emoji pop up from where they were called, while the keyboard grows to their height`() {
        val k = keyboard("mini")
        val v = k.view
        val low = v.keyboardHeight
        v.liftX = 100f
        v.showPanel(Panel.EMOJI)
        val e = v.entrance!!
        assertEquals(100f, e.x, 0.5f)
        k.frame()
        assertEquals("as low as it was", low, v.keyboardHeight + v.switchEdge, 6f)
        assertEquals("none yet", 0f, v.emojiScale(e, 900f, v.barH), 1e-4f)
        k.frame(120)
        val near = v.emojiScale(e, 150f, v.keyboardHeight - 50f)
        assertTrue("the near ones first", near > v.emojiScale(e, 900f, v.barH))
        assertTrue("on its way", v.switchEdge < 0f)
        k.frame(ENTRANCE_MS); k.frame(20)
        assertNull(v.entrance)
        assertNull(v.switching)
        // And back down again.
        val high = v.keyboardHeight
        v.showPanel(Panel.LETTERS)
        k.frame()
        assertEquals(high, v.keyboardHeight + v.switchEdge, 6f)
        k.frame(MODE_SWITCH_MS); k.frame(20)
        assertNull(v.switching)
        assertEquals(low, v.keyboardHeight, 0.5f)
    }

    @Test fun `an emoji can be picked before they are all there`() {
        val k = keyboard("full")
        k.view.showPanel(Panel.EMOJI)
        k.frame(); k.frame(60)
        val x = k.view.emojiCellW * 0.5f
        val y = k.view.emojiRect.top + k.view.emojiRowH * 0.5f
        k.touch(MotionEvent.ACTION_DOWN, x, y)
        k.touch(MotionEvent.ACTION_UP, x, y)
        k.idle()
        assertEquals(k.view.frequentEmoji.first(), k.text)
    }

    @Test fun `the clipboard's cards are dealt from below into their places`() {
        val k = keyboard("full")
        val v = k.view
        for (i in 1..4) { k.copy("clip $i"); k.idle() }
        v.showPanel(Panel.CLIPBOARD)
        k.idle()
        assertTrue("there are cards", v.clipCards.isNotEmpty())
        val e = v.entrance!!
        val card = android.graphics.RectF(v.clipCards[0]).apply { offset(0f, v.clipRect.top) }
        assertEquals(0f, v.cardProgress(e, card), 0.2f)
        k.frame(); k.frame(ENTRANCE_MS - 1)
        assertEquals("in its place", 1f, v.cardProgress(e, card), 0.01f)
        k.frame(20)
        assertNull(v.entrance)
    }

    private fun Keyboard.doubleTap(x: Float) {
        val y = view.grassTop + view.grassHeight * 0.3f
        repeat(2) { touch(MotionEvent.ACTION_DOWN, x, y); touch(MotionEvent.ACTION_UP, x, y); idle() }
    }

    @Test fun `the pine and the mushroom send the keyboard to a side and back, never off the screen`() {
        for (side in listOf(Dock.LEFT, Dock.RIGHT)) {
            val k = keyboard("full")
            val v = k.view
            k.frame()
            val m = if (side == Dock.LEFT) v.sapling else v.mushroom
            k.doubleTap(m.left + m.cols * v.spritePx / 2)
            assertEquals(side, v.dock)
            var narrowest = v.kbWidth
            var t = 0L
            while (t < DOCK_SLIDE_MS + 40) {
                k.frame(20); t += 20
                narrowest = minOf(narrowest, v.kbWidth)
                assertTrue("on the screen", v.kbLeft >= 0f && v.kbLeft + v.kbWidth <= v.width + 1f)
            }
            assertTrue("a touch too far", narrowest < v.dockedWidth)
            assertEquals(v.dockedWidth, v.kbWidth, 0.5f)
            k.frame(FOG_MS)
            // And back: the pine and the mushroom are there again.
            v.dock = Dock.NONE
            t = 0L
            while (t < DOCK_SLIDE_MS + 40) {
                k.frame(20); t += 20
                assertTrue("on the screen", v.kbLeft >= 0f && v.kbLeft + v.kbWidth <= v.width + 1f)
            }
            assertEquals(v.width.toFloat(), v.kbWidth, 0.5f)
            v.fitMarkers()
            assertTrue(v.sapling.present && v.mushroom.present)
        }
    }

    @Test fun `the forest comes out of the fog, treetops first`() {
        for (v in listOf(0f, 0.5f, 1f)) for (depth in listOf(0f, 1f)) for (low in listOf(0f, 1f)) {
            assertEquals("none at first", 0f, Haze.appearing(0L).at(v, depth, low), 1e-4f)
            assertEquals("thick", 1f, Haze.appearing(FOG_LIFTS_AT_MS).at(v, depth, low), 1e-4f)
            assertEquals("gone", 0f, Haze.appearing(FOG_MS).at(v, depth, low), 1e-4f)
        }
        assertEquals("no trees before the fog", 0f, Haze.appearing(FOG_COMES_MS / 2).trees, 1e-4f)
        assertEquals("all of them behind it", 1f, Haze.appearing(FOG_LIFTS_AT_MS).trees, 1e-4f)
        val coming = Haze.appearing(250L)
        assertTrue("in from the screen's edge", coming.at(0.5f, 1f, 0.5f) > coming.at(0.5f, 0f, 0.5f))
        val lifting = Haze.appearing((FOG_LIFTS_AT_MS + FOG_MS) / 2)
        assertTrue("it stays on the ground longest", lifting.at(0.5f, 0.5f, 1f) > lifting.at(0.5f, 0.5f, 0f))
    }
}
