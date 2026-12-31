// The pixel art of the seasons and the special days, in the same pixels as the animals.
package com.brownllama.continuum.keyboard

import android.graphics.Canvas
import android.graphics.Paint
import kotlin.math.floor

/** Paint for pixel art, which lies hard edge to hard edge: a plain [Paint] smooths (since Android 12), leaving a seam between any two pixels. */
internal fun pixelPaint() = Paint().apply {
    isAntiAlias = false
    isFilterBitmap = false
}

/** A little picture: [rows] of characters ('.' empty), each a colour of [colors]. */
internal class Sprite(val rows: List<String>, colors: Map<Char, Int>) {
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
    /** The colours they share: each material's in two or three shades, light to dark, and the dark lines round them. */
    val INK = mapOf(
        'r' to 0xFFF4646A.toInt(), 'R' to 0xFFD6303F.toInt(), 's' to 0xFF9A2030.toInt(), 'o' to 0xFFFFB65A.toInt(), 'O' to 0xFFF08A2E.toInt(),
        'u' to 0xFFBA5A1C.toInt(), 'y' to 0xFFFFF0A0.toInt(), 'Y' to 0xFFFFD04A.toInt(), 'z' to 0xFFC98F1E.toInt(), 'w' to 0xFFFFFFFF.toInt(),
        'W' to 0xFFEDE9E2.toInt(), 'v' to 0xFFBFB9B6.toInt(), 'b' to 0xFFBC8050.toInt(), 'B' to 0xFF8A5730.toInt(), 'n' to 0xFF56321A.toInt(),
        'g' to 0xFF8ACB68.toInt(), 'G' to 0xFF4C9A4A.toInt(), 'h' to 0xFF2C6639.toInt(), 'c' to 0xFFA4D6FA.toInt(), 'C' to 0xFF5098E0.toInt(),
        'd' to 0xFF2C60A4.toInt(), 'p' to 0xFFFFCADB.toInt(), 'P' to 0xFFF28CAE.toInt(), 'm' to 0xFFB4507C.toInt(), 'i' to 0xFFD0B4F6.toInt(),
        'I' to 0xFFA27BDE.toInt(), 'j' to 0xFF6A42A6.toInt(), 't' to 0xFFE0905C.toInt(), 'T' to 0xFFB8663C.toInt(), 'e' to 0xFF783C22.toInt(),
        'K' to 0xFF1E1513.toInt(), 'D' to 0xFF363C58.toInt(), 'M' to 0xFF6C76A0.toInt(), 'N' to 0xFF9299AC.toInt(), 'a' to 0xFFFFF6DC.toInt(),
        'A' to 0xFFF3DDB0.toInt(), 'f' to 0xFFCFAF7C.toInt(), '1' to 0xFF571018.toInt(), '2' to 0xFF6A2F0C.toInt(), '3' to 0xFF6E480E.toInt(),
        '4' to 0xFF625E68.toInt(), '5' to 0xFF32180A.toInt(), '6' to 0xFF173A20.toInt(), '7' to 0xFF17386A.toInt(), '8' to 0xFF6E2448.toInt(),
        '9' to 0xFF36205E.toInt(), '0' to 0xFF43200F.toInt(), 'x' to 0xFF14161F.toInt(), 'Z' to 0xFFCFE0FF.toInt(), 'l' to 0xFF7FA8F5.toInt(),
        '!' to 0xFF26407E.toInt(), 'H' to 0xFFFFC4D6.toInt(), 'k' to 0xFFFF5C8A.toInt(), 'E' to 0xFFD23A6C.toInt(), '"' to 0xFF6E1236.toInt(),
        'S' to 0xFFB9A6FF.toInt(), 'V' to 0xFF7A5CFF.toInt(), '$' to 0xFF2C1A78.toInt(), '&' to 0xFFFFFFFF.toInt(), '*' to 0xFFE3E6EC.toInt(),
        '(' to 0xFFBFC5D0.toInt(),
    )

    /** A picture in the shared colours. */
    private fun art(vararg rows: String) = Sprite(rows.toList(), INK)

