// The animals that visit the keyboard: every pose of each, put together from its pieces (AnimalArt).
package com.brownllama.continuum.keyboard

import android.graphics.Bitmap
import androidx.core.graphics.createBitmap
import java.util.IdentityHashMap

/** One kind of animal that visits the keyboard. */
internal class Species(
    val key: String,
    /** How fast it walks, in sprite pixels a second. */
    val speed: Int,
    private val art: AnimalArt,
    /** The eyes can't be seen shutting (sunglasses). */
    private val eyesHidden: Boolean = false,
) {
    /** How long each step of the walk shows: as long as the feet on the ground need to pass under it, so they don't slide. */
    val frameMs = STRIDE_MS / speed

    /** A frame's height, with the outline's row above and below. */
    val height = art.height + 2

    /** A frame, put together when it is first needed. */
    private fun frame(make: () -> List<String>) = lazy(LazyThreadSafetyMode.NONE, make)

    /** The head from the side with its eye shut. */
    private val asleep by lazy(LazyThreadSafetyMode.NONE) { shut(art.head) }

    val stand by frame { pose(art.torso, art.head, art.stand) }
    val lookFrame by frame { pose(art.torso, art.look, art.stand) }
    /** The six steps of the walk; the body sinks a little as the legs stride, and rises as they pass each other. */
    val cycle by lazy(LazyThreadSafetyMode.NONE) {
        art.walk.mapIndexed { k, legs -> pose(art.torso, art.head, legs, sunk = if (k % 3 == 0) 1 else 0) }
    }
    /** Sitting (on its way to lying down, and singing). */
    val sit by frame { pose(art.sit, art.head) }
    val sitSing by frame { pose(art.sit, asleep) }
    /** Lying down, legs folded under, front paws out; with the head resting on them; looking at you; asleep. */
    val lie by frame { pose(art.lie, art.head, down = art.lieDown) }
    val lieRest by frame { pose(art.lie, art.head, right = art.restRight, down = art.restDown) }
    val lieLook by frame { pose(art.lie, art.look, down = art.lieDown) }
    val sleep by frame { pose(art.lie, asleep, right = art.restRight, down = art.restDown) }
    /** Standing with its eyes shut: blinking, and dizzy after chasing its tail. */
    val blink by frame { pose(art.torso, asleep, art.stand) }
    val dizzy get() = blink
    /** Crouching, to jump or as it lands: lower, the legs bent. */
    val crouch by frame { pose(art.torso, art.head, art.stand, sunk = 2) }

    /** Standing with the head lowered by 0..[MAX_DIP] + 1 rows (over the body, in front of it), to eat. */
    private val grazing = arrayOfNulls<List<String>>(MAX_DIP + 2)

    /** The grazing frame with the head [dip] rows down (see [MAX_DIP]). */
    fun graze(dip: Int): List<String> {
        val d = dip.coerceIn(0, MAX_DIP + 1)
        return grazing[d] ?: pose(art.torso, art.head, art.stand, down = d).also { grazing[d] = it }
    }

    /** In a car: each [Cars.Style], its wheels as drawn and a bit further round ([Cars.W] wide). */
    val cars by lazy(LazyThreadSafetyMode.NONE) {
        Cars.Style.entries.map { style -> listOf(false, true).map { outlined(Cars.build(art.head, style, it)) } }
    }

    /** The mouth, facing right: its column, and how many rows above the frame's lowest it is. */
    val mouthCol = art.mouthCol
    val mouthLift = height - 2 - art.mouthRow
    /** The nose's column, and its row in a frame. */
    val noseCol = art.noseCol
    val noseRow = art.noseRow + 1

    /** This animal with each outfit it has worn, made when first worn. */
    private val dressed = HashMap<Outfit, Species>()

    /** This animal wearing [outfit], in every pose (itself, if that isn't for it). */
    fun wearing(outfit: Outfit): Species = if (!Outfits.fits(key, outfit)) this else dressed.getOrPut(outfit) {
        Species(key, speed, Outfits.dress(key, art, outfit), eyesHidden = outfit == Outfit.SUNGLASSES)
    }

    /**
     * [body] on its [legs], the [head] over it, moved [right] and [down]; all but the legs [sunk] rows lower.
     * Where the head lies over the body, the body is in its shade.
     */
    private fun pose(body: Piece, head: Piece, legs: Piece? = null, right: Int = 0, down: Int = 0, sunk: Int = 0): List<String> {
        val out = List(art.height) { CharArray(W) { EMPTY } }
        if (legs != null) lay(out, legs)
        lay(out, body, down = sunk)
        val under = out.map { String(it) }
        lay(out, head, right, down + sunk) { y, x -> if (under[y][x] != EMPTY) out[y][x] = darker(under[y][x]) }
        return outlined(out.map { String(it) })
    }

    /** [ch], one shade darker. */
    private fun darker(ch: Char): Char {
        val ramp = art.ramps.firstOrNull { ch in it } ?: return ch
        return ramp[(ramp.indexOf(ch) + 1).coerceAtMost(ramp.length - 1)]
    }

    /** [head] with the eye shut: a little bow, its ends up. */
    private fun shut(head: Piece): Piece {
        if (eyesHidden) return head
        val rows = head.rows.map { it.toCharArray() }
        val r = art.eyeRow - head.top
        val c = art.eyeCol
        for (y in r - 1..r + 1) for (x in 0..1) rows[y][c + x] = art.lid[x]
        rows[r][c - 1] = EYE
        rows[r + 1][c] = EYE
        rows[r + 1][c + 1] = EYE
        rows[r][c + 2] = EYE
        return Piece(head.top, rows.map { String(it) })
    }

    /** The colour of sprite character [ch] (an outline's depends on what it is round: see [picture]). */
    fun color(ch: Char) = if (ch == OUTLINE_CHAR) OUTLINE else Cars.PROPS[ch] ?: art.colors.getValue(ch)

    /** The outline's colour beside [ch]: a dark shade of its own; a car's in [paint]. */
    private fun line(ch: Char, paint: IntArray?): Int = when (ch) {
        in Cars.PAINT -> Cars.edge(paint ?: Cars.PAINTS[0])
        in Cars.PROPS -> Cars.EDGE
        else -> lines.getOrPut(ch) { art.lines.entries.firstOrNull { ch in it.key }?.value ?: OUTLINE }
    }
    private val lines = HashMap<Char, Int>()

    /** The car paints that don't look like this animal ([Cars.paintsFor]). */
    val carPaints by lazy(LazyThreadSafetyMode.NONE) { Cars.paintsFor(stand, ::color) }

    /** The frames drawn so far, facing right and left, and the paint of the cars among them. */
    private val pictures = List(2) { IdentityHashMap<List<String>, Bitmap>() }
    private var painted: IntArray? = null

    /** [rows], one of the frames, as a picture of a pixel each, facing right or [left]; a car's in [paint]. */
    fun picture(rows: List<String>, left: Boolean, paint: IntArray? = null): Bitmap {
        if (paint != null && paint !== painted) {
            for (style in cars) for (car in style) for (side in pictures) side.remove(car)
            painted = paint
        }
        return pictures[if (left) 1 else 0].getOrPut(rows) {
            val w = rows[0].length
            val px = IntArray(w * rows.size)
            for ((y, row) in rows.withIndex()) for ((x, ch) in row.withIndex()) {
                if (ch != EMPTY) px[y * w + if (left) w - 1 - x else x] = shade(rows, x, y, paint)
            }
            createBitmap(w, rows.size).also { it.setPixels(px, 0, w, 0, 0, w, rows.size) }
        }
    }

    /** The colour of the pixel in column [x], row [y] of the frame [rows]. */
    internal fun shade(rows: List<String>, x: Int, y: Int, paint: IntArray? = null): Int {
        val ch = rows[y][x]
        if (ch in Cars.PAINT) return (paint ?: Cars.PAINTS[0])[ch - Cars.PAINT.first]
        if (ch != OUTLINE_CHAR) return color(ch)
        // What it is round: below it, else beside it, else above.
        for ((dx, dy) in AROUND) {
            val next = rows.getOrNull(y + dy)?.getOrNull(x + dx) ?: continue
            if (next != EMPTY && next != OUTLINE_CHAR) return line(next, paint)
        }
        return OUTLINE
    }

    /** All frames of the sprite ([W] wide; the [cars] are wider and checked on their own). */
    internal val frames: List<List<String>> get() =
        listOf(stand, lookFrame, sit, lie, lieRest, lieLook, blink, sleep, sitSing, crouch, dizzy) +
            cycle + (0..MAX_DIP + 1).map(::graze)

    companion object {
        const val W = 34
        /** The eyes' colour, in every sprite. */
        private const val EYE = 'K'

        /** How far an animal lowers its head to eat a flower, at most (it bobs one row further as it chews). */
        const val MAX_DIP = 13
        private const val EMPTY = '.'
        private const val OUTLINE_CHAR = '#'
        /** The outline's colour, where nothing else is said. */
        private const val OUTLINE = 0xFF2B211C.toInt()
        /** A foot on the ground passes 1.8 sprite pixels a step: [frameMs] times [speed]. */
        private const val STRIDE_MS = 1_800L
        private val AROUND = listOf(0 to 1, -1 to 0, 1 to 0, 0 to -1)

        /** Lays [piece] over [out], moved [right] and [down]; calls [beside] for each pixel next to it that it doesn't cover. */
        internal fun lay(out: List<CharArray>, piece: Piece, right: Int = 0, down: Int = 0, beside: ((Int, Int) -> Unit)? = null) {
            // Whether the piece covers row [y], column [x] of the picture.
            fun covers(y: Int, x: Int) = piece.rows.getOrNull(y - down - piece.top)?.getOrNull(x - right)?.let { it != EMPTY } == true
            for ((r, row) in piece.rows.withIndex()) for ((c, ch) in row.withIndex()) {
                val y = r + piece.top + down
                val x = c + right
                if (ch == EMPTY || y !in out.indices || x !in out[0].indices) continue
                out[y][x] = ch
                if (beside != null) for ((dx, dy) in AROUND) {
                    if (y + dy in out.indices && x + dx in out[0].indices && !covers(y + dy, x + dx)) beside(y + dy, x + dx)
                }
            }
        }

        /** [rows] with an empty row above and below, and the outline. */
        internal fun outlined(rows: List<String>): List<String> {
            val w = rows.first().length
            require(rows.all { it.length == w }) { "every row must be $w wide" }
            val grid = listOf(".".repeat(w)) + rows + listOf(".".repeat(w))
            // Whether the pixel at [x], [y] is part of the sprite.
            fun filled(x: Int, y: Int) = grid.getOrNull(y)?.getOrNull(x)?.let { it != EMPTY } == true
            return grid.mapIndexed { y, row ->
                String(CharArray(w) { x ->
                    when {
                        row[x] != EMPTY -> row[x]
                        filled(x - 1, y) || filled(x + 1, y) || filled(x, y - 1) || filled(x, y + 1) -> OUTLINE_CHAR
                        else -> EMPTY
                    }
                })
            }
        }

        val ALEX = Species("alex", speed = 24, AnimalArt.ALEX)
        val SCHIBU = Species("schibu", speed = 18, AnimalArt.SCHIBU)
        val SCHIMBA = Species("schimba", speed = 22, AnimalArt.SCHIMBA)
        val NIBU = Species("nibu", speed = 14, AnimalArt.NIBU)
        val SCHEEPU = Species("scheepu", speed = 14, AnimalArt.SCHEEPU)
        /** She comes only on Gai Tihar, so she is not one of [ALL]. */
        val COW = Species("cow", speed = 15, AnimalArt.COW)

        val ALL = listOf(SCHIBU, ALEX, SCHIMBA, NIBU, SCHEEPU)

        /** The species saved as [key], or null. */
        fun named(key: String) = ALL.firstOrNull { it.key == key }

        /** The animals of the older versions, as the ones that took their place. */
        private val OLD_KEYS = mapOf(
            "llama" to listOf("schibu"), "dog" to listOf("alex"), "snow_leopard" to listOf("schimba"),
            "sheep" to listOf("nibu", "scheepu"),
        )

        /** The picked animals of a saved choice (null: nothing saved, so all), old names carried over. */
        fun picked(saved: Set<String>?): List<Species> {
            if (saved == null) return ALL
            val keys = saved.flatMap { OLD_KEYS[it] ?: listOf(it) }.toSet()
            val kinds = ALL.filter { it.key in keys }
            // Only animals that no longer exist were picked: back to all of them.
            return if (kinds.isEmpty() && saved.isNotEmpty()) ALL else kinds
        }
    }
}
