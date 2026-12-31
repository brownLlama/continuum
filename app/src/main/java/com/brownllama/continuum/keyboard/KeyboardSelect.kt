// Selecting text in the cursor mode.
package com.brownllama.continuum.keyboard

import android.graphics.Canvas
import android.os.SystemClock
import androidx.core.graphics.ColorUtils
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** Where selecting has got to: [SELECTING] while fingers are making the selection. */
internal enum class Selection { NONE, SELECTING, CHOOSING }

/** Selecting has begun (a double or triple tap selected something): the fireflies turn amber. */
internal fun KeyboardView.beginSelecting() {
    selection = Selection.SELECTING
    fireflies.amber = true
    fireflies.release()
    fireflies.amber = true
    timer.removeCallbacks(chooseTick)
    keyVibration.tap()
    postInvalidateOnAnimation()
}

/** Chooses are offered a moment after the last finger lifted, so a slide that stretches the selection is not interrupted. */
internal fun KeyboardView.scheduleChoosing() {
    timer.removeCallbacks(chooseTick)
    timer.postDelayed(chooseTick, CHOOSE_DELAY_MS)
}

/** The selection is made: two jars appear, copy on the left and cut on the right of where the finger last was. */
internal fun KeyboardView.startChoosing() {
    if (selection != Selection.SELECTING || pointers.values.any { it.area == Area.CURSOR }) return
    val fx = if (cursorFingerX >= 0f) cursorFingerX else width / 2f
    val fy = (if (cursorFingerY >= 0f) cursorFingerY else keyboardHeight / 2f).coerceIn(dpu(64f), max(dpu(64f), keyboardHeight - dpu(40f)))
    val gap = dpu(SPOT_GAP_DP)
    val edge = dpu(SPOT_EDGE_DP)
    var left = fx - gap
    var right = fx + gap
    if (left < edge) { left = edge; right = max(right, left + 2 * gap) }
    if (right > width - edge) { right = width - edge; left = min(left, right - 2 * gap) }
    left = max(left, edge)
    spotCopyX = left
    spotCutX = right
    spotY = fy
    fireflies.hover((left + right) / 2f, fy)
    selection = Selection.CHOOSING
    keyVibration.tap()
    timer.removeCallbacks(cursorTimeout)
    timer.postDelayed(cursorTimeout, CURSOR_MODE_TIMEOUT_MS)
    postInvalidateOnAnimation()
}

/** 1 if (x, y) is on the copy spot, 2 if on the cut spot, 0 if on neither. */
internal fun KeyboardView.buttonAt(x: Float, y: Float): Int {
    val r = dpu(SPOT_TOUCH_DP)
    return when {
        hypot(x - spotCopyX, y - spotY) <= r -> 1
        hypot(x - spotCutX, y - spotY) <= r -> 2
        else -> 0
    }
}

/** Selecting is over without an action (a tap elsewhere, or the mode ended). */
internal fun KeyboardView.endSelection(collapse: Boolean) {
    tapCount = 0
    lastTapUpAt = 0L
    timer.removeCallbacks(chooseTick)
    if (selection == Selection.NONE) return
    selection = Selection.NONE
    fireflies.release()
    listener.onSelectionEnd(collapse)
    invalidate()
}

/** A jar was tapped: the selection is copied or cut. */
internal fun KeyboardView.performSelectionButton(cut: Boolean) {
    listener.onSelectionAction(cut)
    val now = SystemClock.uptimeMillis()
    selection = Selection.NONE
    tapCount = 0
    lastTapUpAt = 0L
    jarChosen = if (cut) 2 else 1
    jarAt = now
    val u = spritePx
    fireflies.funnel(if (cut) spotCutX else spotCopyX, jarTop() + 18 * u, cut, now)
    timer.removeCallbacks(jarClick)
    timer.removeCallbacks(jarDone)
    timer.postDelayed(jarClick, JAR_SHUT_MS)
    timer.postDelayed(jarDone, JAR_TOTAL_MS)
    keyVibration.tap()
    invalidate()
}

/** The jars' lids have clicked shut. */
internal fun KeyboardView.jarClicked() {
    keyVibration.tap()
    postInvalidateOnAnimation()
}

/** The jar has shut and faded: that was the last thing to do, so the day comes back (the cursor mode ends). */
internal fun KeyboardView.jarFinished() {
    jarChosen = 0
    fireflies.release(SystemClock.uptimeMillis())
    setCursorMode(false)
    invalidate()
}

