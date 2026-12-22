package com.brownllama.continuum.fixes

import com.brownllama.continuum.clipboard.ClipboardHistory
import com.brownllama.continuum.keyboard.KeyboardView
import com.brownllama.continuum.keyboard.clipCardRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.Duration

/** Single clips pinned and deleted, and codes and card numbers that go by themselves. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ClipboardPinTest {
    @get:Rule val tmp = TemporaryFolder()
    private var clock = 1_000_000_000L
    private val file by lazy { File(tmp.root, "clipboard.tsv") }
    private fun history() = ClipboardHistory(file, now = { clock })
    private val day = 24L * 60 * 60 * 1000

    @Test fun `a pinned clip comes first, outlives the others and a clear, and is saved`() {
        val h = history()
        h.add("address"); clock++
        h.add("other"); clock++
        h.setPinned(1, true)
        assertEquals(listOf("address", "other"), h.texts())
        assertEquals(listOf(true, false), h.clips().map { it.pinned })
        h.add("newest")
        assertEquals(listOf("address", "newest", "other"), h.texts())
        // Copied again, it stays pinned, once.
        h.add("address")
        assertEquals(listOf("address", "newest", "other"), h.texts())
        clock += 8 * day
        assertEquals(listOf("address"), h.texts())
        assertEquals(listOf("address" to true), history().clips().map { it.text to it.pinned })
        h.add("later")
        h.clear()
        assertEquals(listOf("address"), h.texts())
        h.clear(pinned = true)
        assertEquals(emptyList<String>(), history().texts())
    }

    @Test fun `unpinned, a clip is kept as if just copied`() {
        val h = history()
        h.add("old"); h.setPinned(0, true)
        clock += 30 * day
        h.setPinned(0, false)
        assertEquals(listOf("old"), h.texts())
        clock += 8 * day
        assertEquals(emptyList<String>(), h.texts())
    }

    @Test fun `pinned clips don't take the others' places`() {
        val h = history()
        repeat(5) { h.add("pin $it"); h.setPinned(h.texts().indexOf("pin $it"), true) }
        repeat(40) { h.add("text $it") }
        assertEquals(5 + ClipboardHistory.MAX_ITEMS, h.texts().size)
    }

    @Test fun `one clip is deleted on its own, a pinned one too`() {
        val h = history()
        h.add("a"); h.add("b"); h.add("c")
        h.remove(1)
        assertEquals(listOf("c", "a"), h.texts())
        h.setPinned(1, true)
        h.remove(0)
        assertEquals(listOf("c"), h.texts())
        assertEquals(listOf("c"), history().texts())
    }

    @Test fun `a pinned text keeps its tabs and line breaks`() {
        val h = history()
        h.add("a\tb\nc\\d"); h.setPinned(0, true)
        assertEquals(listOf("a\tb\nc\\d"), history().texts())
    }

    @Test fun `codes and card numbers are told from other text`() {
        for (code in listOf("123456", "4821", "123 456", "1234-5678", "G-481902", " 90210345 ", "4111 1111 1111 1111", "4111111111111111", "3782 822463 10005"))
            assertTrue(code, ClipboardHistory.isQuick(code))
        for (text in listOf("hello", "12", "call me at 5", "4111 1111 1111 1112", "123456789", "+49 170 1234567", "DE89 3704 0044 0532 0130 00", "Code: 123456", ""))
            assertFalse(text, ClipboardHistory.isQuick(text))
    }

    @Test fun `a code goes after ten minutes, unless it is pinned`() {
        val h = history()
        h.add("text"); h.add("123456"); h.add("654321")
        h.setPinned(0, true)
        clock += ClipboardHistory.QUICK_MS - 1
        assertEquals(listOf("654321", "123456", "text"), h.texts())
        clock += 2
        h.expire()
        assertEquals(listOf("654321", "text"), h.texts())
        assertFalse(file.readText().contains("123456"))
    }

    // ---- in the keyboard ------------------------------------------------------------------------------------------------

    private fun keyboard() = Keyboard().also { it.waitReady(); it.focus() }

    /** Holds the finger on card [i], at [part] of its width, for [ms]. */
    private fun Keyboard.touchCard(i: Int, part: Float = 0.5f, ms: Long = 30) {
        val r = android.graphics.RectF()
        view.clipCardRect(i, r)
        val x = r.left + r.width() * part + view.kbLeft
        val y = r.centerY() + view.overlayH
        val t = android.os.SystemClock.uptimeMillis()
        fun send(action: Int, at: Long) = android.view.MotionEvent.obtain(t, at, action, x, y, 0).let { view.dispatchTouchEvent(it); it.recycle() }
        send(android.view.MotionEvent.ACTION_DOWN, t)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
        send(android.view.MotionEvent.ACTION_UP, t + ms)
        idle()
    }

    @Test fun `a held card offers its pin and its bin, and doesn't paste`() {
        val k = keyboard()
        k.copy("first", 1L); k.copy("second", 2L)
        k.view.showPanel(KeyboardView.Panel.CLIPBOARD); k.layoutView()
        k.touchCard(1, ms = 700)
        assertEquals("", k.text)
        assertEquals(1, k.view.clipMenu)
        // The left half pins.
        k.touchCard(1, part = 0.25f)
        assertEquals(listOf("first", "second"), k.ime.clipTexts)
        assertEquals(listOf(true, false), k.view.clipPinned)
        assertEquals(-1, k.view.clipMenu)
        // The right half deletes, though it is still what Android's clipboard holds.
        k.touchCard(1, ms = 700); k.touchCard(1, part = 0.75f)
        assertEquals(listOf("first"), k.ime.clipTexts)
        k.blur(); k.focus()
        assertEquals(listOf("first"), k.ime.clipTexts)
        // A touch elsewhere puts the buttons away; the next one pastes.
        k.view.showPanel(KeyboardView.Panel.CLIPBOARD); k.layoutView()
        k.copy("third", 3L); k.ime.onClipboardOpen()
        k.touchCard(0, ms = 700); k.touchCard(1)
        assertEquals("", k.text)
        k.touchCard(0)
        assertEquals("first", k.text)
    }

    @Test fun `a code that has gone doesn't come back from Android's clipboard`() {
        val k = keyboard()
        k.copy("483920", System.currentTimeMillis())
        assertEquals(listOf("483920"), k.ime.clipTexts)
        k.ime.onClipDelete(0)
        k.blur(); k.focus()
        assertEquals(emptyList<String>(), k.ime.clipTexts)
        // An old one still lying there is not taken in when the keyboard opens.
        val l = keyboard()
        l.copy("112233", System.currentTimeMillis() - 2 * ClipboardHistory.QUICK_MS)
        l.ime.clipboard.clear(pinned = true)
        l.blur(); l.focus()
        assertEquals(emptyList<String>(), l.ime.clipTexts)
    }
}