    /** A leaf in the air, as it tumbles, and a petal: 'l' light, 'm' its own colour, 'n' in the shade. */
    val LEAF_TURNS = listOf(
        listOf("..lm", ".lmm", "lmmn", "nn.."),
        listOf(".lm..", "lmmmn", ".mnn."),
        listOf("ml..", "mml.", "nmml", "..nn"),
        listOf("..l..", ".lmm.", ".mmn.", "..n.."),
    )
    val PETAL_TURNS = listOf(
        listOf(".ll", "lm."),
        listOf("ll.", ".mm"),
        listOf("l", "m", "m"),
        listOf("lmm"),
    )
    /** The leaves' colours in autumn. */
    val LEAF_COLORS = intArrayOf(0xFFE0A62E.toInt(), 0xFFD9702B.toInt(), 0xFFB83A2A.toInt(), 0xFFC98A3A.toInt())
    val PETAL_COLORS = intArrayOf(0xFFF9C6D8.toInt(), 0xFFF29BBB.toInt(), 0xFFFFE9F0.toInt())
    /** Marigolds, and the other flowers of Fulpati. */
    val MARIGOLDS = intArrayOf(0xFFF08A2E.toInt(), 0xFFFFC533.toInt(), 0xFFD6303F.toInt(), 0xFFF6F3EC.toInt())
    val SPARKS = intArrayOf(
        0xFFFF6B6B.toInt(), 0xFFFFD84A.toInt(), 0xFF6BD0FF.toInt(), 0xFF8CE07A.toInt(), 0xFFC79BFF.toInt(), 0xFFFFA64D.toInt(),
    )

    /** A young pine and a red mushroom with white spots: the ways to the left and to the right. */
    val PINE = art(
        "......6g6......", "......6G6......", ".....6gGh6.....", "....6ggGhh6....", "....6Ghhh6.....", ".....6gGh6.....", "....6ggGGh6....",
        "...6ggGGGhh6...", "...6GGghh6h6...", "....6ggGGh6....", "...6ggGGGhh6...", "..6gggGGGGhh6..", "...6Ghghhhhh6..", "...6ggGGGhh6...",
        "..6gggGGGGhh6..", ".6ggggGGGGhhh6.", "6G6Gh6hhBhh6hh6", ".6.665BBB56.66.", ".....5BBB5.....", ".....5BBB5.....",
    )
    val TOADSTOOL = art(
        ".....11141.....", "...11rrrwr11...", "..1RRrrwwrrr1..", ".1Rwwrrrrrrrr1.", "1RRwwRrrrrwwRR1", "1RRRRRwwRRwwRR1", "4wwRRRwwRRRRRR1",
        "1sRRRRRRRRRRRR1", ".15fffffffff51.", "...5fAaaaaf5...", "....5ffAAA5....", "....5fffff5....", "....5AAAAA5....", "....5fffff5....",
    )

    /** Wings open, closing, closed. */
    val BUTTERFLY = listOf(
        art(
            ".2222K...K2222.", "2OooooK.KOoooo2", "2OOoooO2OOoooo2", "uOyyyOOnOOyyyOO", "2uOYYOOKOOYYOO2", "2uuuuuuKuuuuuu2", ".22OoooKOooo22.",
            ".2OOyOOKOOyOO2.", ".2uOyOOKuOyOO2.", "..2uuuuKuuuu2..", "...2222.2222...",
        ),
        art(
            "....2K2.2K2....", "...2ooK2Koo2...", "..2OOoo2OooO2..", "..2OyyOnOyyO2..", "..2uYYOKOYYO2..", "..2uuuuKuuuu2..", "...2OooKOoo2...",
            "...2OyOKOyO2...", "...2uyOKOyO2...", "...2uuuKuuu2...", "....222.222....",
        ),
        art(
            ".....K2.2K.....", ".....2K2K2.....", "....2OoOoO2....", "....2OOnOO2....", "....2OOKOO2....", "....2uuKuu2....", ".....2oKo2.....",
            ".....2uKO2.....", ".....2uKO2.....", ".....2uKu2.....", "......2.2......",
        ),
    )
    val BEE = listOf(
        art(
            "..4w47ww4...", ".4wwwcww4...", ".7cwwcwc7x..", "..7ccccc7Kx.", "..3KyKyy55..", ".3YKyKyKnnx.", "3YYKYKYKKwKx", "xKzKYKYKKKx.",
            ".3zKzKzzz3..", "..3x3x333...",
        ),
        art(
            "............", ".444...44...", "4www4.4wwx..", "7cwwwxwwwKx.", "7ccKyKyyc5..", ".3YKyKyKnnx.", "3YYKYKYKKwKx", "xKzKYKYKKKx.",
            ".3zKzKzzz3..", "..3x3x333...",
        ),
    )

