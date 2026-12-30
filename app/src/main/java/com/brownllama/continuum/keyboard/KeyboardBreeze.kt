// A swipe left or right: a soft line of light follows the finger and goes out as it lifts, and the grass leans that way.
package com.brownllama.continuum.keyboard

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Shader
import android.os.SystemClock
import androidx.core.graphics.ColorUtils
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The line behind one finger, from where it landed ([startX], px on the screen, as all of these) to where it is ([x], [y]). */
internal class Breeze(val pointer: Pointer, val startX: Float, var x: Float, var y: Float) {
    /** When the finger lifted; 0 while it is down. */
    var liftedAt = 0L
}

/** Whether [p] is sweeping sideways over the keys: only that draws a line. */
private fun KeyboardView.sweeping(p: Pointer): Boolean {
    if (!animating || p.zooming || p.longPressed || p.consumed || p.scrolling || p.caught) return false
    if (panel.big || cursorMode || p.downY < barH || p.key?.kind == Kind.BACKSPACE) return false
    if (p.area != Area.LETTERS && p.area != Area.STRIP && p.area != Area.KEY) return false
    val dx = abs(p.x - p.downX)
    return dx > slop && dx >= abs(p.y - p.downY) * 1.2f
}

/** A finger moved on the keys: the line follows it. */
internal fun KeyboardView.breezeMoved(p: Pointer) {
    if (!sweeping(p)) return
    val b = p.breeze ?: Breeze(p, kbLeft + p.downX, 0f, p.y).also {
        p.breeze = it
        breezes += it
    }
    b.x = kbLeft + p.x
    b.y += (p.y - b.y) * 0.4f
}

/** A swipe to the [left] or the right was made: the grass leans with it. */
internal fun KeyboardView.breezeBlows(p: Pointer, left: Boolean) {
    if (!sweeping(p) || width == 0) return
    Wind.swipe((kbLeft + p.x) / width, left)
    grassLayer.invalidate()
}

/** Draws the lines, thin and clear at their tails; asks for the next frame while there are any. */
internal fun KeyboardView.drawBreezes(c: Canvas) {
    if (breezes.isEmpty()) return
    val now = SystemClock.uptimeMillis()
    breezes.removeAll { it.liftedAt != 0L && now - it.liftedAt >= BREEZE_OUT_MS }
    val half = dpu(BREEZE_THICK_DP) / 2
    for (b in breezes) {
        if (b.liftedAt == 0L && pointers[b.pointer.id] !== b.pointer) b.liftedAt = now
        val out = if (b.liftedAt == 0L) 0f else ((now - b.liftedAt) / BREEZE_OUT_MS.toFloat()).coerceIn(0f, 1f)
        val way = if (b.x < b.startX) -1f else 1f
        // Let go, its tail catches up while it goes out.
        val long = min(abs(b.x - b.startX), dpu(BREEZE_LONG_DP)) * (1f - out)
        if (long < 1f) continue
        val tail = b.x - way * long
        val color = ColorUtils.setAlphaComponent(theme.accent, (BREEZE_ALPHA * (1f - out)).roundToInt())
        fill.shader = LinearGradient(tail, 0f, b.x, 0f, ColorUtils.setAlphaComponent(color, 0), color, Shader.TileMode.CLAMP)
        tmp.set(min(tail, b.x), b.y - half, max(tail, b.x), b.y + half)
        c.drawRoundRect(tmp, half, half, fill)
        fill.shader = null
    }
    if (breezes.isNotEmpty()) postInvalidateOnAnimation()
}

/** The line's length and thickness, how clear it is at the finger (0..255), and how soon it goes out after that lifts. */
private const val BREEZE_LONG_DP = 110f
private const val BREEZE_THICK_DP = 4f
private const val BREEZE_ALPHA = 170f
private const val BREEZE_OUT_MS = 220L
