package com.brownllama.continuum.fixes

import android.content.Context
import android.os.Looper
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import com.brownllama.continuum.Prefs
import com.brownllama.continuum.gif.Gif
import com.brownllama.continuum.gif.GifFeed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** A picked GIF is handed over at once; telling KLIPY it was sent comes after, and only for one that was fetched. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GifSendingTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun feed(): GifFeed {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        prefs.edit().putString(Prefs.KLIPY_KEY, "key").commit()
        return GifFeed(context, prefs)
    }

    /** Runs the main thread until [done] (at most a few seconds). */
    private fun waitFor(done: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + 5_000
        while (!done() && System.currentTimeMillis() < end) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(10) }
        return done()
    }

    @Test fun `the GIF does not wait for the report to KLIPY`() {
        val feed = feed()
        File(context.cacheDir, "gifs/cat.gif").apply { parentFile!!.mkdirs() }.writeBytes(ByteArray(10))
        val reported = CopyOnWriteArrayList<String>()
        val answer = CountDownLatch(1)
        // KLIPY doesn't answer until the test lets it.
        feed.report = { _, slug -> answer.await(20, TimeUnit.SECONDS); reported += slug }
        var sent: File? = null
        feed.fetchForSending(Gif("cat", "Cat", "https://x.test/p.gif", "https://x.test/s.gif", 1f)) { sent = it }
        assertTrue(waitFor { sent != null })
        assertEquals("cat.gif", sent!!.name)
        assertTrue(reported.isEmpty())
        answer.countDown()
        assertTrue(waitFor { reported == listOf("cat") })
    }

    @Test fun `a GIF that could not be fetched is not reported as sent`() {
        val feed = feed()
        val reported = CopyOnWriteArrayList<String>()
        feed.report = { _, slug -> reported += slug }
        var answers = 0
        var sent: File? = null
        // Not https, so it is refused without touching the network.
        feed.fetchForSending(Gif("dog", "Dog", "http://x.test/p.gif", "http://x.test/s.gif", 1f)) { answers++; sent = it }
        assertTrue(waitFor { answers == 1 })
        assertEquals(null, sent)
        Thread.sleep(100)
        assertTrue(reported.isEmpty())
    }
}
