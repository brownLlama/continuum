// Sprites for one-handed mode: the sapling and mushroom markers, and the dark forest.
package com.brownllama.continuum.keyboard

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.createBitmap
import com.brownllama.continuum.keyboard.KeyboardView.Dock
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/** A little thing standing in the grass at one end. */
internal class Marker(sprite: Sprite, val to: Dock) {
    var present = false
    var left = 0f
    var top = 0f
    /** Snow lies on it (see [Scenery]). */
    var snow = false
    private var nudgeAt = -NUDGE_MS
    private var sproutAt = -SPROUT_MS

    private val art = sprite.rows
    val cols = art[0].length
    val rows = art.size

    /** Its colours, bare and with snow on it, row by row; 0 for none. */
    private val bare = art.map { row -> IntArray(row.length) { SeasonSprites.INK[row[it]] ?: 0 } }
    private val snowy = bare.mapIndexed { r, row -> IntArray(row.size) { c -> if (row[c] == 0) 0 else snowOn(r, c) ?: row[c] } }

    /** The snow in column [col], [row], if some lies there: on the top edges, two pixels deep, and on the pine's boughs where they are lit. */
    private fun snowOn(row: Int, col: Int): Int? {
        // Whether nothing of it is [up] rows above.
        fun open(up: Int) = row - up < 0 || art[row - up][col] == '.'
        if (row >= rows - 3) return null
        return when {
            open(1) || open(2) -> SNOW
            art[row][col] == 'g' && GrassField.noise(row * 31 + col, 53) < 0.6f -> if (art[row - 1][col] == 'g') SNOW_SHADE else SNOW
            open(3) && to == Dock.RIGHT -> SNOW_SHADE
            else -> null
        }
    }

    /** A single tap: the sapling sways, the mushroom hops, to show it heard. */
    fun nudge(now: Long) {
        nudgeAt = now
    }

    /** It comes up out of the grass. */
    fun sprout(now: Long) {
        sproutAt = now
    }

    /** Draws it; true while it still moves (after a [nudge] or [sprout]). */
    fun draw(c: Canvas, fill: Paint, u: Float, now: Long): Boolean {
        if (!present) return false
        val t = now - nudgeAt
        val moving = t in 0 until NUDGE_MS
        val wave = if (moving) sin(2 * Math.PI * t / (NUDGE_MS / 2.0)).toFloat() else 0f
        val sway = if (to == Dock.LEFT) floor(wave * 2.2f) * u else 0f
        val hop = if (to == Dock.RIGHT && moving) -floor(kotlin.math.abs(wave) * 3f) * u else 0f
        val up = now - sproutAt
        val sprouting = up in 0 until SPROUT_MS
        val tall = if (sprouting) springy(up / SPROUT_MS.toFloat(), 2.2f).coerceAtLeast(0f) else 1f
        val foot = (top + rows * u).roundToInt().toFloat()
        for ((r, line) in (if (snow) snowy else bare).withIndex()) {
            // The sapling sways from its foot: the higher the row, the further it leans.
            val lean = if (sway != 0f) floor(sway / u * (rows - r) / rows) * u else 0f
            val y = foot - (rows - r) * u * tall + hop
            var col = 0
            while (col < cols) {
                val color = line[col]
                var end = col + 1
                while (end < cols && line[end] == color) end++
                if (color != 0) {
                    fill.color = color
                    c.drawRect(left + col * u + lean, y, left + end * u + lean, y + u * tall, fill)
                }
                col = end
            }
        }
        return moving || sprouting
    }

    /** Whether (x, y) is on it: within its width. */
    fun hit(x: Float, y: Float, u: Float, slack: Float, from: Float, to: Float): Boolean =
        present && y >= from && y <= to && x >= left - slack && x <= left + cols * u + slack

    companion object {
        const val NUDGE_MS = 450L
        const val SPROUT_MS = 420L
        private const val SNOW = 0xFFF4F8FF.toInt()

        private const val SNOW_SHADE = 0xFFC3D3EA.toInt()

        /** A young pine: the way to the left. */
        fun sapling() = Marker(SeasonSprites.PINE, Dock.LEFT)

        /** A red mushroom with white spots: the way to the right. */
        fun mushroom() = Marker(SeasonSprites.TOADSTOOL, Dock.RIGHT)
    }
}

