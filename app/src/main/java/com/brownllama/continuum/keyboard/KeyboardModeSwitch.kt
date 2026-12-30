// The switch between full and mini mode: the keyboard grows or shrinks, and every letter glides from its old place to its new one.
// To and from the emoji and clipboard panels it grows and shrinks the same way.
package com.brownllama.continuum.keyboard

import android.graphics.Canvas
import android.graphics.Picture
import android.os.SystemClock
import android.view.animation.PathInterpolator
import com.brownllama.continuum.keyboard.KeyboardView.Panel
import com.brownllama.continuum.prediction.Mode
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/** How long the switch takes, and its pace: quick to start, soft to land. */
internal const val MODE_SWITCH_MS = 320L
private val PACE = PathInterpolator(0.3f, 0f, 0.1f, 1f)

/**
 * A switch under way. What the keyboard looked like before: [old] is all of it but the gliding letters, [oldHeight] how tall it
 * was, and [from] each letter's middle (a's x and y, then b's…), y from the keyboard's bottom edge, which stays put. [from] is
 * null if no letters were showing or none are to glide: then the new ones fade in with the rest. [fromPanel]: a panel closes.
 */
internal class ModeSwitch(
    val old: Picture, val oldHeight: Float, val from: FloatArray?, val oldSize: Float, val fromPanel: Boolean = false,
) {
    val startedAt = SystemClock.uptimeMillis()
    /** Where the letters are in the frame being drawn, y from the keyboard's top, and their size. */
    var now: FloatArray? = null
    var size = oldSize
    var ending = false

    val t get() = ((SystemClock.uptimeMillis() - startedAt) / MODE_SWITCH_MS.toFloat()).coerceIn(0f, 1f)
    val eased get() = PACE.getInterpolation(t)
}

/**
 * The keyboard as it looks right now, even in the middle of a switch, to switch from; null if it isn't to be animated. Its letters
 * [glide] to the other mode; for a panel they fade with the rest.
 */
internal fun KeyboardView.lookToSwitchFrom(glide: Boolean = true): ModeSwitch? {
    if (!animating || !isShown || kbWidth <= 0f || gifSearching || panel == Panel.GIF || glide && panel.big) return null
    val height = keyboardHeight + switchEdge
    val letters = if (glide) switching?.now?.copyOf() ?: letterSpots() else null
    val size = if (switching?.now != null) switching!!.size else keyTextSize
    val picture = Picture()
    val c = picture.beginRecording(ceil(kbWidth).toInt(), ceil(max(height, keyboardHeight)).toInt())
    drawKeyboard(c, letters = letters == null)
    picture.endRecording()
    if (letters != null) for (i in 1 until letters.size step 2) letters[i] -= keyboardHeight
    return ModeSwitch(picture, height, letters, size, fromPanel = panel.big)
}

/** Each letter's middle as laid out (a's x and y, then b's…), or null when no letters show. */
internal fun KeyboardView.letterSpots(): FloatArray? {
    if (panel != Panel.LETTERS) return null
    val spots = FloatArray(2 * 26)
    fun put(letter: Char, x: Float, y: Float) {
        val i = 2 * (letter - 'a')
        spots[i] = x
        spots[i + 1] = y
    }
    if (mode == Mode.MINI) layout.miniOrder.forEachIndexed { slot, c -> put(c, slotCenter(slot), miniLetterY(layout.row(c))) }
    else for (k in keys) if (k.kind == Kind.LETTER) put(k.label[0], k.face.centerX(), k.face.centerY())
    return spots
}

/** How far the keyboard's top edge is above where it will end up (below: negative), in px; 0 with no switch under way. */
internal val KeyboardView.switchEdge: Float get() = switching?.let { (it.oldHeight - keyboardHeight) * (1f - it.eased) } ?: 0f

/** A frame of the switch: asks for the next one, or ends it after the last. */
internal fun KeyboardView.stepModeSwitch() {
    val s = switching ?: return
    if (s.t < 1f) return postInvalidateOnAnimation()
    // Not while drawing: the view may shrink now.
    if (!s.ending) {
        s.ending = true
        timer.post { if (switching === s) endModeSwitch() }
    }
}

/** The switch is over, or cut short: the view takes its new size. */
internal fun KeyboardView.endModeSwitch() {
    if (switching == null) return
    switching = null
    requestLayout()
    invalidate()
}

/** The keyboard in the middle of the switch [s], in its own coordinates. */
internal fun KeyboardView.drawModeSwitch(c: Canvas, s: ModeSwitch) {
    val e = s.eased
    val to = if (s.from != null) letterSpots() else null
    // The old look and the new one both hang from the moving top edge, one going as the other comes.
    val save = c.save()
    // A panel's cards and emoji come up from behind the grass, and go down behind it.
    if (s.fromPanel || panel.big) c.clipRect(0f, -max(0f, switchEdge), kbWidth, keyboardHeight)
    c.translate(0f, -switchEdge)
    faded(c, 1f - e) { c.drawPicture(s.old) }
    faded(c, e) { drawKeyboard(c, letters = to == null) }
    c.restoreToCount(save)
    if (s.from == null || to == null) return
    s.size = s.oldSize + (keyTextSize - s.oldSize) * e
    for (i in to.indices step 2) {
        to[i] = s.from[i] + (to[i] - s.from[i]) * e
        val y = keyboardHeight + s.from[i + 1]
        to[i + 1] = y + (to[i + 1] - y) * e
        val letter = 'a' + i / 2
        drawText(c, upper(letter.toString()), to[i], to[i + 1], s.size, theme.rowColor(layout.row(letter)), regular)
    }
    s.now = to
}

/** Draws at [alpha] (0..1). */
internal inline fun faded(c: Canvas, alpha: Float, draw: () -> Unit) {
    val a = (255 * alpha).roundToInt()
    if (a <= 0) return
    if (a >= 255) return draw()
    val save = c.saveLayerAlpha(null, a)
    draw()
    c.restoreToCount(save)
}
