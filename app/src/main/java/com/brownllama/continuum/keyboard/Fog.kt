// The fog a one-handed keyboard's forest comes out of: it rolls in over the empty side, and thins out again from the treetops down.
package com.brownllama.continuum.keyboard

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.createBitmap

/** How the fog stands: how far it has [come] in, how far it has [lifted] again, and how much of the [trees] is there behind it (0..1). */
internal class Haze(val come: Float, val lifted: Float, val trees: Float) {
    /** How thick it is where the fog's own pattern is [v] (0..1), [depth] from the keyboard's edge and [low] from the top (0..1 each). */
    fun at(v: Float, depth: Float, low: Float): Float {
        // In from the screen's edge, billowing; away in patches, the ones near the ground last.
        val front = (1f - depth) * 0.55f + (1f - v) * 0.45f
        val coming = smooth((come * (1f + SOFT) - front) / SOFT)
        if (coming <= 0f || lifted <= 0f) return coming
        val stays = v * 0.62f + low * 0.38f
        return minOf(coming, smooth((stays - lifted * (1f + SOFT) + SOFT) / SOFT))
    }

    companion object {
        /** How soft the fog's edges are. */
        private const val SOFT = 0.4f

        /** The forest appears: [ms] after the keyboard set off. */
        fun appearing(ms: Long) = Haze(
            come = part(ms, 0L, FOG_COMES_MS), lifted = part(ms, FOG_LIFTS_AT_MS, FOG_MS), trees = smooth(part(ms, FOG_COMES_MS / 2, FOG_LIFTS_AT_MS)),
        )

        private fun part(ms: Long, from: Long, to: Long) = ((ms - from) / (to - from).toFloat()).coerceIn(0f, 1f)

        /** Soft at both ends. */
        private fun smooth(t: Float): Float = t.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
    }
}

/** Draws the fog, a sprite pixel at a time, as the forest is. */
internal class Fog {
    private val paint = Paint().apply { isFilterBitmap = false }
    private var image: Bitmap? = null
    private var px = IntArray(0)
    private val dst = RectF()

    /** Over [cols] × [rows] sprite pixels of [u] px from ([left], [top]), in [color], and in the keyboard's [background] at its edge. */
    fun draw(
        c: Canvas, left: Float, top: Float, u: Float, cols: Int, rows: Int, onLeft: Boolean,
        color: Int, background: Int, now: Long, haze: Haze,
    ) {
        val img = image?.takeIf { it.width == cols && it.height == rows } ?: createBitmap(cols, rows).also {
            image = it
            px = IntArray(cols * rows)
        }
        // Two sheets of it drift past each other, both away from the keyboard.
        val way = if (onLeft) -1 else 1
        val near = way * now * 0.011f
        val far = way * now * 0.005f + 37f
        for (col in 0 until cols) {
            val depth = (if (onLeft) col else cols - 1 - col) / maxOf(1, cols - 1).toFloat()
            for (row in 0 until rows) {
                val v = 0.55f * pattern(col + near, row) + 0.45f * pattern(col + far, row + 23)
                val a = haze.at(v, depth, row / maxOf(1, rows - 1).toFloat())
                // Billows, light and dark, never so thick that the trees' shapes are quite lost; frayed towards the keyboard.
                val edge = (depth / (EDGE * (0.35f + 1.3f * v))).coerceAtMost(1f)
                val tint = ColorUtils.blendARGB(background, color, ease(edge) * (0.45f + 0.55f * v))
                px[row * cols + col] = ((255 * a * (0.68f + 0.27f * v)).toInt() shl 24) or (tint and 0xFFFFFF)
            }
        }
        img.setPixels(px, 0, cols, 0, 0, cols, rows)
        dst.set(left, top, left + cols * u, top + rows * u)
        c.drawBitmap(img, null, dst, paint)
    }

    private companion object {
        /** How far from the keyboard (of the forest's width) the fog has its own colour. */
        const val EDGE = 0.35f
        const val W = 128
        const val H = 64

        /** The fog's pattern, 0..1 and evenly spread over that, repeating every [W] × [H]: clouds wider than they are tall. */
        val PATTERN: FloatArray by lazy {
            val raw = FloatArray(W * H)
            for ((octave, weight) in listOf(1 to 1f, 2 to 0.5f, 4 to 0.25f)) {
                val cw = 32 / octave
                val ch = 16 / octave
                for (y in 0 until H) for (x in 0 until W) {
                    val fx = ease(x % cw / cw.toFloat())
                    val fy = ease(y % ch / ch.toFloat())
                    fun corner(i: Int, j: Int) = GrassField.noise((x / cw + i) % (W / cw) + (y / ch + j) % (H / ch) * 101, 700 + octave)
                    val top = corner(0, 0) * (1 - fx) + corner(1, 0) * fx
                    val low = corner(0, 1) * (1 - fx) + corner(1, 1) * fx
                    raw[y * W + x] += weight * (top * (1 - fy) + low * fy)
                }
            }
            val order = raw.indices.sortedBy { raw[it] }
            FloatArray(W * H).also { for ((rank, i) in order.withIndex()) it[i] = rank / (W * H - 1f) }
        }

        fun ease(t: Float) = t * t * (3f - 2f * t)

        /** The pattern at column [x] (between two columns: a mix of them) and row [y]. */
        fun pattern(x: Float, y: Int): Float {
            val i = kotlin.math.floor(x).toInt()
            val f = x - i
            val row = Math.floorMod(y, H) * W
            return PATTERN[row + Math.floorMod(i, W)] * (1f - f) + PATTERN[row + Math.floorMod(i + 1, W)] * f
        }
    }
}

/** The fog is thick by [FOG_COMES_MS], begins to lift at [FOG_LIFTS_AT_MS] and is gone after [FOG_MS]. */
internal const val FOG_COMES_MS = 600L
internal const val FOG_LIFTS_AT_MS = 750L
internal const val FOG_MS = 3_800L
