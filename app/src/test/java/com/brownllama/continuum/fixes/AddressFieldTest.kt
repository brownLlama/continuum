package com.brownllama.continuum.fixes

import android.text.InputType
import com.brownllama.continuum.Prefs
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Pieces of email and web addresses are not learned as words; ordinary fields still teach the keyboard. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AddressFieldTest {
    private fun learnedIn(variation: Int): Int {
        val k = Keyboard(mapOf(Prefs.MODE to "full", Prefs.LAYOUT to "qwerty")).also { it.waitReady() }
        val before = k.ime.learnedCount("garden")
        k.focus(k.info(InputType.TYPE_CLASS_TEXT or variation))
        k.type("garden"); k.space()
        k.type("garden"); k.space()
        assertEquals("garden garden", k.text.trim().lowercase())
        return k.ime.learnedCount("garden") - before
    }

    @Test fun `an email field teaches nothing`() = assertEquals(0, learnedIn(InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS))

    @Test fun `an email field on a web page teaches nothing`() = assertEquals(0, learnedIn(InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS))

    @Test fun `a web address field teaches nothing`() = assertEquals(0, learnedIn(InputType.TYPE_TEXT_VARIATION_URI))

    @Test fun `an ordinary field still does`() = assertEquals(2, learnedIn(InputType.TYPE_TEXT_VARIATION_NORMAL))

    @Test fun `the text of an email still does`() = assertEquals(2, learnedIn(InputType.TYPE_TEXT_VARIATION_LONG_MESSAGE))
}