/** Nothing of the jars is left (the mode ended). */
internal fun KeyboardView.dropJars() {
    timer.removeCallbacks(jarClick)
    timer.removeCallbacks(jarDone)
    jarChosen = 0
}

/** The top of the jars, which are centred on the height the finger lifted at. */
internal fun KeyboardView.jarTop() = spotY - JAR_ROWS * spritePx / 2f

/** The two choices are glass jars, each with its name on a paper sticker stuck to the glass. */
internal fun KeyboardView.drawJars(c: Canvas) {
    val choosing = selection == Selection.CHOOSING
    if (!choosing && jarChosen == 0) return
    val now = SystemClock.uptimeMillis()
    val t = now - jarAt
    val u = spritePx
    val top = jarTop()
    for (j in 1..2) {
        val cut = j == 2
        val x = if (cut) spotCutX else spotCopyX
        val chosen = jarChosen == j
        var alpha = 255
        var lift = 7f * u + (kotlin.math.sin(now / 320.0 + j).toFloat() * 0.9f * u)
        var glow = 0f
        var sparks = 0f
        if (!choosing) {
            if (!chosen) {
                // The other jar stays until the fireflies are in and the lid has shut, then it goes.
                if (t > JAR_SHUT_MS) alpha = (255 * (1f - (t - JAR_SHUT_MS) / JAR_OTHER_FADE_MS.toFloat())).toInt().coerceIn(0, 255)
                lift = if (t < JAR_LID_MS) lift else 7f * u
            } else {
                lift = when {
                    t < JAR_LID_MS -> 7f * u
                    t < JAR_SHUT_MS -> 7f * u * (1f - (t - JAR_LID_MS).toFloat() / (JAR_SHUT_MS - JAR_LID_MS))
                    else -> 0f
                }
                // Lit from inside as the fireflies come in, brightest just after the click.
                glow = (t / JAR_LID_MS.toFloat()).coerceIn(0f, 1f) * 0.6f + if (t >= JAR_SHUT_MS) 0.4f else 0f
                if (t in JAR_SHUT_MS until JAR_SHUT_MS + 260) sparks = (t - JAR_SHUT_MS) / 260f
                if (t > JAR_FADE_MS) alpha = (255 * (1f - (t - JAR_FADE_MS).toFloat() / (JAR_TOTAL_MS - JAR_FADE_MS))).toInt().coerceIn(0, 255)
            }
        }
        if (alpha <= 0) continue
        drawJar(c, x, top, cut, resources.getString(if (cut) android.R.string.cut else android.R.string.copy), lift, glow, sparks, alpha)
    }
    // Keeps going while the jars move: they bob while they wait, and the click is quick.
    if (animating && !choosing && jarChosen != 0) postInvalidateOnAnimation()
}

