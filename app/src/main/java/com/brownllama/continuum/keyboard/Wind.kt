// The wind that sways the grass under the keys: when it blows, how far, and how far each pixel leans.
package com.brownllama.continuum.keyboard

import android.os.SystemClock
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/** Gusts at random. */
internal object Wind {
    const val SLOT_MS = 6_000L
    const val FRAME_MS = 125L
    /** The wind dies down this long after the last touch (a keyboard left open costs nothing then); a gust blows to its end. */
    const val REST_AFTER_MS = 20_000L
    /** Columns that lean together, so neighbours stay joined up and it looks like grass, not static. */
    const val SEGMENT = 12
    private const val MAX_GUST_MS = 3_400L
    private const val MAX_SWEEP_MS = 1_800L
    private const val CALM_SHARE = 0.1f

    /** One gust, in a slot: when it starts (ms into the slot) and how long, its reach, strength and direction. */
    internal class Gust(
        val startMs: Long, val durationMs: Long, val sweepMs: Long,
        /** The stretch of the grass it blows over, as fractions of the width. */
        val from: Float, val to: Float,
        /** 0.5..1: how much of the most the tips lean. */
        val force: Float, val dir: Int,
    ) {
        val endMs get() = startMs + durationMs + sweepMs
    }

    /** The gust of a swipe: from where on the grass (0..1 of its width), which way, and since when; 0 for none yet. */
    private var swipeFrom = 0f
    private var swipeDir = 0
    private var swipeAt = 0L

    /** A swipe that ended at [from] (0..1 of the width), to the [left] or the right: the grass bends that way as its gust passes. */
    fun swipe(from: Float, left: Boolean) {
        swipeFrom = from
        swipeDir = if (left) -1 else 1
        swipeAt = SystemClock.uptimeMillis()
    }

    /** Whether a swipe's gust is on its way over the grass at [now]. */
    private fun swiped(now: Long) = swipeAt != 0L && now - swipeAt in 0 until SWIPE_MS + SWIPE_ACROSS_MS

    /** How hard a swipe's gust blows at [at] (0..1 of the width): 0..1. It sets off a little behind the finger and runs ahead of it. */
    private fun swipeStrength(at: Float, now: Long): Float {
        if (!swiped(now)) return 0f
        val ahead = (at - swipeFrom) * swipeDir + 0.35f
        val local = now - swipeAt - (ahead.coerceAtLeast(0f) * SWIPE_ACROSS_MS / 1.35f).toLong()
        return if (ahead < 0f || local !in 0 until SWIPE_MS) 0f else sin(PI * local / SWIPE_MS).toFloat()
    }

    private const val SWIPE_MS = 480L
    private const val SWIPE_ACROSS_MS = 420L
    private const val SWIPE_FRAME_MS = 33L

    /** The slot last asked about and its gust. */
    private var cachedSlot = Long.MIN_VALUE
    private var cachedGust: Gust? = null

    /** The gust of slot [k], or null if the slot is calm (drawing runs on the main thread only, so the memo needs no lock). */
    internal fun gust(k: Long): Gust? {
        if (k != cachedSlot) {
            cachedGust = makeGust(k)
            cachedSlot = k
        }
        return cachedGust
    }

    /** Slot [k]'s gust, the same every time it is asked for; null for a calm slot. */
    private fun makeGust(k: Long): Gust? {
        // A repeatable random number in 0..1 for this slot.
        fun n(salt: Int) = GrassField.noise((k xor (k ushr 32)).toInt(), 700 + salt)
        if (n(0) < CALM_SHARE) return null
        val duration = 1_600L + (n(1) * (MAX_GUST_MS - 1_600L)).toLong()
        val sweep = 800L + (n(2) * (MAX_SWEEP_MS - 800L)).toLong()
        val start = (n(3) * (SLOT_MS - duration - sweep - 200L)).toLong()
        val span = 0.4f + 0.6f * n(4)
        val from = n(5) * (1f - span)
        return Gust(start, duration, sweep, from, from + span, 0.5f + 0.5f * n(6), if (n(7) < 0.25f) -1 else 1)
    }

