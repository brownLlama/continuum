// The next-word networks learning from what the user types (NextWordNet.learn).
package com.brownllama.continuum

import com.brownllama.continuum.prediction.Decoder
import com.brownllama.continuum.prediction.Language
import com.brownllama.continuum.prediction.NetLesson
import com.brownllama.continuum.prediction.NextWordNet
import java.io.File

/**
 * Has the next-word network of [l] learn [key], typed after [prev] and [prev2] ([start]: first in its sentence). It
 * waits until [NET_LESSON_DELAY] more words follow, or the field is left ([flushNetLessons]), so a word taken back at
 * once ([forgetNetLesson]) is never learned.
 */
internal fun ContinuumIME.teachNet(l: Language, key: String, prev: String?, prev2: String?, start: Boolean) {
    netLessons.addLast(decoder?.lesson(key, prev, prev2, start, l) ?: return)
    if (netLessons.size > NET_LESSON_DELAY) learnNow(listOf(netLessons.removeFirst()), save = false)
}

/** [key] was taken back: if it is still waiting to be learned, it never will be. */
internal fun ContinuumIME.forgetNetLesson(key: String) {
    val i = netLessons.indexOfLast { it.key == key }
    if (i >= 0) netLessons.removeAt(i)
}

/** Leaving the field: every word waiting is learned, and what was learned saved. */
internal fun ContinuumIME.flushNetLessons() {
    val all = netLessons.toList()
    netLessons.clear()
    learnNow(all, save = true)
}

/** For a backup: every word waiting is learned, and each network's file written, here and now. */
internal fun ContinuumIME.saveNetsNow() {
    val all = netLessons.toList()
    netLessons.clear()
    for (x in all) synchronized(x.net) { x.net.learn(x.before, x.key) }
    for ((l, n) in nets) synchronized(n) { if (n.unsaved > 0) writeMine(File(filesDir, l.mineFile), n) }
}

/** Forgets what the networks learned from the user, and deletes the files. */
internal fun ContinuumIME.forgetNets() {
    netLessons.clear()
    netEpoch++
    for (l in Language.entries) {
        val n = nets[l]
        if (n == null) File(filesDir, l.mineFile).delete() else synchronized(n) {
            n.forgetMine()
            File(filesDir, l.mineFile).delete()
        }
    }
}

/**
 * Learns [lessons] where the networks do their work ([Decoder.netExecutor]), then saves a network that learned
 * [NET_SAVE_EVERY] words since its last save, or with [save] any that learned something.
 */
private fun ContinuumIME.learnNow(lessons: List<NetLesson>, save: Boolean) {
    val epoch = netEpoch
    val dir = filesDir
    val all = nets.toMap()
    if (lessons.isEmpty() && (!save || all.values.none { it.unsaved > 0 })) return
    netWork.incrementAndGet()
    Decoder.netExecutor.execute {
        try {
            for (x in lessons) synchronized(x.net) { if (epoch == netEpoch) x.net.learn(x.before, x.key) }
            for ((l, n) in all) synchronized(n) {
                if (epoch == netEpoch && n.unsaved >= (if (save) 1 else NET_SAVE_EVERY)) writeMine(File(dir, l.mineFile), n)
            }
        } finally {
            netWork.decrementAndGet()
        }
    }
}

/**
 * Lets go of the networks (several MB each), to be read again with the word list. Only once all they learned is in their
 * files: while some of it is still being learned or written they stay, until Android asks again.
 */
internal fun ContinuumIME.releaseNets() {
    flushNetLessons()
    if (netWork.get() == 0 && nets.values.none { it.unsaved > 0 }) nets.clear()
}

/** Writes what [n] learned to [file], whole or not at all. */
private fun writeMine(file: File, n: NextWordNet) {
    val words = n.unsaved
    if (!DiskIo.replace(file, n::writeMine)) n.notWritten(words)
}