/** The dark forest, drawn once into a bitmap at the sprite grid's size. */
internal class Forest {
    private var image: Bitmap? = null
    /** The dusk that falls over the keyboard's edge next to it, [DUSK_COLS] wide. */
    private var dusk: Bitmap? = null
    private var duskColors = IntArray(0)
    /** [duskColors] as the fog lets them through; and whether [dusk] shows those. */
    private var duskInFog = IntArray(0)
    private var duskFogged = false
    private val fog = Fog()
    private var fogColor = 0
    private var builtCols = 0
    private var builtRows = 0
    private var builtHidden = 0
    private var builtBackground = 0
    private var builtOnLeft = false
    private val src = Rect()
    private val dst = RectF()
    private val pixels = pixelPaint()
    private val fill = pixelPaint()

    /** A pair of eyes: its left eye's grid column and row, and when it shows (see [drawEyes]). */
    private class Eyes(val col: Int, val row: Int, val period: Long, val offset: Long, val shown: Long)

    private val eyes = ArrayList<Eyes>()

    /** A tap in the forest: the eyes shut until then. */
    var shyUntil = 0L

    /** Which forest grows: a new one each time it appears. */
    private var seed = 0

    /** A different forest next time it is drawn. */
    fun reseed() {
        seed = kotlin.random.Random.nextInt(1, 100_000)
        builtCols = 0
    }

    /** [GrassField.noise] for this forest's [seed]. */
    private fun n(k: Int, salt: Int) = GrassField.noise(k + seed * 7919, salt)

    /**
     * Draws the forest over [area], in screen coordinates; in the fog if there is a [haze], or [sunk] (0..1) into the ground.
     * It goes on [ground] px below that, behind the grass, which is drawn on its own, before the grass ([behindGrass]).
     * Returns ms to the next frame, or -1.
     */
    fun draw(
        c: Canvas, area: RectF, ground: Float, u: Float, keyboardOnLeft: Boolean, background: Int, now: Long, live: Boolean,
        haze: Haze? = null, sunk: Float = 0f, behindGrass: Boolean = false,
    ): Long {
        val img = fit(area, ground, u, keyboardOnLeft, background) ?: return -1
        val cols = img.width
        val rows = img.height
        src.set(0, 0, cols, rows)
        // From the keyboard's edge, so its first column meets the keyboard exactly.
        val left = if (keyboardOnLeft) area.left else area.right - cols * u
        dst.set(left, area.top, left + cols * u, area.top + rows * u)
        c.save()
        clip(c, area.left, area.right, area, ground, behindGrass)
        pixels.alpha = if (haze == null) 255 else (255 * haze.trees).toInt()
        if (sunk > 0f) {
            // The trees go down behind the grass, their eyes shut, the sky fading as they go.
            pixels.alpha = (255 * (1f - sunk)).toInt()
            val down = floor(rows * sunk) * u
            // The sky goes on above them.
            src.set(0, 0, cols, 1)
            dst.set(left, area.top, left + cols * u, area.top + down)
            c.drawBitmap(img, src, dst, pixels)
            src.set(0, 0, cols, rows)
            dst.set(left, area.top + down, left + cols * u, area.top + down + rows * u)
            c.drawBitmap(img, src, dst, pixels)
            c.restore()
            return 0L
        }
        c.drawBitmap(img, src, dst, pixels)
        var next = if (behindGrass) -1L else if (haze == null || haze.trees >= 1f) drawEyes(c, left, area.top, u, now, live) else 0L
        if (haze != null) {
            fog.draw(c, left, area.top, u, cols, rows, keyboardOnLeft, fogColor, background, now, haze, DUSK_COLS, behindGrass)
            next = 0L
        }
        c.restore()
        return next
    }

