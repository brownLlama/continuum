// Removing a word from the suggestions: hold it, then drag it into the bin, under the northern lights over a pine forest.
package com.brownllama.continuum.keyboard

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.SystemClock
import androidx.core.graphics.ColorUtils
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

// The Nord palette: polar night, snow storm, frost and aurora.
private const val NIGHT_0 = 0xFF242933.toInt()
private const val NIGHT_1 = 0xFF2E3440.toInt()
private const val NIGHT_3 = 0xFF3B4252.toInt()
private const val SNOW_2 = 0xFFECEFF4.toInt()
private const val FROST_1 = 0xFF88C0D0.toInt()
private const val FROST_2 = 0xFF81A1C1.toInt()
private const val NIGHT_2 = 0xFF434C5E.toInt()
private const val NIGHT_4 = 0xFF4C566A.toInt()
private const val FROST_0 = 0xFF8FBCBB.toInt()
private const val FROST_3 = 0xFF5E81AC.toInt()
private const val AURORA_GREEN = 0xFFA3BE8C.toInt()
private const val AURORA_PURPLE = 0xFFB48EAD.toInt()
/** The lights' lower edge, where they are brightest: Nord's green, lit up. */
private const val AURORA_EDGE = 0xFFC2E6A6.toInt()
/** The pines against the sky: darker than the night. */
private const val PINES = 0xFF1C2028.toInt()

/** The bin, in the animals' pixel art: lid shut, and lid flipped open (with a word over it). Outlined like them. */
private val BIN_BODY = listOf(
    "..glgdglgd..",
    "..glgdglgd..",
    "..glgdglgd..",
    "..glgdglgd..",
    "..glgdglgd..",
    "..glgdglgd..",
    "..dddddddd..",
    "..glgdglgd..",
    "..glgdglgd..",
    "...dddddd...",
)
private val BIN_SHUT = Species.outlined(
    listOf("............", "....dddd....", "..llllllll..", ".dddddddddd.") + BIN_BODY,
)
private val BIN_OPEN = Species.outlined(
    listOf(".......lldd.", ".....lldd...", "...lldd.....", "..dd........") + BIN_BODY,
)
/** The bin in the night's own greys, its ridges catching the light; with a word over it, frost blue. */
private val BIN_COLORS = mapOf(
    'g' to NIGHT_4, 'l' to 0xFF6A7891.toInt(), 'd' to NIGHT_2, '#' to PINES,
)
private val BIN_OVER_COLORS = mapOf(
    'g' to FROST_3, 'l' to FROST_1, 'd' to FROST_2, '#' to PINES,
)

/**
 * A suggestion was held ([FORGET_HOLD_MS]): night falls over the keyboard with the northern lights
 * over a pine forest, a bin stands in its middle, and [word] follows finger [p]. Let go with it over the bin and
 * it is removed for good ([forgetDrop]); anywhere else and nothing happens, so a tap can never
 * remove a word.
 */
internal fun KeyboardView.startForgetDrag(p: Pointer, word: String) {
    forgetWord = word
    forgetPointer = p
    forgetX = p.x
    forgetY = p.y
    forgetAt = SystemClock.uptimeMillis()
    forgetGone = null
    overTrash = false
    keyVibration.tap()
    invalidate()
}

/** The bin's size: one of its pixels is one of the animals'. */
private val KeyboardView.binW get() = BIN_SHUT[0].length * spritePx
private val KeyboardView.binH get() = BIN_SHUT.size * spritePx

/** The bin's middle, where a dragged word goes in: the middle of the keyboard, bar to bottom. */
internal fun KeyboardView.trashX() = kbWidth / 2f
internal fun KeyboardView.trashY() = grassBottom / 2f

/** Where the dragged word is (on its paper, above the finger, so the finger doesn't hide it). */
private fun KeyboardView.noteY(fingerY: Float) = fingerY - dpu(FORGET_LIFT_DP)

/** Where a finger puts the dragged word right over the bin. */
internal fun KeyboardView.binFingerY() = trashY() + dpu(FORGET_LIFT_DP)

/** The dragging finger moved: the word follows; a tick as it comes over the bin. */
internal fun KeyboardView.forgetMove(x: Float, y: Float) {
    forgetX = x
    forgetY = y
    val over = hypot(x - trashX(), noteY(y) - trashY()) <= dpu(BIN_REACH_DP)
    if (over && !overTrash) keyVibration.tap()
    overTrash = over
    invalidate()
}

