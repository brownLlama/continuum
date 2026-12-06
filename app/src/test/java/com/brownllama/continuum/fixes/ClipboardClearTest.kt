package com.brownllama.continuum.fixes

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Deleted clips stay deleted, though the last one is still on the system clipboard. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ClipboardClearTest {
    private fun keyboard() = Keyboard().also {
        it.waitReady()
        it.focus()
    }

    /** The keyboard closes and opens again: it looks at the system clipboard then. */
    private fun reopen(k: Keyboard) {
        k.blur()
        k.focus()
        k.idle()
    }

    @Test fun `cleared, the last copy doesn't come back when the keyboard opens again`() {
        val k = keyboard()
        k.copy("first", 1L)
        k.copy("last", 2L)
        assertEquals(listOf("last", "first"), k.ime.clipTexts)
        k.ime.onClipClear()
        reopen(k)
        assertEquals(emptyList<String>(), k.ime.clipTexts)
        reopen(k)
        assertEquals(emptyList<String>(), k.ime.clipTexts)
    }

    @Test fun `copied again after clearing, it comes in`() {
        val k = keyboard()
        k.copy("last", 2L)
        k.ime.onClipClear()
        k.copy("last", 3L)
        assertEquals(listOf("last"), k.ime.clipTexts)
        k.copy("new", 4L)
        assertEquals(listOf("new", "last"), k.ime.clipTexts)
    }

    @Test fun `the card of the clip still on the clipboard, deleted, stays deleted`() {
        val k = keyboard()
        k.copy("older", 1L)
        k.copy("current", 2L)
        k.ime.onClipRemove(0)
        reopen(k)
        assertEquals(listOf("older"), k.ime.clipTexts)
    }

    @Test fun `deleting an older card leaves the current clip alone`() {
        val k = keyboard()
        k.copy("older", 1L)
        k.copy("current", 2L)
        k.ime.onClipRemove(1)
        reopen(k)
        assertEquals(listOf("current"), k.ime.clipTexts)
    }
}
