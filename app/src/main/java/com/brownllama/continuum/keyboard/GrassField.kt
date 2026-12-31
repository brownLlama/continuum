// Where every pixel of the grass under the keys goes, and in which shade (drawn by Grass).
package com.brownllama.continuum.keyboard

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToInt

/** The grass as a grid of pixels, [columns] wide and [rows] tall, row 0 the ground. */
internal class GrassField(val columns: Int, val rows: Int) {
    private val cells = ByteArray(columns * rows)
    private val fronts = ByteArray(columns * rows)

    /** The colour slot of the pixel in [col], [row] (row 0: the ground), or 0 for none. */
    fun at(col: Int, row: Int): Int = if (inside(col, row)) cells[row * columns + col].toInt() else 0

    /** The slot of the pixel in [col], [row] if it stands in front of an animal (a front tuft), else 0. */
    fun frontAt(col: Int, row: Int): Int = if (inside(col, row)) fronts[row * columns + col].toInt() else 0

    /** Whether anything in column [col] stands in front of an animal. */
    fun hasFront(col: Int): Boolean = (0 until rows).any { frontAt(col, it) != 0 }

    /** The shades of a tuft: round its blades, then at their roots, up to their middles, above those, and at the tips. */
    private class Tones(val round: Int, val root: Int, val dark: Int, val body: Int, val tip: Int)

    init {
        if (columns > 0 && rows > 0) grow()
    }

    /** Plants the blades, back to front: a dark thicket, tufts in its shade, lit ones, a few before the animals, and ears of seed. */
    private fun grow() {
        // A dark blade in every column: what the tufts stand out from.
        for (col in 0 until columns) {
            val h = height(0.34f, 0.94f, noise(col, 11) * 0.62f + wave(col, 9f, 12) * 0.38f)
            val root = rows * 0.16f + wave(col, 5f, 14) * 2
            for (r in 0 until h) put(col, r, when {
                r < root -> DEEP
                r < h - 2 -> SHADE
                r < h - 1 || h < rows * 0.6f -> BACK
                else -> BACK_TIP
            }, front = false)
        }
        tufts(gap = 6, spread = 5, salt = 17) { tuft(it, 1000, 0.64f, 1f, Tones(SHADE, SHADE, BACK, BACK, BACK_TIP), front = false) }
        tufts(gap = 8, spread = 6, salt = 18) {
            val dry = noise(it, 47) < DRY_SHARE
            tuft(it, 2000, 0.46f, 0.86f, if (dry) Tones(SHADE, DARK, DRY, DRY, DRY_TIP) else Tones(SHADE, DARK, DARK, MID, LIGHT), front = false)
        }
        // Before the animals: low, in stretches, so it hides their feet and not the rest of them.
        val low = minOf(0.34f, FRONT_LOW / rows)
        val high = minOf(0.70f, FRONT_HIGH / rows)
        tufts(gap = 9, spread = 7, salt = 19) {
            if (wave(it, FRONT_STRETCH, 23) > 0.46f) tuft(it, 3000, low, high, Tones(DARK, DARK, MID, LIGHT, HIGH), front = true)
        }
        stalks()
        fill()
    }

    /** Now and then a stalk with an ear of seeds, thick at its foot and pointed. */
    private fun stalks() {
        var col = 9
        while (col < columns) {
            val h = height(0.74f, 0.96f, noise(col, 53))
            val bend = (noise(col, 54) - 0.5f) * 6
            for (r in 0 until h) put(col + (bend * (r / maxOf(1f, h - 1f)).pow(2)).roundToInt(), r, DRY, front = false)
            val ear = (h * 0.68f).toInt()
            for (r in ear until h) {
                val x = col + (bend * (r / maxOf(1f, h - 1f)).pow(2)).roundToInt()
                put(x, r, DRY_TIP, front = false)
                if ((r - ear) % 2 == 0 && r < h - 1) {
                    put(x - 1, r, DRY_TIP, front = false)
                    put(x + 1, r, DRY, front = false)
                }
            }
            col += 44 + (noise(col, 55) * 60).toInt()
        }
    }

    /** Closes the holes among the blades: only between their tips does the keyboard show through. */
    private fun fill() {
        for (r in 0 until rows - 1) for (col in 0 until columns) {
            if (at(col, r) != 0) continue
            val beside = (if (col == 0 || at(col - 1, r) != 0) 1 else 0) + if (col == columns - 1 || at(col + 1, r) != 0) 1 else 0
            if (at(col, r + 1) != 0 || beside == 2 && r < rows * 0.7f) put(col, r, if (r < rows * 0.3f) DEEP else SHADE, front = false)
        }
    }

    /** Places tufts across the grass, [gap] columns apart and up to [spread] more. */
    private inline fun tufts(gap: Int, spread: Int, salt: Int, plant: (Int) -> Unit) {
        var col = -2
        while (col < columns + 2) {
            plant(col)
            col += gap + (noise(col, salt) * spread).toInt()
        }
    }

    /** Three to five blades from about [col], fanning out, the middle ones in front; heights between [low] and [high] of the grass. */
    private fun tuft(col: Int, salt: Int, low: Float, high: Float, tones: Tones, front: Boolean) {
        val count = 3 + (noise(col, salt + 29) * 2.99f).toInt()
        val tallest = height(low, high, noise(col, salt + 31))
        val sway = (noise(col, salt + 37) - 0.5f) * tallest * 0.22f
        val middle = (count - 1) / 2f
        // The outer ones first, each over the shade round it.
        for (k in (0 until count).sortedByDescending { abs(it - middle) }) {
            val side = k - middle
            val h = (tallest * (1 - 0.15f * abs(side) - 0.15f * noise(col * 7 + k, salt + 41))).roundToInt().coerceAtLeast(3)
            val bend = (side * tallest * 0.13f + sway).coerceIn(-h * 0.5f, h * 0.5f)
            val base = col + (side * 1.9f).roundToInt()
            blade(base, h, bend, tones, front, around = true)
            blade(base, h, bend, tones, front, around = false)
        }
    }