    /** The crow, with a grey neck as in Nepal: flying (wings up, wings down), standing, pecking. */
    val CROW = listOf(
        art(
            ".......xx...............", "......xMMxx.............", ".....xDDMMDx............", ".....xDDDMMx............",
            ".....xDDDDMDx...........", ".....xDDDDDDx...xx......", ".....xxDDDDDDxxxDM4x....", ".....xxDDDDDDDNNDMwKx...",
            ".xxxxxDxxDDDDDMNDDDDxxx.", "xDMMMDDxxxxxxDNNDDDDMMxx", "xxDDxxDDDDDDxDNNxxxxxxx.", ".xxxxxxxxxxDxxMNxxx.xx..",
            "..xxxxxxxxxxxxxxx.......", ".......xxxxxxx..........", "........................", "........................",
        ),
        art(
            "........................", "........................", "........................", "........................",
            "........................", "................xx......", ".............xxxDM4x....", "......xxxxxxxMNNDMwKx...",
            ".xxxxxDDMMMMDDNNDDDDxxx.", "xDMMMDMMMMMMMDMNDDDDMMxx", "xxDDxDMMMMMDDDNNxxxxxxx.", ".xxxDDMMDDDDxxMNxxx.xx..",
            "..xxDDMDDDDxxxxxx.......", "...xDDDDDxxxxx..........", "...xxxxxxx..............", "....xxxx................",
        ),
        art(
            "..............xx........", ".............xMMx.......", "............xDMwKxxxx...", "...........xDDDDDMMMxx..",
            "........xxxMxxDDDxxxx...", "......xxMMMNMxxxxxxx....", ".....xDDDDDMNMMMx.......", "....xDDMMMMMMNNNx.......",
            "....xDDMMMDDMMMx........", "...xxDDDDDDDDDx.........", "..xDDDDDDDDDxx..........", ".xDDxxxxxxxxx...........",
            "xDDDxxxxxxxx3...........", "xDDxxxxx3z33z3..........", ".xxx....3z33z3..........", "........3zz3zz3.........",
        ),
        art(
            "........................", "........................", "........................", "......xxxxxx............",
            ".....xDDDDMMxx..........", ".xxxxDMMMMDDMMx.........", "xMMDDDDDMMMMDMDx........", "xxxDxxDDDDDDDDNDx.......",
            ".xxxxxxxxDDDDNNMMxx.....", "....xxxxxxxxDNMDMMMx....", "......xxxxxxxMMDDwKx....", "........3z33z3xDDDDDx...",
            "........3z33z3xxxDDx....", "........3z33z3.xxxMMx...", "........3z33z3..xxxMxx..", "........3zz3zz3...xxx...",
        ),
    )
    /** A leaf plate of rice. */
    val PLATE = art(
        "......444......", "....44Www44....", "...4WWwRwww4...", "..4vWvWWWWWW4..", "..6vvWWWWvWW6..", ".6GhvvvvvvvGG6.", "6hhGhhhhhhhGGG6",
        ".66hhhhhhhhh66.", "...666666666...",
    )

    /** The lamb following its mother: standing, and its two steps. */
    val LAMB = listOf(
        art(
            "............4.4....", "...........4w4w4...", "..........4WWWWW4..", ".....444444vvWvvW5.", "..444wwwwWvPPfAwKa5", ".4vwwWWWvPPPAaaKKP8",
            "4WWvWWWwWmPfAAaaaa5", "4vvvWWWWWvvvAAPAAA5", "4vvWWWWWWWWWvv4555.", ".4vWWWWWWWvWW4.....", "..4vvvWvvWvv4......", "...4v4vv4v4v4......",
            "...4W4vv4v4W4......", "...5B5Bv4B5B5......",
        ),
        art(
            "............4.4....", "...........4w4w4...", "..........4WWWWW4..", ".....444444vvWvvW5.", "..444wwwwWvPPfAwKa5", ".4vwwWWWvPPPAaaKKP8",
            "4WWvWWWwWmPfAAaaaa5", "4vvvWWWWWvvvAAPAAA5", "4vvWWWWWWWWWvv4555.", ".4vWWWWWWWvWW4.....", "..4vvvWvvWvv4......", "...4vv4vvvvv4......",
            "....4W4vv5W4.......", "....5BvBBBW4.......",
        ),
        art(
            "............4.4....", "...........4w4w4...", "..........4WWWWW4..", ".....444444vvWvvW5.", "..444wwwwWvPPfAwKa5", ".4vwwWWWvPPPAaaKKP8",
            "4WWvWWWwWmPfAAaaaa5", "4vvvWWWWWvvvAAPAAA5", "4vvWWWWWWWWWvv4555.", ".4vWWWWWWWvWW4.....", "..4vvvWvvWvvv4.....", "..4vvvv44vvvW4.....",
            "..4WWvv4.4vvW4.....", "..5B5Bv4.5BBW4.....",
        ),
    )

