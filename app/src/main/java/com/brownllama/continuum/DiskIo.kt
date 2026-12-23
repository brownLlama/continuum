package com.brownllama.continuum

import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Small files (the clipboard history, emoji counts) are read and written off the main thread. */
internal object DiskIo {
    /** One background thread for the whole app, so reads and writes of a file never overlap or run out of order. */
    val executor: Executor = ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS, LinkedBlockingQueue()) { r ->
        Thread(r, "disk-io").apply { isDaemon = true }
    }.apply { allowCoreThreadTimeOut(true) }

    /** Waits (a few seconds at most) until what was handed to [executor] so far is done. */
    fun drain() {
        val done = CountDownLatch(1)
        executor.execute { done.countDown() }
        done.await(DRAIN_S, TimeUnit.SECONDS)
    }

    private const val DRAIN_S = 5L

    /** Writes [text] to [file], whole or not at all ([replace]). */
    fun write(file: File, text: String, io: Executor?) =
        run(Runnable { replace(file) { it.write(text.toByteArray()) } }, io)

    /**
     * Replaces [file] with what [write] writes, whole or not at all: it goes to a temporary file, which takes [file]'s place
     * only once it is on the disk itself. Renamed sooner, a phone that dies then could be left with an empty file. False,
     * with [file] as it was, if that didn't work.
     */
    fun replace(file: File, write: (OutputStream) -> Unit): Boolean {
        val tmp = File(file.path + ".tmp")
        val done = runCatching {
            FileOutputStream(tmp).use { out ->
                val buffered = out.buffered()
                write(buffered)
                buffered.flush()
                sync(out)
            }
            tmp.renameTo(file)
        }.getOrDefault(false)
        if (!done) tmp.delete()
        return done
    }

    /** Waits until what was written to a file is on the disk. A seam for tests. */
    internal var sync: (FileOutputStream) -> Unit = { it.fd.sync() }

    /** Runs [task] on [io], or here and now without one (or if it no longer takes work). */
    fun run(task: Runnable, io: Executor?) {
        if (io == null || runCatching { io.execute(task) }.isFailure) task.run()
    }
}

/** A file being read into its owner's fields: at once without an [io] executor, in the background with one. */
internal class Loading(io: Executor?, load: () -> Unit) {
    @Volatile private var done = false
    /** The thread doing the read: it may use the owner while it loads. */
    @Volatile private var loader: Thread? = null
    private val latch = CountDownLatch(1)

    init {
        DiskIo.run(
            Runnable {
                loader = Thread.currentThread()
                try {
                    load()
                } finally {
                    loader = null
                    done = true
                    latch.countDown()
                }
            },
            io,
        )
    }

    /** Waits until the file has been read (at once if it has, or on the thread reading it). */
    fun await() {
        if (done || Thread.currentThread() === loader) return
        var interrupted = false
        while (true) {
            try {
                latch.await()
                break
            } catch (e: InterruptedException) {
                interrupted = true
            }
        }
        if (interrupted) Thread.currentThread().interrupt()
    }
}