    /**
     * Draws the dusk over the keyboard's edge at [edge], beside the forest in [area] (see [draw], which comes first), [strong] (0..1):
     * the forest's own colours begin there. In the fog ([haze]) it shows only as far as the forest next to it does.
     */
    fun drawDusk(
        c: Canvas, area: RectF, ground: Float, u: Float, keyboardOnLeft: Boolean, background: Int, edge: Float, strong: Float,
        haze: Haze? = null, behindGrass: Boolean = false,
    ) {
        val shown = strong * (haze?.trees ?: 1f)
        if (shown <= 0f || fit(area, ground, u, keyboardOnLeft, background) == null) return
        val img = dusk ?: return
        if (haze != null && fog.through.size == duskColors.size) {
            for (i in duskColors.indices) {
                val col = i % DUSK_COLS
                val clear = fog.through[i - col + if (keyboardOnLeft) DUSK_COLS - 1 - col else col]
                duskInFog[i] = ColorUtils.setAlphaComponent(duskColors[i], ((duskColors[i] ushr 24) * clear).toInt())
            }
            img.setPixels(duskInFog, 0, DUSK_COLS, 0, 0, DUSK_COLS, img.height)
            duskFogged = true
        } else if (duskFogged) {
            img.setPixels(duskColors, 0, DUSK_COLS, 0, 0, DUSK_COLS, img.height)
            duskFogged = false
        }
        val wide = DUSK_COLS * u
        val left = if (keyboardOnLeft) edge - wide else edge
        src.set(0, 0, img.width, img.height)
        dst.set(left, area.top, left + wide, area.top + img.height * u)
        c.save()
        clip(c, left, left + wide, area, ground, behindGrass)
        pixels.alpha = (255 * shown).toInt()
        c.drawBitmap(img, src, dst, pixels)
        c.restore()
    }

    /** Keeps the drawing to [left]..[right] beside the keys, or to the strip [behindGrass]. */
    private fun clip(c: Canvas, left: Float, right: Float, area: RectF, ground: Float, behindGrass: Boolean) {
        if (behindGrass) c.clipRect(left, area.bottom, right, area.bottom + ground) else c.clipRect(left, area.top, right, area.bottom)
    }

    /** The forest's picture for [area] and [ground], painted again only when something about it changed; null without room for one. */
    private fun fit(area: RectF, ground: Float, u: Float, keyboardOnLeft: Boolean, background: Int): Bitmap? {
        if (area.width() <= 0f || area.height() <= 0f) return null
        val cols = ceil(area.width() / u).toInt()
        val rows = ceil((area.height() + ground) / u).toInt()
        val hidden = floor(ground / u).toInt()
        return image?.takeIf {
            cols == builtCols && rows == builtRows && hidden == builtHidden && background == builtBackground && keyboardOnLeft == builtOnLeft
        } ?: build(cols, rows, hidden, background, keyboardOnLeft)
    }

    /** The eyes that are open now: red, with a faint glow round each; shut for a blink now and then. */
    private fun drawEyes(c: Canvas, left: Float, top: Float, u: Float, now: Long, live: Boolean): Long {
        var next = Long.MAX_VALUE
        val shy = live && now < shyUntil
        if (shy) next = shyUntil - now
        for (e in eyes) {
            var open = true
            if (live) {
                val t = (now + e.offset) % e.period
                val blinkFrom = e.shown * 45 / 100
                val blinkTo = blinkFrom + BLINK_MS
                open = t < e.shown && (t < blinkFrom || t >= blinkTo)
                val changes = longArrayOf(blinkFrom, blinkTo, e.shown, e.period)
                next = min(next, changes.first { it > t } - t)
            }
            if (!open || shy) continue
            val x = left + e.col * u
            val y = top + e.row * u
            // [w] × [h] pixels from ([dx], [dy]).
            fun glow(dx: Int, dy: Int, w: Int, h: Int, argb: Int) {
                fill.color = argb
                c.drawRect(x + dx * u, y + dy * u, x + (dx + w) * u, y + (dy + h) * u, fill)
            }
            glow(-2, -1, EYES_WIDE + 4, 4, ColorUtils.setAlphaComponent(EYE_RED, 26))
            glow(-1, -2, EYES_WIDE + 2, 6, ColorUtils.setAlphaComponent(EYE_RED, 26))
            // Slanting towards each other, brightest at their lower, inner ends.
            glow(0, 0, 2, 1, EYE_RED)
            glow(3, 0, 2, 1, EYE_RED)
            glow(1, 1, 1, 1, EYE_LIT)
            glow(3, 1, 1, 1, EYE_LIT)
        }
        return if (!live || next == Long.MAX_VALUE) -1 else next
    }

