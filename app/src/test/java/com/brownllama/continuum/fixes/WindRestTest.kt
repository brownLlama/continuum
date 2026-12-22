package com.brownllama.continuum.fixes

import com.brownllama.continuum.Prefs
import com.brownllama.continuum.keyboard.Wind
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** A keyboard left open and untouched stops redrawing the grass. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WindRestTest {
    @Test fun `the wind dies down after a while without a touch, and blows on with the next`() {
        val k = Keyboard(mapOf(Prefs.BOTTOM_SPACE to 20))
        k.waitReady(); k.focus()
        // On a real screen: the wind only blows where it can be seen.
        val screen = org.robolectric.Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        screen.setContentView(k.view)
        k.idle(); k.layoutView()
        assertTrue(k.view.isShown)
        val canvas = android.graphics.Canvas(android.graphics.Bitmap.createBitmap(1080, k.view.height, android.graphics.Bitmap.Config.ARGB_8888))
        fun draw() { k.view.grassLayer.draw(canvas) }
        val looper = shadowOf(android.os.Looper.getMainLooper())
        k.tap(500f, k.view.height * 0.7f)
        draw()
        assertFalse(k.view.windRests)
        // Past the rest time, and past the gust that may be blowing then.
        looper.idleFor(Duration.ofMillis(Wind.REST_AFTER_MS + Wind.SLOT_MS))
        draw()
        assertTrue(k.view.windRests)
        // And it stays that way, whatever gusts would come.
        repeat(40) { looper.idleFor(Duration.ofMillis(730)); draw(); assertTrue(k.view.windRests) }
        k.tap(500f, k.view.height * 0.7f)
        draw()
        assertFalse(k.view.windRests)
    }

    @Test fun `a gust under way when the time is up blows to its end`() {
        // A gust, and a last touch that makes the rest begin in the middle of it.
        val k = (0L..100L).first { Wind.gust(it) != null }
        val g = Wind.gust(k)!!
        val start = k * Wind.SLOT_MS + g.startMs
        val touched = start + 300 - Wind.REST_AFTER_MS
        assertFalse(Wind.rests(start + 299, touched))
        assertFalse(Wind.rests(start + 301, touched))
        assertTrue(Wind.rests(k * Wind.SLOT_MS + g.endMs, touched))
        for (t in (k + 1) * Wind.SLOT_MS..(k + 5) * Wind.SLOT_MS step 97) assertTrue(Wind.rests(t, touched))
    }
}
