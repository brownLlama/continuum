// One-handed: the keyboard moved to a side, by lifting the lawn under it and dragging it there.
package com.brownllama.continuum.keyboard

import com.brownllama.continuum.keyboard.KeyboardView.Dock
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Dropped this close to the middle of the screen (a fraction of its width, measured at the keyboard's
 * centre), a lifted keyboard goes back to full width rather than to a side.
 */
internal const val LAWN_MIDDLE = 0.08f

/**
 * A hold on the grass under the keys (where the keys end, below the letters' and keys' own rows)
 * lifts the lawn rather than holding a key: not over the emoji, GIF or clipboard panels, nor in the
 * cursor mode (whose trackpad the grass is), nor without grass.
 */
internal fun KeyboardView.canLiftLawn(p: Pointer): Boolean =
    grassHeight > 0 && p.downY >= grassTop && !cursorMode && !panel.big && !gifSearching && !p.area.scene &&
        p.key?.kind != Kind.SUGGESTION

/**
 * Lifts the lawn: the keyboard shrinks to its one-handed width round the finger (which keeps hold
 * of the same spot of it) and from now on follows the finger sideways ([moveLawn]) until it is let
 * go ([dropLawn]). The hold's own action (a zoom, a key's popup) doesn't happen.
 */
internal fun KeyboardView.liftLawn(p: Pointer) {
    p.consumed = true
    p.longPressed = true
    zoom = null
    slide = 1f // a slide still going ends where it is: the finger has it now
    glows.clear()
    val screenX = p.x + kbLeft
    val along = (p.x / kbWidth).coerceIn(0f, 1f)
    val w = (width * dockPercent / 100f).roundToInt().toFloat()
    lawnGrip = along * w
    lawnPointer = p
    lawnLeft = (screenX - lawnGrip).coerceIn(0f, width - w)
    keyVibration.tap()
    relayout()
}

/** The lifted keyboard follows the finger, now at [screenX], within the screen. */
internal fun KeyboardView.moveLawn(screenX: Float) {
    val left = (screenX - lawnGrip).coerceIn(0f, width - kbWidth).roundToInt().toFloat()
    if (left == lawnLeft) return
    lawnLeft = left
    invalidate()
}

/**
 * Lets the lawn down: on the side its centre is nearer to, or back at full width when dropped
 * round the middle ([LAWN_MIDDLE]); remembered for next time.
 */
internal fun KeyboardView.dropLawn() {
    lawnPointer?.let { pointers.remove(it.id) }
    val centre = lawnLeft + kbWidth / 2
    val off = centre - width / 2f
    val to = when {
        abs(off) < width * LAWN_MIDDLE -> Dock.NONE
        off < 0 -> Dock.LEFT
        else -> Dock.RIGHT
    }
    // It settles from where it was let go.
    startDockSlide()
    lawnPointer = null
    lawnLeft = -1f
    keyVibration.tap()
    if (to == dock) relayout() else setDockFromView(to)
}

/** Shift's menu goes round: full width → right → left → full width. */
internal fun KeyboardView.nextDock(): Dock = when (dock) {
    Dock.NONE -> Dock.RIGHT
    Dock.RIGHT -> Dock.LEFT
    Dock.LEFT -> Dock.NONE
}
