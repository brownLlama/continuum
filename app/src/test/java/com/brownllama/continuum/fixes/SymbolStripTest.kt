package com.brownllama.continuum.fixes

import com.brownllama.continuum.keyboard.Layouts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SymbolStripTest {
    private val strips = listOf(Layouts.MINI_STRIP, Layouts.MINI_NUMBER_STRIP)

    @Test fun `each strip has a slot per letter, clipboard first and emoji last, nothing twice`() {
        for (s in strips) {
            assertEquals(26, s.size)
            assertEquals(Layouts.CLIPBOARD_SLOT, s.first())
            assertEquals(Layouts.EMOJI_SLOT, s.last())
            assertEquals(s.size, s.toSet().size)
        }
    }

    @Test fun `the letters' strip has every digit, and no punctuation a double space gives`() {
        for (d in '0'..'9') assertTrue(d.toString() in Layouts.MINI_STRIP)
        for (s in strips) for (p in listOf(".", ",", "?", "!")) assertTrue("$p left out", p !in s)
    }

    @Test fun `number mode's strip only has symbols the letters' strip doesn't, but for the euro`() {
        val shared = Layouts.MINI_NUMBER_STRIP.drop(1).dropLast(1).filter { it in Layouts.MINI_STRIP && it != "€" }
        assertTrue("both strips have $shared", shared.isEmpty())
        assertTrue(Layouts.MINI_NUMBER_STRIP.none { it.length == 1 && it[0].isDigit() })
    }

    @Test fun `number mode's big keys are the digits, then decimal marks and the time colon`() {
        assertEquals(listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0", ".", ",", ":"), Layouts.MINI_NUMBER_ROW)
    }
}