    /** The painting being built: its pixels, size, and which side the keyboard is on. */
    private class Canvas2(val cols: Int, val rows: Int, val onLeft: Boolean) {
        val px = IntArray(cols * rows)
        /** Pixels the near trees cover (where no eyes can be). */
        val near = BooleanArray(cols * rows)

        /** How far [col] is from the keyboard, 0 at its edge to 1 at the screen's. */
        fun depth(col: Int) = (if (onLeft) col else cols - 1 - col) / max(1, cols - 1).toFloat()

        /** Lays [color] over pixel [i] with opacity [a]. */
        fun blend(i: Int, color: Int, a: Float) {
            if (a > 0f) px[i] = ColorUtils.blendARGB(px[i], color, a.coerceAtMost(1f))
        }

        /** Colours [col], [row], if it is in the picture; [near]: no eyes there. */
        fun put(col: Int, row: Int, color: Int, near: Boolean) {
            if (col !in 0 until cols || row !in 0 until rows) return
            px[row * cols + col] = color
            if (near) this.near[row * cols + col] = true
        }

        /** What rounds every other pixel up and the rest down, so two shades meet in a checked edge, not a line. */
        fun dither(col: Int, row: Int) = if ((col + row) % 2 == 0) 0.25f else -0.25f
    }

    /** Paints the forest, [cols] × [rows] pixels, the last [hidden] behind the grass, beside a keyboard on the left ([onLeft]) or the right. */
    private fun build(cols: Int, rows: Int, hidden: Int, background: Int, onLeft: Boolean): Bitmap {
        image?.recycle()
        dusk?.recycle()
        val pal = Palette(background)
        fogColor = pal.fog
        val p = Canvas2(cols, rows, onLeft)
        sky(p, pal)
        // Far to near: a hazy row, mist, a nearer one, thinner mist, tall trees close by, and ferns.
        row(p, 0, Needles(pal.far, pal.farRim, pal.farShade), 0.24f, 0.36f, 0.24f, 0.34f, step = 5f, ground = 0.52f)
        mist(p, pal.mist, 0.50f, 0.12f, 0.50f, 1)
        row(p, 1, Needles(pal.mid, pal.midRim, pal.midShade), 0.32f, 0.46f, 0.34f, 0.46f, step = 9f, ground = 0.72f)
        mist(p, pal.mist, 0.70f, 0.10f, 0.42f, 2)
        tall(p, pal)
        ferns(p, pal, rows - hidden / 2)
        mist(p, pal.mist, 0.95f, 0.09f, 0.34f, 3)
        dusk = meltIn(p, background, pal.mist)
        val bmp = createBitmap(cols, rows)
        bmp.setPixels(p.px, 0, cols, 0, 0, cols, rows)
        builtCols = cols
        builtRows = rows
        builtHidden = hidden
        builtBackground = background
        builtOnLeft = onLeft
        image = bmp
        placeEyes(p)
        return bmp
    }

    /** The sky in bands, lighter towards the trees, their edges dithered; stars, and a full moon in its halo. */
    private fun sky(p: Canvas2, pal: Palette) {
        val cols = p.cols
        val rows = p.rows
        val bands = IntArray(SKY_BANDS + 1) { ColorUtils.blendARGB(pal.skyTop, pal.skyLow, it / SKY_BANDS.toFloat()) }
        for (r in 0 until rows) for (col in 0 until cols) {
            val t = min(1f, r / (rows * 0.62f)) * SKY_BANDS + p.dither(col, r)
            p.px[r * cols + col] = bands[t.roundToInt().coerceIn(0, SKY_BANDS)]
        }
        for (k in 0 until cols / 4) {
            val col = (n(k, 901) * cols).toInt()
            val r = (n(k, 902) * rows * 0.34f).toInt()
            p.blend(r * cols + col, pal.star, if (n(k, 903) < 0.3f) 0.9f else 0.35f)
        }
        val mx = cols * if (p.onLeft) 0.66f else 0.34f
        val my = rows * 0.14f
        val size = min(MOON, cols * 0.2f)
        for (r in 0 until min(rows, (my + size * 4).toInt())) for (col in 0 until cols) {
            val dx = col + 0.5f - mx
            val dy = r + 0.5f - my
            val d = hypot(dx, dy)
            val i = r * cols + col
            when {
                d < size -> {
                    val dark = MOON_SPOTS.any { hypot(dx - it[0] * size, dy - it[1] * size) < it[2] * size }
                    p.px[i] = if (dx * 0.5f + dy * 0.8f < size * 0.26f) { if (dark) pal.moonShade else pal.moon } else if (dark) pal.moonDark else pal.moonShade
                }
                d < size * 1.5f -> p.blend(i, pal.moonlight, 0.30f)
                d < size * 2.3f -> p.blend(i, pal.moonlight, 0.17f)
                d < size * 3.4f -> p.blend(i, pal.moonlight, 0.08f)
            }
        }
    }

