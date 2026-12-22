package com.brownllama.continuum.fixes

import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import com.brownllama.continuum.Prefs
import com.brownllama.continuum.awaitInline
import com.brownllama.continuum.keyboard.KeyboardView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The password manager's suggestions over the suggestion bar. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class InlineFillTest {
    private fun keyboard() = Keyboard(mapOf(Prefs.MODE to "full")).also { it.waitReady(); it.focus(); it.layoutView() }

    private fun Keyboard.chips(n: Int, w: Int = 400) = List(n) {
        View(context).apply { layoutParams = ViewGroup.LayoutParams(w, view.inlineHeight) }
    }

    @Test fun `the keyboard says how much room there is and in what style`() {
        val k = keyboard()
        val r = k.ime.onCreateInlineSuggestionsRequest(Bundle())
        assertNotNull(r)
        val spec = r!!.inlinePresentationSpecs.single()
        assertEquals(k.view.inlineHeight, spec.maxSize.height)
        assertTrue(spec.minSize.width < spec.maxSize.width)
        assertFalse(spec.style.isEmpty)
        assertTrue(r.maxSuggestionCount > 1)
    }

    @Test fun `suggestions cover the bar only, and what scrolls out of it is cut off`() {
        val k = keyboard()
        k.view.setInlineViews(k.chips(4))
        val strip = k.view.inlineStrip
        assertEquals(View.VISIBLE, strip.visibility)
        assertEquals(k.view.overlayH, strip.top.toFloat(), 1f)
        assertTrue("above the keys", strip.bottom <= k.view.height / 2)
        val views = strip.views
        assertEquals(400, views[0].clipBounds.width())
        assertTrue("half in", views[2].clipBounds.width() in 1 until 400)
        assertEquals("out", 0, views[3].clipBounds.width())
        strip.scrollTo(600, 0)
        assertTrue(views[0].clipBounds.isEmpty)
        assertEquals(400, views[2].clipBounds.width())
        k.view.setInlineViews(emptyList())
        assertEquals(View.GONE, strip.visibility)
    }

    @Test fun `touches on a suggestion are its own, the keys' stay the keyboard's`() {
        val k = keyboard()
        var picked = 0
        val chip = k.chips(1).single().apply { setOnClickListener { picked++ } }
        k.view.setInlineViews(listOf(chip))
        fun touches(y: Float) = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 100f, y, 0).let { e -> k.view.onInterceptTouchEvent(e).also { e.recycle() } }
        assertFalse(touches(k.view.inlineStrip.top + 10f))
        assertTrue(touches(k.view.inlineStrip.bottom + 40f))
        k.view.setInlineViews(emptyList())
        assertTrue("without suggestions the bar is the keyboard's", touches(k.view.overlayH + 10f))
    }

    @Test fun `typing gives the bar back until the next field`() {
        val k = keyboard()
        k.view.setInlineViews(k.chips(2))
        k.type("h")
        assertEquals(View.GONE, k.view.inlineStrip.visibility)
        assertTrue(k.ime.inlineDismissed)
        k.focus()
        assertFalse(k.ime.inlineDismissed)
        k.view.setInlineViews(k.chips(2))
        k.ime.awaitInline()
        assertEquals("another field: the old one's are gone", View.GONE, k.view.inlineStrip.visibility)
    }

    @Test fun `a panel with a bar of its own hides them`() {
        val k = keyboard()
        k.view.setInlineViews(k.chips(2))
        k.view.showPanel(KeyboardView.Panel.EMOJI); k.layoutView()
        assertEquals(View.GONE, k.view.inlineStrip.visibility)
        k.view.showPanel(KeyboardView.Panel.LETTERS); k.layoutView()
        assertEquals(View.VISIBLE, k.view.inlineStrip.visibility)
    }
}
