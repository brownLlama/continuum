package com.brownllama.continuum.fixes

import android.os.Bundle
import com.brownllama.continuum.R
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser

/** Password managers show their suggestions at the field, never in the keyboard, where they covered the bar and took its swipes. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PasswordManagerTest {
    @Test fun `the keyboard does not ask for a password manager's suggestions`() {
        val k = Keyboard()
        k.context.resources.getXml(R.xml.method).use { xml ->
            while (xml.next() != XmlPullParser.START_TAG) Unit
            assertFalse(xml.getAttributeBooleanValue("http://schemas.android.com/apk/res/android", "supportsInlineSuggestions", false))
        }
        assertNull(k.ime.onCreateInlineSuggestionsRequest(Bundle()))
    }
}
