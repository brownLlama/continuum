// The tree in the grass: tap it twice to turn the cursor mode on, and the keys become a trackpad.
package com.brownllama.continuum.keyboard

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LightingColorFilter
import androidx.core.graphics.createBitmap
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

/** A pixel tree in the grass, in the same chunky pixels ([unit] screen pixels each) as the grass and the animals. */
internal class Tree(private val unit: Float) {
    /** Where it stands: the top left (keyboard coordinates), and its size in sprite pixels (0: no tree fits). */
    var homeLeft = 0f
        private set
    var homeTop = 0f
        private set
    var cols = 0
        private set
    var rows = 0
        private set

    /** What the season has done to it, and how far that has come (0..10); see [Scenery]. */
    enum class Dress { NONE, SNOW, BLOSSOM, AUTUMN }
    var dress = Dress.NONE
        private set
    private var dressed = 0

    /** Puts [dress] on it, [amount] (0..1) of the way; whether that changed anything. */
    fun wear(dress: Dress, amount: Float): Boolean {
        val step = (amount * 10).roundToInt().coerceIn(0, 10)
        if (dress == this.dress && step == dressed) return false
        this.dress = dress
        dressed = step
        image = null
        return true
    }

    /** The [k]th of some places inside the crown (column, row), always the same; null if that one isn't. */
    fun crownSpot(k: Int): Pair<Int, Int>? {
        if (!present) return null
        val x = (noise(k, 51) * cols).toInt()
        val y = (noise(k, 52) * rows * 0.66f).toInt()
        return if (grid[y * cols + x] in DEEP..HIGHLIGHT) x to y else null
    }

    /** The cursor mode is on: the tree is solid and glowing. */
    var active = false
    private var nudgeAt = -NUDGE_MS

    /** The tree's pixels (colour slots), for [fit]'s size. */
    private var grid = IntArray(0)
    private var image: Bitmap? = null
    private var builtKey = 0L
    private val paint = pixelPaint().apply { alpha = ALPHA }
    private val glow = LightingColorFilter(0xFFFFFFFF.toInt(), 0x002A2A14)

    val present get() = rows > 0
    val width get() = cols * unit
    val height get() = rows * unit

    /** Places the tree for a keyboard [viewWidth] wide. */
    fun fit(viewWidth: Float, baseY: Float, topLimit: Float, rightGap: Float, wantRows: Int) {
        val fits = ((baseY - topLimit) / unit).toInt().coerceAtMost(wantRows)
        val r = if (fits >= MIN_ROWS) fits else 0
        val c = if (r == 0) 0 else crownWidth(r)
        if (r != rows || c != cols) {
            image = null
            grid = if (r == 0) IntArray(0) else build(r, c)
        }
        rows = r
        cols = c
        if (r == 0) return
        homeLeft = floor((viewWidth - rightGap - c * unit) / unit) * unit
        homeTop = ceil((baseY - r * unit) / unit) * unit
    }

    /** Whether (x, y) is on the bottom of the tree. */
    fun hit(x: Float, y: Float, slack: Float, from: Float, to: Float): Boolean =
        present && y >= max(from, homeTop) && y <= to && x >= homeLeft - slack && x <= homeLeft + width + slack

    /** A single tap: the tree shakes for a moment, to show it was touched. */
    fun nudge(now: Long) {
        nudgeAt = now
    }

    /** Draws the tree. */
    fun draw(c: Canvas, now: Long, theme: Palette): Long {
        if (!present) return REST
        var shake = 0
        var next = REST
        val t = now - nudgeAt
        if (t in 0 until NUDGE_MS) {
            shake = (sin(2 * PI * t / (NUDGE_MS / 2.0)) * unit).roundToInt()
            next = 16L
        }
        paint.alpha = if (active) 255 else ALPHA
        paint.colorFilter = if (active) glow else null
        // Whole screen pixels, so its own pixels stay crisp.
        c.drawBitmap(imageFor(theme), homeLeft + shake, homeTop, paint)
        if (active) lanterns(c, homeLeft + shake)
        return next
    }

