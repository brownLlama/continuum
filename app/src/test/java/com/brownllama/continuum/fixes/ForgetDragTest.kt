package com.brownllama.continuum.fixes

import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import com.brownllama.continuum.keyboard.FORGET_HOLD_MS
import com.brownllama.continuum.keyboard.binFingerY
import com.brownllama.continuum.keyboard.trashX
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/**
 * Removing a suggestion: held for a moment, it can be dragged into the bin that stands in the
 * grass; let go there and it's gone, anywhere else and it stays. A tap, or a short hold, never
 * removes a word.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ForgetDragTest {
    private fun keyboard(): Keyboard = Keyboard().also {
        it.waitReady()
        it.focus()
        it.type("th")
        it.idle()
    }

    /** Event coordinates of the middle of the first suggestion (the view draws the keyboard below its overlay). */
    private fun firstWord(k: Keyboard): Pair<Float, Float> {
        val v = k.view
        val x = v.suggestionArea.left + (v.slotEdges[0] + v.slotEdges[1]) / 2 - v.barScroll
        return x to v.overlayH + v.gifHeaderH + v.barH / 2
    }

    private fun event(k: Keyboard, action: Int, x: Float, y: Float) {
        val t = SystemClock.uptimeMillis()
        val e = MotionEvent.obtain(t, t, action, x, y, 0)
        k.view.onTouchEvent(e)
        e.recycle()
    }

    private fun hold(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    /** Holds the first suggestion, drags it to (x, y) (keyboard coordinates) and lets go; returns the word. */
    private fun drag(k: Keyboard, toX: Float, toY: Float): String {
        val word = k.ime.suggestionSlots[0]
        val (x, y) = firstWord(k)
        event(k, MotionEvent.ACTION_DOWN, x, y)
        hold(FORGET_HOLD_MS + 50)
        assertEquals("held long enough, the word is picked up", word, k.view.forgetWord)
        val dy = k.view.overlayH + k.view.gifHeaderH
        for (i in 1..8) event(k, MotionEvent.ACTION_MOVE, x + (toX - x) * i / 8, y + (toY + dy - y) * i / 8)
        event(k, MotionEvent.ACTION_UP, toX, toY + dy)
        k.idle()
        assertNull("the drag is over", k.view.forgetWord)
        return word
    }

    @Test fun `dropped in the bin, the word is gone from the suggestions`() {
        val k = keyboard()
        assertTrue(k.ime.suggestionSlots[0].isNotEmpty())
        val word = drag(k, k.view.trashX(), k.view.binFingerY())
        assertFalse("$word removed: ${k.bar}", word in k.bar)
        assertEquals("nothing was typed", "th", k.text.trim())
    }

    @Test fun `dropped anywhere else, the word stays`() {
        val k = keyboard()
        val word = drag(k, k.view.width * 0.1f, k.view.keyboardHeight * 0.95f)
        assertTrue("$word kept: ${k.bar}", word in k.bar)
    }

    @Test fun `a shorter hold picks nothing up, and the word is used as a tap`() {
        val k = keyboard()
        val word = k.ime.suggestionSlots[0]
        val (x, y) = firstWord(k)
        event(k, MotionEvent.ACTION_DOWN, x, y)
        hold(FORGET_HOLD_MS - 200)
        assertNull("not yet", k.view.forgetWord)
        event(k, MotionEvent.ACTION_UP, x, y)
        k.idle()
        assertNull(k.view.forgetWord)
        assertTrue("$word typed: ${k.text}", k.text.trim() == word)
    }

    @Test fun `picked up, the keys underneath do nothing until it is let go`() {
        val k = keyboard()
        val (x, y) = firstWord(k)
        event(k, MotionEvent.ACTION_DOWN, x, y)
        hold(FORGET_HOLD_MS + 50)
        assertNotNull(k.view.forgetWord)
        // Over the keys, and let go there: no key is typed.
        val dy = k.view.overlayH + k.view.gifHeaderH
        event(k, MotionEvent.ACTION_MOVE, k.view.width * 0.3f, k.view.keyboardHeight * 0.7f + dy)
        event(k, MotionEvent.ACTION_UP, k.view.width * 0.3f, k.view.keyboardHeight * 0.7f + dy)
        k.idle()
        assertEquals("th", k.text.trim())
    }
}
