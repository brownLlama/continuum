// One-handed, the way in and out: a pine sapling and a mushroom in the grass, and the dark forest
// that grows on a narrowed keyboard's empty side.
package com.brownllama.continuum.keyboard

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.SystemClock
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.createBitmap
import com.brownllama.continuum.keyboard.KeyboardView.Dock
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A little thing standing in the grass at one end ([art], one character a sprite pixel, '.' clear):
 * a double tap on it moves the keyboard [to] that side. Shown only while the keyboard is full width.
 */
internal class Marker(private val art: List<String>, private val colors: Map<Char, Int>, val to: Dock) {
    var present = false
    var left = 0f
    var top = 0f
    private var nudgeAt = -NUDGE_MS

    val cols get() = art[0].length
    val rows get() = art.size

    /** A single tap: the sapling sways, the mushroom hops, to show it heard. */
    fun nudge(now: Long) {
        nudgeAt = now
    }

    /** Draws it; true while it still moves (after a [nudge]). */
    fun draw(c: Canvas, fill: Paint, u: Float, now: Long): Boolean {
        if (!present) return false
        val t = now - nudgeAt
        val moving = t in 0 until NUDGE_MS
        val wave = if (moving) sin(2 * Math.PI * t / (NUDGE_MS / 2.0)).toFloat() else 0f
        val sway = if (to == Dock.LEFT) floor(wave * 1.5f) * u else 0f
        val hop = if (to == Dock.RIGHT && moving) -floor(kotlin.math.abs(wave) * 2f) * u else 0f
        for ((r, line) in art.withIndex()) {
            // The sapling sways from its foot: the higher the row, the further it leans.
            val lean = if (sway != 0f) floor(sway / u * (rows - r) / rows) * u else 0f
            for ((col, ch) in line.withIndex()) {
                val color = colors[ch] ?: continue
                fill.color = color
                val x = left + col * u + lean
                val y = top + r * u + hop
                c.drawRect(x, y, x + u, y + u, fill)
            }
        }
        return moving
    }

    /** Whether (x, y) is on it: within its width (widened by [slack]) and from the keys' bottom ([from]) to the screen's ([to]). */
    fun hit(x: Float, y: Float, u: Float, slack: Float, from: Float, to: Float): Boolean =
        present && y >= from && y <= to && x >= left - slack && x <= left + cols * u + slack

    companion object {
        const val NUDGE_MS = 450L

        /** A young pine: the way to the left. */
        fun sapling() = Marker(
            listOf(
                "....l....",
                "...lgl...",
                "...ggg...",
                "..lgggl..",
                "...gdg...",
                "..lgggl..",
                ".lggdggl.",
                "...gdg...",
                "..ggdgg..",
                ".lgggggl.",
                "lggdgdggl",
                "....t....",
                "....t....",
            ),
            mapOf('l' to 0xFF7FBF6A.toInt(), 'g' to 0xFF4C9A4A.toInt(), 'd' to 0xFF2F6B39.toInt(), 't' to 0xFF7A5234.toInt()),
            Dock.LEFT,
        )

        /** A red mushroom with white spots: the way to the right. */
        fun mushroom() = Marker(
            listOf(
                "...rrr...",
                ".rrrwrrr.",
                "rrwrrrrwr",
                "rrrrrwrrr",
                ".kkkkkkk.",
                "...sss...",
                "...sss...",
                "..ssSss..",
                "..sssss..",
            ),
            mapOf(
                'r' to 0xFFD8403A.toInt(), 'w' to 0xFFF6EFE3.toInt(), 'k' to 0xFF8E2B27.toInt(),
                's' to 0xFFEDE3CC.toInt(), 'S' to 0xFFCDBF9F.toInt(),
            ),
            Dock.RIGHT,
        )
    }
}

/**
 * The dark forest, drawn once into a bitmap at the sprite grid's size (one pixel a sprite pixel)
 * and scaled up crisp, with the blinking eyes in it drawn live. Rebuilt only when its size, side or
 * the keyboard's colour changes.
 *
 * It is painted like a forest's edge at dusk seen across a meadow: far trees pale with haze, nearer
 * ones darker, a mix of round crowns and pointed pines, bands of mist lying between the rows, and,
 * towards the keyboard, the trees growing lower and sparser (a few standing on their own) while the
 * mist thickens into the keyboard's own colour, so the one dissolves into the other.
 */
