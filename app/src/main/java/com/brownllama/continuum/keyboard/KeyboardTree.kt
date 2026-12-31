// The tree and the cursor mode night drawn round it.
package com.brownllama.continuum.keyboard

import android.graphics.Canvas
import android.os.SystemClock
import androidx.core.graphics.ColorUtils
import kotlin.math.roundToInt

/** Where the tree stands: at the right of the grass. */
internal fun KeyboardView.fitTree(grassH: Int = grassHeight) {
    val base = treeBase()
    if (grassH <= 0 || base < grassTop + 2 * spritePx) return tree.fit(0f, 0f, 0f, 0f, 0)
    val rows = (dpu(TREE_HEIGHT_DP) / spritePx).roundToInt()
    tree.fit(width.toFloat(), base, barH + dpu(4f), dpu(TREE_RIGHT_GAP_DP), rows)
    // A one-handed keyboard keeps its tree, at its own right edge (sliding along with it); its empty side is all forest.
    if (!tree.present) return
    val right = kbLeft + kbWidth
    if (right < width - 0.5f) tree.fit(right, base, barH + dpu(4f), dpu(TREE_RIGHT_GAP_DP), rows)
}

/** The bottom of the tree, and of the part of the grass a finger can pick it up from (keyboard coordinates). */
internal fun KeyboardView.treeBase() = grassBottom - systemBottom - dpu(GESTURE_BAR_MARGIN_DP)

/** The tree, over the keys and before the animals. */
internal fun KeyboardView.drawTree(c: Canvas) {
    if (!tree.present || panel.big || gifSearching) return
    val next = tree.draw(c, SystemClock.uptimeMillis(), grass.treePalette())
    // At night the tree stands before the dimmed grass, lighting it.
    if (!cursorMode) drawFoot(c, tree.homeLeft + tree.width * 0.3f, tree.homeLeft + tree.width * 0.7f)
    if (next >= 0) postInvalidateOnAnimation()
}

/** Blades of the grass before the foot of what stands in it from [left] to [right] (px): it grows there, it isn't pasted on. */
internal fun KeyboardView.drawFoot(c: Canvas, left: Float, right: Float, tall: Int = 6) {
    val u = spritePx
    if (grassHeight > 0) grass.drawFoot(c, grassBottom, (left / u).toInt(), (right / u).toInt(), kotlin.math.floor((grassBottom - treeBase()) / u).toInt(), tall)
}

/** The cursor mode is night. */
internal fun KeyboardView.drawCursorMode(c: Canvas) {
    if (!cursorMode || panel.big || gifSearching) return
    val now = SystemClock.uptimeMillis()
    // One veil over everything, down to the bottom of the screen, so there is no line where the grass starts.
    fill.color = ColorUtils.setAlphaComponent(NIGHT, CURSOR_VEIL_ALPHA)
    c.drawRect(0f, 0f, width.toFloat(), grassBottom, fill)
    if (scenery.has(Effect.NORTHERN_LIGHTS)) drawNorthernLights(c, width.toFloat(), grassBottom, now, 0.8f, wide = 2)
    // Stars over the keys, in fixed places, a few twinkling.
    val u = spritePx
    for (k in 0 until STARS) {
        val sx = kotlin.math.floor(GrassField.noise(k, 301) * width / u) * u
        val sy = kotlin.math.floor(GrassField.noise(k, 302) * keyboardHeight * 0.92f / u) * u
        val bright = (k * 7 + now / 650) % 4L == 0L
        pixels.color = ColorUtils.setAlphaComponent(0xFFFFFF, if (bright) 220 else 90)
        c.drawRect(sx, sy, sx + u, sy + u, pixels)
    }
    // The tree is the lamp: a warm haze round its apples.
    val lampX = if (tree.present) tree.homeLeft + tree.width / 2f else width * 0.8f
    val lampTop = if (tree.present) tree.homeTop + tree.height * 0.35f else keyboardHeight
    nightLight.fit(lampX, treeBase(), lampTop, width.toFloat(), dpu(NIGHT_HAZE_REACH_DP))
    c.drawRect(0f, 0f, width.toFloat(), grassBottom, nightLight.halo)
    val glowTop = keyboardHeight - dpu(NIGHT_GLOW_RISE_DP)
    val save = c.saveLayer(0f, glowTop, width.toFloat(), grassBottom, nightLight.layer)
    drawGrass(c)
    drawAnimal(c)
    drawGrassFront(c)
    c.drawRect(0f, glowTop, width.toFloat(), grassBottom, nightLight.tint)
    c.drawRect(0f, glowTop, width.toFloat(), grassBottom, nightLight.mask)
    c.restoreToCount(save)
    // The tree itself, glowing with its apples, above all that; then the fireflies.
    drawTree(c)
    val down = pointers.values.any { it.area == Area.CURSOR }
    drawJars(c)
    fireflies.step(now, down, cursorFingerX, cursorFingerY)
    fireflies.draw(c, pixels, now)
    // A frame at a time while it lasts (a few seconds at most); with the system's animations off, only as fingers move.
    if (animating) postInvalidateDelayed(FIREFLY_FRAME_MS)
}
