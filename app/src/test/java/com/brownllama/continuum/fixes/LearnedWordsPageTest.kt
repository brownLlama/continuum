package com.brownllama.continuum.fixes

import android.content.DialogInterface
import android.widget.EditText
import com.brownllama.continuum.LearnedWords
import com.brownllama.continuum.LearnedWordsFragment
import com.brownllama.continuum.LearnedWordsFragment.Show
import com.brownllama.continuum.Prefs
import com.brownllama.continuum.R
import com.brownllama.continuum.SettingsActivity
import com.brownllama.continuum.prediction.Language
import com.brownllama.continuum.prediction.UserModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** Settings → Typing → Your words, and what it does to the learned words the keyboard uses. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LearnedWordsPageTest {
    private fun idle() = shadowOf(android.os.Looper.getMainLooper()).idle()

    private fun page(): LearnedWordsFragment {
        val activity = Robolectric.buildActivity(SettingsActivity::class.java).setup().get()
        val f = LearnedWordsFragment()
        activity.supportFragmentManager.beginTransaction().replace(R.id.prefs, f).commitNow()
        // The word lists are read in the background.
        val end = System.currentTimeMillis() + 60_000
        while (f.rows.isEmpty() && System.currentTimeMillis() < end) { idle(); Thread.sleep(20); f.refresh() }
        return f
    }

    private fun LearnedWordsFragment.texts() = rows.map { it.text }

    @Test fun `it lists the user's own words, and edits the ones the keyboard is using`() {
        val k = Keyboard(mapOf(Prefs.MODE to "full", Prefs.LAYOUT to "qwertz"))
        k.waitReady(); k.focus()
        for (w in listOf("hello", "zorbix", "zorbix", "pokhara")) { k.type(w); k.space() }
        val user = k.ime.user
        assertSame(user, LearnedWords.of(k.context, Language.EN))
        val f = page()
        assertEquals("the most typed first, and none the word list has", listOf("zorbix", "pokhara"), f.texts())
        f.choose(Show.ALL)
        assertTrue(f.texts().toString(), "hello" in f.texts())
        f.choose(Show.OWN)

        // Written otherwise.
        val dialog = f.edit(f.rows[1])!!
        dialog.findViewById<EditText>(R.id.word_input)!!.setText("Pokharaa")
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick(); idle()
        assertEquals(0, user.count("pokhara"))
        assertTrue(user.isConfirmed("pokharaa"))
        assertEquals("Pokharaa", user.formOf("pokharaa"))
        // Deleted.
        f.edit(f.rows.first { it.text == "zorbix" })!!.getButton(DialogInterface.BUTTON_NEUTRAL).performClick(); idle()
        assertEquals(0, user.count("zorbix"))
        assertEquals(listOf("Pokharaa"), f.texts())
        // Added: the keyboard types it at once.
        val add = f.edit(null)!!
        add.findViewById<EditText>(R.id.word_input)!!.setText("quibbix")
        add.getButton(DialogInterface.BUTTON_POSITIVE).performClick(); idle()
        assertTrue(user.isConfirmed("quibbix"))
        k.ime.onModeToggle(); k.focus(); k.type("quibbix"); k.space()
        assertEquals("quibbix ", k.text)
    }

    @Test fun `what isn't one word is not added`() {
        LearnedWords.of(androidx.test.core.app.ApplicationProvider.getApplicationContext(), Language.EN).teach("zorbix")
        val f = page()
        for (bad in listOf("two words", "abc1", "", "!!")) {
            val add = f.edit(null)!!
            add.findViewById<EditText>(R.id.word_input)!!.setText(bad)
            add.getButton(DialogInterface.BUTTON_POSITIVE).performClick(); idle()
        }
        assertEquals(listOf("zorbix"), f.texts())
    }

    @Test fun `a word dragged into the bin is listed as hidden, and can come back`() {
        val user = LearnedWords.of(androidx.test.core.app.ApplicationProvider.getApplicationContext(), Language.EN)
        user.teach("zorbix")
        user.forget("hello", "hello")
        val f = page()
        f.choose(Show.HIDDEN)
        assertEquals(listOf("hello"), f.texts())
        f.edit(f.rows[0])!!.getButton(DialogInterface.BUTTON_POSITIVE).performClick(); idle()
        assertFalse(user.isBlocked("hello"))
        assertEquals(emptyList<String>(), f.texts())
    }

    @Test fun `words taught, rewritten and deleted are saved`() {
        val file = File.createTempFile("user", ".tsv").also { it.delete() }
        val u = UserModel(file)
        u.learn("in", "kathmandu", "Kathmandu"); u.learn("in", "kathmandu", "Kathmandu"); u.learn("in", "kathmandu", "Kathmandu")
        assertTrue(u.rewrite("kathmandu", "kathmandu"))
        assertEquals("kathmandu", u.formOf("kathmandu"))
        assertEquals("the same letters: its pairs stay", 3, u.bigramCount("in", "kathmandu"))
        assertTrue(u.rewrite("kathmandu", "Katmandu"))
        assertEquals(3, u.count("katmandu"))
        assertEquals(0, u.count("kathmandu"))
        assertEquals(3L, u.total)
        assertTrue(u.teach("zorbix"))
        assertFalse(u.teach("123"))
        u.delete("katmandu")
        u.flush()
        val again = UserModel(file)
        assertEquals(listOf("zorbix"), again.all().map { it.key })
        assertNull(again.formOf("katmandu"))
        assertNotNull(again.formOf("zorbix"))
    }
}