internal class Forest {
    private var image: Bitmap? = null
    private var builtCols = 0
    private var builtRows = 0
    private var builtBackground = 0
    private var builtOnLeft = false
    private val src = Rect()
    private val dst = RectF()
    private val pixels = Paint().apply { isFilterBitmap = false }
    private val fill = Paint()

    /** A pair of eyes: its left eye's grid column and row, and when it shows (see [drawEyes]). */
    private class Eyes(val col: Int, val row: Int, val period: Long, val offset: Long, val shown: Long)

    private val eyes = ArrayList<Eyes>()

    /** A tap in the forest: the eyes shut until then. */
    var shyUntil = 0L

    /** Which forest grows: a new one each time it appears ([reseed]), its trees' heights and shapes, mist and eyes all different. */
    private var seed = 0

    /** A different forest next time it is drawn. */
    fun reseed() {
        seed = kotlin.random.Random.nextInt(1, 100_000)
        builtCols = 0
    }

    /** [GrassField.noise] for this forest's [seed]. */
    private fun n(k: Int, salt: Int) = GrassField.noise(k + seed * 7919, salt)

    /**
     * Draws the forest over [area] (screen coordinates; the keyboard is on the side [keyboardOnLeft]
     * says, in its [background] colour). Returns ms until an eye next changes (when to draw again),
     * or -1 if nothing will.
     */
    fun draw(c: Canvas, area: RectF, u: Float, keyboardOnLeft: Boolean, background: Int, now: Long, live: Boolean): Long {
        if (area.width() <= 0f || area.height() <= 0f) return -1
        val cols = ceil(area.width() / u).toInt()
        val rows = ceil(area.height() / u).toInt()
        val img = image?.takeIf {
            cols == builtCols && rows == builtRows && background == builtBackground && keyboardOnLeft == builtOnLeft
        } ?: build(cols, rows, background, keyboardOnLeft)
        src.set(0, 0, cols, rows)
        // From the keyboard's edge, so its first column meets the keyboard exactly.
        val left = if (keyboardOnLeft) area.left else area.right - cols * u
        dst.set(left, area.top, left + cols * u, area.top + rows * u)
        c.save()
        c.clipRect(area)
        c.drawBitmap(img, src, dst, pixels)
        val next = drawEyes(c, left, area.top, u, now, live)
        c.restore()
        return next
    }

    /**
     * The eyes that are open now: red, with a faint glow round each; shut for a blink now and then.
     * Static (all open) when animations are off.
     */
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
            for (dx in intArrayOf(0, 2)) {
                val x = left + (e.col + dx) * u
                val y = top + e.row * u
                fill.color = ColorUtils.setAlphaComponent(EYE_RED, 60)
                c.drawRect(x - u, y - u, x + 2 * u, y + 2 * u, fill)
                fill.color = EYE_RED
                c.drawRect(x, y, x + u, y + u, fill)
            }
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

