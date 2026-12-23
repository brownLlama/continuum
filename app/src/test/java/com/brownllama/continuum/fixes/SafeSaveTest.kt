package com.brownllama.continuum.fixes

import com.brownllama.continuum.DiskIo
import com.brownllama.continuum.prediction.UserModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException

/** A phone that dies while something is saved keeps the old file or the new one, never an empty or a half one. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SafeSaveTest {
    private val dir = java.nio.file.Files.createTempDirectory("save").toFile()
    private val real = DiskIo.sync

    @After fun tidy() {
        DiskIo.sync = real
        dir.deleteRecursively()
    }

    @Test fun `the new file is on the disk, whole, before it takes the old one's place`() {
        val file = File(dir, "a.tsv").apply { writeText("old") }
        var seen: Pair<String, String>? = null
        DiskIo.sync = { seen = file.readText() to File(dir, "a.tsv.tmp").readText(); real(it) }
        DiskIo.write(file, "new", null)
        assertEquals("old" to "new", seen)
        assertEquals("new", file.readText())
        assertEquals(listOf("a.tsv"), dir.list()!!.toList())
    }

    @Test fun `a save that fails leaves the old file and nothing else`() {
        val file = File(dir, "a.tsv").apply { writeText("old") }
        assertFalse(DiskIo.replace(file) { it.write(1); throw IOException("no room") })
        DiskIo.sync = { throw IOException("not on the disk") }
        assertFalse(DiskIo.replace(file) { it.write(1) })
        assertEquals("old", file.readText())
        assertEquals(listOf("a.tsv"), dir.list()!!.toList())
    }

    @Test fun `learned words are saved this way`() {
        val file = File(dir, "user_model.tsv")
        var whole = false
        DiskIo.sync = { whole = "u\tzorbix\t1" in File(file.path + ".tmp").readText(); real(it) }
        UserModel(file).apply { learn("the", "zorbix"); flush() }
        assertTrue(whole)
        assertEquals(1, UserModel(file).bigramCount("the", "zorbix"))
    }
}
