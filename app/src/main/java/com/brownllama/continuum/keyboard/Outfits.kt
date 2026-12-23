// What the animals wear in a season or on a festival, painted into their sprites so it moves with them in every pose.
package com.brownllama.continuum.keyboard

/** What an animal has on. */
internal enum class Outfit {
    /** Schibu's winter scarf. */
    SCARF,
    /** Schimba's sunglasses. */
    SUNGLASSES,
    /** Kukur Tihar: a red tika and a marigold garland. */
    GARLAND,
    /** Vijaya Dashami: a big red tika, and barley sprouts (jamara) behind the ear. */
    TIKA,
    /** Bhai Tika: the tika of seven colours and a garland of purple globe amaranth (makhamali). */
    SEVEN_COLORS,
}

/** Which pixels of each animal an [Outfit] paints. */
internal object Outfits {
    /** The outfits' colours, by characters no animal and no car uses. */
    val COLORS = mapOf(
        '!' to 0xFFD81E2C.toInt(), '*' to 0xFFF08A2E.toInt(), '+' to 0xFFFFC533.toInt(), '=' to 0xFF3D6FD0.toInt(), '-' to 0xFFF4F4F0.toInt(),
        '~' to 0xFFC9D94A.toInt(), '&' to 0xFF17171C.toInt(), '%' to 0xFF8FC7F0.toInt(), '^' to 0xFFA24BC9.toInt(), '$' to 0xFF3FA45B.toInt(),
        '@' to 0xFF3D7BE0.toInt(),
    )

    /**
     * One animal's places, as "row.column" pixels of its body, facing right and looking at you: the [brow]
     * (the tika, top down), the [neck] (a garland, from the back round to the front) and the [ear] (the barley).
     */
    private class Places(
        val brow: String, val browLook: String, val neck: String, val neckLook: String, val ear: String, val earLook: String,
    )

    private val PLACES = mapOf(
        "alex" to Places(
            "0.17 0.18 1.18 1.19 1.17", "1.17 1.18 2.17 2.18 0.17", "9.12 10.12 10.13 11.14 11.15 10.16 9.17",
            "9.13 10.14 10.15 10.16 10.17 9.18", "2.12 1.12 0.12 1.11 0.10", "2.12 1.12 0.12 1.11 0.10",
        ),
        "schibu" to Places(
            "2.19 2.20 3.21 3.20 2.18", "2.17 2.18 3.17 3.18 2.16", "9.13 9.14 10.15 10.16 10.17 9.18 9.19",
            "9.14 9.15 10.16 10.17 10.18 9.19 9.20", "3.14 2.14 1.14 1.13 0.13", "2.13 1.13 0.13 0.12 1.12",
        ),
        "schimba" to Places(
            "2.17 2.18 3.17 3.18 2.19", "2.17 2.18 3.17 3.18 4.18", "8.13 9.14 10.15 10.16 9.17 8.18",
            "8.13 9.14 10.15 10.16 9.17 8.18", "2.12 1.12 0.12 1.11 0.10", "2.12 1.12 0.12 1.11 0.10",
        ),
        "nibu" to Places(
            "2.18 2.19 3.18 3.19 2.17", "3.17 3.18 4.17 4.18 2.18", "10.13 11.13 12.14 12.15 12.16 11.18 10.19",
            "10.13 11.14 12.15 12.16 11.19 10.20", "3.11 2.11 1.11 1.10 0.9", "2.12 1.12 0.12 1.11 0.10",
        ),
        "scheepu" to Places(
            "2.19 2.20 3.19 3.20 2.18", "3.17 3.18 4.17 4.18 2.17", "10.13 11.14 12.15 12.16 11.17 10.17",
            "10.14 11.15 12.15 12.16 11.17 10.18", "2.11 1.11 0.11 1.10 0.9", "1.12 0.12 0.11 0.10 1.10",
        ),
        "cow" to Places(
            "2.17 2.18 3.16 3.17 2.16", "2.16 2.17 3.16 3.17 4.17", "9.12 10.13 11.14 11.15 10.16 9.17",
            "9.13 10.14 11.15 11.16 10.17 9.18", "2.13 1.13 0.13 1.12 0.11", "1.13 0.13 0.12 0.11 1.11",
        ),
    )

    /** The scarf and the sunglasses are one animal's each: pixels with their colours. */
    private const val SCARF = "9.13= 9.14- 9.15= 9.16- 9.17= 9.18- 9.19= 10.13= 10.14- 10.15= 10.16- 10.17= 10.18- 10.19= " +
        "11.17= 11.18= 12.17- 12.18- 13.17= 13.18= 14.17- 14.18-"
    private const val SCARF_LOOK = "9.14= 9.15- 9.16= 9.17- 9.18= 9.19- 9.20= 10.14= 10.15- 10.16= 10.17- 10.18= 10.19- 10.20= " +
        "11.17= 11.18= 12.17- 12.18- 13.17= 13.18= 14.17- 14.18-"
    private const val GLASSES = "4.14& 4.15& 4.16& 4.17& 4.18& 4.19% 4.20& 4.21& 5.18& 5.19& 5.20& 5.21&"
    private const val GLASSES_LOOK = "4.13& 4.14& 4.15% 4.16& 4.17& 4.18& 4.19% 4.20& 4.21& 4.22& 5.14& 5.15& 5.16& 5.19& 5.20& 5.21&"

    /** Whether [outfit] fits the animal [key]. */
    fun fits(key: String, outfit: Outfit): Boolean = when (outfit) {
        Outfit.SCARF -> key == "schibu"
        Outfit.SUNGLASSES -> key == "schimba"
        else -> key in PLACES
    }

    /** [rows] (the body of the animal [key], or its look at you) with [outfit] on. */
    fun dress(key: String, rows: List<String>, outfit: Outfit, look: Boolean): List<String> {
        val out = rows.map { it.toCharArray() }
        // Paints pixel [i] of the list of places [at] in the colour [color] gives it.
        fun paint(at: String, color: (Int) -> Char) = at.split(' ').forEachIndexed { i, cell ->
            val (r, c) = cell.trimEnd { !it.isDigit() }.split('.').map { it.toInt() }
            out[r][c] = if (cell.last().isDigit()) color(i) else cell.last()
        }
        val p = PLACES[key]
        val brow = p?.let { if (look) it.browLook else it.brow }.orEmpty()
        val neck = p?.let { if (look) it.neckLook else it.neck }.orEmpty()
        when (outfit) {
            Outfit.SCARF -> paint(if (look) SCARF_LOOK else SCARF) { '=' }
            Outfit.SUNGLASSES -> paint(if (look) GLASSES_LOOK else GLASSES) { '&' }
            Outfit.GARLAND -> {
                paint(neck) { if (it % 2 == 0) '*' else '+' }
                paint(brow.split(' ').take(3).joinToString(" ")) { '!' }
            }
            Outfit.TIKA -> {
                paint(brow.split(' ').take(4).joinToString(" ")) { '!' }
                paint(if (look) p!!.earLook else p!!.ear) { '~' }
            }
            Outfit.SEVEN_COLORS -> {
                paint(neck) { if (it % 3 == 2) '$' else '^' }
                paint(brow) { "+!$@-"[it] }
            }
        }
        return out.map { String(it) }
    }
}
