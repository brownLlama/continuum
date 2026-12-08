// One-handed: the sapling and mushroom that dock the keyboard, and the forest beside it.
package com.brownllama.continuum.keyboard

import android.graphics.Canvas
import android.graphics.RectF
import android.os.SystemClock
import com.brownllama.continuum.keyboard.KeyboardView.Dock
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max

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

/** The forest beside a docked keyboard. */
internal fun KeyboardView.drawForest(c: Canvas) {
    val sliding = slide < 1f
    val side = if (dock != Dock.NONE) dock else if (sliding) dockFrom else return
    val area = forestRect
    if (!forestArea(side, area)) return
    val alpha = when {
        !sliding -> 1f
        dock == Dock.NONE -> 1f - slideEased
        else -> slideEased
    }
    if (alpha <= 0f) return
    val save = c.save()
    c.clipOutRect(kbLeft, area.top, kbLeft + kbWidth, area.bottom)
    if (alpha < 1f) c.saveLayerAlpha(area, (255 * alpha).toInt())
    val live = animating && isShown && !powerSave
    val next = forest.draw(c, area, spritePx, side == Dock.LEFT, theme.background, SystemClock.uptimeMillis(), live)
    c.restoreToCount(save)
    if (next >= 0) postInvalidateDelayed(max(16L, next))
}

/** Draws the sapling and the mushroom (full width only). */
internal fun KeyboardView.drawMarkers(c: Canvas) {
    fitMarkers()
    val now = SystemClock.uptimeMillis()
    var moving = false
    for (m in listOf(sapling, mushroom)) moving = m.draw(c, fill, spritePx, now) || moving
    if (moving) postInvalidateOnAnimation()
}

/** How far around a marker a touch still counts as on it. */
internal const val MARKER_SLACK_DP = 12f
/** How long the eyes stay shut after a tap in the forest. */
internal const val FOREST_SHY_MS = 2_500L