    /** The colours of a pine: its [body], the moonlit ends of its boughs, and their undersides. */
    private class Needles(val body: Int, val rim: Int, val shade: Int)

    /** One pine, [h] tall from row [top] on, its lowest boughs reaching [half] to each side; [near] keeps the eyes off it. */
    private fun pine(p: Canvas2, x: Int, top: Int, h: Int, half: Float, colors: Needles, near: Boolean) {
        val key = x * 3 + top
        val big = h > 30
        // Its stem, then bough under bough, drooping, each a little longer or shorter than the one above.
        for (y in top until top + h) {
            p.put(x, y, colors.body, near)
            p.put(if (big) x + 1 else x, y, colors.shade, near)
        }
        var y = top + 2f
        var b = 0
        while (y < top + h) {
            val t = (y - top) / h
            for (side in intArrayOf(-1, 1)) {
                val long = half * (0.12f + 0.88f * t.pow(0.85f)) * (0.72f + 0.42f * n(key * 5 + b * 2 + (side + 1) / 2, 941))
                val thick = 1.4f + 2.4f * t * if (h < 34) 1f else 1.35f
                for (q in 0..long.toInt()) {
                    val out = q / max(1f, long)
                    val at = (y + out * out * long * 0.30f).toInt()
                    val deep = max(1, (thick * (1 - out * 0.75f)).roundToInt())
                    for (k in 0 until deep) {
                        val lit = k == 0 && (if (side < 0) out > 0.35f else out > 0.75f && n(key + q + b * 7, 942) < 0.35f)
                        val color = if (lit) colors.rim else if (k == deep - 1 && deep > 1) colors.shade else colors.body
                        p.put(x + side * q + (if (side > 0 && big) 1 else 0), at + k, color, near)
                    }
                }
            }
            y += (if (h < 34) 2.4f else 3.2f) * (0.8f + 0.5f * n(key + b, 943))
            b++
        }
    }

    /**
     * A row of pines, [step] columns apart: their tops between [y0] and [y1] of the height and [h0] to [h1] of it tall,
     * standing in a dark that fills everything from [ground] down. Lower and sparser near the keyboard.
     */
    private fun row(p: Canvas2, salt: Int, colors: Needles, y0: Float, y1: Float, h0: Float, h1: Float, step: Float, ground: Float) {
        val rows = p.rows
        var x = -4f
        var k = 0
        while (x < p.cols + 4) {
            val edge = (1 - p.depth(x.toInt().coerceIn(0, p.cols - 1)) / EDGE).coerceAtLeast(0f)
            if (n(k, 965 + salt) >= edge * 0.7f) {
                val h = (rows * (h0 + (h1 - h0) * n(k, 930 + salt))).toInt()
                val top = (rows * (y0 + (y1 - y0) * n(k, 931 + salt)) + edge * edge * rows * 0.22f).toInt()
                pine(p, x.toInt(), top, h, h * 0.20f * (0.85f + 0.3f * n(k, 932 + salt)), colors, near = false)
            }
            x += step * (0.6f + 0.8f * n(k, 933 + salt))
            k++
        }
        for (r in 0 until rows) for (col in 0 until p.cols) if (r > rows * ground + 3 * sin(col * 0.21f + salt)) p.px[r * p.cols + col] = colors.body
    }

