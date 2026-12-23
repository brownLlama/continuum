// The grass under the keys in the view: its size, drawing it and the wind.
package com.brownllama.continuum.keyboard

import android.graphics.Canvas
import android.os.SystemClock
import kotlin.math.ceil
import kotlin.math.roundToInt

/** The bottom of the grass, in keyboard coordinates: the bottom of the view (from Android 15, of the screen). */
internal val KeyboardView.grassBottom: Float get() = height - overlayH - gifHeaderH

/** The top of the grass, in keyboard coordinates: the bottom of the keys. */
internal val KeyboardView.grassTop: Float get() = keyboardHeight

/** How tall the grass is, in px: from the bottom of the screen up to the keys. */
internal val KeyboardView.grassHeight: Int
    get() = if (bottomSpaceDp <= 0f) 0 else (grassBottom - grassTop).roundToInt().coerceAtLeast(0)

/** The grass under the keys and its flowers. */
internal fun KeyboardView.drawGrass(c: Canvas) {
    val h = grassHeight
    fitGround(h)
    if (h <= 0) return
    // The wind blows only while the keyboard is showing and animations are on; the system's battery saver stops it too.
    val now = SystemClock.uptimeMillis()
    val able = animating && isShown && !powerSave
    windRests = able && Wind.rests(now, lastTouchAt)
    val wind = able && !windRests
    grass.windAt = if (wind) now else -1L
    grass.draw(c, width, grassBottom - h, h, theme.isLight, theme.background)
    meadow.draw(c, fill, spritePx, grassBottom, grass.petals, grass.centres, grass.stemColor, grass.leafColor, if (wind) grass else null, now, grass::drift)
    if (able && meadow.growing(now)) scheduleWind(Scenery.FRAME_MS) else if (wind) scheduleWind(Wind.nextIn(now))
}

/** Sizes what stands on the grass (the tree, the meadow's flowers) to it. */
internal fun KeyboardView.fitGround(h: Int = grassHeight) {
    fitTree(h)
    if (h > 0) meadow.fit(ceil(width / spritePx).toInt(), ceil(h / spritePx).toInt(), animalFeetRows())
}

/** The keyboard is in use (it opened, or a finger landed): the wind blows on if it had died down. */
internal fun KeyboardView.wakeWind() {
    lastTouchAt = SystemClock.uptimeMillis()
    if (windRests) grassLayer.invalidate()
    wakeSeason()
}

/** Redraws the grass layer after [delay] ms. */
private fun KeyboardView.scheduleWind(delay: Long) {
    timer.removeCallbacks(windTick)
    timer.postDelayed(windTick, delay)
}

/** The tufts that stand in front of a visiting animal, drawn again over it (after it), so it walks through them. */
internal fun KeyboardView.drawGrassFront(c: Canvas) {
    val h = grassHeight
    if (h <= 0 || !animal.visiting || animal.inCar) return
    val from = animal.gridLeft
    grass.drawFront(c, grassBottom - h, from, from + Species.W - 1, meadow)
}
