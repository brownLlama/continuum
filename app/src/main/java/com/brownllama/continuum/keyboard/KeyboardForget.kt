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
private const val NIGHT_2 = 0xFF434C5E.toInt()
private const val FROST_0 = 0xFF8FBCBB.toInt()
private const val FROST_3 = 0xFF5E81AC.toInt()
private const val AURORA_GREEN = 0xFFA3BE8C.toInt()
private const val AURORA_PURPLE = 0xFFB48EAD.toInt()
/** The lights' lower edge, where they are brightest: Nord's green, lit up. */
private const val AURORA_EDGE = 0xFFC2E6A6.toInt()
/** The pines against the sky: darker than the night. */
private const val PINES = 0xFF1C2028.toInt()
private const val PINES_FAR = 0xFF2A303C.toInt()

/** The bin, of ribbed metal: '1' where it catches the light to '5' in the shade, '6' round it. Its lid shut, and lifted (with a word over it). */
private val BIN_SHUT = listOf(
    "......................",
    "......................",
    "......................",
    "........666666........",
    ".......62223346.......",
    "....66662666646666....",
    "...6112222333344456...",
    "..611122223333444456..",
    "..633334444444555556..",
    "...6333223335445556...",
    "...6111111113224336...",
    "...6222112224335446...",
    "...6222112224335446...",
    "...6222112224335446...",
    "....62311222434546....",
    "....62311222434546....",
    "....63422333545556....",
    "....61211111323436....",
    "....62311222434546....",
    "....62311222434546....",
    ".....632122243456.....",
    ".....632122243456.....",
    ".....632122243456.....",
    ".....643233354556.....",
    "......6666666666......",
)
private val BIN_OPEN = listOf(
    ".............66.......",
    "...........66226......",
    ".........6611226.66...",
    ".......6611223366346..",
    ".....66112233445666...",
    "...6611223344666......",
    "..61122334456.........",
    "..6334455666..........",
    "..6556666666666666....",
    "...6333223335445556...",
    "...6111111113224336...",
    "...6222112224335446...",
    "...6222112224335446...",
    "...6222112224335446...",
    "....62311222434546....",
    "....62311222434546....",
    "....63422333545556....",
    "....61211111323436....",
    "....62311222434546....",
    "....62311222434546....",
    ".....632122243456.....",
    ".....632122243456.....",
    ".....632122243456.....",
    ".....643233354556.....",
    "......6666666666......",
)
/** The bin in the night's own greys; with a word over it, frost blue. */
private val BIN_COLORS = mapOf(
    '1' to 0xFF93A2BD.toInt(), '2' to 0xFF6F7E99.toInt(), '3' to 0xFF56627A.toInt(), '4' to NIGHT_2, '5' to 0xFF333A49.toInt(), '6' to 0xFF171A21.toInt(),
)
private val BIN_OVER_COLORS = mapOf(
    '1' to 0xFFD3EEF4.toInt(), '2' to 0xFF9BD0DE.toInt(), '3' to 0xFF81A9CB.toInt(), '4' to FROST_3, '5' to 0xFF46648C.toInt(), '6' to 0xFF171F2C.toInt(),
)

/** A suggestion was held ([FORGET_HOLD_MS]). */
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
/** The bin's height on the screen: half way down the keyboard. */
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
        pixels.color = ColorUtils.setAlphaComponent(colors.getValue(ch), alpha)
        c.drawRect(left + col * px, top + r * px, left + (col + 1) * px, top + (r + 1) * px, pixels)
    }
}

/**
 * The northern lights over [w] × [bottom] px: a curtain folding gently across the sky, [shown] (0..1) strong, its rays
 * [wide] sprite pixels each.
 */
