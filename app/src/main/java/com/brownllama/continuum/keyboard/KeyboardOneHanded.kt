// One-handed: the sapling and mushroom that dock the keyboard, and the forest beside it.
package com.brownllama.continuum.keyboard

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import androidx.core.graphics.ColorUtils
import com.brownllama.continuum.keyboard.KeyboardView.Dock
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** The sapling and the mushroom stand on the grass above Android's gesture bar, like the tree, at full width only. */
internal fun KeyboardView.fitMarkers() {
    val u = spritePx
    val base = treeBase()
    val shown = dock == Dock.NONE && slide >= 1f && grassHeight > 0 && !panel.big && !gifSearching &&
        base >= grassTop + 2 * u
    for (m in listOf(sapling, mushroom)) {
        m.present = shown
        if (!shown) continue
        m.top = floor((base - m.rows * u) / u) * u
    }
    if (!shown) return
    val gap = dpu(TREE_RIGHT_GAP_DP)
    sapling.left = ceil(gap / u) * u
    // Just left of the tree, clear of its touch area; at the right edge without a tree.
    val right = if (tree.present) tree.homeLeft - dpu(TREE_SLACK_DP) - 2 * dpu(MARKER_SLACK_DP) else width - gap
    mushroom.left = floor((right - mushroom.cols * u) / u) * u
}

/** The marker under (x, y) (screen coordinates), or null. */
internal fun KeyboardView.markerAt(x: Float, y: Float): Marker? {
    val slack = dpu(MARKER_SLACK_DP)
    return listOf(sapling, mushroom).firstOrNull { it.hit(x, y, spritePx, slack, grassTop, grassBottom) }
}

/** A tap on a marker: a double tap moves the keyboard to its side; a single one nudges it. */
internal fun KeyboardView.markerTapped(p: Pointer) {
    val now = SystemClock.uptimeMillis()
    if (p.moved || now - p.downAt > TAP_MAX_MS) return
    val m = if (p.area == Area.SAPLING) sapling else mushroom
    if (lastMarkerTapped === m && now - lastMarkerTapAt <= DOUBLE_TAP_MS) {
        lastMarkerTapped = null
        setDockFromView(m.to)
    } else {
        lastMarkerTapped = m
        lastMarkerTapAt = now
        m.nudge(now)
        invalidate()
    }
}

/** A tap in the forest: a double tap brings the keyboard back to full width; a single one makes the eyes shy. */
internal fun KeyboardView.forestTapped(p: Pointer) {
    val now = SystemClock.uptimeMillis()
    if (p.moved || now - p.downAt > TAP_MAX_MS) return
    if (lastForestTapAt != 0L && now - lastForestTapAt <= DOUBLE_TAP_MS) {
        lastForestTapAt = 0L
        setDockFromView(Dock.NONE)
    } else {
        lastForestTapAt = now
        forest.shyUntil = now + FOREST_SHY_MS
        invalidate()
    }
}

/** The forest beside a keyboard docked to [side]. */
internal fun KeyboardView.forestArea(side: Dock, out: RectF): Boolean {
    val w = width.toFloat()
    when (side) {
        Dock.NONE -> return false
        Dock.LEFT -> out.set(dockedWidth, 0f, w, grassTop)
        Dock.RIGHT -> out.set(0f, 0f, w - dockedWidth, grassTop)
    }
    return !out.isEmpty
}

/** How far the forest goes on below the keys, behind the grass, so its ground is the grass's: where the grass is thick. */
private fun KeyboardView.forestGround() = grassHeight * 0.55f

