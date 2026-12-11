// The grass under the keys: pixel art in the same pixels as the visiting animals, who walk on it.
package com.brownllama.continuum.keyboard

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.createBitmap
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt

/** The grass under the keys, drawn. */
internal class Grass(private val unit: Float) : Sway {
    /** When the wind is sampled (uptime ms), or -1 for none: the grass stands still. */
    internal var windAt = -1L
    private val src = Rect()
    private val dst = RectF()
    private var image: Bitmap? = null
    private var builtLight = false
    private var builtBackground = 0
    /** No anti-aliasing: hard pixel edges, like the animals. */
    private val paint = Paint()
    private var field = GrassField(0, 0)
    private var colors = IntArray(GrassField.SLOTS)
    private var builtWidth = 0
    private var builtHeight = 0

    /** The size of the bitmap last drawn, for tests (0 × 0 before the first). */
    internal val imageWidth get() = image?.width ?: 0
    internal val imageHeight get() = image?.height ?: 0

    /** Whether any grass in column [col] stands in front of a passing animal (for tests). */
    internal fun inFront(col: Int) = field.hasFront(col)

    /** The tree's colours: the grass's greens, a brown trunk, red apples and the grass's outline. */
    internal fun treePalette(): Tree.Palette = treePal ?: Tree.Palette(
        outline = colors[GrassField.OUTLINE], dark = colors[GrassField.BACK_GREEN], mid = colors[GrassField.MID_GREEN],
        light = colors[GrassField.LIGHT], highlight = colors[GrassField.HIGHLIGHT],
        trunk = 0xFF8A5A33.toInt(), trunkDark = 0xFF5E3B20.toInt(), trunkLight = 0xFFB07A4A.toInt(), apple = 0xFFD6303F.toInt(),
    ).also { treePal = it }
    /** Kept (and dropped when the colours change), so a frame allocates nothing for it. */
    private var treePal: Tree.Palette? = null

    /** The flowers' stems and leaves, in the grass's own greens. */
    internal val stemColor get() = colors[GrassField.MID_GREEN]
    internal val leafColor get() = colors[GrassField.LIGHT]

    /** The flowers' petal and centre colours by kind, for the keyboard the grass was last built for. */
    internal var petals = IntArray(0)
        private set
    internal var centres = IntArray(0)
        private set

    /** Draws the grass [width] × [height] px with its top at [top], in the greens for a [light] or dark [background]. */
    fun draw(c: Canvas, width: Int, top: Float, height: Int, light: Boolean, background: Int) {
        if (width <= 0 || height <= 0) return
        val bmp = imageFor(width, height, light, background)
        if (!blowing) c.drawBitmap(bmp, 0f, top, null) else drawSwaying(c, bmp, top)
    }

    /** How far the wind moves the pixel in [col], [row] (0: the ground), in grass pixels; 0 when still. */
    override fun at(col: Int, row: Int): Int =
        if (windAt < 0) 0 else Wind.lean(col, row, field.columns, field.rows, windAt)

    /** Whether the wind is moving the grass now. */
    private val blowing get() = windAt >= 0 && Wind.blowing(windAt)

    /** The grass with its rows (and each stretch of [Wind.SEGMENT] columns) moved by the wind. */
    private fun drawSwaying(c: Canvas, bmp: Bitmap, top: Float) {
        val w = bmp.width
        val segW = Wind.SEGMENT * unit
        var seg = 0
        while (seg * segW < w) {
            val x0 = seg * segW
            val x1 = min(w.toFloat(), x0 + segW)
            val col = seg * Wind.SEGMENT
            var r = field.rows - 1
            while (r >= 0) {
                val shift = at(col, r)
                var low = r
                while (low > 0 && at(col, low - 1) == shift) low--
                // Rows low..r, measured up from the bottom of the bitmap.
                val yTop = maxOf(0f, bmp.height - (r + 1) * unit)
                val yBottom = bmp.height - low * unit
                var sx0 = x0 - shift * unit
                var sx1 = x1 - shift * unit
                var dx0 = x0
                var dx1 = x1
                if (sx0 < 0f) { dx0 -= sx0; sx0 = 0f }
                if (sx1 > w) { dx1 -= sx1 - w; sx1 = w.toFloat() }
                if (dx1 > dx0 && yBottom > yTop) {
                    src.set(sx0.roundToInt(), yTop.roundToInt(), sx1.roundToInt(), yBottom.roundToInt())
                    dst.set(dx0, top + yTop, dx1, top + yBottom)
                    c.drawBitmap(bmp, src, dst, null)
                }
                r = low - 1
            }
            seg++
        }
    }