/** One jar with its lid [lift] px up, its glass lit by [glow]. */
private fun KeyboardView.drawJar(c: Canvas, cx: Float, top: Float, cut: Boolean, label: String, lift: Float, glow: Float, sparks: Float, alpha: Int) {
    val u = spritePx
    val left = cx - JAR_W * u / 2f
    val accent = if (cut) CUT_ICON else COPY_ICON
    // Fills with [argb] at [a], faded by the jar's [alpha].
    fun fillColor(argb: Int, a: Int = 255) { pixels.color = ColorUtils.setAlphaComponent(argb, (a * alpha / 255).coerceIn(0, 255)) }
    // Rows [rows] of the jar, [up] px above their place, each run of a kind in the colour [color] sets.
    fun rows(rows: IntRange, up: Float, color: (Char) -> Unit) {
        for (r in rows) {
            val row = JAR[r]
            var col = 0
            while (col < JAR_W) {
                val ch = row[col]
                var end = col + 1
                while (end < JAR_W && row[end] == ch) end++
                if (ch != '.') {
                    color(ch)
                    c.drawRect(left + col * u, top - up + r * u, left + end * u, top - up + (r + 1) * u, pixels)
                }
                col = end
            }
        }
    }
    // The glass: a tint of the jar's colour, deeper at its right and foot, brighter when it is lit from inside, with a pale shine down its left.
    rows(JAR_LID until JAR_ROWS, 0f) { ch ->
        when (ch) {
            '#' -> fillColor(0xFFFFFF, 190)
            'h' -> fillColor(0xFFFFFF, 120)
            's' -> fillColor(ColorUtils.blendARGB(accent, 0xFF000000.toInt(), 0.35f), (80 + 90 * glow).toInt())
            else -> fillColor(accent, (50 + 120 * glow).toInt())
        }
    }
    // The lid: a ribbed metal band lifted [lift] px above the neck while it is open.
    val lidTop = top - lift
    rows(0 until JAR_LID, lift) { ch -> fillColor(if (ch == 'L') LID_SHINE else if (ch == 'M') LID_LIGHT else LID_DARK) }
    // A flash of sparks off the lid at the click.
    if (sparks > 0f) {
        fillColor(0xFFFFFF, (255 * (1f - sparks)).toInt())
        val d = (3 + 6 * sparks) * u
        val mx = cx
        val my = lidTop + u
        c.drawRect(mx - d - u, my, mx - d, my + u, pixels)
        c.drawRect(mx + d, my, mx + d + u, my + u, pixels)
        c.drawRect(mx, my - d, mx + u, my - d + u, pixels)
        c.drawRect(mx - d, my - d * 0.7f, mx - d + u, my - d * 0.7f + u, pixels)
        c.drawRect(mx + d, my - d * 0.7f, mx + d + u, my - d * 0.7f + u, pixels)
    }
    // The label: a paper sticker on the glass, with the name on it and a stripe of the jar's colour along its foot.
    val stickerLeft = left + STICKER_COL * u
    val stickerTop = top + STICKER_ROW * u
    // Its shade on the glass, the paper, its lower edge a little darker, and a corner worn off.
    fillColor(0x000000, 50)
    c.drawRect(stickerLeft + u, stickerTop + u, stickerLeft + (STICKER_W + 1) * u, stickerTop + (STICKER_H + 1) * u, pixels)
    fillColor(TAG_PAPER)
    c.drawRect(stickerLeft, stickerTop, stickerLeft + (STICKER_W - 1) * u, stickerTop + u, pixels)
    c.drawRect(stickerLeft, stickerTop + u, stickerLeft + STICKER_W * u, stickerTop + STICKER_H * u, pixels)
    fillColor(TAG_SHADE)
    c.drawRect(stickerLeft, stickerTop + (STICKER_H - 3) * u, stickerLeft + STICKER_W * u, stickerTop + (STICKER_H - 2) * u, pixels)
    fillColor(accent)
    c.drawRect(stickerLeft, stickerTop + (STICKER_H - 2) * u, stickerLeft + STICKER_W * u, stickerTop + STICKER_H * u, pixels)
    drawText(c, label, cx, stickerTop + (STICKER_H - 2) * u / 2f, dpu(11f), ColorUtils.setAlphaComponent(TAG_INK, alpha), medium)
}

/** The rows of the lid. */
private const val JAR_LID = 4

/** The jar, [JAR_W] sprite pixels wide and [JAR_ROWS] high: '#' the glass's edge, 'g' the glass, 'h' its shine, 's' its shaded side; the lid's metal 'L', 'M', 'D'. */
private val JAR = listOf(
    "......MMLLLLLMMMMMDD......",
    "....MMLLLLLMMMMMMDDDDD....",
    "....MMDLLDLMDMMDMDDDDD....",
    "....MMMMMMMMMDDDDDDDDD....",
    ".....#hggggggggggggs#.....",
    ".....#hggggggggggggs#.....",
    "...#hhgggggggggggggggs#...",
    "..#hhgggggggggggggggggs#..",
    ".#ghhgggggggggggggggggss#.",
    ".#ghhgggggggggggggggggss#.",
    ".#ghhgggggggggggggggggss#.",
    ".#ghhgggggggggggggggggss#.",
    ".#ghhgggggggggggggggggss#.",
    ".#ghhgggggggggggggggggss#.",
    ".#ghhgggggggggggggggggss#.",
    ".#ghhgggggggggggggggggss#.",
    ".#ghhgggggggggggggggggss#.",
    ".#ghhgggggggggggggggggss#.",
    ".#ghhgggggggggggggggggss#.",
    ".#ghhgggggggggggggggggss#.",
    ".#ghhgggggggggggggggggss#.",
    ".#ghhgggggggggggggggggss#.",
    ".#ggggggggggggggggggggss#.",
    ".#ggggggggggggggggggggss#.",
    ".#ghggggggggggggggggggss#.",
    ".#ghgggggggggggggggggsss#.",
    ".#gggggggggggggggggggsss#.",
    ".#gggggggggggggggggggsss#.",
    "..#gggsssssssssssssssss#..",
    "...#ssssssssssssssssss#...",
    "....##################....",
)