    /** The tall trees close by: bare trunks, the moon on their left edge, with a dead branch here and there, under dark crowns. */
    private fun tall(p: Canvas2, pal: Palette) {
        val rows = p.rows
        var x = 6f
        var k = 0
        while (x < p.cols) {
            val edge = (1 - p.depth(x.toInt()) / 0.45f).coerceAtLeast(0f)
            if (n(k, 966) > edge * 0.8f) {
                val wide = 2 + (n(k, 950) * 2.4f).toInt()
                val top = (rows * (0.30f + 0.12f * n(k, 951))).toInt()
                for (y in top until rows) {
                    val bend = sin((y - top) / (rows - top).toFloat() * 3 + k) * 0.9f
                    val root = if (y > rows - 3) 1.8f else if (y > rows - 7) 0.8f else 0f
                    val from = floor(x + bend - root).toInt()
                    for (q in from until ceil(x + bend + wide + root).toInt()) {
                        p.put(q, y, if (q == from) pal.bark else if (n(q * 13 + y / 4, 952) < 0.25f) pal.trunkShade else pal.trunk, true)
                    }
                }
                var y = top + 10 + (n(k, 953) * 6).toInt()
                var b = k * 9
                while (y < rows * 0.8f) {
                    val side = if (n(b, 954) < 0.5f) -1 else 1
                    for (i in 0 until 3 + (n(b, 955) * 5).toInt()) {
                        p.put((x + (if (side > 0) wide else -1) + side * i).toInt(), y - (i * 0.55f).toInt(), if (side < 0) pal.nearRim else pal.trunk, true)
                    }
                    y += 9 + (n(b, 956) * 10).toInt()
                    b++
                }
                val h = (rows * (0.34f + 0.14f * n(k, 958))).toInt()
                // Its crown, over the top of the trunk.
                val crown = top - (rows * (0.13f + 0.09f * n(k, 959))).toInt()
                pine(p, (x + wide / 2f - 0.5f).toInt(), crown, h, h * 0.27f, Needles(pal.near, pal.nearRim, pal.nearShade), near = true)
            }
            x += 17 + n(k, 957) * 13
            k++
        }
    }

    /** Ferns arching out of the dark at the trees' feet, on row [foot]. */
    private fun ferns(p: Canvas2, pal: Palette, foot: Int) {
        for (col in 0 until p.cols) for (y in foot - 3 - (2 * GrassField.wave(col + seed % 997, 7f, 958)).toInt() until p.rows) p.put(col, y, pal.nearShade, true)
        var x = 0
        while (x < p.cols + 4) {
            val h = 5 + n(x, 959) * 7
            for (a in FRONDS) for (i in 0 until (h * 1.3f).toInt()) {
                val t = i / (h * 1.3f)
                val col = (x + sin(a) * i).toInt()
                val y = (foot - 2 - kotlin.math.cos(a) * i * (1 - 0.55f * t)).toInt()
                p.put(col, y, if (a < 0 && t > 0.3f) pal.bark else pal.near, true)
                // Leaflets under each frond.
                if (i % 2 == 1) p.put(col, y + 1, pal.trunk, true)
            }
            x += 8 + (n(x, 960) * 7).toInt()
        }
    }

    /** A bank of mist across the forest at height fraction [at], [thick] of the height to each side: in steps, their edges dithered. */
    private fun mist(p: Canvas2, color: Int, at: Float, thick: Float, strength: Float, band: Int) {
        val rows = p.rows
        val half = max(1f, thick * rows)
        val lie = band + seed % 997 // each forest's mist lies differently
        for (col in 0 until p.cols) {
            val centre = at * rows + sin(col * 0.09f + lie) * half * 0.5f
            // Patchy along its length, and thinning out towards the keyboard, where it drifts off.
            val out = ((p.depth(col) - 0.06f) / 0.35f).coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
            val patch = strength * out * (0.6f + 0.4f * sin(col * 0.05f + lie * 3))
            for (r in max(0, (centre - half).toInt())..min(rows - 1, (centre + half).toInt())) {
                val d = (r - centre) / half
                val steps = (patch * (1 - d * d) * MIST_STEPS + p.dither(col, r)).roundToInt()
                p.blend(r * p.cols + col, color, steps / MIST_STEPS)
            }
        }
    }