/** The forest beside a docked keyboard; or only what of it is [behindGrass], to be drawn before the grass. */
internal fun KeyboardView.drawForest(c: Canvas, behindGrass: Boolean = false) {
    val sliding = slide < 1f
    val side = if (dock != Dock.NONE) dock else if (sliding) dockFrom else return
    val area = forestRect
    if (!forestArea(side, area)) return
    val now = SystemClock.uptimeMillis()
    // It comes out of the fog, which lifts long after the keyboard is in its place; it goes by sinking into the ground.
    val haze = forestHaze(now)
    val sunk = if (dock == Dock.NONE) (slide / SINK_SHARE).let { it * it } else 0f
    if (sunk >= 1f) return
    val ground = forestGround()
    val bottom = area.bottom + if (behindGrass) ground else 0f
    val save = c.save()
    c.clipOutRect(kbLeft, area.top, kbLeft + kbWidth, bottom)
    val live = animating && isShown && !powerSave
    val next = forest.draw(c, area, ground, spritePx, side == Dock.LEFT, theme.background, now, live, haze, sunk, behindGrass)
    if (sliding) {
        // While the keyboard moves, what is beside it fades into its edge instead of ending in a line.
        val soft = dpu(EDGE_FADE_DP)
        val from = if (side == Dock.LEFT) kbLeft + kbWidth else kbLeft
        val to = if (side == Dock.LEFT) from + soft else from - soft
        fill.shader = LinearGradient(from, 0f, to, 0f, theme.background, ColorUtils.setAlphaComponent(theme.background, 0), Shader.TileMode.CLAMP)
        fill.alpha = (255 * (1f - duskShare())).toInt()
        c.drawRect(min(from, to), area.top, max(from, to), bottom, fill)
        if (sunk > 0f) {
            // Nor does the night over the sinking trees: it thins out upwards.
            val top = area.top + area.height() * sunk
            val deep = area.height() * 0.45f
            fill.shader = LinearGradient(0f, top, 0f, top + deep, theme.background, ColorUtils.setAlphaComponent(theme.background, 0), Shader.TileMode.CLAMP)
            fill.alpha = (255 * min(1f, sunk * 12f)).toInt()
            c.drawRect(area.left, area.top, area.right, min(bottom, top + deep), fill)
        }
        fill.alpha = 255
        fill.shader = null
    }
    c.restoreToCount(save)
    if (behindGrass) return drawDusk(c, behindGrass = true)
    if (next >= 0) postInvalidateDelayed(max(if (haze != null && !sliding) FOG_FRAME_MS else 16L, next))
}

/** The fog the forest is in at [now], if it is still coming out of it. */
private fun KeyboardView.forestHaze(now: Long) =
    if (dock != Dock.NONE && slideAt != 0L && now - slideAt < FOG_MS) Haze.appearing(now - slideAt) else null

/** The dusk over the keyboard's edge beside the forest ([Forest.drawDusk]), after the keys: the two are one picture. */
internal fun KeyboardView.drawDusk(c: Canvas, behindGrass: Boolean = false) {
    val side = if (dock != Dock.NONE) dock else if (slide < 1f) dockFrom else return
    if (!forestArea(side, forestRect)) return
    // At the keys' edge, wherever they are by now, or the forest's if they went past it.
    val edge = if (side == Dock.LEFT) max(forestRect.left, kbLeft + kbWidth) else min(forestRect.right, kbLeft)
    forest.drawDusk(
        c, forestRect, forestGround(), spritePx, side == Dock.LEFT, theme.background, edge, duskShare(), forestHaze(SystemClock.uptimeMillis()), behindGrass,
    )
}

/** How much of the dusk there is while the keyboard slides: gone as it sets off, back once it stands beside the forest. */
private fun KeyboardView.duskShare() = when {
    slide >= 1f -> 1f
    dock == Dock.NONE -> (1f - slide * 6f).coerceAtLeast(0f)
    else -> (slide * 6f - 5f).coerceAtLeast(0f)
}

/** Draws the sapling and the mushroom (full width only). */
internal fun KeyboardView.drawMarkers(c: Canvas) {
    fitMarkers()
    val now = SystemClock.uptimeMillis()
    var moving = false
    for (m in listOf(sapling, mushroom)) {
        moving = m.draw(c, pixels, spritePx, now) || moving
        if (m.present) drawFoot(c, m.left + m.cols * spritePx * 0.25f, m.left + m.cols * spritePx * 0.75f, tall = 3)
    }
    if (moving) postInvalidateOnAnimation()
}

/** How far around a marker a touch still counts as on it. */
internal const val MARKER_SLACK_DP = 12f
/** How long the eyes stay shut after a tap in the forest. */
internal const val FOREST_SHY_MS = 2_500L
/** The trees are down after this much of the keyboard's way back. */
private const val SINK_SHARE = 0.8f
/** How far beside a moving keyboard the forest fades into it. */
private const val EDGE_FADE_DP = 44f
/** The fog drifts slowly: once the keyboard stands still it is drawn no oftener than this. */
private const val FOG_FRAME_MS = 32L
