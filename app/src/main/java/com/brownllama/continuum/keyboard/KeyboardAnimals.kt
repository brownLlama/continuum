// Animal visits: when one starts and ends, where it walks, and drawing it.
package com.brownllama.continuum.keyboard

import android.graphics.Canvas
import android.os.SystemClock
import android.view.View
import com.brownllama.continuum.keyboard.KeyboardView.Panel
import kotlin.math.max
import com.brownllama.continuum.prediction.Mode

/** When the next animal visit is due (uptime ms; 0: the first time the keyboard opens). */
internal var nextAnimalAt = 0L

/** Checks for a visit after a pause in typing of [ANIMAL_IDLE_MS] (or after [delay]). */
internal fun KeyboardView.scheduleAnimal(delay: Long = ANIMAL_IDLE_MS) {
    timer.removeCallbacks(animalCheck)
    if (guests.isNotEmpty() && isAttachedToWindow && windowVisibility == View.VISIBLE) timer.postDelayed(animalCheck, delay)
}

/** Ends a visit at once (the keyboard changed under it); [cancel] also drops the next check. */
internal fun KeyboardView.endAnimal(cancel: Boolean = false) {
    if (cancel) timer.removeCallbacks(animalCheck)
    if (animal.visiting) {
        animal.end()
        invalidate()
    }
}

/** Starts a visit if one is due ([nextAnimalAt]) and the letters are showing in a pause in typing. */
internal fun KeyboardView.maybeStartAnimal() {
    if (guests.isEmpty() || !animating || animal.visiting) return
    val now = SystemClock.uptimeMillis()
    // "Every time" and this opening's visit is over: nothing to wait for until the keyboard opens again.
    if (nextAnimalAt == Long.MAX_VALUE) return
    if (now < nextAnimalAt) return scheduleAnimal(max(ANIMAL_IDLE_MS, nextAnimalAt - now))
    val idle = pointers.isEmpty() && zoom == null && !gifSearching && panel == Panel.LETTERS &&
        now - lastTouchAt >= ANIMAL_IDLE_MS && listener.animalMayVisit()
    if (!idle) return scheduleAnimal()
    // On the grass under the keys, eating its flowers (without grass, along a row of keys).
    val ground = if (grassHeight > 0) animalFeetRows() else 0
    val visitor = seasonVisitor() ?: guests.random()
    when (val drive = seasonDrive(visitor)) {
        null -> animal.start(visitor, width.toFloat(), animalFeet(), now, ground)
        else -> animal.start(visitor, width.toFloat(), animalFeet(), now, ground, drive)
    }
    // "Every time": the next one comes when the keyboard opens again.
    nextAnimalAt = animalFrequency.gapMs?.let { now + randomBetween(it) } ?: Long.MAX_VALUE
    invalidate()
}

/** A random time in [range]. */
internal fun KeyboardView.randomBetween(range: LongRange) = range.first + kotlin.random.Random.nextLong(range.last - range.first)

/** Draws the visiting animal and asks for its next frame (or the next visit once it has gone). */
internal fun KeyboardView.drawAnimal(c: Canvas) {
    if (!animal.visiting) return
    // Where the grass is thick, below its longest blades.
    animal.grassTop = grassBottom - grassHeight * 0.75f
    val next = animal.draw(c, width.toFloat(), SystemClock.uptimeMillis())
    leavePrints()
    // Redraw only when it next moves a pixel or changes frame, not every display frame.
    if (next >= 0) postInvalidateDelayed(next) else scheduleAnimal()
}

/** How many sprite pixels above the bottom of the grass the animals walk, so there is grass under their feet. */
internal const val ANIMAL_FEET_ROWS = 4

/** How many sprite pixels above the ground of the grass the animals' feet are. */
internal fun KeyboardView.animalFeetRows(): Int {
    val h = grassHeight
    return if (h >= 2 * ANIMAL_FEET_ROWS * spritePx) ANIMAL_FEET_ROWS else (h / spritePx / 2).toInt()
}

/** Where a visiting animal's feet are (keyboard coordinates). */
internal fun KeyboardView.animalFeet(): Float {
    if (grassHeight > 0) return grassBottom - animalFeetRows() * spritePx
    return if (mode == Mode.MINI) {
        letterRect.bottom - dp(4f)
    } else {
        barH + fullRowH * (1 + kotlin.random.Random.nextInt(4)) - dp(3f)
    }
}
