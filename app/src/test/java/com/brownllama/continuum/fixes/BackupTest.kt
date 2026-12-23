package com.brownllama.continuum.fixes

import android.content.DialogInterface
import android.os.Looper
import androidx.appcompat.app.AlertDialog
import androidx.core.content.edit
import androidx.preference.Preference
import androidx.preference.PreferenceManager
import com.brownllama.continuum.Backup
import com.brownllama.continuum.BackupReminder
import com.brownllama.continuum.Prefs
import com.brownllama.continuum.R
import com.brownllama.continuum.SettingsActivity
import com.brownllama.continuum.prediction.Language
import com.brownllama.continuum.saveEverything
import com.brownllama.continuum.userFor
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files

/** A backup locked with a password: what it holds, what it refuses, and how it is put back. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BackupTest {
    private val password = "correct horse".toCharArray()
    private fun dir() = Files.createTempDirectory("backup").toFile()

    /** A backup of [dir] and [prefs], quickly locked (few rounds: the app uses [Backup.ROUNDS]). */
    private fun backup(dir: File, prefs: Map<String, *>, pw: CharArray = password) =
        ByteArrayOutputStream().also { Backup.write(dir, prefs, pw, it, rounds = 1000, now = 1234L) }.toByteArray()

    @Test fun `it holds the learned files and settings, not the clipboard or this phone's own settings`() {
        val dir = dir()
        File(dir, Language.EN.userFile).writeText("u\thello\t3\t1\n")
        File(dir, Language.DE.mineFile).writeBytes(byteArrayOf(1, 2, 3))
        File(dir, "clipboard.tsv").writeText("my secret\n")
        val prefs = mapOf(
            Prefs.shortcut('a') to "on my way", Prefs.LANGUAGE to "de", Prefs.AUTOCORRECT to false, "mini_height" to 70,
            "long" to 5L, "float" to 1.5f, Prefs.ANIMAL_KINDS to setOf("llama", "cat"), Prefs.GIF_CUSTOMER_ID to "id-123",
        )
        val bytes = backup(dir, prefs)
        assertFalse("locked: no text shows", String(bytes, Charsets.ISO_8859_1).contains("on my way"))
        val c = Backup.read(ByteArrayInputStream(bytes), password)
        assertEquals(setOf(Language.EN.userFile, Language.DE.mineFile), c.files.keys)
        assertEquals("u\thello\t3\t1\n", String(c.files.getValue(Language.EN.userFile)))
        assertArrayEquals(byteArrayOf(1, 2, 3), c.files.getValue(Language.DE.mineFile))
        assertEquals(prefs - Prefs.GIF_CUSTOMER_ID, c.prefs)
        assertEquals(1234L, c.savedAt)
    }

    @Test fun `a wrong password, a changed byte or another file is refused`() {
        val dir = dir()
        File(dir, Language.EN.userFile).writeText("u\thello\t3\t1\n")
        val bytes = backup(dir, mapOf(Prefs.LANGUAGE to "en"))
        try {
            Backup.read(ByteArrayInputStream(bytes), "wrong horse".toCharArray()); fail()
        } catch (_: Backup.WrongPassword) {}
        val changed = bytes.copyOf().also { it[it.size - 20] = (it[it.size - 20] + 1).toByte() }
        try {
            Backup.read(ByteArrayInputStream(changed), password); fail()
        } catch (_: Backup.WrongPassword) {}
        // The header is checked too: fewer rounds written in can't slip past.
        val rounds = bytes.copyOf().also { it[15] = (it[15] + 1).toByte() }
        try {
            Backup.read(ByteArrayInputStream(rounds), password); fail()
        } catch (_: Backup.WrongPassword) {}
        for (other in listOf(ByteArray(0), "hello world, not a backup".toByteArray(), bytes.copyOf(20))) {
            try {
                Backup.read(ByteArrayInputStream(other), password); fail()
            } catch (_: Backup.NotABackup) {}
        }
    }

    @Test fun `restoring replaces settings at once and the files at the next start, keeping this phone's own`() {
        val from = dir()
        File(from, Language.EN.userFile).writeText("from the backup\n")
        val c = Backup.read(ByteArrayInputStream(backup(from, mapOf(Prefs.LANGUAGE to "de", Prefs.shortcut('b') to "brb"))), password)
        val dir = dir()
        File(dir, Language.EN.userFile).writeText("this phone's\n")
        File(dir, Language.DE.userFile).writeText("this phone's German\n")
        File(dir, "clipboard.tsv").writeText("kept\n")
        val prefs = PreferenceManager.getDefaultSharedPreferences(RuntimeEnvironment.getApplication())
        prefs.edit(commit = true) {
            putString(Prefs.shortcut('a'), "old")
            putString(Prefs.GIF_CUSTOMER_ID, "mine")
        }
        Backup.stage(dir, prefs, c)
        assertEquals("de", prefs.getString(Prefs.LANGUAGE, null))
        assertEquals("brb", prefs.getString(Prefs.shortcut('b'), null))
        assertNull("not in the backup", prefs.getString(Prefs.shortcut('a'), null))
        assertEquals("mine", prefs.getString(Prefs.GIF_CUSTOMER_ID, null))
        // Files wait for the next start.
        assertEquals("this phone's\n", File(dir, Language.EN.userFile).readText())
        Backup.applyStaged(dir)
        assertEquals("from the backup\n", File(dir, Language.EN.userFile).readText())
        assertFalse("not in the backup", File(dir, Language.DE.userFile).exists())
        assertEquals("kept\n", File(dir, "clipboard.tsv").readText())
        assertFalse(File(dir, "restore").exists())
        // Again (as after a crash halfway): nothing changes.
        Backup.applyStaged(dir)
        assertEquals("from the backup\n", File(dir, Language.EN.userFile).readText())
    }

    @Test fun `a restore cut short is dropped`() {
        val dir = dir()
        File(dir, Language.EN.userFile).writeText("this phone's\n")
        File(dir, "restore").mkdirs()
        File(dir, "restore/${Language.EN.userFile}").writeText("half\n")
        Backup.applyStaged(dir)
        assertEquals("this phone's\n", File(dir, Language.EN.userFile).readText())
        assertFalse(File(dir, "restore").exists())
    }

    @Test fun `a backup has the words typed a moment ago, and the keyboard starts with a restored one`() {
        val k = Keyboard(mapOf(Prefs.MODE to "full", Prefs.LANGUAGE to "en")).also { it.waitReady() }
        k.focus()
        for (w in listOf("zebra", "crossing", "zebra")) { k.type(w); k.space() }
        k.ime.saveEverything()()
        val dir = k.ime.filesDir
        val bytes = backup(dir, PreferenceManager.getDefaultSharedPreferences(k.ime).all)
        val c = Backup.read(ByteArrayInputStream(bytes), password)
        assertTrue(String(c.files.getValue(Language.EN.userFile)).contains("u\tzebra\t2"))
        assertTrue("what the network learned", Language.EN.mineFile in c.files)
        // Forgotten here, then restored: a keyboard started afterwards has the words again.
        k.ime.userFor(Language.EN).clear()
        k.ime.userFor(Language.EN).flush()
        Backup.stage(dir, PreferenceManager.getDefaultSharedPreferences(k.ime), c)
        com.brownllama.continuum.LearnedWords.close(k.ime.userFor(Language.EN))
        k.ime.users.clear()
        val again = Keyboard(mapOf(Prefs.MODE to "full", Prefs.LANGUAGE to "en")).also { it.waitReady() }
        assertEquals(2, again.ime.userFor(Language.EN).count("zebra"))
        assertFalse(File(dir, "restore").exists())
    }

    @Test fun `a backup is asked for a month on, a month after each one saved, and a week after Later`() {
        val prefs = PreferenceManager.getDefaultSharedPreferences(RuntimeEnvironment.getApplication())
        val day = 24L * 60 * 60 * 1000
        val t = 1_800_000_000_000L
        assertFalse("asked the first time, it starts counting", BackupReminder.due(prefs, t))
        assertFalse(BackupReminder.due(prefs, t + 29 * day))
        assertTrue(BackupReminder.due(prefs, t + 30 * day))
        BackupReminder.later(prefs, t + 30 * day)
        assertFalse(BackupReminder.due(prefs, t + 36 * day))
        assertTrue(BackupReminder.due(prefs, t + 37 * day))
        BackupReminder.saved(prefs, t + 37 * day)
        assertEquals(t + 37 * day, BackupReminder.lastSaved(prefs))
        assertEquals(3, BackupReminder.days(t + 37 * day, t + 40 * day + 5))
        assertFalse(BackupReminder.due(prefs, t + 66 * day))
        assertTrue(BackupReminder.due(prefs, t + 67 * day))
        // When this phone saved a backup isn't in one; a backup restored starts the count again.
        val c = Backup.read(ByteArrayInputStream(backup(dir(), mapOf(Prefs.BACKUP_SAVED_AT to 5L, Prefs.BACKUP_DUE to 6L))), password)
        assertFalse(Prefs.BACKUP_SAVED_AT in c.prefs || Prefs.BACKUP_DUE in c.prefs)
        Backup.stage(dir(), prefs, c, now = t + 70 * day)
        assertEquals(t + 37 * day, BackupReminder.lastSaved(prefs))
        assertFalse(BackupReminder.due(prefs, t + 99 * day))
        assertTrue(BackupReminder.due(prefs, t + 100 * day))
    }

    @Test fun `the main settings page reminds once a backup is due, and says when the last was saved`() {
        val prefs = PreferenceManager.getDefaultSharedPreferences(RuntimeEnvironment.getApplication())
        prefs.edit(commit = true) { putLong(Prefs.BACKUP_DUE, 1L) }
        val activity = Robolectric.buildActivity(SettingsActivity::class.java).setup().get()
        val f = SettingsActivity.ScreenFragment.of("root")
        activity.supportFragmentManager.beginTransaction().replace(R.id.prefs, f).commitNow()
        shadowOf(Looper.getMainLooper()).idle()
        val card = f.findPreference<Preference>("backup_reminder_cat")!!
        val reminder = f.findPreference<Preference>("backup_reminder")!!
        val save = f.findPreference<Preference>("backup_save")!!
        assertTrue(card.isVisible)
        assertTrue(reminder.summary.toString().startsWith("None saved yet"))
        assertTrue(save.summary.toString().endsWith("Not saved on this phone yet"))
        // "Later": gone for a week.
        reminder.onPreferenceClickListener!!.onPreferenceClick(reminder)
        shadowOf(Looper.getMainLooper()).idle()
        (ShadowDialog.getLatestDialog() as AlertDialog).getButton(DialogInterface.BUTTON_NEUTRAL).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(card.isVisible)
        // Saved (as BackupFlow notes it): the row says when.
        BackupReminder.saved(prefs, System.currentTimeMillis())
        f.refreshMenu()
        assertFalse(card.isVisible)
        assertTrue(save.summary.toString().contains("Last saved "))
    }
}
