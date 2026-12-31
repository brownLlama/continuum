package com.brownllama.continuum.fixes

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import com.brownllama.continuum.Prefs
import com.brownllama.continuum.keyboard.KeyboardView.Dock
import com.brownllama.continuum.keyboard.grassHeight
import com.brownllama.continuum.keyboard.grassTop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** One-handed, the keyboard and the forest beside it are one picture: no line where one ends and the other begins, nor at the grass. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) // real pixels
class ForestEdgeTest {
    private fun keyboard(theme: String, dock: String): Keyboard {
        val k = Keyboard(mapOf(Prefs.MODE to "full", Prefs.THEME to theme, Prefs.DOCK to dock, Prefs.SEASONS to false, Prefs.BOTTOM_SPACE to 25))
        k.waitReady(); k.focus()
        Robolectric.buildActivity(Activity::class.java).setup().get().setContentView(k.view)
        k.idle(); k.layoutView()
        return k
    }

    /** What the keyboard looks like [after] ms. */
    private fun Keyboard.picture(after: Long = 0): Bitmap {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(after))
        layoutView()
        return Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
    }

    private fun light(color: Int) = (Color.red(color) + Color.green(color) + Color.blue(color)) / 3f

    /** How much the picture changes, on average, from one sprite pixel to the next across [x], from the top to the grass. */
    private fun Keyboard.jump(b: Bitmap, x: Float): Float {
        val u = view.spritePx
        val top = view.overlayH + view.gifHeaderH
        val rows = ((view.grassTop / u).toInt() - 1)
        return (0 until rows).map { r ->
            val y = (top + (r + 0.5f) * u).toInt()
            abs(light(b.getPixel((x - u / 2).toInt(), y)) - light(b.getPixel((x + u / 2).toInt(), y)))
        }.average().toFloat()
    }

    @Test fun `from the keys into the forest it gets dark bit by bit`() {
        for (theme in listOf("light", "nord")) for (dock in listOf("left", "right")) {
            val k = keyboard(theme, dock)
            val b = k.picture(6_000)
            val v = k.view
            val out = if (v.dock == Dock.LEFT) 1 else -1
            val edge = if (v.dock == Dock.LEFT) v.kbLeft + v.kbWidth else v.kbLeft
            val forest = v.width - v.kbWidth
            // From just beside the keys' letters to where the trees are.
            for (i in -3..(forest * 0.35f / v.spritePx).toInt()) {
                val jump = k.jump(b, edge + out * i * v.spritePx)
                assertTrue("$theme, $dock, $i pixels into the forest: $jump", jump < 10f)
            }
        }
    }

    @Test fun `the forest goes on behind the grass`() {
        val k = keyboard("light", "left")
        val b = k.picture(6_000)
        val v = k.view
        val top = (v.overlayH + v.gifHeaderH + v.grassTop).toInt()
        assertTrue("there is grass", v.grassHeight > 0)
        val from = (v.kbWidth + (v.width - v.kbWidth) * 0.6f).toInt()
        val bare = (from until v.width).sumOf { x -> (top - 5 until top + v.grassHeight).count { y -> b.getPixel(x, y) == v.barFill } }
        assertEquals("pixels of the keyboard's colour between the trees and the grass", 0, bare)
    }

    @Test fun `no line comes up at the edge while the keyboard moves and the fog lifts`() {
        val k = keyboard("light", "none")
        val v = k.view
        for (side in listOf(Dock.LEFT, Dock.RIGHT)) {
            v.setDockFromView(side)
            fun across(after: Long, what: String) {
                val b = k.picture(after)
                val w = v.width.toFloat()
                val edge = if (side == Dock.LEFT) max(v.dockedWidth, v.kbLeft + v.kbWidth) else min(w - v.dockedWidth, v.kbLeft)
                if (edge < 2 * v.spritePx || edge > w - 2 * v.spritePx) return
                val jump = k.jump(b, edge)
                assertTrue("$side, $what: $jump", jump < 10f)
            }
            for (i in 1..20) across(200, "coming, ${i * 200} ms")
            v.setDockFromView(Dock.NONE)
            for (i in 1..14) across(32, "going, ${i * 32} ms")
            k.picture(1_000)
        }
    }
}
