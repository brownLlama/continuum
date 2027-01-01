package com.brownllama.continuum.fixes

import com.brownllama.continuum.LANGUAGE_WINDOW
import com.brownllama.continuum.textAfterCommit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The text before the cursor after a word goes in, worked out from a read made before (no waiting on the app). */
class TextAfterCommitTest {
    @Test fun `a short field is all there is, with the word as written`() {
        assertEquals("hi there how ", textAfterCommit("hi there hwo", "hwo", "how "))
        assertEquals("hwo", textAfterCommit("hwo", "hwo", "hwo"))
        assertEquals("ok ", textAfterCommit("", "", "ok "))
    }

    @Test fun `a full read stays as long as a read would be`() {
        val before = "a".repeat(LANGUAGE_WINDOW)
        val got = textAfterCommit(before + "hwo", "hwo", "how ")!!
        assertEquals(LANGUAGE_WINDOW, got.length)
        assertEquals((before + "how ").takeLast(LANGUAGE_WINDOW), got)
        // A word written shorter than shown still leaves a full read.
        assertEquals((before + "a").takeLast(LANGUAGE_WINDOW), textAfterCommit(before + "abc", "abc", "a"))
    }

    @Test fun `a field that doesn't end with the word as shown is read again`() {
        assertNull(textAfterCommit("hi there", "hwo", "how "))
        assertNull(textAfterCommit(null, "hwo", "how "))
    }
}
