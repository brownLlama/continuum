// The pixel art of the seasons and the special days, in the same pixels as the animals.
package com.brownllama.continuum.keyboard

import android.graphics.Canvas
import android.graphics.Paint
import kotlin.math.floor

/** A little picture: [rows] of characters ('.' empty), each a colour of [colors]. */
internal class Sprite(rows: List<String>, colors: Map<Char, Int>) {
    val w = rows[0].length
    val h = rows.size
    private val pixels = IntArray(w * h) { i -> rows[i / w][i % w].let { if (it == '.') 0 else colors.getValue(it) } }

    init {
        require(rows.all { it.length == w }) { "every row must be $w wide" }
    }

    /**
     * Draws it with its top left at ([left], [top]) in sprite pixels of [u] px, at [alpha], mirrored if [flip];
     * only its first [shown] rows (it grows out of the ground).
     */
    fun draw(c: Canvas, paint: Paint, u: Float, left: Float, top: Float, flip: Boolean = false, alpha: Int = 255, shown: Int = h) {
        val x0 = floor(left)
        val y0 = floor(top)
        for (r in 0 until minOf(h, shown)) {
            var col = 0
            while (col < w) {
                val color = at(col, r, flip)
                var end = col + 1
                while (end < w && at(end, r, flip) == color) end++
                if (color != 0) {
                    paint.color = color
                    paint.alpha = alpha
                    c.drawRect((x0 + col) * u, (y0 + r) * u, (x0 + end) * u, (y0 + r + 1) * u, paint)
                }
                col = end
            }
        }
    }

    /** The colour in [col], [r] as drawn (mirrored if [flip]); 0 for none. */
    private fun at(col: Int, r: Int, flip: Boolean) = pixels[r * w + if (flip) w - 1 - col else col]
}

/** The pictures. */
internal object SeasonSprites {
    /** The colours several of them share: outline, red, orange, yellow, white, brown, green, blue, pink. */
    private val INK = mapOf(
        '#' to 0xFF2B211C.toInt(), 'r' to 0xFFD6303F.toInt(), 'R' to 0xFF9E1F2C.toInt(), 'o' to 0xFFF08A2E.toInt(), 'O' to 0xFFC4621A.toInt(),
        'y' to 0xFFFFD84A.toInt(), 'Y' to 0xFFD9A21E.toInt(), 'w' to 0xFFF6F3EC.toInt(), 'W' to 0xFFD6D1C6.toInt(),
        'b' to 0xFF8A5A33.toInt(), 'B' to 0xFF5E3B20.toInt(), 'g' to 0xFF4C9A4A.toInt(), 'G' to 0xFF2F6B39.toInt(),
        'c' to 0xFF5FA8E8.toInt(), 'C' to 0xFF2F6FB8.toInt(), 'p' to 0xFFF28CAE.toInt(), 'P' to 0xFFC25C88.toInt(),
        'v' to 0xFFA77BE0.toInt(), 'V' to 0xFF7A4FBF.toInt(), 'k' to 0xFF1C1511.toInt(), 'K' to 0xFF3A3F55.toInt(), 't' to 0xFFC4703E.toInt(),
        'T' to 0xFF8F4A26.toInt(), 'N' to 0xFF858C9C.toInt(), 'n' to 0xFF7D6BB0.toInt(),
    )

    /** A picture in the shared colours. */
    private fun art(vararg rows: String) = Sprite(rows.toList(), INK)

    /** A leaf in the air, as it tumbles. */
    val LEAF_TURNS = listOf(listOf(".ll", "ll."), listOf("lll", ".l."), listOf("ll.", ".ll"), listOf(".l.", "lll"))
    /** The leaves' colours in autumn. */
    val LEAF_COLORS = intArrayOf(0xFFE0A62E.toInt(), 0xFFD9702B.toInt(), 0xFFB83A2A.toInt(), 0xFFC98A3A.toInt())
    val PETAL_COLORS = intArrayOf(0xFFF9C6D8.toInt(), 0xFFF29BBB.toInt(), 0xFFFFE9F0.toInt())
    /** Marigolds, and the other flowers of Fulpati. */
    val MARIGOLDS = intArrayOf(0xFFF08A2E.toInt(), 0xFFFFC533.toInt(), 0xFFD6303F.toInt(), 0xFFF6F3EC.toInt())
    val SPARKS = intArrayOf(
        0xFFFF6B6B.toInt(), 0xFFFFD84A.toInt(), 0xFF6BD0FF.toInt(), 0xFF8CE07A.toInt(), 0xFFC79BFF.toInt(), 0xFFFFA64D.toInt(),
    )

    /** Wings open, wings closing. */
    val BUTTERFLY = listOf(
        art("oo...oo", "oyo.oyo", "oyykyyo", ".ookoo.", "oyokoyo", ".o.k.o."),
        art(".o...o.", ".oo.oo.", ".oykyo.", "..oko..", ".oykyo.", "...k..."),
    )
    val BEE = listOf(
        art("..cc..", ".wcc..", ".ykyk.", "kykykk", ".ykyk."),
        art("......", ".ccw..", ".ykyk.", "kykykk", ".ykyk."),
    )