    /**
     * Makes the keyboard and the forest one picture. The keyboard's [background] darkens to the haze the trees stand in, slowly,
     * from [DUSK_COLS] inside the keyboard to [DUSK] of the way through the forest; and out of that haze the trees come, bit by
     * bit, whole only at [CLEAR]. Returns the part over the keyboard.
     */
    private fun meltIn(p: Canvas2, background: Int, mist: Int): Bitmap {
        val haze = hazes(p, mist)
        val over = IntArray(DUSK_COLS * p.rows)
        // From a light keyboard it is further down into the night, so it takes longer.
        val light = ColorUtils.calculateLuminance(background).toFloat()
        val long = DUSK_COLS + (DUSK + 0.3f * light) * p.cols
        val clear = (CLEAR + 0.2f * light) * p.cols
        for (r in 0 until p.rows) {
            // Never quite the same from row to row, but only gently, or it would look like an edge again.
            val sway = 1f + 0.07f * sin(r * 0.05f + seed % 997) + 0.08f * (GrassField.wave(r, 16f, 981) - 0.5f)
            // Grainy, so that its columns don't show as stripes.
            fun dark(col: Int) = ease((col + 2f * GrassField.noise(r * 1000 + col, 982) - 1f) / (long * sway))
            for (col in 0 until DUSK_COLS) {
                val i = r * DUSK_COLS + if (p.onLeft) col else DUSK_COLS - 1 - col
                over[i] = ColorUtils.setAlphaComponent(haze[r], (255 * dark(col)).roundToInt())
            }
            for (col in 0 until p.cols) {
                val i = r * p.cols + if (p.onLeft) col else p.cols - 1 - col
                val air = ColorUtils.blendARGB(background, haze[r], dark(DUSK_COLS + col))
                p.px[i] = ColorUtils.blendARGB(air, p.px[i], ease(col / (clear * sway)))
            }
        }
        duskColors = over
        duskInFog = IntArray(over.size)
        duskFogged = false
        return createBitmap(DUSK_COLS, p.rows).also { it.setPixels(over, 0, DUSK_COLS, 0, 0, DUSK_COLS, p.rows) }
    }

    /** The colour of the air between the trees, row by row: what the forest looks like there from afar, with a little [mist]. */
    private fun hazes(p: Canvas2, mist: Int): IntArray {
        val sums = Array(p.rows) { r ->
            val sum = FloatArray(4)
            for (col in 0 until p.cols) {
                val color = p.px[r * p.cols + col]
                // Not the moon and the stars.
                if (ColorUtils.calculateLuminance(color) > 0.08) continue
                for (k in 0..2) sum[k] += ((color shr (16 - 8 * k)) and 255).toFloat()
                sum[3]++
            }
            sum
        }
        return IntArray(p.rows) { r ->
            val sum = FloatArray(4)
            for (near in max(0, r - BLUR)..min(p.rows - 1, r + BLUR)) for (k in 0..3) sum[k] += sums[near][k]
            fun part(k: Int) = (sum[k] / max(1f, sum[3])).toInt()
            ColorUtils.blendARGB(android.graphics.Color.rgb(part(0), part(1), part(2)), mist, 0.12f)
        }
    }

