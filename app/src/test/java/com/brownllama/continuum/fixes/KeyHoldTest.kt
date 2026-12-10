package com.brownllama.continuum.fixes

import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import com.brownllama.continuum.Prefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** Holding a key types its small character; a slow tap must still type the key. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class KeyHoldTest {
    private fun keyboard(prefs: Map<String, Any> = emptyMap()): Keyboard =
        Keyboard(mapOf(Prefs.MODE to "full", Prefs.AUTOCORRECT to false) + prefs).also {
            it.waitReady()
            it.focus()
            it.idle()
        }

    /** A finger on the key labelled [label] for [ms], then lifted. */
    private fun Keyboard.press(label: String, ms: Long) {
        val key = view.keys.first { it.label == label }
        val x = view.kbLeft + key.rect.centerX()
        val y = key.rect.centerY() + view.overlayH + view.gifHeaderH
        val t = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0)
        view.onTouchEvent(down)
        down.recycle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
        val up = MotionEvent.obtain(t, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x, y, 0)
        view.onTouchEvent(up)
        up.recycle()
        idle()
    }

    private fun Keyboard.hintOf(label: String) = view.keys.first { it.label == label }.hint!!

    @Test fun `a key's small character takes a longer hold than the zoom`() {
        assertEquals(200, Prefs.KEY_HOLD_MS_DEFAULT)
        val v = keyboard().view
        assertEquals(200L, v.keyHoldMs)
        assertTrue("longer than the zoom's ${v.holdMs} ms", v.keyHoldMs > v.holdMs)
    }

    @Test fun `a slow tap on a key types the key, not its small character`() {
        val k = keyboard()
        // As long as the zoom's hold, which used to bring up the small character too.
        k.press("q", k.view.holdMs + 40)
        assertEquals("q", k.text.trim().lowercase())
    }

    @Test fun `held long enough, a key types its small character`() {
        val k = keyboard()
        // A symbol, not a top-row digit: digits go as key presses, which this test's text field doesn't get.
        val hint = k.hintOf("g")
        assertEquals("&", hint)
        k.press("g", k.view.keyHoldMs + 50)
        assertEquals(hint, k.text.trim())
    }

    @Test fun `the slider sets how long that is`() {
        val k = keyboard(mapOf(Prefs.KEY_HOLD_MS to 300))
        assertEquals(300L, k.view.keyHoldMs)
        k.press("q", 250)
        assertEquals("250 ms is a tap now", "q", k.text.trim().lowercase())
    }
}