    /** The crow, with a grey neck as in Nepal: flying (wings up, wings down), standing, pecking. */
    val CROW = listOf(
        art(
            ".....kk........", "....kkkk.......", "....kkkkk......", "....kKKkkk..kk.", "kk..kkKKkkkkwkY", ".kkkkkkkkNNkk..", "..kkkkkkNNk....",
            ".....kkkk......", "...............",
        ),
        art(
            "...............", "...............", "............kk.", "kk..kkkkkkkkwkY", ".kkkkkkkkNNkk..", "..kkKKkkNNk....", "....kKKkk......",
            "....kkkk.......", ".....kk........",
        ),
        art(
            "..........kkk..", ".........kkwkYY", ".........Nkkk..", ".......kkNNk...", ".....kkkkkNk...", "...kkKKkkkk....", ".kkkKKKkkk.....",
            "kk..kkkkk......", "......Y.Y......",
        ),
        art(
            "...............", "...............", "......kkkk.....", "....kkkkkkkN...", "..kkKKkkkkNNk..", ".kkKKKkkkkkkkk.", "kk..kkkkk..kwk.",
            "......Y.Y...YY.", "......Y.Y....Y.",
        ),
    )
    /** A leaf plate of rice. */
    val PLATE = art("..www..", "gwwwwwg", ".ggggg.")

    /** The lamb following its mother: two steps; [colors] by the sheep it follows. */
    val LAMB = listOf(
        art("........ww..", ".......wwww.", ".www.wwPwkw.", "wwwwwwwwwwwp", "wwwwwwwww...", ".wwwwwww....", ".b.b..b.b..."),
        art("........ww..", ".......wwww.", ".www.wwPwkw.", "wwwwwwwwwwwp", "wwwwwwwww...", ".wwwwwww....", "..bb...bb..."),
    )

    val PUMPKIN = art(
        "......gg.....", ".....gg......", "..ooOooOooo..", ".ooOoooOoooo.", "ooOyoooOyoooo", "ooyyyooyyyooo", "ooOoooooOoooo",
        "ooyoyyyoyoooo", ".ooyyoyyyooo.", "..OooOooOoo..",
    )
    /** Its face as the candle flickers. */
    val PUMPKIN_DIM = art(
        "......gg.....", ".....gg......", "..ooOooOooo..", ".ooOoooOoooo.", "ooOYoooOYoooo", "ooYYYooYYYooo", "ooOoooooOoooo",
        "ooYoYYYoYoooo", ".ooYYoYYYooo.", "..OooOooOoo..",
    )
    val BAT = listOf(
        art("nn...n.n...nn", ".nnn.nnn.nnn.", "..nnnnnnnnn..", "...n.nnn.n...", "......n......"),
        art(".....n.n.....", ".....nnn.....", "..nnnnnnnnn..", ".nnn.nnn.nnn.", "nn....n....nn"),
    )

    val EGGS = listOf(
        art(".cc.", "cccc", "wwww", "cccc", ".CC."), art(".yy.", "yryy", "yyyr", "ryyy", ".YY."),
        art(".pp.", "pppp", "vwvw", "pppp", ".PP."), art(".gg.", "gygg", "ggyg", "gygg", ".GG."),
        art(".vv.", "yyyy", "vvvv", "wwww", ".VV."),
    )

    /** Small mushrooms of the autumn: a brown one and a pale one. */
    val MUSHROOMS = listOf(
        art("..bbb..", ".bbbbb.", "bbbBbbb", "..www..", "..wWw.."), art(".ttt.", "ttttt", "..w..", "..w.."),
        art("..rrr..", ".rwrrr.", "rrrrwrr", "..www..", "..wWw.."),
    )

    /** An oil lamp and its flame's two shapes. */
    val DIYA = art("t.....t", "ttttttt", ".TtttT.", "..TTT..")
    val FLAMES = listOf(art(".y.", ".y.", "ywy", "oyo"), art("y..", ".y.", "ywy", "oyo"))

    /** The clay pot the barley grows in, with its red tika. */
    val POT = art(".ttttttttt.", "tTTTTTTTTTt", ".ttttrtttt.", "ttttrrrtttt", "tttttrttttT", ".tttttttTT.", "..TTTTTTT..")

    /** A brass bell. */
    val BELL = art("..Y..", ".yyy.", ".yyY.", ".yyY.", "yyyyY", "..Y..")

    /** Kites, each in two colours. */
    val KITES = listOf('r' to 'w', 'c' to 'y', 'g' to 'o', 'v' to 'p').map { (a, b) ->
        art(
            "....$a....", "...$a$a$b...", "..$a$a$a$b$b..", ".$a$a$a$a$b$b$b.", "$a$a$a$a$a$b$b$b$b",
            ".$b$b$b$b$a$a$a.", "..$b$b$b$a$a..", "...$b$b$a...", "....$b....",
        )
    }

    /** The bulbs of a string of lights. */
    val BULBS = intArrayOf(0xFFFF5A5A.toInt(), 0xFFFFD84A.toInt(), 0xFF5CD67A.toInt(), 0xFF5FA8FF.toInt(), 0xFFFF8AD0.toInt())
    /** Where the pine's lights hang (column, row of its picture), and the star on its top. */
    val PINE_LIGHTS = listOf(4 to 2, 3 to 4, 6 to 5, 2 to 6, 4 to 7, 5 to 9, 1 to 10, 3 to 9, 7 to 10, 5 to 10)
    val STAR = art("..y..", "yyyyy", ".y.y.")

    /** The rainbow, outside in. */
    val RAINBOW = intArrayOf(
        0xFFE8505B.toInt(), 0xFFF2933A.toInt(), 0xFFF6D743.toInt(), 0xFF5DBB63.toInt(), 0xFF4A90E2.toInt(), 0xFF7E57C2.toInt(),
    )
}
