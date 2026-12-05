package com.brownllama.continuum.keyboard

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * The cars an animal drives across the keys in now and then ([Animal]): open-top cars built round
 * the animal sitting in them, so each fits its driver (Schibu's long neck and all). [W] wide, the
 * animal [BACK] columns from the car's back, facing right like the sprites.
 *
 * Only the animal's head (Schibu: and neck) shows over the door. The body rises to just under its chin, with a bonnet sloping down to the
 * nose, a windscreen leaning back in front of its face, a steering wheel and a side mirror, door
 * lines and a handle, wheel arches over big tyres with rims, headlight, tail light and bumpers.
 * Each [Style] adds its own: the jeep a roll bar and an upright windscreen, the classic a chrome
 * strip and whitewall tyres, the buggy a low body, a roll cage, a stripe and a number.
 *
 * Colours ([PROPS]): 0, 1, 2 the paint (light, main, dark), each drive's own ([paintsFor]);
 * 3 headlight, 4 tyres, arches and steering wheel, 5 rims, 6 tail light, 7 white, 8 chrome,
 * 9 glass, x the roll bar.
 */
internal object Cars {
    const val W = 34
    const val BACK = 4
    /** How many columns further back the head sits than over the animal's own body: back in the seat. */
    const val SEAT = 5
    /** How many rows deeper the bodywork goes than the animal's legs: the car sits high on its wheels. */
    const val LIFT = 2

    /** The kinds of car; [key]: its value in the setting "Cars" (Settings → Animation). */
    enum class Style(val key: String) { SPORTS("sports"), JEEP("jeep"), CLASSIC("classic"), BUGGY("buggy") }

    /** The cars of a saved choice (null: nothing saved, so all of them). */
    fun picked(saved: Set<String>?): List<Style> = if (saved == null) Style.entries else Style.entries.filter { it.key in saved }

    val PROPS = mapOf(
        '0' to 0xFF86AEF0.toInt(), '1' to 0xFF3D7BE0.toInt(), '2' to 0xFF2552A6.toInt(),
        '3' to 0xFFFFE27A.toInt(), '4' to 0xFF2E2E34.toInt(), '5' to 0xFFB9BEC6.toInt(), '6' to 0xFFE0484F.toInt(),
        '7' to 0xFFF4F4F0.toInt(), '8' to 0xFFD9DDE3.toInt(), '9' to 0xFF5FA8D8.toInt(), 'x' to 0xFF55555C.toInt(),
    )

    /** The paints: light, main, dark. Red, blue, yellow, green, pink, orange, purple, white, teal. */
    val PAINTS = listOf(
        intArrayOf(0xFFF57B84.toInt(), 0xFFE23B47.toInt(), 0xFFA8222E.toInt()),
        intArrayOf(0xFF86AEF0.toInt(), 0xFF3D7BE0.toInt(), 0xFF2552A6.toInt()),
        intArrayOf(0xFFFADD7A.toInt(), 0xFFF2C230.toInt(), 0xFFC8961A.toInt()),
        intArrayOf(0xFF7CCB8F.toInt(), 0xFF3FA45B.toInt(), 0xFF27773D.toInt()),
        intArrayOf(0xFFF8BCD4.toInt(), 0xFFF08BB4.toInt(), 0xFFC25C88.toInt()),
        intArrayOf(0xFFF7B57A.toInt(), 0xFFF08A2E.toInt(), 0xFFBF6015.toInt()),
        intArrayOf(0xFFB79AEB.toInt(), 0xFF8A5CD6.toInt(), 0xFF6239A6.toInt()),
        intArrayOf(0xFFFFFFFF.toInt(), 0xFFF4F4F0.toInt(), 0xFFC9C9C2.toInt()),
        intArrayOf(0xFF7FE0E0.toInt(), 0xFF2BB5B5.toInt(), 0xFF1C8080.toInt()),
    )

    /** How far (RGB distance) a car's paint stays from the animal's own colours, so the two read apart. */
    const val APART = 120.0

    /** The paints that don't look like the animal: far from the three colours most of its [body] is. */
    fun paintsFor(body: List<String>, color: (Char) -> Int): List<IntArray> {
        val most = body.joinToString("").filter { it != '.' }.groupingBy { it }.eachCount()
            .entries.sortedByDescending { it.value }.take(3).map { color(it.key) }
        return PAINTS.filter { p -> most.all { distance(p[1], it) > APART } }.ifEmpty { PAINTS }
    }

    fun distance(a: Int, b: Int): Double {
        var sum = 0.0
        for (shift in intArrayOf(0, 8, 16)) {
            val d = ((a shr shift) and 255) - ((b shr shift) and 255)
            sum += d * d
        }
        return sqrt(sum)
    }

    private val TYRE = listOf(".4444.", "445544", "458854", "458854", "445544", ".4444.")
    private val TYRE_TURN = listOf(".4444.", "455444", "458854", "458854", "444554", ".4444.")
    private val WHITEWALL = listOf(".4444.", "447744", "475574", "475574", "447744", ".4444.")
    private val WHITEWALL_TURN = listOf(".4444.", "447744", "455774", "477554", "447744", ".4444.")
    private val NUMBER = listOf(".77.", "7747", "7747", ".77.")

    /**
     * [body] (the sprite's rows without legs; its head from column [headFrom], rows up to
     * [headTo]) sitting in a car of [style], its wheels as drawn or, [turned], a quarter turn on.
     * Not outlined; [LIFT] rows taller than the standing sprite before its outline.
     */
    fun build(body: List<String>, headFrom: Int, headTo: Int, style: Style, turned: Boolean): List<String> {
        val standing = body.size + 3
        val h = standing + LIFT
        val g = Array(h) { CharArray(W) { '.' } }
        fun put(r: Int, c: Int, ch: Char) {
            if (r in 0 until h && c in 1..W - 2) g[r][c] = ch
        }
        // The mouth: the lowest pixel of the head's two front columns.
        var front = -1
        for (r in 0..headTo) for (c in headFrom until body[r].length) if (body[r][c] != '.') front = maxOf(front, c)
        var mouthRow = -1
        var mouthCol = -1
        for (c in maxOf(headFrom, front - 1)..front) for (r in 0..headTo) {
            if (body[r][c] != '.' && r >= mouthRow) { mouthRow = r; mouthCol = c }
        }
        // The top of the doors: the same height above the ground for every animal (under the chin of
        // all but Schibu, whose long neck rises out of the car).
        var belt = standing - 8
        if (style == Style.BUGGY) belt += 2
        val shift = BACK - SEAT
        // Only its head shows (and the chest under it, down to the door): the rest of it is down in the
        // seat. The back of the head is rounded: cut further in towards its top and bottom than its middle.
        val headRows = (0..headTo).filter { r -> (headFrom until body[r].length).any { body[r][it] != '.' } }
        val mid = (headRows.first() + headRows.last()) / 2.0
        val half = maxOf(1.0, (headRows.last() - headRows.first()) / 2.0)
        for ((r, row) in body.withIndex()) {
            if (r > belt) break
            val edge = if (r in headRows.first()..headRows.last()) {
                val t = abs(r - mid) / half
                headFrom - 1 + (2.5 * t * t).roundToInt()
            } else headFrom
            for ((c, ch) in row.withIndex()) if (ch != '.' && c >= edge) g[r][c + shift] = ch
        }
        // The windscreen: a dark frame and blue glass, leaning back (upright on the jeep), and a pixel
        // clear of the face in every row, so the outline runs between them and the two read apart.
        val high = if (style == Style.BUGGY) 3 else 4
        fun lean(i: Int) = if (style == Style.JEEP) 0 else 1 - (i + 1) / 2
        fun faceFront(r: Int): Int {
            if (r !in body.indices) return -1
            var f = -1
            for (c in headFrom - 1 until body[r].length) if (body[r][c] != '.') f = c + shift
            return f
        }
        var ws = mouthCol + shift + 2
        for (i in 0..high) ws = maxOf(ws, faceFront(belt - 1 - i) + 2 - lean(i))
        ws = minOf(ws, W - 6)
        val bottom = h - 3
        fun top(c: Int): Int = when {
            style == Style.JEEP -> belt
            c <= 2 -> belt + 2
            c <= 4 -> belt + 1
            c < ws -> belt
            // The bonnet slopes down to the nose.
            else -> belt + 1 + (c - ws) * 2 / (W - 2 - ws + 1)
        }
        for (c in 1..W - 2) {
            val t = top(c)
            for (r in t..bottom) put(r, c, '1')
            put(t, c, '0')
            put(bottom, c, '2')
        }
        // A chrome strip down the classic's side; a stripe down the buggy's.
        if (style == Style.CLASSIC) for (c in 3..W - 3) put(belt + 3, c, '8')
        if (style == Style.BUGGY) for (c in 2..W - 3) if (top(c) <= belt + 3) put(belt + 3, c, '7')
        // Wheels in their arches.
        val tyre = when {
            style == Style.CLASSIC -> if (turned) WHITEWALL_TURN else WHITEWALL
            else -> if (turned) TYRE_TURN else TYRE
        }
        for (wc in intArrayOf(6, W - 12)) {
            for (c in wc - 1..wc + 6) put(h - 7, c, '2')
            for (c in wc..wc + 5) for (r in h - 6..bottom) put(r, c, '4')
            for ((i, row) in tyre.withIndex()) for ((j, ch) in row.withIndex()) if (ch != '.') put(h - 6 + i, wc + j, ch)
        }
        if (style != Style.BUGGY) {
            // Door lines and a handle.
            for (r in belt + 1 until h - 7) { put(r, ws - 2, '2'); put(r, ws - 12, '2') }
            put(belt + 2, ws - 5, '8'); put(belt + 2, ws - 4, '8')
        } else {
            for ((i, row) in NUMBER.withIndex()) for ((j, ch) in row.withIndex()) if (ch != '.') put(belt + 1 + i, ws - 9 + j, ch)
        }
        // Headlight, tail light, bumpers.
        put(top(W - 2) + 1, W - 2, '3'); put(top(W - 2) + 1, W - 3, '3')
        put(top(1) + 1, 1, '6'); put(top(1) + 2, 1, '6')
        for (r in bottom - 1..bottom) { put(r, W - 2, '8'); put(r, 1, '8') }
        for (i in 0 until high) { put(belt - 1 - i, ws + lean(i), 'x'); put(belt - 1 - i, ws + lean(i) + 1, '9') }
        put(belt - 1 - high, ws + lean(high), 'x')
        // Side mirror, and the steering wheel in front of the driver.
        put(belt - 1, ws + 2, '1')
        put(belt - 1, ws - 3, '4'); put(belt - 2, ws - 2, '4'); put(belt - 1, ws - 2, '4')
        // Roll bar behind the head (the jeep), roll cage over it (the buggy).
        val bar = shift + headFrom - 4
        if (style == Style.JEEP) {
            for (i in 0..4) { put(belt - 1 - i, bar, 'x'); put(belt - 1 - i, bar + 3, 'x') }
            for (c in bar..bar + 3) put(belt - 5, c, 'x')
        }
        if (style == Style.BUGGY) {
            for (i in 0..5) put(belt - 1 - i, bar, 'x')
            for (c in bar..bar + 4) put(belt - 6, c, 'x')
            for (i in 0..2) put(belt - 6 + i, bar + 5 + i, 'x')
        }
        return g.map { String(it) }
    }
}
