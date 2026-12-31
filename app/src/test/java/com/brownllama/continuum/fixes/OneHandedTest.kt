package com.brownllama.continuum.fixes

import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import androidx.preference.PreferenceManager
import com.brownllama.continuum.Prefs
import com.brownllama.continuum.keyboard.KeyboardView.Dock
import com.brownllama.continuum.keyboard.fitGround
import com.brownllama.continuum.keyboard.fitMarkers
import com.brownllama.continuum.keyboard.grassHeight
import com.brownllama.continuum.keyboard.grassTop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** One-handed: the sapling and the mushroom move the keyboard to a side; the forest brings it back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OneHandedTest {
    private fun keyboard(prefs: Map<String, Any> = emptyMap()): Keyboard = Keyboard(prefs).also {
        it.waitReady()
        it.focus()
        it.idle()
    }

    private fun event(k: Keyboard, action: Int, x: Float, y: Float) {
        val t = SystemClock.uptimeMillis()
        val e = MotionEvent.obtain(t, t, action, x, y, 0)
        k.view.onTouchEvent(e)
        e.recycle()
    }

    private fun hold(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    /** Event y in the grass under the keys. */
    private fun grassY(k: Keyboard) = k.view.overlayH + k.view.gifHeaderH + k.view.grassTop + k.view.grassHeight * 0.3f

    private fun savedDock(k: Keyboard) = PreferenceManager.getDefaultSharedPreferences(k.context).getString(Prefs.DOCK, null)

    @Test fun `taps one-handed are learned as one hand's`() {
        val k = keyboard(mapOf(Prefs.DOCK to "right"))
        assertEquals(com.brownllama.continuum.prediction.TouchModel.Hold.RIGHT, k.ime.touch.hold)
        k.type("hello"); k.space()
        k.type("there"); k.space()
        val p = k.ime.pendingTouch
        assertEquals(com.brownllama.continuum.prediction.TouchModel.Hold.RIGHT, p?.hold)
        k.ime.onDockChange(Dock.NONE)
        assertEquals(com.brownllama.continuum.prediction.TouchModel.Hold.BOTH, k.ime.touch.hold)
    }

    @Test fun `holding and dragging the grass moves nothing`() {
        val k = keyboard()
        assertTrue("there is grass", k.view.grassHeight > 0)
        val w = k.view.width.toFloat()
        val y = grassY(k)
        event(k, MotionEvent.ACTION_DOWN, w * 0.2f, y)
        hold(k.view.holdMs + 50)
        for (i in 1..8) event(k, MotionEvent.ACTION_MOVE, w * 0.2f + w * 0.7f * i / 8, y)
        event(k, MotionEvent.ACTION_UP, w * 0.9f, y)
        k.idle()
        assertEquals(Dock.NONE, k.view.dock)
        assertEquals(w, k.view.kbWidth)
        assertEquals(null, savedDock(k))
    }

    private fun tapAt(k: Keyboard, x: Float, y: Float) {
        event(k, MotionEvent.ACTION_DOWN, x, y)
        event(k, MotionEvent.ACTION_UP, x, y)
        k.idle()
    }

    @Test fun `one tap in the forest hides the eyes, a double tap brings the keyboard back to full width`() {
        val k = keyboard(mapOf(Prefs.DOCK to "right"))
        assertEquals(Dock.RIGHT, k.view.dock)
        val x = k.view.kbLeft * 0.3f
        val y = k.view.overlayH + k.view.gifHeaderH + k.view.barH * 2
        tapAt(k, x, y)
        assertEquals("one tap moves nothing", Dock.RIGHT, k.view.dock)
        assertTrue("the eyes hide", k.view.forest.shyUntil > SystemClock.uptimeMillis())
        tapAt(k, x, y)
        assertEquals(Dock.NONE, k.view.dock)
        assertEquals("none", savedDock(k))
    }

    @Test fun `a double tap on the sapling moves the keyboard left, on the mushroom right`() {
        val k = keyboard()
        k.view.fitMarkers()
        assertTrue("both are there", k.view.sapling.present && k.view.mushroom.present)
        val u = k.view.spritePx
        val y = grassY(k)
        val sx = k.view.sapling.left + k.view.sapling.cols * u / 2
        tapAt(k, sx, y)
        assertEquals("one tap only nudges it", Dock.NONE, k.view.dock)
        tapAt(k, sx, y)
        assertEquals(Dock.LEFT, k.view.dock)
        assertEquals("left", savedDock(k))
        k.view.dock = Dock.NONE
        k.view.fitGround() // as each frame does: the tree back at the right
        k.view.fitMarkers()
        val mx = k.view.mushroom.left + k.view.mushroom.cols * u / 2
        assertTrue("the mushroom is left of the tree", mx < k.view.tree.homeLeft)
        tapAt(k, mx, y)
        tapAt(k, mx, y)
        assertEquals(Dock.RIGHT, k.view.dock)
        k.view.fitMarkers()
        assertTrue("docked, they are gone", !k.view.sapling.present && !k.view.mushroom.present)
    }

    @Test fun `docked, a key types its own letter where it is drawn`() {
        val k = keyboard(mapOf(Prefs.MODE to "full", Prefs.DOCK to "right"))
        val q = k.view.keys.first { it.label == "q" }
        val dy = k.view.overlayH + k.view.gifHeaderH
        k.tap(k.view.kbLeft + q.rect.centerX(), q.rect.centerY() + dy)
        k.idle()
        assertEquals("q", k.text.trim().lowercase())
    }
}
