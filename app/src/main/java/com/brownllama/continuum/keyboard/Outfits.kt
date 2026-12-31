// What the animals wear in a season or on a festival, painted into their pieces so it moves with them in every pose.
package com.brownllama.continuum.keyboard

import kotlin.math.hypot
import kotlin.math.roundToInt

/** What an animal has on. */
internal enum class Outfit {
    /** Schibu's winter scarf: his own, in blue and white. */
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
        '!' to 0xFFE0243A.toInt(), '?' to 0xFF9C1226.toInt(), '*' to 0xFFF08A2E.toInt(), '+' to 0xFFFFC93C.toInt(), ':' to 0xFFB85A14.toInt(),
        '=' to 0xFF3D6FD0.toInt(), ';' to 0xFF274A94.toInt(), '-' to 0xFFF4F4F0.toInt(), '_' to 0xFFC4C8D2.toInt(), '~' to 0xFFD5E36A.toInt(),
        '`' to 0xFF8FA83A.toInt(), '&' to 0xFF17171C.toInt(), '%' to 0xFF8FC7F0.toInt(), '/' to 0xFF3A3C48.toInt(), '^' to 0xFFA84FD0.toInt(),
        '"' to 0xFF6A2A90.toInt(), '$' to 0xFF3FA45B.toInt(), '@' to 0xFF3D7BE0.toInt(),
    )
    /** The outline's colours beside them. */
    private val LINES = mapOf(
        "!?" to 0xFF4A0814.toInt(), "*+:" to 0xFF6A2F0C.toInt(), "=;-_@" to 0xFF1C2C58.toInt(), "~`" to 0xFF46551A.toInt(), "&%/" to 0xFF0C0C10.toInt(),
        "^\"$" to 0xFF34124A.toInt(),
    )

    /** A pixel of an animal's picture. */
    private class At(val row: Int, val col: Int)
    /** A place on an animal, by column and row, between pixels. */
    private class Spot(val x: Float, val y: Float)

    /**
     * One animal's places, on its head from the side and looking at you: the tika's top left on its [brow], where the
     * barley stands behind its [ear]; and the garland's curve on its body: from the nape, drawn towards [low], to the chest.
     */
    private class Places(val brow: At, val browLook: At, val ear: At, val earLook: At, val nape: Spot, val low: Spot, val chest: Spot)

    private val PLACES = mapOf(
        "alex" to Places(At(3, 23), At(4, 21), At(4, 19), At(4, 18), Spot(12f, 11f), Spot(15.5f, 20f), Spot(23f, 14f)),
        "schibu" to Places(At(2, 21), At(3, 20), At(4, 18), At(4, 17), Spot(15f, 14f), Spot(17.5f, 24f), Spot(24.5f, 16f)),
        "schimba" to Places(At(3, 23), At(4, 22), At(4, 20), At(4, 18), Spot(12f, 11f), Spot(16f, 20f), Spot(23f, 14f)),
        "nibu" to Places(At(5, 22), At(5, 22), At(5, 17), At(4, 17), Spot(12f, 12f), Spot(16f, 21f), Spot(24f, 15f)),
        "scheepu" to Places(At(5, 22), At(5, 22), At(5, 17), At(4, 17), Spot(12f, 12f), Spot(16f, 21f), Spot(23.5f, 15f)),
        "cow" to Places(At(2, 23), At(3, 22), At(4, 18), At(4, 15), Spot(12.5f, 11f), Spot(16f, 21f), Spot(24f, 14.5f)),
    )

    private val DOT = listOf("!!", "!!", "!?")
    private val BIG_DOT = listOf("!!!", "!!!", "!!?")
    private val BIG_DOT_LOOK = listOf(" !! ", "!!!!", "!!!?", " !? ")
    private val SEVEN = listOf("++", "!!", "$$", "@@", "--")
    private val SPROUTS = listOf("~  ~  ~", "~~ ~ ~~", " `~~~` ", "  ```  ")
    /** Marigolds, two kinds in turn; globe amaranth, with a leaf after every two. */
    private val MARIGOLDS = listOf(listOf("+*", "*:"), listOf("++", "+*"))
    private val AMARANTH = listOf(listOf("^^", "^\""), listOf("^^", "^\""), listOf("$$", "$$"))
    /** The sunglasses' top left, and they themselves. */
    private val GLASSES_AT = At(7, 18)
    private val GLASSES = listOf("&&&&&&&&&&&", "     &%/&&& ", "     &/&&&& ", "      &&&&  ")
    private val GLASSES_LOOK_AT = At(7, 15)
    private val GLASSES_LOOK = listOf("&&&&&&&&&&&&&&&&", "  &%/&&  &%/&& ", "  &/&&&  &/&&& ", "   &&&    &&&  ")
    /** Schibu's own scarf, light to dark, and its stripes. */
    private const val SCARF = "pqrs"
    private val STRIPES = listOf("==;;", "--__")

    /** Whether [outfit] fits the animal [key]. */
    fun fits(key: String, outfit: Outfit): Boolean = when (outfit) {
        Outfit.SCARF -> key == "schibu"
        Outfit.SUNGLASSES -> key == "schimba"
        else -> key in PLACES
    }

    /** The pieces [art] of the animal [key] with [outfit] on. */
    fun dress(key: String, art: AnimalArt, outfit: Outfit): AnimalArt {
        val p = PLACES.getValue(key)
        val worn = art.copy(colors = art.colors + COLORS, lines = LINES + art.lines)
        return when (outfit) {
            Outfit.SCARF -> worn.copy(torso = striped(art.torso), sit = striped(art.sit), lie = striped(art.lie))
            Outfit.SUNGLASSES -> worn.copy(head = painted(art.head, GLASSES_AT, GLASSES), look = painted(art.look, GLASSES_LOOK_AT, GLASSES_LOOK))
            Outfit.TIKA -> worn.copy(
                head = painted(painted(art.head, p.brow, BIG_DOT), above(p.ear), SPROUTS),
                look = painted(painted(art.look, At(p.browLook.row, p.browLook.col - 1), BIG_DOT_LOOK), above(p.earLook), SPROUTS),
            )
            Outfit.GARLAND -> garlanded(worn, p, MARIGOLDS).copy(head = painted(art.head, p.brow, DOT), look = painted(art.look, p.browLook, DOT))
            Outfit.SEVEN_COLORS -> garlanded(worn, p, AMARANTH).copy(
                head = painted(art.head, At(p.brow.row - 1, p.brow.col), SEVEN), look = painted(art.look, At(p.browLook.row - 1, p.browLook.col), SEVEN),
            )
        }
    }

    /** Where the sprouts' top left is when they stand behind the [ear]. */
    private fun above(ear: At) = At(ear.row - SPROUTS.size + 1, ear.col - 3)

    /** [piece] with [patch] (' ' leaves what is there) painted on it from [at]. */
    private fun painted(piece: Piece, at: At, patch: List<String>): Piece {
        val top = minOf(piece.top, maxOf(0, at.row))
        val rows = List(piece.top - top) { ".".repeat(Species.W).toCharArray() } + piece.rows.map { it.toCharArray() }
        for ((r, row) in patch.withIndex()) for ((c, ch) in row.withIndex()) {
            val y = at.row + r - top
            // The outermost columns are the outline's.
            if (ch != ' ' && y in rows.indices && at.col + c in 1..Species.W - 2) rows[y][at.col + c] = ch
        }
        return Piece(top, rows.map { String(it) })
    }

    /** [art] with a garland of [flowers] in turn round its neck, standing, sitting and lying. */
    private fun garlanded(art: AnimalArt, p: Places, flowers: List<List<String>>): AnimalArt {
        // [body] with the garland hanging [down] rows lower than when it stands.
        fun hung(body: Piece, down: Int): Piece {
            val at = ArrayList<At>()
            var last: Spot? = null
            for (i in 0..200) {
                val t = i / 200f
                val s = 1 - t
                val x = s * s * p.nape.x + 2 * s * t * p.low.x + t * t * p.chest.x
                val y = s * s * p.nape.y + 2 * s * t * p.low.y + t * t * p.chest.y
                if (last != null && hypot(x - last.x, y - last.y) < 2f) continue
                last = Spot(x, y)
                at += At(y.roundToInt() + down, x.roundToInt())
            }
            // Its shade on the fur first, then the flowers.
            val shaded = at.fold(body) { piece, a -> shade(piece, a, art.ramps) }
            return at.foldIndexed(shaded) { k, piece, a -> painted(piece, a, flowers[k % flowers.size]) }
        }
        return art.copy(torso = hung(art.torso, 0), sit = hung(art.sit, 0), lie = hung(art.lie, art.lieDown))
    }

    /** [piece] with what is round a flower at [at] darker, by its [ramps]. */
    private fun shade(piece: Piece, at: At, ramps: List<String>): Piece {
        val rows = piece.rows.map { it.toCharArray() }
        for (r in at.row..at.row + 2) for (c in at.col - 1..at.col + 2) {
            val ch = rows.getOrNull(r - piece.top)?.getOrNull(c) ?: continue
            val ramp = ramps.firstOrNull { ch in it } ?: continue
            rows[r - piece.top][c] = ramp[maxOf(ramp.indexOf(ch), ramp.length - 2)]
        }
        return Piece(piece.top, rows.map { String(it) })
    }

    /** [body] with its scarf in stripes. */
    private fun striped(body: Piece) = Piece(body.top, body.rows.mapIndexed { y, row ->
        String(CharArray(row.length) { x ->
            val tone = SCARF.indexOf(row[x])
            if (tone < 0) row[x] else STRIPES[(x + (y + body.top) / 2) / 2 % 2][tone]
        })
    })
}
