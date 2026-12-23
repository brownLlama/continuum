package com.brownllama.continuum.fixes

import android.os.Looper
import com.brownllama.continuum.Prefs
import com.brownllama.continuum.prediction.Language
import com.brownllama.continuum.prediction.UserModel
import com.brownllama.continuum.userFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.Duration

/** Learned words are written when typing stops, or every hundred words, not every ten: each save writes the whole file. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SaveLessOftenTest {
    @Test fun `while typing goes on, the file is written every hundred words`() {
        val u = UserModel(File.createTempFile("user", ".tsv").also { it.delete() })
        // New words wait for the keyboard, as there.
        u.onNewWord = {}
        repeat(UserModel.SAVE_EVERY - 1) { u.learn("the", "cat") }
        assertEquals(UserModel.SAVE_EVERY - 1, u.unsaved)
        u.learn("the", "cat")
        assertEquals(0, u.unsaved)
    }

    @Test fun `the keyboard saves once typing has stopped for half a minute`() {
        val k = Keyboard(mapOf(Prefs.MODE to "full", Prefs.LANGUAGE to "en")).also { it.waitReady() }
        val looper = shadowOf(Looper.getMainLooper())
        k.focus()
        for (w in listOf("we", "can", "go")) { k.type(w); k.space() }
        // New words are written a moment later.
        looper.idleFor(Duration.ofSeconds(4))
        val user = k.ime.userFor(Language.EN)
        assertEquals(0, user.unsaved)
        for (w in listOf("we", "can", "go")) { k.type(w); k.space() }
        assertTrue(user.unsaved > 0)
        looper.idleFor(Duration.ofSeconds(20))
        assertTrue("not yet", user.unsaved > 0)
        looper.idleFor(Duration.ofSeconds(11))
        assertEquals(0, user.unsaved)
    }
}
