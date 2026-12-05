package com.brownllama.continuum.keyboard

import android.graphics.Canvas
import android.graphics.Paint
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * One kind of animal that visits the keyboard: a pixel sprite facing right, [W] pixels wide, and
 * how fast it walks ([speed] sprite pixels a second, a new leg frame every [frameMs]).
 *
 * The sprite is [body] over one of three [legs] row sets (standing, step, other step). [look] is
 * the whole body again with the head turned to you. Each character is a [colors] key; "." is empty.
 * Every frame gets a dark outline round its silhouette ([outlined]), so a pale animal still shows
 * on a light keyboard and each kind has a shape of its own.
 */
internal class Species(
    val key: String, val speed: Int, val frameMs: Long, private val colors: Map<Char, Int>,
    body: List<String>, look: List<String>, legs: List<List<String>>,
    /** The head, for grazing: the body's pixels from column [headFrom] on, in its rows up to [headTo]. */
    private val headFrom: Int, private val headTo: Int,
) {
    val stand = outlined(body + legs[0])
    val lookFrame = outlined(look + legs[0])
    /** Step, pass, step, pass. */
    val cycle = listOf(outlined(body + legs[1]), stand, outlined(body + legs[2]), stand)
    val height = stand.size

    /** Sitting: the back end down on the hind legs, a hind paw forward (on its way to lying down, and singing). */
    val sit = outlined(sat(body, legs[0]))
    /** Lying down, legs folded under, front paws out; with the head resting on them; looking at you. */
    val lie = outlined(lain(body, legs[0], 0))
    val lieRest = outlined(lain(body, legs[0], 1))
    val lieLook = outlined(lain(look, legs[0], 0))
    /** Standing with its eyes shut: the eyes' top row (the highest black in the head) the face's colour. */
    val blink = outlined(closedEyes(body) + legs[0])
    /** Crouching, to jump or as it lands: a pixel lower, the legs bent. */
    val crouch = outlined(listOf(".".repeat(W)) + body + legs[0].drop(1))
    /** Dizzy after chasing its tail: standing, eyes shut. */
    val dizzy = outlined(closedEyes(body) + legs[0])
    /** Asleep: lying down, head on its paws, eyes shut. Singing: sitting, eyes shut. */
    val sleep = outlined(lain(closedEyes(body), legs[0], 1))
    val sitSing = outlined(sat(closedEyes(body), legs[0]))
    /** In a car: each [Cars.Style], its wheels as drawn and a quarter turn on ([Cars.W] wide). */
    val cars = Cars.Style.entries.map { style ->
        listOf(false, true).map { outlined(Cars.build(body, headFrom, headTo, style, it)) }
    }

    /** [rows] with [art] drawn over them from row [top], column [left] (its '.' leave what is there). */
    private fun over(rows: List<String>, art: List<String>, top: Int, left: Int): List<String> {
        val out = rows.map { it.toCharArray() }
        for ((i, row) in art.withIndex()) for ((c, ch) in row.withIndex()) if (ch != '.') out[top + i][left + c] = ch
        return out.map { String(it) }
    }

    private fun closedEyes(top: List<String>): List<String> {
        val r = (0..headTo).first { row -> (headFrom until W).any { top[row][it] == EYE } }
        return top.mapIndexed { y, row ->
            if (y != r) row else String(CharArray(W) { c ->
                // The face beside the eye: the first pixel to its left that isn't eye too.
                if (c >= headFrom && row[c] == EYE) row.substring(0, c).trimEnd(EYE).last() else row[c]
            })
        }
    }

    /** [top] sitting: the body behind the front legs sinks, the further back the lower, onto the ground. */
    private fun sat(top: List<String>, legs: List<String>): List<String> {
        val rows = top + legs
        val out = Array(rows.size) { CharArray(W) { '.' } }
        for (c in 0 until W) {
            val sink = when { c <= 7 -> 3; c <= 9 -> 2; c <= 11 -> 1; else -> 0 }
            for (r in rows.indices) {
                // The hind legs fold away under it.
                if (r >= top.size && c < FRONT_LEGS) continue
                val ch = rows[r][c]
                if (ch != '.' && r + sink < rows.size) out[r + sink][c] = ch
            }
        }
        // A hind paw forward, on the ground.
        val paw = legs.last()[7]
        for (c in 9..11) if (out.last()[c] == '.') out.last()[c] = paw
        return out.map { String(it) }
    }

    /** [top] lying down: all of it down on the ground (the head [dip] rows more), front paws out in front. */
    private fun lain(top: List<String>, legs: List<String>, dip: Int): List<String> {
        val out = Array(top.size + legs.size) { CharArray(W) { '.' } }
        for (r in top.indices) for (c in 0 until W) {
            val ch = top[r][c]
            val down = legs.size + if (r <= headTo && c >= headFrom) dip else 0
            if (ch != '.' && r + down < out.size) out[r + down][c] = ch
        }
        val paw = legs.last()[15]
        for (c in 14..19) if (out.last()[c] == '.') out.last()[c] = paw
        return out.map { String(it) }
    }

    /** Standing with the head lowered by 0..[MAX_DIP] + 1 rows (over the body, in front of it), to eat. */
    private val grazing = (0..MAX_DIP + 1).map { lowered(body + legs[0], it) }

    /**
     * The mouth, facing right: the lowest pixel of the head's two front columns (the frontmost if
     * both go as low). [mouthCol] is its column; [mouthLift], with the head up, how many rows it is
     * above the bottom of the frame (where the feet stand). Lowered by d rows, it is d less.
     */
    val mouthCol: Int
    val mouthLift: Int

    init {
        var front = -1
        for (r in 0..headTo) for (c in headFrom until W) if (body[r][c] != '.') front = maxOf(front, c)
        var row = -1
        var col = -1
        for (c in maxOf(headFrom, front - 1)..front) for (r in 0..headTo) {
            if (body[r][c] != '.' && r >= row) { row = r; col = c }
        }
        require(row >= 0) { "$key: no head at column $headFrom, rows 0..$headTo" }
        mouthCol = col
        // The frame has an empty row above the body (the outline's), and the mouth pixel itself.
        mouthLift = height - 1 - (row + 1)
    }

    /** The grazing frame with the head [dip] rows down (see [MAX_DIP]). */
    fun graze(dip: Int) = grazing[dip.coerceIn(0, MAX_DIP + 1)]

    /** [rows] with the head moved [dip] rows down, drawn over what is there, then outlined. */
    private fun lowered(rows: List<String>, dip: Int): List<String> {
        val out = Array(rows.size) { r -> CharArray(W) { c -> if (r <= headTo && c >= headFrom) '.' else rows[r][c] } }
        for (r in 0..headTo) for (c in headFrom until W) {
            val ch = rows[r][c]
            if (ch != '.' && r + dip < rows.size) out[r + dip][c] = ch
        }
        return outlined(out.map { String(it) })
    }

    fun color(ch: Char) = if (ch == OUTLINE_CHAR) OUTLINE else Cars.PROPS[ch] ?: colors.getValue(ch)

    /** The car paints that don't look like this animal ([Cars.paintsFor]). */
    val carPaints = Cars.paintsFor(body) { colors.getValue(it) }

    /** All frames of the sprite ([W] wide; the [cars] are wider and checked on their own): what the tests check, and what a new animal has to get right. */
    internal val frames: List<List<String>> get() =
        listOf(stand, lookFrame, sit, lie, lieRest, lieLook, blink, sleep, sitSing, crouch, dizzy) +
            cycle + grazing

    companion object {
        const val W = 24
        /** The front legs' first column: the ones behind it are the hind legs. */
        private const val FRONT_LEGS = 12
        /** The eyes' (and noses') colour, in every sprite. */
        private const val EYE = 'K'


        /** How far an animal lowers its head to eat a flower, at most (it bobs one row further as it chews). */
        const val MAX_DIP = 9
        private const val OUTLINE_CHAR = '#'
        private const val OUTLINE = 0xFF2B211C.toInt()

        /**
         * [rows] with an empty row above and below, and the outline: every empty cell right, left,
         * above or below a coloured one. The sprites keep their own first and last column empty.
         */
        internal fun outlined(rows: List<String>): List<String> {
            val w = rows.first().length
            require(rows.all { it.length == w }) { "every row must be $w wide" }
            val grid = listOf(".".repeat(w)) + rows + listOf(".".repeat(w))
            fun filled(x: Int, y: Int) = grid.getOrNull(y)?.getOrNull(x)?.let { it != '.' } == true
            return grid.mapIndexed { y, row ->
                String(CharArray(w) { x ->
                    when {
                        row[x] != '.' -> row[x]
                        filled(x - 1, y) || filled(x + 1, y) || filled(x, y - 1) || filled(x, y + 1) -> OUTLINE_CHAR
                        else -> '.'
                    }
                })
            }
        }

        // Facing right. Far legs are a shade darker, so the four legs read apart. Rows are written with
        // dots for empty cells and keep one empty column on each side (the outline goes there).
        /** Alex, the golden puppy: floppy ears, a big black nose, a brown patch on his back, a brown striped tail. */
        val ALEX = Species(
            "alex", speed = 17, frameMs = 110L,
            headFrom = 12, headTo = 8,
            colors = mapOf('B' to 0xFFF3D58E.toInt(), 'L' to 0xFFFBEBC4.toInt(), 'D' to 0xFFDDB566.toInt(), 'P' to 0xFF8D5B2E.toInt(), 'K' to 0xFF1C1511.toInt()),
            body = listOf(
                "...............BBBB.....",
                "..............BBBBBBB...",
                ".............BDBBBBLBB..",
                "............BDDDBBBKBB..",
                "...PP.......DDDDBBBKBBB.",
                "..LL........DDDDBBBBLKK.",
                "..PP..BPPPBBDDDDBBBLLKK.",
                "..PPBBPPPPPBDDDDBBBLLLL.",
                "...PPBPPPPPBDDDDBBBBLL..",
                "...BBBBPPPBBBDDBBBB.....",
                "...BBBBBBBBBBBBB........",
                "...BBBBBBBBBBBBB........",
                ".....DDDDDDDDD..........",
            ),
            look = listOf(
                "...............BBBBB....",
                "..............BBBBBBB...",
                ".............DBLBBBBLD..",
                "............DDDKBBBBKDD.",
                "...PP.......DDDKBBBBKDD.",
                "..LL.......DDDDBKKKBDDD.",
                "..PP..BPPPBDDDDLKKKLDDD.",
                "..PPBBPPPPPBDDDLLLLLDDD.",
                "...PPBPPPPPBDDDLLLLLDDD.",
                "...BBBBPPPBBDDBBBLBB.DD.",
                "...BBBBBBBBBBBBB........",
                "...BBBBBBBBBBBBB........",
                ".....DDDDDDDDD..........",
            ),
            legs = listOf(
                listOf(
                    "....DD.BB...DD.BB.......",
                    "....DD.BB...DD.BB.......",
                    "....DD.LL...DD.LL.......",
                ),
                listOf(
                    "....DD.BB...DD.BB.......",
                    ".....DDBB...DD..LL......",
                    ".......LL...DD..........",
                ),
                listOf(
                    "....DD.BB...DD.BB.......",
                    "....DD..LL...DDBB.......",
                    "....DD.........LL.......",
                ),
            ),
        )
        /** Schibu, the llama: fluffy orange wool all over, a very long straight neck with a small red scarf, a tan face, tall banana ears. */
        val SCHIBU = Species(
            "schibu", speed = 13, frameMs = 140L,
            headFrom = 13, headTo = 8,
            colors = mapOf('O' to 0xFFD9822F.toInt(), 'o' to 0xFFB3621D.toInt(), 'H' to 0xFFF0AC5E.toInt(), 'T' to 0xFFD9B88E.toInt(), 't' to 0xFFBB966B.toInt(), 'F' to 0xFFEBD3AE.toInt(), 'K' to 0xFF1C1511.toInt(), 'R' to 0xFFD6303F.toInt(), 'r' to 0xFF9E1F2C.toInt()),
            body = listOf(
                "................T..T....",
                "...............TT.TT....",
                "...............TOOTFF...",
                "...............TOOTFFF..",
                "...............FOFFKFF..",
                "..............OFFFFKFFK.",
                "..............OOOFFFFtt.",
                "..............OOOOO.....",
                ".............OOOOOO.....",
                ".............RRRRRRR....",
                ".......OO....rrrrrrr....",
                "..HoOOOOOOOOO.oOORRO....",
                ".OOOOOOOOOHOOOOOORr.....",
                ".OOOOOOHooHOOoOOHRrO....",
                ".OOOoOOOOOOHOOoOHO......",
                "...OOOOOHoOOOOOOOO......",
                "....oooooooooOOO........",
            ),
            look = listOf(
                "...............T....T...",
                "..............T.OOO..T..",
                "..............TOOOOO.T..",
                "..............TFOOOF.T..",
                "...............FKFFK....",
                "..............OFKFFK.O..",
                "..............OFFFFF.O..",
                "...............FFKKF....",
                "...............OFttO....",
                "..............RRRRRRR...",
                ".......OO.....rrrrrrr...",
                "..HoOOOOOOOOO.oOORRO....",
                ".OOOOOOOOOHOOO.OORrHO...",
                ".OOOOOOHooHOOoOOHRrOO...",
                ".OOOoOOOOOOHOOoOHOOOHH..",
                "...OOOOOHoOOOOOOOOOOo...",
                "....oooooooo...OHOOO....",
            ),
            legs = listOf(
                listOf(
                    "....oo.OO...oo.OO.......",
                    "....oo.OO...oo.OO.......",
                    "....oo.OO...oo.OO.......",
                ),
                listOf(
                    "....oo.OO...oo.OO.......",
                    ".....ooOO...oo..OO......",
                    ".......OO...oo..........",
                ),
                listOf(
                    "....oo.OO...oo.OO.......",
                    "....oo..OO...ooOO.......",
                    "....oo.........OO.......",
                ),
            ),
        )
        /** Schimba, the leopard cub, a plush: golden with big black spots, round ears, a white muzzle, chest and paws, a pink nose. */
        val SCHIMBA = Species(
            "schimba", speed = 16, frameMs = 120L,
            headFrom = 13, headTo = 7,
            colors = mapOf('Y' to 0xFFEBA622.toInt(), 'y' to 0xFFC98512.toInt(), 'S' to 0xFF2A2220.toInt(), 'W' to 0xFFFBF6EA.toInt(), 'P' to 0xFFE69A9A.toInt(), 'K' to 0xFF1C1511.toInt()),
            body = listOf(
                "..............YY....YY..",
                ".............YWWY..YWWY.",
                ".............YYYYYYYYYY.",
                ".............YSSYYYYSSY.",
                ".S...........YYYYYYKKYY.",
                ".Y...YYYYYYYYYSYYYYKKYS.",
                "..YYYYSSYYYYSYYYYYWWWWP.",
                "..YYYSSYYYSSYYYYYYYWWWW.",
                "..YYYSYYYYSSYYYWWW......",
                "..YYYYYSSYYYYYWWWW......",
                "...YYYYYYYSYYWWWWY......",
                "....YYYYYYYYWWWWY.......",
                ".....yyyyyyyyy..........",
            ),
            look = listOf(
                "..............YY....YY..",
                ".............YWWY..YWWY.",
                ".............YYYYYYYYYY.",
                ".............YSSYYYYSSY.",
                ".S...........YYKKYYKKYY.",
                ".Y...YYYYYYYYYYKKYYKKYY.",
                "..YYYYSSYYYYSYYYWWWWWYY.",
                "..YYYSSYYYSSYYYYWWPWWYY.",
                "..YYYSYYYYSSYYYWWW......",
                "..YYYYYSSYYYYYWWWW......",
                "...YYYYYYYSYYWWWWY......",
                "....YYYYYYYYWWWWY.......",
                ".....yyyyyyyyy..........",
            ),
            legs = listOf(
                listOf(
                    "...yy..YYY..yy..YYY.....",
                    "...yy..YYY..yy..YYY.....",
                    "...WWW.WWWW.WWW.WWWW....",
                ),
                listOf(
                    "...yy..YYY..yy..YYY.....",
                    "...yy...YYY.yy...YYY....",
                    "...WWW..WWWW......WWWW..",
                ),
                listOf(
                    "...yy..YYY..yy..YYY.....",
                    "....yy.YYY...yy.YYY.....",
                    "....WWWWWWW...WWW.......",
                ),
            ),
        )
        /** Nibu, the sheep with the bell: cream wool, big floppy ears, a green ribbon and golden bell, brown boots. */
        val NIBU = Species(
            "nibu", speed = 10, frameMs = 150L,
            headFrom = 12, headTo = 9,
            colors = mapOf('C' to 0xFFFBF0D8.toInt(), 'D' to 0xFFE3D2AE.toInt(), 'F' to 0xFFFFF8EC.toInt(), 'E' to 0xFFC48A5C.toInt(), 'K' to 0xFF1C1511.toInt(), 'N' to 0xFFE8A0A0.toInt(), 'G' to 0xFF1F8A4C.toInt(), 'g' to 0xFF45BC7A.toInt(), 'Y' to 0xFFE3A82F.toInt(), 'R' to 0xFF8B5A33.toInt()),
            body = listOf(
                "..............CCCCCC....",
                ".............CCCCCCCC...",
                ".............CCCCCCCCC..",
                "............CDDCCCCCCC..",
                "............DDDDCFFFFFC.",
                ".......CCCC.DDEDFFFFKFC.",
                "...CCCCCCCCCDEEEFFFFKFF.",
                "..CCCCCCCDCCDEEEFFFFFFN.",
                "..CCCDCCCCCCDDEDFFFFFN..",
                "..CCCCCCCCCCDDDCCFFFF...",
                ".CCCCCCCCCCCCCCGg..gG...",
                "..CCDCCDCCCCCCCCGGGG....",
                "...CCCCCCCCDCC...YY.....",
                ".....CCCCCCCC....YY.....",
            ),
            look = listOf(
                "...............CCCCC....",
                "..............CCCCCCCC..",
                ".............CCCCCCCCC..",
                "............DCCCFFFCCCD.",
                "...........DDDCFFFFFCDD.",
                ".......CCCCDDEDKFFFFKED.",
                "...CCCCCCCCDEEDKFFFFKEE.",
                "..CCCCCCCDCDEEDFFFFFDEE.",
                "..CCCDCCCCCDEEDFFNNFFEE.",
                "..CCCCCCCCCDDECFFNFF.ED.",
                ".CCCCCCCCCCCDCGCC....GD.",
                "..CCDCCDCCCCCCCGGGGGG...",
                "...CCCCCCCCDCC...YY.....",
                ".....CCCCCCCC....YY.....",
            ),
            legs = listOf(
                listOf(
                    "....CC.DD...DD.CC.......",
                    "....RR.RR...RR.RR.......",
                    "....RR.RR...RR.RR.......",
                ),
                listOf(
                    "....RR.DD...DD.RR.......",
                    ".....RRRR...RR..RR......",
                    ".......RR...RR..........",
                ),
                listOf(
                    "....CC.RR...RR.CC.......",
                    "....RR..RR...RRRR.......",
                    "....RR.........RR.......",
                ),
            ),
        )
        /** Scheepu, the sheep in the green shirt: white curly wool, pink ears and feet, a pink cord on the shirt. */
        val SCHEEPU = Species(
            "scheepu", speed = 10, frameMs = 150L,
            headFrom = 13, headTo = 9,
            colors = mapOf('W' to 0xFFF6F3EC.toInt(), 'D' to 0xFFD6D1C6.toInt(), 'F' to 0xFFFFF3EC.toInt(), 'P' to 0xFFF28CAE.toInt(), 'K' to 0xFF1C1511.toInt(), 'G' to 0xFF1E9244.toInt(), 'g' to 0xFF136B2C.toInt(), 'R' to 0xFFE5509A.toInt()),
            body = listOf(
                "...............W.WW.....",
                ".............WWWWWWWW...",
                "............WWPPWWWWWWW.",
                "............WWPWWFFFFW..",
                "............WWWWFFFFFF..",
                ".....WW.WWW.WWWWFFFFKFF.",
                "...WWDWWgggggWWWFFFFKFF.",
                "...WWW.GRGGGGWWWFFFFFPP.",
                ".WWWDWGGGRGGGWGWFFFFFF..",
                ".WWWWWGGGGRGGGGWWWFFF...",
                "..WDWWGGGGGRGGGWW.......",
                "..WWWWGGGGGGRGGWD.......",
                "..WWWDgggggggggD........",
                ".....WWWWWWWWW..........",
            ),
            look = listOf(
                "...............W.WW.....",
                "..............WWWWWWW...",
                "...........WWWWWWWWWWWW.",
                "..........WWPPWWFFFWWPP.",
                "...........WWWWFFFFFWWW.",
                ".....WW.WWW.WWFKFFFFKWW.",
                "...WWDWWgggggWFKFFFFKWW.",
                "...WWW.GRGGGGWFFFFFFFW..",
                ".WWWDWGGGRGGGWFFFPPFF...",
                ".WWWWWGGGGRGGGGFFPFFW...",
                "..WDWWGGGGGRGGGWW.......",
                "..WWWWGGGGGGRGGWD.......",
                "..WWWDgggggggggD........",
                ".....WWWWWWWWW..........",
            ),
            legs = listOf(
                listOf(
                    "....WW.DD...DD.WW.......",
                    "....WW.DD...DD.WW.......",
                    "....PP.PP...PP.PP.......",
                ),
                listOf(
                    "....WW.DD...DD.WW.......",
                    ".....PPDD...DD..PP......",
                    ".......PP...PP..........",
                ),
                listOf(
                    "....WW.DD...DD.WW.......",
                    "....WW..PP...PPWW.......",
                    "....PP.........PP.......",
                ),
            ),
        )

        val ALL = listOf(SCHIBU, ALEX, SCHIMBA, NIBU, SCHEEPU)

        fun named(key: String) = ALL.firstOrNull { it.key == key }

        /**
         * The animals of the older versions, as the ones that took their place: the llama is Schibu,
         * the dog Alex, the snow leopard Schimba, the sheep Nibu and Scheepu. The cat and the turtle
         * are gone, so a choice that was only those is no choice at all.
         */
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

/**
 * Setting "How often" for the visiting animals: [gapMs] from one visit to when the next is due
 * (null: once each time the keyboard opens), and how soon after the keyboard opens a due one comes.
 */
internal enum class AnimalFrequency(val key: String, val gapMs: LongRange?, val openMs: LongRange) {
    ALWAYS("always", null, 1_000L..2_000L),
    SOMETIMES("sometimes", 3 * 60_000L..6 * 60_000L, 2_000L..6_000L),
    RARELY("rarely", 45 * 60_000L..75 * 60_000L, 2_000L..6_000L);

    companion object {
        fun named(key: String?) = entries.firstOrNull { it.key == key } ?: ALWAYS
    }
}

/**
 * What a visiting animal does at a stop: looks at you, blinks, lies down, naps (z's floating up),
 * looks at you lovingly (hearts), sings (notes), hops for joy, or chases its tail (and stands
 * there dizzy after). [STAND] is only for the car's stops and when no act is picked. [ms]: how
 * long, at least and at most.
 */
internal enum class Pose(val key: String, val ms: LongRange) {
    STAND("stand", 700L..2_200L), LOOK("look", 1_000L..2_200L), BLINK("blink", 1_000L..2_200L),
    LIEDOWN("liedown", 3_000L..5_000L), SLEEP("sleep", 4_000L..6_000L), LOVE("love", 1_500L..2_500L),
    SING("sing", 2_500L..4_000L), HOP("hop", 1_440L..1_441L), SPIN("spin", 2_400L..3_000L),
}

/**
 * Setting "Acts" (Settings → Animation): what the visiting animals may do. The [poses] at their
 * stops, and on their way: whether a visit may be in the car ([drive]), whether they trot and run
 * ([hurry]), whether they turn back for a bit ([turn]). Everything by default.
 */
internal class AnimalActs(val poses: Set<Pose>, val drive: Boolean, val hurry: Boolean, val turn: Boolean) {
    /** Whether anything is picked that happens on foot: else, with [drive] picked, every visit is a drive. */
    val walks: Boolean get() = poses.isNotEmpty() || hurry || turn

    companion object {
        const val DRIVE = "drive"
        const val HURRY = "hurry"
        const val TURN = "turn"
        /** The acts at stops that can be picked (standing is what is left when none are). */
        private val POSES = Pose.entries - Pose.STAND
        /** Every act's key, in the settings list's order. */
        val KEYS = POSES.map { it.key } + listOf(DRIVE, HURRY, TURN)
        val ALL = AnimalActs(POSES.toSet(), drive = true, hurry = true, turn = true)

        /** The acts of a saved choice (null: nothing saved, so all of them). */
        fun picked(saved: Set<String>?): AnimalActs = if (saved == null) ALL else AnimalActs(
            POSES.filter { it.key in saved }.toSet(), DRIVE in saved, HURRY in saved, TURN in saved,
        )
    }
}

/**
 * The animal walking across the keys now and then (setting "Animal visits"), [px] screen pixels per
 * sprite pixel, drawn see-through over the keys. It only draws: touches go to the keys underneath,
 * so it keeps walking while you type.
 *
 * A visit: in from one side along the row whose bottom is at [start]'s feet, 1–3 stops at random
 * spots, out the other side. At each stop it does one [Pose], picked at random. Setting off again
 * it sometimes trots or runs a little way, and now and then it turns back for a bit before going
 * on. Some visits are a drive instead: in one of the [Cars], painted unlike the animal, straight
 * across, bumping along with puffs of exhaust, no stops and nothing else on the way.
 * [KeyboardView] decides when one comes, which animal and which row.
 *
 * Walking on the grass, it eats the flowers of [meadow] it comes to: it stops with its mouth on
 * the flower, lowers its head to it ([Species.graze]) and chews, bobbing its head, while the flower
 * goes bite by bite ([Flower.bites]); then it walks on.
 */
internal class Animal(private val px: Float) {

    var visiting = false
        private set

    /** The flowers in the grass it walks on; null (or no grass under it) and it eats nothing. */
    var meadow: Meadow? = null

    /** What it may do (setting "Acts"), and the cars it may drive (setting "Cars"; none: it doesn't drive). */
    var acts = AnimalActs.ALL
    var cars: List<Cars.Style> = Cars.Style.entries

    private var species = Species.SCHIBU
    private var x = 0f
    private var feet = 0f
    private var dir = 1
    private var frame = 0
    private var frameMs = 0L
    private var stopsLeft = 0
    /** Where the next stop is (x), or null when there are no stops left. */
    private var stopAt: Float? = null
    /** While stopped: since when, until when, what it is doing and which of its looks ([variant]). */
    private var stopStart = 0L
    private var stopUntil = 0L
    private var pose = Pose.STAND
    private var variant = 0
    /** Walked back a little after a stop: at the next one it turns round again and goes on. */
    private var turnedBack = false
    /** Trotting or running ([pace] times its walk) until [paceUntil]. */
    private var pace = 1f
    private var paceUntil = 0L
    /** This visit is a drive, since [driveStart] (for its puffs of exhaust), in [car] painted [paint3]. */
    private var driving = false
    private var driveStart = 0L
    private var car = 0
    private var paint3 = Cars.PAINTS[0]
    private var lastAt = 0L
    private val paint = Paint()
    /** How many sprite pixels its feet are above the ground of the grass (0: not on grass). */
    private var groundRows = 0
    /** The flower it is eating, since [eatStart], with its head [dip] rows down. */
    private var meal: Flower? = null
    private var eatStart = 0L
    private var dip = 0

    /** The car it drives this visit, for tests. */
    internal val carStyle: Cars.Style get() = Cars.Style.entries[car]

    /** The flower it is eating, for tests. */
    internal val eating: Flower? get() = meal

    /** What it is doing at a stop (null: walking or eating), for tests. */
    internal fun posing(now: Long): Pose? = if (meal == null && now < stopUntil) pose else null

    /** Whether this visit is in the car, how fast it goes, and whether it is walking back, for tests. */
    internal val inCar: Boolean get() = driving
    internal val speedNow: Float get() = pace
    internal val goingBack: Boolean get() = turnedBack

    /** The grid column (of [px]-wide columns from the left edge) of its sprite's left edge. */
    internal val gridLeft: Int get() = floor(x / px).toInt()

    /** The grid column its mouth is in. */
    internal val mouthColumn: Int get() = gridLeft + mouthOffset()

    /** Where the mouth is in the sprite as it faces now. */
    private fun mouthOffset() = if (dir > 0) species.mouthCol else W - 1 - species.mouthCol

    /**
     * Starts a visit of [kind] across [width], feet on [feetY]. [groundRows]: how many sprite pixels
     * that is above the ground of the grass, when it walks on grass (0: it doesn't). [drive]: in
     * the car (by default, when [acts] allow it: one visit in [DRIVE_ONE_IN], or every one when
     * driving is all that is picked).
     */
    fun start(
        kind: Species, width: Float, feetY: Float, now: Long, groundRows: Int = 0,
        drive: Boolean = acts.drive && cars.isNotEmpty() && (!acts.walks || Random.nextInt(DRIVE_ONE_IN) == 0),
    ) {
        species = kind
        dir = if (Random.nextBoolean()) 1 else -1
        // Just out of sight: a car is longer than the animal in it.
        x = if (dir > 0) -(W + (if (drive) CAR_MORE else 0)) * px else width + (if (drive) CAR_MORE else 0) * px
        feet = feetY
        frame = 0
        frameMs = 0L
        // A drive goes straight across: no stops.
        stopsLeft = if (drive) 0 else 1 + Random.nextInt(3)
        stopUntil = 0L
        turnedBack = false
        driving = drive
        driveStart = now
        car = (cars.randomOrNull() ?: Cars.Style.entries.random()).ordinal
        paint3 = kind.carPaints.random()
        lastAt = now
        this.groundRows = groundRows
        meal = null
        planStop(width)
        maybeHurry(now)
        visiting = true
    }

    /** Gone at once (the keyboard changed under it). A flower it was eating grows back whole. */
    fun end() {
        visiting = false
        meal?.bites = 0
        meal = null
    }

    private fun planStop(width: Float) {
        stopAt = if (stopsLeft-- > 0) x + dir * width * (0.12f + Random.nextFloat() * 0.23f) else null
    }

    /** Setting off: sometimes it trots (1.5×) or runs (2×) for a second or two, then walks again. */
    private fun maybeHurry(now: Long) {
        pace = 1f
        if (!driving && acts.hurry && Random.nextFloat() < HURRY_CHANCE) {
            pace = if (Random.nextBoolean()) 1.5f else 2f
            paceUntil = now + 1_000L + Random.nextLong(1_500L)
        }
    }

    /** After a stop: on its way, or, sometimes (with room on the keys), back a little way first. */
    private fun goOn(width: Float, now: Long) {
        when {
            turnedBack -> {
                dir = -dir
                turnedBack = false
                planStop(width)
            }
            acts.turn && Random.nextFloat() < TURN_CHANCE && (x - dir * width * 0.2f).let { it >= 0f && it + W * px <= width } -> {
                dir = -dir
                turnedBack = true
                stopAt = x + dir * width * (0.08f + Random.nextFloat() * 0.1f)
            }
            else -> planStop(width)
        }
        maybeHurry(now)
    }

    private fun speed() = species.speed * pace
    private fun legMs() = (species.frameMs / pace).toLong()

    /**
     * Moves on to [now] and draws. Returns how many ms until it next looks different (when to
     * redraw), or -1 once the visit is over.
     */
    fun draw(c: Canvas, width: Float, now: Long): Long {
        if (!visiting) return -1
        val s = species
        val dt = (now - lastAt).coerceIn(0L, MAX_STEP_MS)
        lastAt = now
        var next: Long
        val eaten = meal
        if (eaten != null) {
            val t = now - eatStart
            if (t < EAT_MS) {
                eaten.bites = (t * Flower.BITES / EAT_MS).toInt()
                next = CHEW_MS - t % CHEW_MS
            } else {
                // All gone: walk on.
                eaten.gone = true
                meal = null
                next = 1L
            }
        } else if (now < stopUntil) {
            // A still pose changes at the next tick; hopping, chasing its tail and the floaters move smoothly.
            val step = if (pose == Pose.HOP || pose == Pose.SPIN || pose.floats()) FAST_MS else TICK_MS
            next = min(stopUntil - now, step - (now - stopStart) % step)
        } else {
            if (stopUntil != 0L) {
                stopUntil = 0L
                goOn(width, now)
            }
            if (pace != 1f && now >= paceUntil) pace = 1f
            val mouthBefore = mouthColumn
            x += dir * speed() * px * dt / 1000f
            frameMs += dt
            while (frameMs >= legMs()) {
                frameMs -= legMs()
                frame = (frame + 1) % s.cycle.size
            }
            val stop = stopAt
            if (stop != null && (if (dir > 0) x >= stop else x <= stop)) {
                // Anything it may do (nothing picked: it stands).
                pose = acts.poses.randomOrNull() ?: Pose.STAND
                variant = Random.nextInt(3)
                stopStart = now
                stopUntil = now + pose.ms.first + Random.nextLong(pose.ms.last - pose.ms.first)
                pace = 1f
            }
            // Gone when all of it is out of sight (a car's front and back reach past the animal's).
            val more = if (driving) CAR_MORE * px else 0f
            if (if (dir > 0) x > width + more else x < -W * px - more) return (-1L).also { visiting = false }
            // Its mouth came to a flower: it stops right there, mouth on it, and eats it (not from the car).
            val flower = if (groundRows > 0 && !driving) meadow?.reached(mouthBefore, mouthColumn, dir) else null
            if (flower != null) {
                x = (flower.col - mouthOffset()) * px
                flower.from = dir
                meal = flower
                eatStart = now
                pace = 1f
                // Low enough that the mouth is on the flower's head (and, bobbing, still above its feet).
                dip = (s.mouthLift + groundRows - flower.row).coerceIn(1, minOf(Species.MAX_DIP, s.mouthLift - 2))
                next = 1L
            } else {
                next = if (stopUntil > now) 1L else min(legMs() - frameMs, (1000f / speed()).toLong()).coerceAtLeast(1L)
                // The car's exhaust drifts on its own.
                if (driving) next = min(next, FAST_MS)
            }
        }
        val stopped = meal == null && now < stopUntil
        val t = now - stopStart
        val tick = (t / TICK_MS).toInt()
        var face: List<String>
        var lift = 0
        var shift = 0
        var facing = dir
        when {
            // Chewing: the head bobs one row further down and back up.
            meal != null -> face = s.graze(dip + ((now - eatStart) / CHEW_MS % 2).toInt())
            driving -> {
                // Rolling smoothly along: only the wheels turn.
                face = s.cars[car][frame / 2 % 2]
            }
            !stopped -> {
                face = s.cycle[frame]
                // Walking, the body rises a pixel as the legs pass each other, and sinks as they stride: a bounce, not a glide.
                if (frame % 2 == 1) lift = 1
            }
            pose == Pose.HOP -> {
                // Three hops: crouch, up, hang, down, land in a crouch.
                val step = ((t % HOP_MS) * HOP_LIFT.size / HOP_MS).toInt()
                lift = HOP_LIFT[step]
                face = if (lift == 0) s.crouch else s.cycle[0]
            }
            pose == Pose.SPIN && t < stopUntil - stopStart - DIZZY_MS -> {
                // Round and round after its tail: running a tight circle, turning as it goes.
                val a = 2 * Math.PI * t / SPIN_MS
                shift = (SPIN_REACH * kotlin.math.sin(a)).roundToInt()
                facing = if (kotlin.math.cos(a) >= 0) dir else -dir
                face = s.cycle[(t / SPIN_LEG_MS % s.cycle.size).toInt()]
                if (t / SPIN_LEG_MS % 2 == 1L) lift = 1
            }
            else -> face = still(s, tick, ((stopUntil - now) / TICK_MS).toInt())
        }
        // Whole sprite pixels only, so it stays crisp. Each run of one colour is one rectangle.
        // A car is wider than the animal: its left edge is behind the animal (or, facing left, in front of it).
        val wide = face[0].length
        val carBack = if (wide == W) 0 else if (facing > 0) Cars.BACK else wide - W - Cars.BACK
        val left = (floor(x / px) + shift - carBack) * px
        val top = feet - (face.size + lift) * px
        for (r in face.indices) {
            val row = face[r]
            fun at(col: Int) = row[if (facing > 0) col else wide - 1 - col]
            var col = 0
            while (col < wide) {
                val ch = at(col)
                var end = col + 1
                if (ch != '.') {
                    while (end < wide && at(end) == ch) end++
                    // A car's paint is this drive's.
                    paint.color = if (driving && ch in '0'..'2') paint3[ch - '0'] else s.color(ch)
                    paint.alpha = ALPHA
                    c.drawRect(left + col * px, top + r * px, left + end * px, top + (r + 1) * px, paint)
                }
                col = end
            }
        }
        if (stopped) {
            if (pose.floats()) floaters(c, s, left, top, t)
            if (pose == Pose.SPIN && t >= stopUntil - stopStart - DIZZY_MS) stars(c, s, left, top, t)
        }
        if (driving && !stopped && meal == null) exhaust(c, left, wide, now - driveStart)
        return max(1L, next)
    }

    private fun Pose.floats() = this == Pose.SLEEP || this == Pose.LOVE || this == Pose.SING

    /** A little shape ([art]: '.' empty), its [color] at [alpha], with the outline round it, its top left at [x0], [y0]. */
    private fun shape(c: Canvas, art: List<String>, color: Int, alpha: Int, x0: Float, y0: Float, outline: Boolean = true) {
        // The outline first (each pixel's square, a pixel bigger all round), then the shape over it.
        for (pass in (if (outline) 0 else 1)..1) for ((r, row) in art.withIndex()) for ((cc, ch) in row.withIndex()) {
            if (ch == '.') continue
            paint.color = if (pass == 0) OUTLINE_COLOR else color
            paint.alpha = alpha
            val o = if (pass == 0) px else 0f
            c.drawRect(x0 + cc * px - o, y0 + r * px - o, x0 + (cc + 1) * px + o, y0 + (r + 1) * px + o, paint)
        }
    }

    /** The column above its head, as it faces now. */
    private fun headCol(s: Species) = if (dir > 0) s.mouthCol - 3 else W - 1 - s.mouthCol

    /**
     * What floats up from its head at the stop, [t] ms in: z's asleep, hearts in love, notes
     * singing. Two at a time, each rising [RISE] pixels over [FLOAT_MS], swaying and fading out.
     */
    private fun floaters(c: Canvas, s: Species, left: Float, top: Float, t: Long) {
        val (art, color) = when (pose) {
            Pose.SLEEP -> ZED to 0xFF8FB8FF.toInt()
            Pose.LOVE -> HEART to 0xFFFF5C8A.toInt()
            else -> NOTE to 0xFF7A5CFF.toInt()
        }
        for (k in 0 until 2) {
            val age = t - k * FLOAT_MS / 2
            if (age < 0) continue
            val phase = (age % FLOAT_MS) / FLOAT_MS.toFloat()
            val rise = (phase * RISE).toInt()
            val sway = (1.5 * kotlin.math.sin(phase * 2 * Math.PI + k * Math.PI)).roundToInt()
            val x0 = left + (headCol(s) + sway + k * 2 * dir) * px
            val y0 = top - (art.size + rise) * px
            // In quickly, out slowly.
            val alpha = (ALPHA * min(1f, phase * 6f) * (1f - phase)).toInt()
            shape(c, art, color, alpha, x0, y0)
        }
    }

    /** Dizzy: three little stars going round above its head. */
    private fun stars(c: Canvas, s: Species, left: Float, top: Float, t: Long) {
        for (k in 0 until 3) {
            val a = 2 * Math.PI * (t / 700.0 + k / 3.0)
            val x0 = left + (headCol(s) + 1 + 4 * kotlin.math.cos(a)).roundToInt() * px
            val y0 = top + (-3 + 1.5 * kotlin.math.sin(a)).roundToInt() * px
            shape(c, STAR, 0xFFFFD84A.toInt(), ALPHA, x0, y0)
        }
    }

    /** The car's exhaust, [t] ms into the drive: little grey puffs left behind, growing, rising and fading. */
    private fun exhaust(c: Canvas, left: Float, wide: Int, t: Long) {
        val back = if (dir > 0) 0 else wide - 1
        val ground = feet - 3 * px
        for (k in 0 until 3) {
            val age = (t + k * PUFF_MS / 3) % PUFF_MS
            val phase = age / PUFF_MS.toFloat()
            val art = if (phase < 0.4f) PUFF_SMALL else PUFF
            val x0 = left + (back - dir * (1 + (phase * 4).toInt())) * px - (if (dir > 0) art[0].length - 1 else 0) * px
            val y0 = ground - (phase * 3).toInt() * px
            shape(c, art, 0xFFD5D8DE.toInt(), (ALPHA * (1f - phase)).toInt(), x0, y0, outline = false)
        }
    }

    /**
     * The frame of the stop's [pose] at [tick] (of [TICK_MS]) into it, [left] ticks before its end.
     * Blinking: a blink, now and then a double one. Lying down and napping: it sits first, then
     * lies down (breathing, the head on its paws every other half second, or looking at you), and
     * sits again before it gets up. Singing: sitting, eyes shut. Dizzy: eyes shut.
     */
    private fun still(s: Species, tick: Int, left: Int): List<String> = when (pose) {
        Pose.STAND -> s.stand
        Pose.LOOK, Pose.LOVE -> s.lookFrame
        Pose.BLINK -> if (tick % 8 == 3 || (variant == 1 && tick % 8 == 5)) s.blink else s.stand
        Pose.LIEDOWN, Pose.SLEEP -> when {
            tick < 2 || left < 2 -> s.sit
            pose == Pose.SLEEP -> s.sleep
            variant == 1 -> s.lieLook
            tick / 4 % 2 == 1 -> s.lieRest
            else -> s.lie
        }
        Pose.SING -> if (tick < 1) s.sit else s.sitSing
        Pose.HOP -> s.crouch
        Pose.SPIN -> s.dizzy
    }

    internal companion object {
        const val W = Species.W
        const val MAX_STEP_MS = 100L
        /** How often a still pose may change: eight times a second, as pets.nvim's pets. */
        const val TICK_MS = 125L
        /** How often what moves smoothly (hops, the tail chase, floaters, exhaust) is redrawn. */
        const val FAST_MS = 40L
        /** 85%: the animal is easy to make out, and the keys under it still show a little. */
        const val ALPHA = 217
        /** How long eating a flower takes, and how often the head bobs meanwhile (a bite every other bob). */
        const val EAT_MS = 2_000L
        const val CHEW_MS = 250L
        /** One visit in this many is in the car. */
        const val DRIVE_ONE_IN = 3
        /** How much further a car reaches than the animal in it, at either end. */
        const val CAR_MORE = Cars.W - W
        /** How often it hurries when setting off, and turns back after a stop. */
        const val HURRY_CHANCE = 0.35f
        const val TURN_CHANCE = 0.25f
        /** A hop: how long, and how many pixels up, step by step (crouched at both ends). */
        const val HOP_MS = 480L
        private val HOP_LIFT = intArrayOf(0, 2, 4, 5, 5, 4, 2, 0)
        /** Chasing its tail: one circle, how far to each side, a leg frame; and dizzy at the end. */
        const val SPIN_MS = 560L
        const val SPIN_REACH = 3.0
        const val SPIN_LEG_MS = 70L
        const val DIZZY_MS = 900L
        /** Floating z's, hearts and notes: how long each takes to rise, and how far. */
        const val FLOAT_MS = 1_500L
        const val RISE = 8
        /** A puff of exhaust's life. */
        const val PUFF_MS = 900L
        private const val OUTLINE_COLOR = 0xFF2B211C.toInt()
        private val ZED = listOf("zzzz", "..z.", ".z..", "zzzz")
        private val HEART = listOf(".h.h.", "hhhhh", ".hhh.", "..h..")
        private val NOTE = listOf("..nn", "..n.", "nnn.", "nn..")
        private val STAR = listOf(".s.", "sss", ".s.")
        private val PUFF_SMALL = listOf("pp", "pp")
        private val PUFF = listOf(".pp.", "pppp", ".pp.")
    }
}