    /**
     * A blade standing in [base], [h] pixels tall: two wide, a pixel at its tip, which is [bend] pixels to the side; or just
     * the shade [around] it, which never stands before an animal.
     */
    private fun blade(base: Int, h: Int, bend: Float, tones: Tones, front: Boolean, around: Boolean) {
        for (r in 0 until minOf(h, rows)) {
            val t = r / maxOf(1f, h - 1f)
            val x = base + (bend * t * t).roundToInt()
            val wide = if (t < 0.55f && h > 5) 2 else 1
            if (around) {
                if (r < h - 1) for (dx in intArrayOf(-1, wide)) if (at(x + dx, r) != 0) put(x + dx, r, tones.round, front = false)
                continue
            }
            // Lit from the left, and the more the higher up.
            for (k in 0 until wide) put(x + k, r, when {
                t < 0.18f -> tones.root
                k == 1 || t < 0.40f -> tones.dark
                t > 0.80f -> tones.tip
                else -> tones.body
            }, front)
        }
    }

    /** Colours one pixel with [slot]; [front] marks it as standing before the animals. */
    private fun put(col: Int, row: Int, slot: Int, front: Boolean) {
        if (!inside(col, row)) return
        cells[row * columns + col] = slot.toByte()
        // A later blade in front of an earlier one hides it; only a front blade stands before an animal.
        fronts[row * columns + col] = if (front) slot.toByte() else 0
    }

    /** Whether [col], [row] is on the field. */
    private fun inside(col: Int, row: Int) = col in 0 until columns && row in 0 until rows

    /** A blade height between [low] and [high] of the grass, by [n] (0..1), at least one pixel. */
    private fun height(low: Float, high: Float, n: Float) = (rows * (low + (high - low) * n)).roundToInt().coerceIn(1, rows)

    companion object {
        /** Colour slots (0: no pixel): the thicket behind, then the tufts, darkest to lightest, then what is dry. */
        const val DEEP = 1
        const val SHADE = 2
        const val BACK = 3
        const val BACK_TIP = 4
        const val DARK = 5
        const val MID = 6
        const val LIGHT = 7
        const val HIGH = 8
        const val DRY = 9
        const val DRY_TIP = 10
        const val SLOTS = 11

        /** About how many columns a stretch with (or without) grass in front of the animals spans, and how many rows tall it is. */
        private const val FRONT_STRETCH = 13f
        private const val FRONT_LOW = 7f
        private const val FRONT_HIGH = 16f
        /** The share of tufts that are dry. */
        private const val DRY_SHARE = 0.10f

        /** The greens by slot (index 0 unused), for a light keyboard or a dark one (before softening, see Grass). */
        fun palette(light: Boolean): IntArray = if (light) {
            intArrayOf(0, 0xFF2B5A3C.toInt(), 0xFF397048.toInt(), 0xFF46854E.toInt(), 0xFF5E9F5C.toInt(), 0xFF4E8F4A.toInt(), 0xFF68AB50.toInt(),
                0xFF8CC763.toInt(), 0xFFBFE48A.toInt(), 0xFFA79E52.toInt(), 0xFFD9CC80.toInt())
        } else {
            intArrayOf(0, 0xFF10241F.toInt(), 0xFF17352B.toInt(), 0xFF1D4433.toInt(), 0xFF2A5C3F.toInt(), 0xFF2B5C3B.toInt(), 0xFF3B7845.toInt(),
                0xFF5B9950.toInt(), 0xFF93C268.toInt(), 0xFF77703F.toInt(), 0xFFB3A562.toInt())
        }

        /**
         * Short blades, up to [tall] pixels, before the foot of what stands in the grass from column [from] to [to], up from
         * row [base]: their pixels' columns, rows and slots, in order.
         */
        fun foot(from: Int, to: Int, base: Int, tall: Int, put: (Int, Int, Int) -> Unit) {
            var col = from - 1
            while (col <= to + 1) {
                val h = 2 + (noise(col, 67) * (tall - 1)).toInt()
                val bend = (noise(col, 68) - 0.5f) * 3
                for (r in 0 until h) {
                    val t = r / (h - 1f)
                    put(col + (bend * t * t).roundToInt(), base + r, if (t < 0.3f) DARK else if (t < 0.6f) MID else if (t < 0.95f) LIGHT else HIGH)
                }
                col += 1 + (noise(col, 69) * 2.4f).toInt()
            }
        }

        /** A smooth wave through random values every [period] columns, 0..1. */
        fun wave(col: Int, period: Float, salt: Int): Float {
            val at = col / period
            val i = floor(at).toInt()
            val t = (at - i).let { it * it * (3 - 2 * it) }
            return noise(i, salt) * (1 - t) + noise(i + 1, salt) * t
        }

        /** [noise] for a place in two directions: no pattern runs across it slantwise. */
        fun noise(x: Int, y: Int, salt: Int): Float = noise(x * 7 + (noise(y, salt + 500) * 1_000_000).toInt(), salt)

        /** A number in 0..1 that looks random but is always the same for the same [i] and [salt]. */
        fun noise(i: Int, salt: Int): Float {
            var h = i * 374761393 + salt * 668265263
            h = (h xor (h ushr 13)) * 1274126177
            h = h xor (h ushr 16)
            return (h and 0xFFFFFF) / 16777216f
        }
    }
}
