// The emoji and clipboard panels opening: the emoji pop up in a ripple from where they were called, the cards are dealt from below.
package com.brownllama.continuum.keyboard

import android.graphics.Canvas
import android.graphics.RectF
import android.os.SystemClock
import com.brownllama.continuum.keyboard.KeyboardView.Panel
import kotlin.math.hypot

/** A panel coming in: since when, and the spot (keyboard coordinates) it was called from. */
internal class Entrance(val x: Float, val y: Float) {
    val startedAt = SystemClock.uptimeMillis()
}

/** Panel [p] is opened from the keys: it comes in from where the last finger lifted (the middle of the bottom edge without one). */
internal fun KeyboardView.startEntrance(p: Panel) {
    entrance = null
    if (!animating || !isShown || (p != Panel.EMOJI && p != Panel.CLIPBOARD)) return
    val x = if (liftX >= 0f) liftX.coerceIn(0f, kbWidth) else kbWidth / 2
    entrance = Entrance(x, keyboardHeight - liftFromBottom.coerceIn(0f, keyboardHeight))
}

/** A frame of a panel coming in: asks for the next one, or ends it. */
internal fun KeyboardView.stepEntrance() {
    val e = entrance ?: return
    if (panel == Panel.EMOJI || panel == Panel.CLIPBOARD) {
        if (animating && SystemClock.uptimeMillis() - e.startedAt < ENTRANCE_MS) return postInvalidateOnAnimation()
    }
    entrance = null
}

/** How far along something is that starts [delay] ms into [e] and takes [ms]: 0 before, 1 after. */
private fun through(e: Entrance, delay: Float, ms: Float) =
    ((SystemClock.uptimeMillis() - e.startedAt - delay) / ms).coerceIn(0f, 1f)

/** Draws the emoji at ([cx], [cy]) as large as the ripple has it by now. */
internal inline fun KeyboardView.poppingEmoji(c: Canvas, cx: Float, cy: Float, draw: () -> Unit) {
    val e = entrance ?: return draw()
    val size = emojiScale(e, cx, cy)
    if (size <= 0f) return
    val save = c.save()
    c.scale(size, size, cx, cy)
    draw()
    c.restoreToCount(save)
}

/** The size of the emoji at ([cx], [cy]): nothing until the ripple reaches it, then up past its size and back to it. */
internal fun KeyboardView.emojiScale(e: Entrance, cx: Float, cy: Float): Float {
    val far = hypot(cx - e.x, cy - e.y) / hypot(kbWidth, keyboardHeight)
    return springy(through(e, far * RIPPLE_MS, POP_UP_MS), 1.9f)
}

/** Draws a clipboard card that belongs at [card], still on its way up if its turn has only just come. */
internal inline fun KeyboardView.dealtCard(c: Canvas, card: RectF, draw: () -> Unit) {
    val e = entrance ?: return draw()
    val left = 1f - cardProgress(e, card)
    val save = c.save()
    c.translate(0f, (clipRect.bottom - card.top) * left)
    // Thrown a little askew, each column its own way.
    c.rotate((if (card.centerX() < kbWidth / 2) -9f else 9f) * left, card.centerX(), card.centerY())
    draw()
    c.restoreToCount(save)
}

/** How far up [card] has come, 0 (below the panel) to 1 (in its place), a touch further at first. */
internal fun KeyboardView.cardProgress(e: Entrance, card: RectF): Float {
    val down = ((card.top - clipRect.top) / clipRect.height()).coerceIn(0f, 1f)
    val column = if (card.centerX() < kbWidth / 2) 0f else 45f
    return springy(through(e, down * DEAL_MS + column, CARD_MS), 0.9f)
}

/** Quick to start, a little past the end (more so with [spring]), and back to it: 0 at 0, 1 at 1. */
internal fun springy(t: Float, spring: Float): Float {
    val u = t - 1f
    return 1f + (spring + 1f) * u * u * u + spring * u * u
}

/** How long the ripple takes to the far corner, and one emoji to pop up. */
private const val RIPPLE_MS = 260f
private const val POP_UP_MS = 260f
/** How long until the panel's lowest card is dealt, and one card's way up. */
private const val DEAL_MS = 170f
private const val CARD_MS = 340f
/** All of it, either way. */
internal const val ENTRANCE_MS = 560L
