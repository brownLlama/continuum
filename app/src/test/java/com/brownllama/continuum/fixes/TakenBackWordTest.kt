package com.brownllama.continuum.fixes

import com.brownllama.continuum.prediction.UserModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** A word taken back (an undone typo) leaves nothing behind in the learned words, its spelling included. */
class TakenBackWordTest {
    private fun file() = File.createTempFile("user", ".tsv").also { it.delete() }

    @Test fun `a word taken back leaves the file`() {
        val f = file()
        val u = UserModel(f)
        u.learn(null, "hello", "Hello")
        u.learn("hello", "wrold", "Wrold")
        u.unlearn("hello", "wrold")
        assertNull(u.formOf("wrold"))
        u.flush()
        val saved = f.readText()
        assertFalse(saved, "rold" in saved)
        assertTrue(saved, "f\thello\tHello" in saved)
    }

    @Test fun `a word typed before keeps its spelling`() {
        val u = UserModel(file())
        repeat(2) { u.learn(null, "sanu", "SaNu") }
        u.unlearn(null, "sanu")
        assertEquals(1, u.count("sanu"))
        assertEquals("SaNu", u.formOf("sanu"))
    }

    @Test fun `reading a word again as if it had not been typed keeps its spelling`() {
        val u = UserModel(file())
        u.learn(null, "sanu", "SaNu")
        assertEquals("SaNu", u.without(null, "sanu", null) { u.formOf("sanu") })
        assertEquals("SaNu", u.formOf("sanu"))
        assertEquals(1, u.count("sanu"))
    }

    @Test fun `spellings older versions left behind go when the file is read`() {
        val f = file()
        val day = System.currentTimeMillis() / 86_400_000L
        f.writeText("u\thello\t3\t$day\nf\thello\tHello\nf\twrold\tWrold\n")
        val u = UserModel(f)
        assertEquals("Hello", u.formOf("hello"))
        assertNull(u.formOf("wrold"))
        u.flush()
        assertFalse("rold" in f.readText())
    }
}