internal fun KeyboardView.drawNorthernLights(c: Canvas, w: Float, bottom: Float, now: Long, shown: Float, wide: Int = 1) {
    val u = spritePx
    // A faint green haze on the sky where the lights are.
    val haze = bottom * 0.48f
    fill.shader = LinearGradient(0f, haze - bottom * 0.4f, 0f, haze + bottom * 0.12f,
        intArrayOf(0x00000000, ColorUtils.setAlphaComponent(AURORA_GREEN, (34 * shown).toInt()), 0x00000000), null, Shader.TileMode.CLAMP)
    c.drawRect(0f, haze - bottom * 0.4f, w, haze + bottom * 0.12f, fill)
    fill.shader = null
    val t = now / 1000.0
    val cols = (w / u).toInt() + 1
    val steps = 12
    for (col in 0 until cols step wide) {
        val x = col * u
        val edge = bottom * 0.5f +
            bottom * 0.07f * sin(col * 0.020 + t * 0.08).toFloat() +
            bottom * 0.03f * sin(col * 0.064 - t * 0.05).toFloat()
        // The curtain is stronger in some stretches than others, and each ray has its own light.
        val stretch = 0.5f + 0.5f * sin(col * 0.015 - t * 0.06).toFloat()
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
            pixels.color = ColorUtils.setAlphaComponent(color, alpha.toInt().coerceIn(0, 255))
            c.drawRect(x, y0, x + wide * u, y1, pixels)
        }
    }
}

/** A pine's outline against the sky in the colour set, [h] sprite pixels tall with its foot on row [ground]: boughs under each other, each drooping at its ends. */
private fun KeyboardView.pine(c: Canvas, x: Int, ground: Int, h: Int, k: Int) {
    val u = spritePx
    val tiers = max(3, h / 4)
    for (y in 0 until h) {
        val down = y / h.toFloat() * tiers
        val tier = floor(down)
        // Out along a bough, then in again under it.
        val reach = h * 0.34f * (0.1f + 0.9f * y / h) * (0.45f + 0.55f * (down - tier))
        for (side in intArrayOf(-1, 1)) {
            val long = (reach * (0.8f + 0.35f * GrassField.noise(k * 31 + tier.toInt() * 2 + side, 703))).toInt()
            c.drawRect((if (side < 0) x - long else x + 1) * u, (ground - h + y) * u, (if (side < 0) x + 1 else x + 1 + long) * u, (ground - h + y + 1) * u, pixels)
        }
    }
}

/** While a word is dragged, over the whole keyboard, bar and all, quiet and in Nord's colours. */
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

    // The sky and the forest span the whole screen.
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
        pixels.color = ColorUtils.setAlphaComponent(SNOW_2, ((60 + 60 * GrassField.noise(k, 513)) * shown).toInt())
        c.drawRect(sx, sy, sx + u, sy + u, pixels)
    }
    drawNorthernLights(c, w, bottom, now, shown)
    // The forest: a line of pines along the bottom, dark against the sky.
    val ground = bottom - max(grassHeight.toFloat(), dpu(18f))
    // Two rows of them, the further one paler and lower.
    for (row in 0..1) {
        pixels.color = ColorUtils.setAlphaComponent(if (row == 0) PINES_FAR else PINES, a)
        val foot = if (row == 0) ground - floor(dpu(3f) / u) * u else ground
        c.drawRect(0f, foot, w, bottom, pixels)
        var x0 = -u * 6
        var i = row * 500
        while (x0 < w + u * 6) {
            val h = (dpu(if (row == 0) 16f + 18f * GrassField.noise(i, 701) else 15f + 27f * GrassField.noise(i, 701)) / u).toInt()
            pine(c, floor(x0 / u).toInt(), floor(foot / u).toInt(), h, i)
            x0 += h * u * 0.32f + dpu((if (row == 0) 1f else 5f) + 9f * GrassField.noise(i, 702))
            i++
        }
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
    val y = fromY + (binTop + 9 * u - fromY) * inT
    tmp.set(x - half, y - noteH / 2, x + half, y + noteH / 2)
    fill.color = SNOW_2
    c.drawRoundRect(tmp, dpu(4f), dpu(4f), fill)
    text.textAlign = Paint.Align.CENTER
    drawText(c, word, x, y, size, NIGHT_1, regular)
    // The lights drift slowly: a few frames a second is plenty (every frame while it fades or goes in).
    if (gone != null || shown < 1f) postInvalidateOnAnimation() else postInvalidateDelayed(80)
}