    val PUMPKIN = art(
        ".........666......", "........6GGG6.....", ".......6GGG6......", "...22222GG22222...", "..2oooOuGGOOooo2..", ".2OooOOuhhOOOooo2.",
        "2OOOoOOOOOooOoooO2", "2OOOOyOOOooOyoooO2", "2OOOyyYOOOOyyYOOO2", "2OOOuuOOyYOOOuOOO2", "2uOOuuOOOOOOOuOOO2", "2uuOyuuyyyOOyOOOO2",
        "2uuuyyYyYyYyyuOuu2", ".2uuuYYuYuYYuuuu2.", "..2uuuuuuuuuuuu2..", "...222222222222...",
    )
    /** Its face as the candle flickers. */
    val PUMPKIN_DIM = art(
        ".........666......", "........6GGG6.....", ".......6GGG6......", "...22222GG22222...", "..2oooOuGGOOooo2..", ".2OooOOuhhOOOooo2.",
        "2OOOoOOOOOooOoooO2", "2OOOOYOOOooOYoooO2", "2OOOYYzOOOOYYzOOO2", "2OOOuuOOYzOOOuOOO2", "2uOOuuOOOOOOOuOOO2", "2uuOYuuYYYOOYOOOO2",
        "2uuuYYzYzYzYYuOuu2", ".2uuuzzuzuzzuuuu2.", "..2uuuuuuuuuuuu2..", "...222222222222...",
    )
    val BAT = listOf(
        art(
            ".999999..9...9..999999.", "9IIIIII99I999I99jIIIII9", "xDjjjIII9IIIII9jjjjjjj9", ".9jjDjjIIjjIIjIjjjDDj9.", ".xDDDjjDjjYjYjjjjjjDDx.",
            "..xxxDDDDDjjjjjDDj9xx..", "....xDxxDDwjwDDxxDx....", ".....x..xxDDDxx..x.....", "..........xxx..........", ".......................",
            ".......................",
        ),
        art(
            ".........9...9.........", "........9I999I9........", "........9IIIII9........", ".....999IjjIIjI999.....", "....9IIIjjYjYjjIII9....",
            "...9jIjjjDjjjjjjIIj9...", "...9jjjjjDwjwDjjjjj9...", "..9jjDjjDDDDDDDDjDjj9..", "..9jDDjDxxxxxxxDDDDj9..", "...9xxDx.......xDxx9...",
            "......x.........x......",
        ),
    )

    val EGGS = listOf(
        art(
            "...777...", "..7Ccc7..", ".7CcccC7.", ".7CCccC7.", ".4CwCwC4.", "4wwwwwww4", "4wCwCwCw4", "7ddCCCCC7", ".7ddddd7.", "..7ddd7..",
            "...777...",
        ),
        art(
            "...333...", "..3Yyy3..", ".3YyyyY3.", ".3Yryyr1.", ".1YYYYY1.", "1rYYrYYr1", "3zYYYYYY3", "3zrYYrYY3", ".3zzzzz3.", "..1rzz3..",
            "...133...",
        ),
        art(
            "...888...", "..8Ppp8..", ".8PpppP8.", ".8PPppP8.", ".9PPPPP9.", "9iiiiiii9", "9IiIiIiI9", "9IIIIIII9", ".8mmmmm8.", "..8mmm8..",
            "...888...",
        ),
        art(
            "...666...", "..6Ggg6..", ".6GgggG6.", ".6GGygG6.", ".6GyyyG6.", "6GGGyGGG6", "6hGGGGGG6", "3yhGGGGy3", ".6hyhyh6.", "..6hhh6..",
            "...666...",
        ),
        art(
            "...999...", "..9Iii9..", ".9IiiiI9.", ".9IIiiI9.", ".9yyyyy9.", "9IIIIIII9", "4wwwwwww4", "9jjIIIII9", ".3yyyyy3.", "..9jjj9..",
            "...999...",
        ),
    )