    /** Draws again, over an animal whose sprite covers columns [fromCol]..[toCol]. */
    fun drawFront(c: Canvas, top: Float, fromCol: Int, toCol: Int, meadow: Meadow) {
        if (image == null) return
        val bottom = top + builtHeight
        for (col in maxOf(0, fromCol)..minOf(field.columns - 1, toCol)) {
            if (meadow.covers(col)) continue
            if (!blowing) {
                column(c, col, bottom) { field.frontAt(col, it) }
                continue
            }
            // In the wind these tufts lean with the rest of the grass, a pixel at a time.
            for (r in 0 until field.rows) {
                val slot = field.frontAt(col, r)
                if (slot == 0) continue
                paint.color = colors[slot]
                val left = (col + at(col, r)) * unit
                c.drawRect(left, bottom - (r + 1) * unit, min(builtWidth.toFloat(), left + unit), bottom - r * unit, paint)
            }
        }
    }

    /** The grass as a bitmap, painted again only when its size or colours change. */
    private fun imageFor(width: Int, height: Int, light: Boolean, background: Int): Bitmap {
        image?.takeIf {
            it.width == width && it.height == height && builtLight == light && builtBackground == background
        }?.let { return it }
        val rows = ceil(height / unit).toInt()
        val columns = ceil(width / unit).toInt()
        if (field.columns != columns || field.rows != rows) field = GrassField(columns, rows)
        colors = grassColors(light, background)
        treePal = null
        petals = petalColors(light, background)
        centres = centreColors(light, background)
        val bmp = createBitmap(width, height)
        builtWidth = width
        builtHeight = height
        val c = Canvas(bmp)
        for (col in 0 until columns) column(c, col, height.toFloat()) { field.at(col, it) }
        image = bmp
        builtLight = light
        builtBackground = background
        return bmp
    }

    /** Column [col] of pixels on the ground at [bottom], by the slot [slotAt] gives each row (0: none), a rectangle per run. */
    private inline fun column(c: Canvas, col: Int, bottom: Float, slotAt: (Int) -> Int) {
        val left = col * unit
        val right = min(builtWidth.toFloat(), left + unit)
        var r = 0
        while (r < field.rows) {
            val slot = slotAt(r)
            var end = r + 1
            while (end < field.rows && slotAt(end) == slot) end++
            if (slot != 0) {
                paint.color = colors[slot]
                c.drawRect(left, bottom - end * unit, right, bottom - r * unit, paint)
            }
            r = end
        }
    }

    companion object {
        /** The greens by slot: under a dark keyboard pulled a little towards its background, so the grass stays calm. */
        fun grassColors(light: Boolean, background: Int): IntArray =
            GrassField.palette(light).map { if (it == 0) 0 else ColorUtils.blendARGB(it, background, if (light) 0.08f else 0.2f) }
                .toIntArray()

        /** The flowers' petals and centres, by kind (white, yellow, pink, lilac), a little softer under a dark keyboard. */
        fun petalColors(light: Boolean, background: Int): IntArray =
            soften(intArrayOf(0xFFF4F1E8.toInt(), 0xFFF2CB4C.toInt(), 0xFFEE8FB0.toInt(), 0xFFB8A1E6.toInt()), light, background)

        /** The flowers' centre colours, by kind (see [petalColors]). */
        fun centreColors(light: Boolean, background: Int): IntArray =
            soften(intArrayOf(0xFFF2C14E.toInt(), 0xFFA8692E.toInt(), 0xFFF6D75F.toInt(), 0xFFF6D75F.toInt()), light, background)

        /** [colors] blended a little into a dark [background]. */
        private fun soften(colors: IntArray, light: Boolean, background: Int) =
            if (light) colors else colors.map { ColorUtils.blendARGB(it, background, 0.18f) }.toIntArray()
    }
}

