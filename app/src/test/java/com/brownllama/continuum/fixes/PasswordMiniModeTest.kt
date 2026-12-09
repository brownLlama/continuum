package com.brownllama.continuum.fixes

import android.text.InputType
import com.brownllama.continuum.Prefs
import com.brownllama.continuum.keyboard.KeyboardView
import com.brownllama.continuum.prediction.Mode
import com.brownllama.continuum.prediction.Tap
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Password and number fields open in the mode last chosen, and the mode can be switched there too. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PasswordMiniModeTest {
    private val password = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD

    @Test fun `a password field opens in mini mode and types the letters tapped`() {
        val k = Keyboard(mapOf(Prefs.MODE to "mini", Prefs.LAYOUT to "qwerty")).also { it.waitReady() }
        k.focus(k.info(password))
        assertEquals(Mode.MINI, k.ime.mode)
        assertEquals(Mode.MINI, k.view.mode)
        // Not a word: nothing is decoded or corrected.
        k.type("xqzj")
        assertEquals("xqzj", k.text)
        // A letter picked in the zoom is typed as picked.
        k.ime.onLetterTap(Tap(0f, 0f, exact = 'k' - 'a', picked = true))
        assertEquals("xqzjk", k.text)
    }

    @Test fun `the mode switches in a password field and stays switched`() {
        val k = Keyboard(mapOf(Prefs.MODE to "mini")).also { it.waitReady() }
        k.focus(k.info(password))
        k.ime.onModeToggle()
        assertEquals(Mode.FULL, k.ime.mode)
        k.ime.onModeToggle()
        assertEquals(Mode.MINI, k.ime.mode)
        k.focus(k.info(password))
        assertEquals(Mode.MINI, k.ime.mode)
    }

    @Test fun `a number field opens mini mode's numbers`() {
        val k = Keyboard(mapOf(Prefs.MODE to "mini")).also { it.waitReady() }
        k.focus(k.info(InputType.TYPE_CLASS_NUMBER))
        assertEquals(Mode.MINI, k.ime.mode)
        assertEquals(KeyboardView.Panel.SYMBOLS, k.view.panel)
    }

    @Test fun `full mode is still kept where it was chosen`() {
        val k = Keyboard(mapOf(Prefs.MODE to "full")).also { it.waitReady() }
        k.focus(k.info(password))
        assertEquals(Mode.FULL, k.ime.mode)
    }
}
