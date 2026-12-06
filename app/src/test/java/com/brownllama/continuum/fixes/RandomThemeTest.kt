package com.brownllama.continuum.fixes

import androidx.core.graphics.ColorUtils
import com.brownllama.continuum.theme.KeyboardTheme
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
class RandomThemeTest {
    private fun contrast(a: Int, b: Int) = ColorUtils.calculateContrast(a, b)

    @Test fun `every Wada palette is dark and its letters read clearly`() {
        for ((i, t) in KeyboardTheme.WADA.withIndex()) {
            val hsl = FloatArray(3).also { ColorUtils.colorToHSL(t.background, it) }
            assertTrue("palette $i is dark", !t.isLight && ColorUtils.calculateLuminance(t.background) < 0.03)
            assertTrue("palette $i background is muted", hsl[1] <= 0.26f) // 0.22 set; 8-bit rounding of dark colours adds a little
            assertTrue("palette $i letters", contrast(t.text, t.background) >= 7.0)
            assertTrue("palette $i letters on keys", contrast(t.text, t.keyFill) >= 4.5)
            assertTrue("palette $i text on accent", contrast(t.onAccent, t.accent) >= 4.5)
            assertTrue("palette $i top and bottom rows match", t.topRow == t.bottomRow)
            assertTrue("palette $i numbers match the middle row", t.numberRow == t.homeRow)
            val colors = listOf(t.topRow, t.homeRow, t.suggestion)
            for ((j, c) in colors.withIndex()) {
                assertTrue("palette $i colour $j reads on keys and pills", contrast(c, t.keyFill) >= 4.5)
                val others = colors.filterIndexed { k, _ -> k != j }
                assertTrue("palette $i colour $j stands apart", KeyboardTheme.gap(c, others) >= 12.0)
            }
        }
    }

    @Test fun `the palettes all differ, and a new pick is never the one just shown`() {
        assertTrue(KeyboardTheme.WADA.toSet().size == KeyboardTheme.WADA.size)
        val random = Random(7)
        var last: KeyboardTheme? = null
        val seen = HashSet<KeyboardTheme>()
        repeat(500) {
            val next = KeyboardTheme.randomCombo(last, random)
            assertNotEquals(last, next)
            seen += next
            last = next
        }
        assertTrue("every palette comes up", seen.size == KeyboardTheme.WADA.size)
    }
}
