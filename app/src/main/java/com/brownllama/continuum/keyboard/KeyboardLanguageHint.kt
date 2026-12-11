// The language hint: a pill over the bar that slides from one language to the other.
package com.brownllama.continuum.keyboard

import android.graphics.Canvas
import android.os.SystemClock
import androidx.core.graphics.ColorUtils
import com.brownllama.continuum.prediction.Language
import kotlin.math.abs

/** The label's colour: the accent while the hint shows, else the quiet one. */
internal fun KeyboardView.languageLabelColor() = if (languageHintShowing) theme.accent else theme.dim

/** The short hint after a language switch, until [LANG_HINT_MS] is over. */
internal fun KeyboardView.drawLanguageHint(c: Canvas) {
    val to = langTo ?: return
    val from = langFrom ?: to
    val elapsed = SystemClock.uptimeMillis() - langHintAt
    if (elapsed >= LANG_HINT_MS) {
        langTo = null
        return
    }
    val t = theme
    val moving = animating
    val grow = if (moving) (elapsed / LANG_IN_MS.toFloat()).coerceIn(0f, 1f) else 1f
    val fadeOut = if (moving) ((elapsed - (LANG_HINT_MS - LANG_OUT_MS)) / LANG_OUT_MS.toFloat()).coerceIn(0f, 1f) else 0f
    val slide = if (moving) ((elapsed - LANG_SLIDE_DELAY_MS) / LANG_SLIDE_MS.toFloat()).coerceIn(0f, 1f) else 1f
    val easedSlide = 1f - (1f - slide) * (1f - slide)
    val alpha = (grow * (1f - fadeOut)).coerceIn(0f, 1f)
    val langs = Language.entries
    val chipW = dpu(46f)
    val chipH = dpu(28f)
    val pad = dpu(4f)
    val nameSize = chipH * 0.5f
    text.typeface = regular
    text.textSize = nameSize
    val nameW = text.measureText(to.label)
    val gap = dpu(12f)
    val w = pad * 2 + chipW * langs.size + gap + nameW + gap
    val h = chipH + pad * 2
    val cx = kbWidth / 2f
    val cy = barH / 2f
    val left = cx - w / 2
    val top = cy - h / 2
    val save = c.saveLayerAlpha(left - dpu(8f), top - dpu(8f), left + w + dpu(8f), top + h + dpu(8f), (255 * alpha).toInt())
    // Grows in from a little smaller, easing out, round its centre.
    val scale = 0.86f + 0.14f * (1f - (1f - grow) * (1f - grow))
    c.scale(scale, scale, cx, cy)
    tmp.set(left, top, left + w, top + h)
    shadowOn()
    fill.color = t.zoom
    c.drawRoundRect(tmp, h / 2, h / 2, fill)
    shadowOff()
    // The highlight slides from the old language's chip to the new one's.
    val at = langs.indexOf(from) + (langs.indexOf(to) - langs.indexOf(from)) * easedSlide
    tmp.set(left + pad + at * chipW, top + pad, left + pad + (at + 1) * chipW, top + pad + chipH)
    fill.color = t.accent
    c.drawRoundRect(tmp, chipH / 2, chipH / 2, fill)
    for ((i, l) in langs.withIndex()) {
        val near = (1f - abs(i - at)).coerceIn(0f, 1f)
        drawText(c, l.code.uppercase(), left + pad + (i + 0.5f) * chipW, top + h / 2, chipH * 0.46f,
            ColorUtils.blendARGB(t.text, t.onAccent, near), regular)
    }
    drawText(c, to.label, left + pad + chipW * langs.size + gap + nameW / 2, top + h / 2, nameSize, t.text, regular)
    c.restoreToCount(save)
    // Keeps redrawing while it moves; with animations off, once more when it is over.
    if (moving) postInvalidateOnAnimation() else postInvalidateDelayed(LANG_HINT_MS - elapsed + 16)
}