/** The dragging finger lifted: over the bin, the word goes (and goes in, with the lid clapping shut); anywhere else, it stays. */
internal fun KeyboardView.forgetDrop() {
    val word = forgetWord
    val drop = overTrash
    endForgetDrag()
    if (word != null && drop) {
        // The bar may have changed under the drag: remove the word where it is now.
        val slot = suggestions.indexOf(word)
        if (slot >= 0) {
            keyVibration.tap()
            forgetGone = word
            forgetGoneAt = SystemClock.uptimeMillis()
            listener.onForgetSuggestion(slot)
        }
    }
    invalidate()
    accessibility.changed()
}

/** No word is being dragged any more (dropped, or the keyboard changed under it). */
internal fun KeyboardView.endForgetDrag() {
    if (forgetWord == null && forgetPointer == null) return
    forgetWord = null
    forgetPointer = null
    overTrash = false
    invalidate()
}

/** One of [art]'s pixels at a time ([px] each, in [colors]), its top left at ([left], [top]). */
private fun KeyboardView.drawArt(c: Canvas, art: List<String>, colors: Map<Char, Int>, left: Float, top: Float, px: Float, alpha: Int) {
    for ((r, row) in art.withIndex()) for ((col, ch) in row.withIndex()) {
        if (ch == '.') continue
        fill.color = ColorUtils.setAlphaComponent(colors.getValue(ch), alpha)
        c.drawRect(left + col * px, top + r * px, left + (col + 1) * px, top + (r + 1) * px, fill)
    }
}

/**
 * While a word is dragged, over the whole keyboard, bar and all, quiet and in Nord's colours: the
 * night sky with a few stars, one soft band of northern lights drifting slowly across it, a pine
 * forest dark along the bottom, and the bin in the middle (lid open and frost blue with the word
 * over it). The word rides on a scrap of paper above the finger. Dropped in, the paper shrinks into
 * the bin, the lid shuts, and the night lifts.
 */
