// What taps and swipes look like: nothing is drawn over the keys, only the letters themselves change. A tapped one takes on the accent
// colour and eases back; on a swipe right the ones the finger passes do so in turn, on a swipe left they pale, and the grass leans that way.
package com.brownllama.continuum.keyboard

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Typeface
import android.os.SystemClock
import androidx.core.graphics.ColorUtils
import com.brownllama.continuum.prediction.Mode
import com.brownllama.continuum.theme.KeyboardTheme
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.roundToInt

/** The tint one tap gives its key, from when the finger of [pointer] landed until it has gone out. */
internal class Glow(val pointer: Pointer) {
    var x = pointer.x
    var releasedAt = 0L
    /** How much of it there is in the frame being drawn (0..1). */
    var shown = 0f
}

/** Where one finger sweeping sideways was, and when (px in the keyboard, ms uptime), from where it landed on. */
internal class Breeze(val pointer: Pointer, x: Float, y: Float, at: Long) {
    private val xs = FloatArray(POINTS)
    private val ys = FloatArray(POINTS)
    private val times = LongArray(POINTS)
    private var count = 0

    init { add(x, y, at) }

    /** Whether it goes left, which deletes. */
    val left get() = xs[count - 1] < xs[0]

    /** The finger is at ([x], [y]) at [at], if that is somewhere new; the oldest point is forgotten when there are too many. */
    fun add(x: Float, y: Float, at: Long) {
        if (count > 0 && xs[count - 1] == x && ys[count - 1] == y) return
        if (count == POINTS) {
            count--
            xs.copyInto(xs, 0, 1)
            ys.copyInto(ys, 0, 1)
            times.copyInto(times, 0, 1)
        }
        xs[count] = x
        ys[count] = y
        times[count++] = at
    }

    /** Whether letters are still changing at [now]. */
    fun moves(now: Long) = now - times[count - 1] < WASH_MS

    /** How much a letter at ([x], [y]) is changed at [now] (0..1): softly up as the finger passes it, slowly back, less the further ([reach], px) above or below. */
    fun wash(x: Float, y: Float, now: Long, reach: Float): Float {
        val way = if (left) -1f else 1f
        if ((x - xs[0]) * way < 0f) return 0f
        for (i in 1 until count) if ((xs[i] - x) * way >= 0f) {
            val step = xs[i] - xs[i - 1]
            val part = if (step == 0f) 1f else ((x - xs[i - 1]) / step).coerceIn(0f, 1f)
            val since = now - times[i - 1] - (times[i] - times[i - 1]) * part
            if (since <= 0f || since >= WASH_MS) return 0f
            val off = (y - ys[i - 1] - (ys[i] - ys[i - 1]) * part) / reach
            return smooth(since / WASH_IN_MS) * (1f - smooth((since - WASH_IN_MS) / (WASH_MS - WASH_IN_MS))) * exp(-off * off)
        }
        return 0f
    }
}

/** 0..1, slow at both ends. */
private fun smooth(t: Float) = t.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }

/** Whether [p] is sweeping sideways over the keys: only that makes a breeze. */
private fun KeyboardView.sweeping(p: Pointer): Boolean {
    if (!animating || p.zooming || p.longPressed || p.consumed || p.scrolling || p.caught) return false
    if (panel.big || cursorMode || p.downY < barH || p.key?.kind == Kind.BACKSPACE) return false
    if (p.area != Area.LETTERS && p.area != Area.STRIP && p.area != Area.KEY) return false
    val dx = abs(p.x - p.downX)
    return dx > slop && dx >= abs(p.y - p.downY) * 1.2f
}

/** A finger moved on the keys: the letters it passes change. */
internal fun KeyboardView.breezeMoved(p: Pointer) {
    if (!sweeping(p)) return
    val b = p.breeze ?: Breeze(p, p.downX, p.downY, p.downTime).also {
        p.breeze = it
        breezes += it
    }
    b.add(p.x, p.y, touchTime)
}

/** A swipe to the [left] or the right was made: the grass leans with it. */
internal fun KeyboardView.breezeBlows(p: Pointer, left: Boolean) {
    if (!sweeping(p) || width == 0) return
    Wind.swipe((kbLeft + p.x) / width, left)
    grassLayer.invalidate()
}