    /** Small mushrooms of the autumn. */
    val MUSHROOMS = listOf(
        art(
            "....55555....", "..55bbbbb55..", ".5BBbbbbbbb5.", "5BBBBbbbbbbB5", "5BBBBBBbbbBB5", "5BBBBBBBBBBB5", "5nBBBBBBBBBB5", ".5fffffffff5.",
            "..55AAAAA55..", "...5fffff5...", "...5AfffA5...", "...5fffff5...",
        ),
        art(
            "..00000..", ".0Ttttt0.", "0TTttttt0", "0TTTtttT0", "eTTTTTTTT", "eTTTTTTTT", "05fffff50", "..5AAA5..", ".5fAAAA5.", "..5fff5..",
        ),
        art(
            "....11441....", "..11rrwwr11..", ".1RRrrWwrrr1.", "1RwwRrrrrwwR1", "1RRWRRRrrwwR1", "4wRRRwwRRRRR1", "1sRRRRRRRRRR1", ".5fffffffff5.",
            "..55AAAAA55..", "...5fffff5...", "...5AfffA5...", "...5fffff5...",
        ),
    )

    /** An oil lamp and its flame's shapes. */
    val DIYA = art(".0.3333333.0.", "0t0zzzzzzz0T0", "0ettzzzzztte0", ".0eTtttttTT0.", ".0eeYTYTYTe0.", "..0eeeeeee0..", "...00eee00...")
    val FLAMES = listOf(
        art("..y..", "..y..", ".YyY.", ".YwY.", "OYwYO", "OYwYO", ".OYO."),
        art(".y...", "..y..", ".Yy..", ".YwY.", "OYwYO", "OYwYO", ".OYO."),
        art(".....", "..Y..", "..yY.", ".YwY.", ".YwYO", "OYwYO", ".OYO."),
    )

    /** The clay pot the barley grows in, with its red tika. */
    val POT = art(
        "..0055555555500..", ".0ttnnnnnnnnntt0.", ".0TTTTTTTTTTTTT0.", ".0eeeeeeeeeeeeT0.", "0TTTTTTTTTTTTTtT0", "0eTTtTTTRTTttTTT0",
        "0eTTTTTrRRTTTTTT0", "0eeTTTTTRTTTTTTe0", ".0eeTTTTTTTTTTe0.", "..5aeaTaTaTaTa5..", "..0eeeeeeeeeee0..", "...00eeeeeee00...",
    )

    /** A brass bell. */
    val BELL = art(
        "....5Y3....", "...5Bzz3...", "...3Yyy3...", "..3YYyyy3..", "..3YYYYY3..", "..3YYYYY3..", "..3YYYYY3..", ".3zzzzzzz3.", "3YYzzzzzyY3",
        ".3zzzzzzz3.", "..35Bzz33..", "....5B5....", ".....5.....",
    )

