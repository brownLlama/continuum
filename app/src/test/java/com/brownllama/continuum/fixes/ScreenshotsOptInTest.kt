package com.brownllama.continuum.fixes

import android.app.Application
import android.content.Context
import androidx.preference.Preference
import androidx.preference.PreferenceManager
import androidx.preference.SwitchPreferenceCompat
import androidx.test.core.app.ApplicationProvider
import com.brownllama.continuum.Prefs
import com.brownllama.continuum.R
import com.brownllama.continuum.SCREENSHOT_PERMISSION
import com.brownllama.continuum.SettingsActivity
import com.brownllama.continuum.keepScreenshotsOn
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/** "Screenshots in clipboard" is off until switched on, and nothing asks for photos before; who had it keeps it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ScreenshotsOptInTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val prefs = PreferenceManager.getDefaultSharedPreferences(app)

    private fun givePhotos() = shadowOf(app).grantPermissions(SCREENSHOT_PERMISSION)

    @Test fun `the app opens without asking for photos, and the setting is off`() {
        val activity = Robolectric.buildActivity(SettingsActivity::class.java).setup().get()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertNull(ShadowDialog.getLatestDialog())
        assertNull(shadowOf(activity).lastRequestedPermission)
        val typing = SettingsActivity.ScreenFragment.of("typing")
        activity.supportFragmentManager.beginTransaction().replace(R.id.prefs, typing).commitNow()
        val switch = typing.findPreference<SwitchPreferenceCompat>(Prefs.SCREENSHOTS)!!
        assertFalse(switch.isChecked)
        assertFalse(typing.findPreference<Preference>("screenshots_permission")!!.isVisible)
        // Switching it on asks.
        switch.performClick()
        assertTrue(switch.isChecked)
        assertEquals(listOf(SCREENSHOT_PERMISSION), shadowOf(activity).lastRequestedPermission.requestedPermissions.toList())
    }

    @Test fun `who gave photo access before keeps it on, until they reset it`() {
        givePhotos()
        app.keepScreenshotsOn(prefs)
        assertTrue(prefs.getBoolean(Prefs.SCREENSHOTS, Prefs.SCREENSHOTS_DEFAULT))
        prefs.edit().remove(Prefs.SCREENSHOTS).commit()
        app.keepScreenshotsOn(prefs)
        assertFalse(prefs.getBoolean(Prefs.SCREENSHOTS, Prefs.SCREENSHOTS_DEFAULT))
    }

    @Test fun `who switched it off keeps it off`() {
        givePhotos()
        prefs.edit().putBoolean(Prefs.SCREENSHOTS, false).commit()
        app.keepScreenshotsOn(prefs)
        assertFalse(prefs.getBoolean(Prefs.SCREENSHOTS, Prefs.SCREENSHOTS_DEFAULT))
    }

    @Test fun `the keyboard starting again still finds the screenshots taken meanwhile`() {
        val seen = app.getSharedPreferences("screenshots", Context.MODE_PRIVATE)
        seen.edit().putString("seen", "5:7").commit()
        givePhotos()
        // The old default, with nothing saved: kept on, and not taken for being switched on just now.
        val k = Keyboard()
        assertTrue(k.ime.screenshotsOn)
        assertEquals("5:7", seen.getString("seen", null))
    }

    @Test fun `switching it on starts from now, not with old screenshots`() {
        val seen = app.getSharedPreferences("screenshots", Context.MODE_PRIVATE)
        seen.edit().putString("seen", "5:7").commit()
        val k = Keyboard()
        assertFalse(k.ime.screenshotsOn)
        prefs.edit().putBoolean(Prefs.SCREENSHOTS, true).commit()
        k.idle()
        assertTrue(k.ime.screenshotsOn)
        assertTrue(seen.getString("seen", null)!!.substringBefore(':').toLong() > 1_000_000)
    }
}
