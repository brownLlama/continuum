package com.brownllama.continuum.keyboard

import androidx.core.graphics.ColorUtils
import kotlin.math.sqrt

/** The cars an animal drives across the keys in now and then ([Animal]), drawn in [CarArt]. */
internal object Cars {
    const val W = 48
    /** A car's height, without the outline's row above and below. */
    const val H = 34
    /** How many columns further back a car reaches than the animal's own picture. */
    const val BACK = 5

    /** The kinds of car; [key]: its value in the setting "Cars" (Settings → Animation). */
    enum class Style(val key: String) { SPORTS("sports"), JEEP("jeep"), CLASSIC("classic"), BUGGY("buggy") }

    /** The picture of a [style]. */
    private fun art(style: Style) = when (style) {
        Style.SPORTS -> CarArt.SPORTS
        Style.JEEP -> CarArt.JEEP
        Style.CLASSIC -> CarArt.CLASSIC
        Style.BUGGY -> CarArt.BUGGY
    }

    /** The cars of a saved choice (null: nothing saved, so all of them). */
    fun picked(saved: Set<String>?): List<Style> = if (saved == null) Style.entries else Style.entries.filter { it.key in saved }

    /** The paint's characters, light to dark. */
    val PAINT = '0'..'3'

    /** The paints: light, main, dark, and in the shade. */
    val PAINTS = listOf(
        intArrayOf(0xFFF59AA0.toInt(), 0xFFE23B47.toInt(), 0xFFB0242F.toInt(), 0xFF74141E.toInt()),
        intArrayOf(0xFF9CC0F7.toInt(), 0xFF3D7BE0.toInt(), 0xFF2A58B4.toInt(), 0xFF1B3672.toInt()),
        intArrayOf(0xFFFDEB9C.toInt(), 0xFFF2C230.toInt(), 0xFFCB9218.toInt(), 0xFF85590E.toInt()),
        intArrayOf(0xFF9BDCA9.toInt(), 0xFF3FA45B.toInt(), 0xFF297A44.toInt(), 0xFF174A2C.toInt()),
        intArrayOf(0xFFFBCFE1.toInt(), 0xFFF08BB4.toInt(), 0xFFC75E8D.toInt(), 0xFF82375D.toInt()),
        intArrayOf(0xFFFBC896.toInt(), 0xFFF08A2E.toInt(), 0xFFC06118.toInt(), 0xFF7A3A10.toInt()),
        intArrayOf(0xFFC9B2F2.toInt(), 0xFF8A5CD6.toInt(), 0xFF643CAA.toInt(), 0xFF3C226C.toInt()),
        intArrayOf(0xFFFFFFFF.toInt(), 0xFFF1F1EC.toInt(), 0xFFC6C8C8.toInt(), 0xFF8A8E94.toInt()),
        intArrayOf(0xFF97E8E6.toInt(), 0xFF2BB5B5.toInt(), 0xFF1D8488.toInt(), 0xFF115056.toInt()),
    )

    /** The colours of all of a car, in the first paint. */
    val PROPS: Map<Char, Int> = CarArt.COLORS + PAINT.associateWith { PAINTS[0][it - PAINT.first] }

    /** The outline's colour round the tyres, the chrome and the glass, and round bodywork in [paint]. */
    const val EDGE = 0xFF17171C.toInt()
    fun edge(paint: IntArray) = ColorUtils.blendARGB(paint[3], EDGE, 0.35f)

    /** How far (RGB distance) a car's paint stays from the animal's own colours, so the two read apart. */
    const val APART = 120.0

    /** The paints that don't look like the animal: far from the three colours most of its [body] is. */
    fun paintsFor(body: List<String>, color: (Char) -> Int): List<IntArray> {
        val most = body.joinToString("").filter { it != '.' && it != '#' }.groupingBy { it }.eachCount()
            .entries.sortedByDescending { it.value }.take(3).map { color(it.key) }
        return PAINTS.filter { p -> most.all { distance(p[1], it) > APART } }.ifEmpty { PAINTS }
    }

    /** How far apart colours [a] and [b] are, in RGB. */
    fun distance(a: Int, b: Int): Double {
        var sum = 0.0
        for (shift in intArrayOf(0, 8, 16)) {
            val d = ((a shr shift) and 255) - ((b shr shift) and 255)
            sum += d * d
        }
        return sqrt(sum)
    }

    /** An animal with this [head] in a car of [style], its wheels as drawn or [turned]: down in the seat, its nose just behind the windscreen. */
    fun build(head: Piece, style: Style, turned: Boolean): List<String> {
        val car = art(style)
        val out = List(H) { CharArray(W) { '.' } }
        Species.lay(out, car.behind)
        val nose = head.rows.maxOf { row -> row.indexOfLast { it != '.' } }
        val chin = head.top + head.rows.lastIndex
        Species.lay(out, head, right = car.nose - nose, down = car.chin - chin)
        Species.lay(out, car.before[if (turned) 1 else 0])
        return out.map { String(it) }
    }
}