    /** [t] in 0..1, soft at both ends. */
    private fun ease(t: Float) = t.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }

    /** Pairs of eyes in the dark between the near trees' trunks, each with its own times. */
    private fun placeEyes(p: Canvas2) {
        eyes.clear()
        val cols = p.cols
        val rows = p.rows
        val want = max(2, cols / 34)
        var k = 0
        while (eyes.size < want && k < 900) {
            val col = (n(k, 970) * (cols - EYES_WIDE - 1)).toInt()
            val row = (rows * (0.60f + 0.24f * n(k, 971))).toInt().coerceAtMost(rows - 4)
            k++
            if (col < 2 || row < 2) continue
            if (p.depth(col) < EYES_FROM || p.depth(col + EYES_WIDE - 1) < EYES_FROM || p.depth(col) > 0.94f || p.depth(col + EYES_WIDE - 1) > 0.94f) continue
            if ((-1..EYES_WIDE).any { dx -> (0..1).any { p.near[(row + it) * cols + (col + dx).coerceIn(0, cols - 1)] } }) continue
            if (eyes.any { kotlin.math.abs(it.col - col) < 10 && kotlin.math.abs(it.row - row) < 7 }) continue
            val period = 7_000L + (n(k, 972) * 7_000).toLong()
            val shown = 2_500L + (n(k, 973) * 2_500).toLong()
            eyes += Eyes(col, row, period, (n(k, 974) * period).toLong(), shown)
        }
    }

    companion object {
        private const val BLINK_MS = 160L
        /** The eyes: how far across a pair is, and their two reds. */
        private const val EYES_WIDE = 5
        private const val EYE_RED = 0xFFFF4A3A.toInt()
        private const val EYE_LIT = 0xFFFFAA78.toInt()
        private const val SKY_BANDS = 7
        private const val MIST_STEPS = 8f
        /** The moon's size (sprite pixels) and its darker patches: where from its middle and how big, in its size. */
        private const val MOON = 6.2f
        private val MOON_SPOTS = listOf(floatArrayOf(-0.32f, -0.22f, 0.24f), floatArrayOf(0.32f, 0.26f, 0.20f), floatArrayOf(-0.10f, 0.45f, 0.16f))
        /** How far each frond of a fern leans. */
        private val FRONDS = floatArrayOf(-1.15f, -0.75f, -0.35f, 0.3f, 0.7f, 1.1f)
        /** How far from the keyboard (a fraction of the forest's width) the trees grow lower and sparser. */
        private const val EDGE = 0.6f
        /** How far over the keyboard the dusk begins (sprite pixels), and how far into the forest (of its width) it is night, and the trees are clear. */
        private const val DUSK_COLS = 26
        private const val DUSK = 0.55f
        private const val CLEAR = 0.7f
        /** How far from the keyboard the eyes are, at least. */
        private const val EYES_FROM = 0.4f
        /** Over how many rows up and down the haze's colour is evened out. */
        private const val BLUR = 9

        /** [a] turned [t] of the way towards [b], round the colour wheel the short way (degrees). */
        private fun mixHue(a: Float, b: Float, t: Float): Float {
            val d = ((b - a + 540f) % 360f) - 180f
            return (a + d * t + 360f) % 360f
        }
    }

    /** The forest's colours, from the keyboard's [background]. */
    private class Palette(background: Int) {
        private val hsl = FloatArray(3).also { ColorUtils.colorToHSL(background, it) }
        private val hue = mixHue(hsl[0], 162f, if (hsl[1] < 0.08f) 0.6f else 0.35f)
        private val sat = (hsl[1] * 0.8f + 0.12f).coerceIn(0.14f, 0.36f)
        /** The colour of lightness [l] in the forest's hue and saturation. */
        private fun c(l: Float, h: Float = hue, s: Float = sat) = ColorUtils.HSLToColor(floatArrayOf(h, s, l))
        val skyTop = c(0.065f, hsl[0])
        val skyLow = c(0.21f, hsl[0], sat * 0.9f)
        val star = c(0.8f, hsl[0], 0.2f)
        val moon = c(0.9f, 48f, 0.35f)
        val moonShade = c(0.8f, 48f, 0.35f)
        val moonDark = c(0.7f, 48f, 0.35f)
        val moonlight = c(0.75f, 48f, 0.3f)
        val mist = c(0.44f, hsl[0], sat * 0.5f)
        val fog = c(0.5f, hsl[0], sat * 0.35f)
        val far = c(0.215f, hsl[0], sat * 0.8f)
        val farRim = c(0.27f, hsl[0], sat * 0.8f)
        val farShade = c(0.19f, hsl[0], sat * 0.8f)
        val mid = c(0.135f)
        val midRim = c(0.20f)
        val midShade = c(0.11f)
        val near = c(0.085f)
        val nearRim = c(0.185f)
        val nearShade = c(0.05f)
        val bark = c(0.135f)
        val trunk = c(0.065f)
        val trunkShade = c(0.045f)
    }
}