/** Works out how far the taps' tints have come before the keys are drawn, and drops what is over; asks for the next frame while any changes. */
internal fun KeyboardView.stepTints() {
    if (glows.isEmpty() && breezes.isEmpty()) return
    val now = SystemClock.uptimeMillis()
    breezes.removeAll { !it.moves(now) && pointers[it.pointer.id] !== it.pointer }
    var moving = breezes.any { it.moves(now) }
    val it = glows.iterator()
    while (it.hasNext()) {
        val g = it.next()
        val p = g.pointer
        val held = pointers[p.id] === p
        // On a swipe the letters it passes change instead ([breezeMoved]).
        if ((!held || p.breeze != null || p.scrolling || p.consumed) && g.releasedAt == 0L) g.releasedAt = now
        if (g.releasedAt == 0L) g.x = p.x
        // However quick the tap, its tint is seen.
        val out = if (g.releasedAt == 0L) 0f else (now - max(g.releasedAt, p.downAt + TINT_SEEN_MS)) / TINT_OUT_MS
        // The zoom takes over once it's open.
        if (p.zooming || g.releasedAt != 0L && (out >= 1f || !animating)) {
            it.remove()
            continue
        }
        g.shown = if (animating) smooth((now - p.downAt) / TINT_IN_MS) * (1f - smooth(out)) else 1f
        moving = moving || g.releasedAt != 0L || now - p.downAt < TINT_IN_MS
    }
    if (moving && animating) postInvalidateOnAnimation()
}

/** How much [k] shows that it is pressed (0..1); it fades once the finger lifts. */
internal fun KeyboardView.pressOf(k: Key): Float {
    for (g in glows) if (g.pointer.key === k) return g.shown
    return if (isPressed(k)) 1f else 0f
}

/** Draws a letter or symbol as [drawText] does, changed as the taps and swipes have it. */
internal fun KeyboardView.drawLetter(c: Canvas, s: String, cx: Float, cy: Float, size: Float, color: Int, face: Typeface = regular) {
    if (breezes.isEmpty() && glows.isEmpty()) return drawText(c, s, cx, cy, size, color, face)
    val tint = tintAt(cx, cy)
    val pale = washAt(cx, cy, left = true)
    if (tint < 0.01f && pale < 0.01f) return drawText(c, s, cx, cy, size, color, face)
    // A letter in the accent colour itself, or nearly, takes the text's.
    val to = if (KeyboardTheme.gap(theme.accent, listOf(color)) < KeyboardTheme.MIN_COLOR_DISTANCE) theme.text else theme.accent
    val ink = ColorUtils.blendARGB(color, to, TINT * tint)
    drawText(c, s, cx, cy, size, ColorUtils.setAlphaComponent(ink, (Color.alpha(ink) * (1f - PALE * pale)).roundToInt()), face)
}

/** How much of the accent colour a letter at ([x], [y]) takes on (0..1), from taps and swipes to the right. */
internal fun KeyboardView.tintAt(x: Float, y: Float): Float {
    var most = washAt(x, y, left = false)
    for (g in glows) {
        val k = g.pointer.key
        val near = when {
            k != null -> if (k.face.contains(x, y)) 1f else 0f
            // On mini mode's row, the letters about the finger, the nearest the most.
            mode == Mode.MINI -> ((x - g.x) / dpu(TINT_REACH_DP)).let { exp(-it * it) } * if ((y < letterRect.top) == (g.pointer.area == Area.STRIP)) 1f else 0f
            else -> 0f
        }
        most = max(most, g.shown * near)
    }
    return most
}

/** How much the swipes to the [left], or to the right, change a letter at ([x], [y]) (0..1). */
internal fun KeyboardView.washAt(x: Float, y: Float, left: Boolean): Float {
    if (breezes.isEmpty()) return 0f
    val now = SystemClock.uptimeMillis()
    var most = 0f
    for (b in breezes) if (b.left == left) most = max(most, b.wash(x, y, now, dpu(WASH_REACH_DP)))
    return most
}

/** How many of a finger's points are kept. */
private const val POINTS = 48
/** How much of the accent colour a letter takes on at most, and how much of it is gone at most on a swipe left. */
private const val TINT = 0.85f
private const val PALE = 0.6f
/** A tap's tint: how soon it is there, how long it stays at the least, and how soon it has gone out. */
private const val TINT_IN_MS = 60f
private const val TINT_SEEN_MS = 80L
private const val TINT_OUT_MS = 260f
/** How far from the finger mini mode's letters still take some. */
private const val TINT_REACH_DP = 14f
/** A swipe's: how soon a letter has changed after the finger passed it, when it is back, and how far above and below the finger. */
private const val WASH_IN_MS = 70f
private const val WASH_MS = 420f
private const val WASH_REACH_DP = 30f