        fun blend(i: Int, color: Int, a: Float) {
            if (a > 0f) px[i] = ColorUtils.blendARGB(px[i], color, a.coerceAtMost(1f))
        }
    }

    private fun build(cols: Int, rows: Int, background: Int, onLeft: Boolean): Bitmap {
        image?.recycle()
        val pal = Palette(background)
        val p = Canvas2(cols, rows, onLeft)
        // The sky: deep at the top, lighter towards the treeline, with a few faint stars.
        for (r in 0 until rows) {
            val color = ColorUtils.blendARGB(pal.skyTop, pal.skyLow, r / rows.toFloat())
            for (col in 0 until cols) p.px[r * cols + col] = color
        }
        for (k in 0 until cols / 10 + 2) {
            val col = (n(k, 901) * cols).toInt().coerceIn(0, cols - 1)
            val r = (n(k, 902) * rows * 0.2f).toInt().coerceIn(0, rows - 1)
            if (p.depth(col) > 0.35f) p.px[r * cols + col] = pal.star
        }
        // Far to near: a hazy far row, mist, a middle row, thinner mist, the near trees and the
        // undergrowth. Pines and round crowns mixed; each row lower and sparser towards the keyboard.
        trees(p, 0, pal.far, pal.farRim, pal.trunk, 0.03f, 0.24f, 3, 8, 3, pines = 0.35f, solid = true)
        mist(p, pal.mist, 0.34f, 0.08f, 0.7f, 11)
        trees(p, 1, pal.mid, pal.midRim, pal.trunk, 0.18f, 0.40f, 3, 7, 3, pines = 0.5f, solid = true)
        mist(p, pal.mist, 0.58f, 0.06f, 0.5f, 12)
        trees(p, 2, pal.near, pal.nearRim, pal.trunk, 0.30f, 0.56f, 4, 9, 5, pines = 0.4f, solid = false)
        trees(p, 3, pal.near, pal.nearRim, pal.trunk, 0.88f, 0.96f, 2, 4, 3, pines = 0f, solid = false, trunks = false)
        for (col in 0 until cols) {
            p.px[(rows - 1) * cols + col] = pal.near
            p.near[(rows - 1) * cols + col] = true
        }
        // Low mist along the foot of the trees, over the meadow's edge.
        mist(p, pal.mist, 0.97f, 0.07f, 0.45f, 13)
        // Towards the keyboard the mist thickens into its colour, in uneven wisps, not a straight edge.
        edgeFog(p, background)
        val bmp = createBitmap(cols, rows)
        bmp.setPixels(p.px, 0, cols, 0, 0, cols, rows)
        builtCols = cols
        builtRows = rows
        builtBackground = background
        builtOnLeft = onLeft
        image = bmp
        placeEyes(p)
        return bmp
    }

    /**
     * One row of trees ([solid]: a wall down to the ground; else on trunks, marked as near). Crowns
     * are round or, one in [pines], pointed; within [EDGE] of the keyboard they stand lower and some
     * are left out, so the forest's edge breaks up into single trees.
     */
    private fun trees(
        p: Canvas2, seed: Int, color: Int, rim: Int, trunk: Int, topFrom: Float, topTo: Float,
        rMin: Int, rMax: Int, step: Int, pines: Float, solid: Boolean, trunks: Boolean = true,
    ) {
        val cols = p.cols
        val rows = p.rows
        var cx = -rMax + (n(seed, 911) * step).toInt()
        var k = 0
        while (cx < cols + rMax) {
            val t = k++
            val here = cx
            cx += step + (n(t, 960 + seed) * step).toInt()
            val edge = 1f - (p.depth(here.coerceIn(0, cols - 1)) / EDGE).coerceAtMost(1f) // 1 at the keyboard
            // Sparser near the keyboard: some trees are left out, more the closer it is.
            if (edge > 0f && n(t, 965 + seed) < edge * 0.75f) continue
            val radius = rMin + (n(t, 920 + seed) * (rMax - rMin + 1)).toInt()
            val lower = (edge * edge * rows * 0.35f).toInt()
            val cy = (rows * (topFrom + (topTo - topFrom) * n(t, 930 + seed))).toInt() + radius + lower
            val pine = n(t, 935 + seed) < pines
            val bottom = crown(p, here, cy, radius, pine, color, rim, seed, solid)
            // Some round crowns grow a second, smaller lobe to one side, a little lower: no two alike.
            if (!pine && n(t, 936 + seed) < 0.4f) {
                val side = if (n(t, 937 + seed) < 0.5f) -1 else 1
                val r2 = max(2, (radius * (0.55f + 0.25f * n(t, 938 + seed))).toInt())
                crown(p, here + side * (radius * 0.75f).toInt(), cy + radius / 3, r2, false, color, rim, seed, solid)
            }
            if (!solid && trunks) {
                // The trunk, from the crown down to the ground, now and then with a bare branch.
                val trunkW = if (n(t, 950) < 0.5f) 2 else 3
                for (r in bottom until rows) for (w in 0 until trunkW) {
                    val col = here - trunkW / 2 + w
                    if (col !in 0 until cols) continue
                    p.px[r * cols + col] = trunk
                    p.near[r * cols + col] = true
                }
                var r = bottom + 2 + (n(t, 951) * 4).toInt()
                var b = 0
                while (r < rows - 4) {
                    if (n(t * 7 + b, 952 + seed) < 0.45f) {
                        // Up and out to one side, a pixel at a time.
                        val dir = if (n(t * 7 + b, 953 + seed) < 0.5f) -1 else 1
                        val len = 2 + (n(t * 7 + b, 954 + seed) * 3).toInt()
                        for (j in 1..len) {
                            val col = here + dir * (trunkW / 2 + j)
                            val row = r - j / 2
                            if (col !in 0 until cols || row < 0) continue
                            p.px[row * cols + col] = trunk
                            p.near[row * cols + col] = true
                        }
                    }
                    r += 4 + (n(t * 7 + b, 955 + seed) * 6).toInt()
                    b++
                }
            }
        }
    }

    /**
     * Paints one crown centred on column [x] (round, or a [pine]: taller than wide, widening down in
     * steps), moonlit along its top edge; [solid]: filled on down to the ground. Returns its bottom row.
     */
    private fun crown(p: Canvas2, x: Int, cy: Int, radius: Int, pine: Boolean, color: Int, rim: Int, seed: Int, solid: Boolean): Int {
        val cols = p.cols
        val rows = p.rows
        val top = if (pine) cy - radius * 2 else cy - radius
        val crownBottom = if (pine) cy + radius / 2 else cy + radius
        for (r in max(0, top)..min(rows - 1, if (solid) rows - 1 else crownBottom)) {
            val half = if (r > crownBottom) radius else halfWidth(r, top, cy, radius, pine)
            for (col in max(0, x - half)..min(cols - 1, x + half)) {
                val i = r * cols + col
                val speck = n(col * 31 + r, 940 + seed)
                // Moonlight on the crown's top edge, and a leaf lighter or darker here and there.
                val firstRow = r == max(0, top) || (r > 0 && kotlin.math.abs(col - x) > halfWidth(r - 1, top, cy, radius, pine))
                p.px[i] = when {
                    firstRow && r <= crownBottom -> rim
                    speck < 0.06f -> ColorUtils.blendARGB(color, rim, 0.5f)
                    speck > 0.95f -> ColorUtils.blendARGB(color, 0xFF000000.toInt(), 0.4f)
                    else -> color
                }
                if (!solid) p.near[i] = true
            }
        }
        return crownBottom
    }

    /** How far a crown reaches to each side of its centre at row [r] (-1 above its top). */
    private fun halfWidth(r: Int, top: Int, cy: Int, radius: Int, pine: Boolean): Int = when {
        r < top -> -1
        pine -> min(radius, ((r - top) * 0.45f).toInt() - ((r - top) % 3 == 0).compareTo(false) + 1)
        else -> sqrt((radius * radius - (r - cy) * (r - cy)).toFloat().coerceAtLeast(0f)).toInt()
    }

    /**
     * A band of mist lying across the forest at [at] (a fraction of its height), [thick] (likewise),
     * at most [strength] opaque in its middle; its top and bottom wave, and it is patchy along its length.
     */
    private fun mist(p: Canvas2, color: Int, at: Float, thick: Float, strength: Float, band: Int) {
        val rows = p.rows
        val seed = band + this.seed % 997 // each forest's mist lies differently
        val half = max(1f, thick * rows)
        for (col in 0 until p.cols) {
            val wave = (sin(col * 0.11 + seed) * 0.6 + sin(col * 0.037 + seed * 2) * 0.4).toFloat()
            val centre = at * rows + wave * half * 0.8f
            // Patchy along its length, and thinning out towards the keyboard, where it drifts off.
            val out = ((p.depth(col) - 0.08f) / 0.4f).coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
            val patch = (0.55f + 0.45f * sin(col * 0.05 + seed * 3).toFloat()) * out
            for (r in max(0, (centre - half * 1.5f).toInt())..min(rows - 1, (centre + half * 1.5f).toInt())) {
                val d = (r - centre) / half
                val a = strength * patch * (1f - d * d).coerceAtLeast(0f)
                p.blend(r * p.cols + col, color, a)
            }
        }
    }

    /**
     * Within [FOG] of the keyboard, the forest fades into the keyboard's [background] like mist: full
     * at its edge, easing off deeper in, each few rows reaching a different way (wisps), so there is no
     * straight line where the keyboard stops and the forest starts.
     */
    private fun edgeFog(p: Canvas2, background: Int) {
        for (r in 0 until p.rows) {
            // Smooth from row to row: a slow swell, a quicker ripple, and gentle noise eased between points.
            val b = r / 6f
            val i = b.toInt()
            val f = (b - i).let { it * it * (3f - 2f * it) }
            val wisp = n(i, 981) * (1f - f) + n(i + 1, 981) * f
            val reach = FOG * (0.8f + 0.22f * sin(r * 0.09 + 1.7 + seed).toFloat() + 0.12f * sin(r * 0.31).toFloat() + 0.3f * (wisp - 0.5f))
            for (col in 0 until p.cols) {
                val t = (p.depth(col) / reach).coerceIn(0f, 1f)
                val a = 1f - t * t * (3f - 2f * t) // smoothstep: soft at both ends
                p.blend(r * p.cols + col, background, a)
            }
        }
    }

    /**
     * Pairs of eyes in the dark between the near trees' trunks, each with its own times: deep in the
     * forest, past the fog by the keyboard and clear of the screen's edge.
     */
    private fun placeEyes(p: Canvas2) {
        eyes.clear()
        val cols = p.cols
        val rows = p.rows
        val want = max(2, cols / 40)
        var k = 0
        while (eyes.size < want && k < 600) {
            val col = (n(k, 970) * (cols - 3)).toInt()
            val row = (rows * (0.64f + 0.2f * n(k, 971))).toInt().coerceAtMost(rows - 3)
            k++
            if (col < 1 || row < 1) continue
            if (p.depth(col) < FOG * 1.3f || p.depth(col + 2) > 0.92f) continue
            if (p.near[row * cols + col] || p.near[row * cols + col + 2]) continue
            if (eyes.any { kotlin.math.abs(it.col - col) < 6 && kotlin.math.abs(it.row - row) < 4 }) continue
            val period = 7_000L + (n(k, 972) * 7_000).toLong()
            val shown = 2_500L + (n(k, 973) * 2_500).toLong()
            eyes += Eyes(col, row, period, (n(k, 974) * period).toLong(), shown)
        }
    }

    companion object {
        private const val BLINK_MS = 160L
        private const val EYE_RED = 0xFFE8322B.toInt()
        /** How far from the keyboard (a fraction of the forest's width) the trees grow lower and sparser. */
        private const val EDGE = 0.6f
        /** How far from the keyboard its colour reaches into the forest as fog, on average. */
        private const val FOG = 0.2f

        /** [a] turned [t] of the way towards [b], round the colour wheel the short way (degrees). */
        private fun mixHue(a: Float, b: Float, t: Float): Float {
            val d = ((b - a + 540f) % 360f) - 180f
            return (a + d * t + 360f) % 360f
        }
    }

    /**
     * The forest's colours, from the keyboard's [background]: the sky its own hue, deepened to
     * dusk; the trees that hue turned a third of the way to green, muted, the far ones paler with
     * haze, the near ones darkest; the mist a pale veil of the sky's hue.
     */
    private class Palette(background: Int) {
        private val hsl = FloatArray(3).also { ColorUtils.colorToHSL(background, it) }
        private val hue = mixHue(hsl[0], 150f, if (hsl[1] < 0.08f) 0.6f else 0.3f)
        private val sat = (hsl[1] * 0.8f + 0.12f).coerceIn(0.12f, 0.32f)
        private fun c(l: Float, h: Float = hue, s: Float = sat) = ColorUtils.HSLToColor(floatArrayOf(h, s, l))
        // The sky starts from the keyboard's own darkness (dark at most), so the two meet at the top too.
        val skyTop = c((hsl[2] * 0.75f).coerceIn(0.05f, 0.11f), hsl[0])
        val skyLow = c((hsl[2] * 1.05f).coerceIn(0.08f, 0.16f), hsl[0], sat * 0.8f)
        val star = c(0.5f, hsl[0], 0.15f)
        val mist = c(0.42f, hsl[0], sat * 0.45f)
        val far = c(0.2f, hue, sat * 0.7f)
        val farRim = c(0.27f, hue, sat * 0.7f)
        val mid = c(0.125f)
        val midRim = c(0.19f)
        val near = c(0.07f)
        val nearRim = c(0.115f)
        val trunk = c(0.05f)
    }
}

// ---- in the view ----------------------------------------------------------------------------------

/** The sapling and the mushroom stand on the grass above Android's gesture bar, like the tree, at full width only. */
internal fun KeyboardView.fitMarkers() {
    val u = spritePx
    val base = treeBase()
    val shown = dock == Dock.NONE && lawnLeft < 0f && slide >= 1f && grassHeight > 0 && !panel.big && !gifSearching &&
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

/**
 * The forest beside a keyboard docked to [side] (where it will be once a slide is over), down to
 * the lawn, which runs on under the trees as everywhere else.
 */
internal fun KeyboardView.forestArea(side: Dock, out: RectF): Boolean {
    val w = width.toFloat()
    when (side) {
        Dock.NONE -> return false
        Dock.LEFT -> out.set(dockedWidth, 0f, w, grassTop)
        Dock.RIGHT -> out.set(0f, 0f, w - dockedWidth, grassTop)
    }
    return !out.isEmpty
}

/**
 * The forest beside a docked keyboard (not while the lawn is lifted). While the keyboard slides
 * aside it fades in behind it, and fades out as it comes back: always drawn where it will stand,
 * never over the keys.
 */
internal fun KeyboardView.drawForest(c: Canvas) {
    if (lawnLeft >= 0f) return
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