internal fun KeyboardView.drawForgetDrag(c: Canvas) {
    val now = SystemClock.uptimeMillis()
    val dragging = forgetWord
    val gone = forgetGone?.takeIf { now - forgetGoneAt < FORGET_GONE_MS }
    if (dragging == null && gone == null) {
        forgetGone = null
        return
    }
    val goneT = if (gone != null) (now - forgetGoneAt) / FORGET_GONE_MS.toFloat() else 0f
    // In as the hold is felt; out once the word is in.
    val shown = progress(forgetAt, FADE_MS) * (1f - ((goneT - 0.55f) / 0.45f).coerceIn(0f, 1f))
    val a = (255 * shown).toInt()
    val w = width.toFloat()
    val bottom = grassBottom
    val u = spritePx

    // The sky and the forest span the whole screen, a one-handed keyboard's garden too (drawn from
    // the screen's left edge; the bin and the word, below, keep to the keyboard).
    c.translate(-kbLeft, 0f)
    // The night sky, over everything: bar, keys and grass.
    fill.shader = LinearGradient(0f, 0f, 0f, bottom, NIGHT_0, NIGHT_3, Shader.TileMode.CLAMP)
    fill.alpha = (250 * shown).toInt()
    c.drawRect(0f, 0f, w, bottom, fill)
    fill.shader = null
    // A few still stars.
    for (k in 0 until 12) {
        val sx = floor(GrassField.noise(k, 511) * w / u) * u
        val sy = floor(GrassField.noise(k, 512) * bottom * 0.5f / u) * u
        fill.color = ColorUtils.setAlphaComponent(SNOW_2, ((60 + 60 * GrassField.noise(k, 513)) * shown).toInt())
        c.drawRect(sx, sy, sx + u, sy + u, fill)
    }
    // A faint green haze on the sky where the lights are.
    val haze = bottom * 0.48f
    fill.shader = LinearGradient(0f, haze - bottom * 0.4f, 0f, haze + bottom * 0.12f,
        intArrayOf(0x00000000, ColorUtils.setAlphaComponent(AURORA_GREEN, (34 * shown).toInt()), 0x00000000), null, Shader.TileMode.CLAMP)
    c.drawRect(0f, haze - bottom * 0.4f, w, haze + bottom * 0.12f, fill)
    fill.shader = null
    // The northern lights: a curtain folding gently across the sky. Its lower edge is bright green;
    // thin rays rise from it, fading up through frost into a faint violet; the rays brighten and dim slowly.
    val t = now / 1000.0
    val cols = (w / u).toInt() + 1
    val steps = 12
    for (col in 0 until cols) {
        val x = col * u
        val edge = bottom * 0.5f +
            bottom * 0.07f * sin(col * 0.028 + t * 0.08).toFloat() +
            bottom * 0.03f * sin(col * 0.09 - t * 0.05).toFloat()
        // The curtain is stronger in some stretches than others, and each ray has its own light.
        val stretch = 0.5f + 0.5f * sin(col * 0.021 - t * 0.06).toFloat()
        val ray = 0.5f + 0.5f * sin(col * 1.37 + 3 * sin(col * 0.29).toFloat() + t * 0.25).toFloat()
        val strength = stretch * (0.45f + 0.55f * ray)
        if (strength < 0.06f) continue
        val tall = bottom * (0.18f + 0.16f * ray) * (0.6f + 0.4f * stretch)
        for (step in 0 until steps) {
            val k = step / steps.toFloat()
            val y0 = floor((edge - tall * (k + 1f / steps)) / u) * u
            val y1 = floor((edge - tall * k) / u) * u
            if (y1 <= y0) continue
            val color = when {
                step == 0 -> AURORA_EDGE
                k < 0.45f -> AURORA_GREEN
                k < 0.75f -> FROST_0
                else -> AURORA_PURPLE
            }
            // Brightest at the edge, fading as the ray rises.
            val alpha = strength * (if (step == 0) 150f else 95f * (1f - k) * (1f - k)) * shown
            fill.color = ColorUtils.setAlphaComponent(color, alpha.toInt().coerceIn(0, 255))
            c.drawRect(x, y0, x + u, y1, fill)
        }
    }
    // The forest: a line of pines along the bottom, dark against the sky.
    val ground = bottom - max(grassHeight.toFloat(), dpu(18f))
    fill.color = ColorUtils.setAlphaComponent(PINES, a)
    c.drawRect(0f, ground, w, bottom, fill)
    var x0 = -u * 4
    var i = 0
    while (x0 < w + u * 4) {
        val h = floor(dpu(16f + 26f * GrassField.noise(i, 701)) / u) * u
        val halfW = floor(h * 0.32f / u) * u
        // Tiers: wider towards the bottom of each, a pixel at a time.
        var y = 0f
        while (y < h) {
            val k = y / h
            val span = floor(halfW * k / u) * u
            c.drawRect(floor(x0 / u) * u - span, ground - h + y, floor(x0 / u) * u + span + u, ground - h + y + u, fill)
            y += u
        }
        x0 += halfW * 1.3f + dpu(4f + 10f * GrassField.noise(i, 702))
        i++
    }
    c.translate(kbLeft, 0f)

    // The bin in the middle: lid open, frost blue, with a word over it.
    val over = dragging != null && overTrash
    val open = over || (gone != null && goneT < 0.3f)
    val binLeft = floor((trashX() - binW / 2) / u) * u
    val binTop = floor((trashY() - binH / 2) / u) * u
    drawArt(c, if (open) BIN_OPEN else BIN_SHUT, if (over) BIN_OVER_COLORS else BIN_COLORS, binLeft, binTop, u, a)

    // The word on its scrap of paper: above the finger, or going into the bin.
    val word = dragging ?: gone ?: return
    val inT = if (gone != null) (goneT / 0.3f).coerceIn(0f, 1f) else 0f
    if (inT >= 1f) return postInvalidateOnAnimation()
    val size = barH * 0.36f * (1f - inT * 0.8f)
    text.typeface = regular
    text.textSize = size
    val half = text.measureText(word) / 2 + dpu(10f) * (1f - inT * 0.8f)
    val noteH = size * 1.9f
    val fromX = forgetX.coerceIn(half + dpu(4f), kbWidth - half - dpu(4f))
    val fromY = noteY(forgetY).coerceIn(noteH / 2 + dpu(2f), bottom - noteH / 2)
    val x = fromX + (trashX() - fromX) * inT
    val y = fromY + (binTop + 4 * u - fromY) * inT
    tmp.set(x - half, y - noteH / 2, x + half, y + noteH / 2)
    fill.color = SNOW_2
    c.drawRoundRect(tmp, dpu(4f), dpu(4f), fill)
    text.textAlign = Paint.Align.CENTER
    drawText(c, word, x, y, size, NIGHT_1, regular)
    // The lights drift slowly: a few frames a second is plenty (every frame while it fades or goes in).
    if (gone != null || shown < 1f) postInvalidateOnAnimation() else postInvalidateDelayed(80)
}