    /** At night the apples are lanterns: each a warm bright pixel with a soft cross of light round it. */
    private fun lanterns(c: Canvas, left: Float) {
        // An apple is three pixels each way; its lit corner tells where it is.
        for (i in grid.indices) {
            if (grid[i] != APPLE_LIGHT) continue
            val x = left + (i % cols) * unit
            val y = homeTop + (i / cols) * unit
            // [w] × [h] pixels of light from ([dx], [dy]).
            fun light(dx: Int, dy: Int, w: Int, h: Int, argb: Int) {
                paint.color = argb
                c.drawRect(x + dx * unit, y + dy * unit, x + (dx + w) * unit, y + (dy + h) * unit, paint)
            }
            paint.colorFilter = null
            light(-2, 0, 7, 3, 0x2EFFC24A)
            light(0, -2, 3, 7, 0x2EFFC24A)
            light(-1, -1, 5, 5, 0x50FFC24A)
            light(0, 0, 3, 3, 0xE6FFC75A.toInt())
            light(0, 0, 2, 2, 0xF0FFF0B4.toInt())
        }
        paint.color = 0xFF000000.toInt()
    }

    /** The colours the tree is drawn in: [colors] by slot, from [OUTLINE] on. */
    class Palette(val colors: IntArray)

    /** The tree as a bitmap, painted again only when its size or colours change. */
    private fun imageFor(p: Palette): Bitmap {
        val key = (p.colors.contentHashCode().toLong() shl 16) xor (rows.toLong() shl 8) xor cols.toLong()
        image?.takeIf { builtKey == key }?.let { return it }
        val bmp = createBitmap(max(1, (cols * unit).roundToInt()), max(1, (rows * unit).roundToInt()))
        val canvas = Canvas(bmp)
        val solid = pixelPaint()
        val grid = if (dress == Dress.NONE) grid else dressedGrid()
        for (r in 0 until rows) {
            var col = 0
            while (col < cols) {
                val slot = grid[r * cols + col]
                var end = col + 1
                if (slot != NONE) {
                    while (end < cols && grid[r * cols + end] == slot) end++
                    solid.color = if (slot >= DRESS) DRESS_COLORS[slot - DRESS] else p.colors[slot - OUTLINE]
                    canvas.drawRect(col * unit, r * unit, end * unit, (r + 1) * unit, solid)
                }
                col = end
            }
        }
        image = bmp
        builtKey = key
        return bmp
    }

    /** The tree's pixels with its [dress] on: snow lying on it, in blossom, or its leaves turning and falling. */
    private fun dressedGrid(): IntArray {
        val out = grid.copyOf()
        val part = dressed / 10f
        // The slot in [x], [y] of the plain tree.
        fun plain(x: Int, y: Int) = if (x in 0 until cols && y in 0 until rows) grid[y * cols + x] else NONE
        // Whether [slot] is foliage or an apple in it.
        fun leafy(slot: Int) = slot in DEEP..HIGHLIGHT || slot >= APPLE
        val bare = if (dress == Dress.AUTUMN) build(rows, cols, crowned = false) else IntArray(0)
        for (y in 0 until rows) for (x in 0 until cols) {
            val i = y * cols + x
            val slot = grid[i]
            if (!leafy(slot)) continue
            // Leaves turn, open and fall in little clusters.
            val cluster = (x + y / 2 % 2) / 3 * 97 + y / 2
            when (dress) {
                Dress.NONE -> {}
                Dress.SNOW -> if (slot < APPLE) {
                    // How many pixels of leaves are above this one, up to where the sky begins.
                    var depth = 0
                    while (depth < SNOW_DEEP && leafy(plain(x, y - 1 - depth))) depth++
                    val deep = 1 + (part * 4f + 1.6f * GrassField.wave(x, 3f, 53)).toInt()
                    if (depth < deep) out[i] = if (depth < deep - 1) WHITE else WHITE_SHADE
                    // And here and there on the clusters below.
                    else if (slot >= LIGHT && slot <= HIGHLIGHT && noise(cluster, 54) < part * 0.7f) out[i] = if (slot == HIGHLIGHT) WHITE else WHITE_SHADE
                }
                Dress.BLOSSOM -> if (noise(cluster, 55) < 0.25f + 0.65f * part) {
                    out[i] = when (slot) { DEEP -> PINK_DEEP; DARK -> PINK_DARK; LIGHT -> PINK_LIGHT; HIGHLIGHT -> PINK_WHITE; else -> PINK }
                }
                Dress.AUTUMN -> {
                    val turned = noise(cluster, 56) < part / 0.45f
                    // Whole boughs turn red, others gold, a few leaves among them the other way.
                    val red = patch(x, y) * 0.8f + noise(cluster, 57) * 0.2f < 0.2f + (part - 0.25f) * 0.5f
                    val fallen = slot < APPLE && noise(cluster, 58) < (part - 0.45f) * 1.2f
                    out[i] = when {
                        fallen -> bare[i]
                        slot >= APPLE || !turned -> slot
                        red -> when (slot) { DEEP -> RED_DEEP; DARK -> RED_DARK; HIGHLIGHT -> ORANGE; else -> RED }
                        else -> when (slot) { DEEP -> BROWN; DARK -> ORANGE; MID -> GOLD; HIGHLIGHT -> GOLD_PALE; else -> GOLD_LIGHT }
                    }
                }
            }
        }
        // Where leaves have fallen, the outline round them has gone too.
        if (dress == Dress.AUTUMN) for (y in 0 until rows) for (x in 0 until cols) {
            if (grid[y * cols + x] != OUTLINE) continue
            // Whether anything but outline is left at [nx], [ny].
            fun left(nx: Int, ny: Int) = nx in 0 until cols && ny in 0 until rows && out[ny * cols + nx].let { it != NONE && it != OUTLINE }
            if (!left(x - 1, y) && !left(x + 1, y) && !left(x, y - 1) && !left(x, y + 1)) out[y * cols + x] = NONE
        }
        return out
    }