    /** How many pixels the tips lean at most, in grass [rows] tall (for the strongest gust). */
    internal fun maxLean(rows: Int) = (rows * 0.3f).coerceIn(1f, 3.7f)

    /** How hard the wind blows at [col] of [columns] at [now] (uptime ms, 0: calm .. 1: the gust's peak, times its force). */
    fun strength(col: Int, columns: Int, now: Long): Float {
        val k = Math.floorDiv(now, SLOT_MS)
        val g = gust(k) ?: return 0f
        val at = col / maxOf(1, columns).toFloat()
        if (at < g.from || at > g.to) return 0f
        val local = now - k * SLOT_MS - g.startMs - (g.sweepMs * (at - g.from) / (g.to - g.from)).toLong()
        return if (local < 0 || local >= g.durationMs) 0f else g.force * sin(PI * local / g.durationMs).toFloat()
    }

    /** [strength], with its direction: -1 (hard to the left) .. 1 (hard to the right). */
    fun push(col: Int, columns: Int, now: Long): Float {
        val s = strength(col, columns, now)
        return if (s == 0f) 0f else s * (gust(Math.floorDiv(now, SLOT_MS))?.dir ?: 1)
    }

    /** How far the grass pixel at [col], [row] leans at [now] (negative: left). */
    fun lean(col: Int, row: Int, columns: Int, rows: Int, now: Long): Int {
        if (rows < 3) return 0
        val seg = col / SEGMENT
        val h = row / (rows - 1f)
        // For that moment a swipe's gust is the only one.
        val swipe = swipeStrength(seg * SEGMENT / maxOf(1, columns).toFloat(), now)
        if (swipe > 0f) return swipeDir * (h * h * maxLean(rows) * swipe).roundToInt()
        val s = strength(seg * SEGMENT, columns, now)
        if (s == 0f) return 0
        val g = gust(Math.floorDiv(now, SLOT_MS)) ?: return 0
        val flutter = 0.45f * sin(now / 230.0 + seg * 1.7).toFloat()
        return g.dir * (h * h * maxLean(rows) * s * (1f + flutter)).roundToInt()
    }

    /** Whether any part of the grass may be moving at [now]. */
    fun blowing(now: Long): Boolean {
        if (swiped(now)) return true
        val k = Math.floorDiv(now, SLOT_MS)
        val g = gust(k) ?: return false
        val local = now - k * SLOT_MS
        return local >= g.startMs && local < g.endMs
    }

    /** Whether the wind has died down at [now], the last touch having been at [touched]: only a gust that began before then blows on. */
    fun rests(now: Long, touched: Long): Boolean {
        val until = touched + REST_AFTER_MS
        if (now < until) return false
        val k = Math.floorDiv(now, SLOT_MS)
        return !blowing(now) || k * SLOT_MS + (gust(k)?.startMs ?: 0L) >= until
    }

    /** Milliseconds until the grass next needs redrawing: the next frame in a gust, else when the next gust starts. */
    fun nextIn(now: Long): Long {
        if (swiped(now)) return SWIPE_FRAME_MS
        if (blowing(now)) return FRAME_MS
        var k = Math.floorDiv(now, SLOT_MS)
        repeat(8) {
            val g = gust(k)
            if (g != null) {
                val start = k * SLOT_MS + g.startMs
                if (start > now) return start - now
            }
            k++
        }
        return SLOT_MS
    }
}

/** What leans where: [at] is how many grass pixels the pixel in [col], [row] is moved right. */
internal fun interface Sway {
    /** How many grass pixels the pixel at [col], [row] is moved right (negative: left). */
    fun at(col: Int, row: Int): Int
}