    /** Kites, each in two colours. */
    val KITES = listOf(
        art(
            "........5........", ".......1n4.......", "......1RnW4......", ".....1RRnWW4.....", "....1RRRnWWW4....", "...1RRRRnWWWW4...",
            "..1RRRRRnWWWWW4..", ".4RRRRRrnwWWWWW1.", "4WWWWnnnnnnnRRRR1", ".5nnnWWWnRRRnnn5.", "..4vvWWWnRRRss1..", "...4vvWWnRRss1...",
            "....4vvWnRss1....", ".....4vvnss1.....", "......4vns1......", ".......5n5.......", "........5........",
        ),
        art(
            "........5........", ".......7n3.......", "......7CnY3......", ".....7CCnYY3.....", "....7CCCnYYY3....", "...7CCCCnYYYY3...",
            "..7CCCCCnYYYYY3..", ".3CCCCCcnyYYYYY7.", "3YYYYnnnnnnnCCCC7", ".5nnnYYYnCCCnnn5.", "..3zzYYYnCCCdd7..", "...3zzYYnCCdd7...",
            "....3zzYnCdd7....", ".....3zzndd7.....", "......3znd7......", ".......5n5.......", "........5........",
        ),
        art(
            "........5........", ".......6n2.......", "......6GnO2......", ".....6GGnOO2.....", "....6GGGnOOO2....", "...6GGGGnOOOO2...",
            "..6GGGGGnOOOOO2..", ".2GGGGGgnoOOOOO6.", "2OOOOnnnnnnnGGGG6", ".5nnnOOOnGGGnnn5.", "..2uuOOOnGGGhh6..", "...2uuOOnGGhh6...",
            "....2uuOnGhh6....", ".....2uunhh6.....", "......2unh6......", ".......5n5.......", "........5........",
        ),
        art(
            "........5........", ".......9n8.......", "......9InP8......", ".....9IInPP8.....", "....9IIInPPP8....", "...9IIIInPPPP8...",
            "..9IIIIInPPPPP8..", ".8IIIIIinpPPPPP9.", "8PPPPnnnnnnnIIII9", ".5nnnPPPnIIInnn5.", "..8mmPPPnIIIjj9..", "...8mmPPnIIjj9...",
            "....8mmPnIjj9....", ".....8mmnjj9.....", "......8mnj9......", ".......5n5.......", "........5........",
        ),
    )

    /** The star on a Christmas tree's top. */
    val STAR = art("....3....", "...3y3...", ".33yyY33.", "3yyywYYY3", ".3yYYYz3.", ".3yYzYz3.", ".3Y333z3.", "..3...3..")

    /** What floats up from an animal: z's, a heart, a note, a star; and what falls on its nose. */
    val ZEDS = listOf(
        art(".!!!!!.", "!ZZZZZ!", ".!!!lZ!", "..!lZ!.", ".!lZ!!.", "!lllll!", ".!!!!!."),
        art(".!!!!.", "!ZZZZ!", ".!!lZ!", ".!lZ!.", "!llll!", ".!!!!."),
    )
    val HEART = art("..\"\".\"\"..", ".\"kk\"kk\".", "\"kHHkkkk\"", "\"kHkkkkE\"", ".\"kkkkE\".", "..\"kkE\"..", "...\"E\"...", "....\"....")
    val NOTE = art(
        "...\$\$\$\$\$.", "..\$SSSSS\$", "..\$V\$\$\$V\$", "..\$V\$.\$V\$", "..\$V\$.\$V\$", ".\$SV\$\$SV\$", "\$SVV\$SVV\$", ".\$V\$.\$V\$.",
        "..\$...\$..",
    )
    val SPARK = art("...3...", "..3y3..", ".3yYy3.", "3yYYYz3", ".3YzY3.", ".3z3z3.", "..3.3..")
    val NOSE_FLAKE = art(".7.7.7.", "7&7&7&7", ".7&*&7.", "7&*&*&7", ".7&*&7.", "7&7&7&7", ".7.7.7.")
    /** A puff of a car's exhaust, growing. */
    val PUFFS = listOf(
        art("&&*", "&*(", "*(("),
        art(".&&*.", "&&**(", "&***(", ".*((."),
        art("..&&&*..", ".&&&***.", "&&&****(", "&&****((", ".****((.", "..(((..."),
    )

    /** The bulbs of a string of lights. */
    val BULBS = intArrayOf(0xFFFF5A5A.toInt(), 0xFFFFD84A.toInt(), 0xFF5CD67A.toInt(), 0xFF5FA8FF.toInt(), 0xFFFF8AD0.toInt())
    /** Where the pine's lights hang (column, row of its picture), and the star on its top. */
    val PINE_LIGHTS = listOf(7 to 3, 6 to 6, 9 to 7, 5 to 9, 8 to 11, 4 to 14, 10 to 14, 7 to 14, 3 to 15, 12 to 15)

    /** The rainbow, outside in. */
    val RAINBOW = intArrayOf(
        0xFFE8505B.toInt(), 0xFFF2933A.toInt(), 0xFFF6D743.toInt(), 0xFF5DBB63.toInt(), 0xFF4A90E2.toInt(), 0xFF7E57C2.toInt(),
    )
}