    companion object {
        /** What [draw] returns when nothing needs redrawing until something happens. */
        const val REST = -2L
        const val MIN_ROWS = 12
        /** How see-through it is (of 255): the keys behind it can be read. */
        const val ALPHA = 190
        /** How long a single tap makes it shake. */
        const val NUDGE_MS = 220L

        const val NONE = 0
        const val OUTLINE = 1
        const val DEEP = 2
        const val DARK = 3
        const val MID = 4
        const val LIGHT = 5
        const val HIGHLIGHT = 6
        const val TRUNK = 7
        const val TRUNK_DARK = 8
        const val TRUNK_LIGHT = 9
        const val APPLE = 10
        const val APPLE_LIGHT = 11
        const val APPLE_DARK = 12
        /** The first slot of the seasons' colours ([DRESS_COLORS]), and each of them. */
        private const val DRESS = 20
        private const val WHITE = DRESS
        private const val WHITE_SHADE = DRESS + 1
        private const val PINK = DRESS + 2
        private const val PINK_LIGHT = DRESS + 3
        private const val PINK_DARK = DRESS + 4
        private const val GOLD = DRESS + 5
        private const val GOLD_LIGHT = DRESS + 6
        private const val ORANGE = DRESS + 7
        private const val RED = DRESS + 8
        private const val RED_DARK = DRESS + 9
        private const val PINK_DEEP = DRESS + 10
        private const val PINK_WHITE = DRESS + 11
        private const val BROWN = DRESS + 12
        private const val GOLD_PALE = DRESS + 13
        private const val RED_DEEP = DRESS + 14
        private val DRESS_COLORS = intArrayOf(
            0xFFF4F8FF.toInt(), 0xFFC3D3EA.toInt(), 0xFFF29BBB.toInt(), 0xFFFBC8DB.toInt(), 0xFFC96A92.toInt(),
            0xFFDD9F2E.toInt(), 0xFFF2C44C.toInt(), 0xFFC76A24.toInt(), 0xFFC6452E.toInt(), 0xFF8A2C24.toInt(),
            0xFF93456C.toInt(), 0xFFFFEAF2.toInt(), 0xFF8A461C.toInt(), 0xFFFBE38C.toInt(), 0xFF5A1C1E.toInt(),
        )
        /** How far down from the top of the crown snow can lie. */
        private const val SNOW_DEEP = 7

        /** The picture's width for a tree [rows] tall. */
        fun crownWidth(rows: Int): Int = (rows * 0.8f).roundToInt().let { if (it % 2 == 0) it + 1 else it }.coerceAtLeast(9)

        /** How many of [rows] the crown takes. */
        private fun crownRows(rows: Int) = (rows * 0.68f).roundToInt().coerceIn(5, rows - 3)

        /** A bough of leaves: where its middle is and how big it is, in the crown's half width and height. */
        private class Bough(val x: Float, val y: Float, val r: Float)

        /** The crown's boughs, which together make a full round one. */
        private val BOUGHS = listOf(
            Bough(0.02f, -0.60f, 0.40f), Bough(-0.46f, -0.44f, 0.40f), Bough(0.50f, -0.40f, 0.38f), Bough(-0.70f, 0.02f, 0.38f),
            Bough(0.71f, 0.06f, 0.36f), Bough(0.06f, -0.14f, 0.42f), Bough(-0.36f, 0.24f, 0.38f), Bough(0.40f, 0.30f, 0.38f),
            Bough(-0.52f, 0.52f, 0.30f), Bough(0.56f, 0.56f, 0.28f), Bough(0.02f, 0.58f, 0.38f),
        )

        /** A smooth random value for ([x], [y]), 0..1, changing over about [PATCH] pixels. */
        private fun patch(x: Int, y: Int): Float {
            fun at(dx: Int, dy: Int) = GrassField.noise(x / PATCH + dx, y / PATCH + dy, 59)
            val tx = x % PATCH / PATCH.toFloat()
            val ty = y % PATCH / PATCH.toFloat()
            return (at(0, 0) * (1 - tx) + at(1, 0) * tx) * (1 - ty) + (at(0, 1) * (1 - tx) + at(1, 1) * tx) * ty
        }
        private const val PATCH = 7

        /** A repeatable "random" number in 0..1 for [i] and [salt]. */
        private fun noise(i: Int, salt: Int) = GrassField.noise(i, salt)

        /** The tree as a grid of colour slots, [rows] × [cols], the same every time; without its leaves if not [crowned]. */
        internal fun build(rows: Int, cols: Int, crowned: Boolean = true): IntArray {
            val g = IntArray(rows * cols)
            val crown = crownRows(rows)
            val mid = cols / 2
            // Sets one cell, inside the grid.
            fun put(x: Int, y: Int, slot: Int) { if (x in 0 until cols && y in 0 until rows) g[y * cols + x] = slot }
            trunk(rows, cols, crown, ::put)
            if (!crowned) {
                bare(cols, crown, ::put)
                return g
            }

            // ---- crown: boughs of leaves over a dark heart, the lower ones before the upper ones' feet.
            val cx = mid + 0.5f
            val cy = crown / 2f + 0.5f
            val rx = (cols - 3) / 2f
            val ry = crown / 2f - 0.5f
            for (y in 0 until rows) for (x in 0 until cols) {
                val u = (x + 0.5f - cx) / (rx * 0.74f)
                val v = (y + 0.5f - cy) / (ry * 0.74f)
                if (u * u + v * v < 1f) put(x, y, DEEP)
            }
            // Each a little out of its place.
            val boughs = BOUGHS.mapIndexed { k, b ->
                Bough(
                    cx + (b.x + (noise(k + rows, 21) - 0.5f) * 0.1f) * rx, cy + (b.y + (noise(k + rows, 22) - 0.5f) * 0.1f) * ry, b.r * (rx + ry) / 2,
                )
            }.sortedBy { it.y }
            for (b in boughs) {
                // The crown's own light, from the top left, and the bough's.
                val sun = -((b.x - cx) / rx * 0.30f + (b.y - cy) / ry * 0.62f)
                for (y in floor(b.y - b.r - 1).toInt()..ceil(b.y + b.r + 1).toInt()) for (x in floor(b.x - b.r - 2).toInt()..ceil(b.x + b.r + 2).toInt()) {
                    if (y !in 1..crown || x !in 1 until cols - 1) continue
                    val u = (x + 0.5f - b.x) / (b.r * 1.06f)
                    val v = (y + 0.5f - b.y) / b.r
                    // Leafy edges.
                    if (u * u + v * v + (GrassField.noise(x, y, 32) - 0.5f) * 0.30f > 1f) continue
                    val light = -(u * 0.42f + v * 0.80f) * 0.80f + 0.10f + sun * 0.55f + (GrassField.noise(x, y, 33) - 0.5f) * 0.30f
                    put(x, y, when {
                        light > 0.74f -> HIGHLIGHT
                        light > 0.34f -> LIGHT
                        light > -0.12f -> MID
                        light > -0.62f -> DARK
                        else -> DEEP
                    })
                }
            }
            apples(cols, crown, g, ::put)

            // ---- outline: every empty pixel beside a coloured one.
            val src = g.copyOf()
            // Whether [x], [y] is part of the tree.
            fun filled(x: Int, y: Int) = x in 0 until cols && y in 0 until rows && src[y * cols + x] != NONE
            for (y in 0 until rows) for (x in 0 until cols) {
                if (src[y * cols + x] != NONE) continue
                if (filled(x - 1, y) || filled(x + 1, y) || filled(x, y - 1) || filled(x, y + 1)) g[y * cols + x] = OUTLINE
            }
            return g
        }

        /** The trunk, a little crooked, its roots spreading at its foot, lit from the left; two boughs from it hold the [crown]. */
        private fun trunk(rows: Int, cols: Int, crown: Int, put: (Int, Int, Int) -> Unit) {
            val mid = cols / 2
            val wide = max(3, (cols / 7f).roundToInt())
            val top = (crown * 0.62f).roundToInt()
            val way = if (noise(rows, 5) < 0.5f) 1 else -1
            for (y in top until rows) {
                val t = (y - top) / max(1, rows - 1 - top).toFloat()
                val centre = mid + 0.5f + sin(t * PI).toFloat() * 1.1f * way
                val root = max(0f, (t - 0.72f) / 0.28f)
                val half = wide / 2f + root * root * wide * 0.8f
                for (x in floor(centre - half).toInt()..ceil(centre + half).toInt()) {
                    val across = (x + 0.5f - centre + half) / (2 * half)
                    if (across < 0f || across > 1f) continue
                    val slot = if (across < 0.32f) TRUNK_LIGHT else if (across < 0.70f) TRUNK else TRUNK_DARK
                    // Bark: a mark here and there.
                    put(x, y, if (GrassField.noise(x, y / 3, 11) >= 0.20f) slot else if (slot == TRUNK) TRUNK_DARK else TRUNK)
                }
            }
            for (side in intArrayOf(-1, 1)) for (i in 0 until (cols / 3.4f).roundToInt()) {
                val up = (i * 0.8f).roundToInt()
                put(mid + side * (i + 1), crown - 1 - up, if (side < 0) TRUNK else TRUNK_DARK)
                put(mid + side * (i + 1), crown - up, TRUNK_DARK)
            }
        }

        /** Its bare branches, forking up into where the [crown] was. */
        private fun bare(cols: Int, crown: Int, put: (Int, Int, Int) -> Unit) {
            // One branch from ([x], [y]), [angle] from straight up, [long], and the thinner ones it forks into.
            fun branch(x: Float, y: Float, angle: Float, long: Float, forks: Int, salt: Int) {
                val dx = sin(angle.toDouble()).toFloat()
                val dy = -kotlin.math.cos(angle.toDouble()).toFloat()
                for (i in 0..long.toInt()) {
                    val px = (x + dx * i).toInt()
                    val py = (y + dy * i).toInt()
                    put(px, py, if (forks > 1) TRUNK else TRUNK_DARK)
                    if (forks > 1) put(px + 1, py, TRUNK_DARK)
                }
                if (forks == 0) return
                for (side in intArrayOf(-1, 1)) {
                    val turn = side * (0.35f + 0.3f * noise(salt * 2 + side, 61))
                    branch(x + dx * long, y + dy * long, angle + turn, long * (0.6f + 0.15f * noise(salt * 2 + side, 62)), forks - 1, salt * 2 + (side + 3) / 2)
                }
            }
            for ((k, angle) in floatArrayOf(-0.75f, -0.05f, 0.7f).withIndex()) branch(cols / 2 + 0.5f, crown * 0.86f, angle, crown * 0.30f, 2, k + 1)
        }

        /** Apples, each three pixels across, in fixed places among the leaves in [g]. */
        private fun apples(cols: Int, crown: Int, g: IntArray, put: (Int, Int, Int) -> Unit) {
            val placed = ArrayList<Pair<Int, Int>>()
            for (k in 0 until 200) {
                if (placed.size >= 2 + cols / 8) break
                val x = 3 + (noise(k, 41) * (cols - 6)).toInt()
                val y = 3 + (noise(k, 42) * (crown - 6)).toInt()
                if (placed.any { kotlin.math.abs(it.first - x) < 6 && kotlin.math.abs(it.second - y) < 5 }) continue
                if (!(-1..1).all { dx -> (-1..1).all { dy -> g.getOrElse((y + dy) * cols + x + dx) { NONE } in DARK..HIGHLIGHT } }) continue
                placed += x to y
                for (dx in -1..1) for (dy in -1..1) put(x + dx, y + dy, APPLE)
                put(x - 1, y - 1, APPLE_LIGHT)
                put(x + 1, y + 1, APPLE_DARK)
                put(x, y + 1, APPLE_DARK)
                put(x, y - 2, TRUNK_DARK)
            }
        }
    }
}
