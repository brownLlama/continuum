package com.brownllama.continuum

import android.content.Context
import com.brownllama.continuum.prediction.Language
import com.brownllama.continuum.prediction.UserModel
import java.io.File
import java.lang.ref.WeakReference

/**
 * The learned words of each language, one copy for the keyboard and the settings: what one changes the other sees. Whoever
 * uses a copy holds on to it; once nobody does, it goes, and is read from its file again next time.
 */
internal object LearnedWords {
    private val open = HashMap<String, WeakReference<UserModel>>()

    /** The learned words of [l], read in the background on first use (main thread only). */
    fun of(context: Context, l: Language): UserModel {
        val file = File(context.filesDir, l.userFile)
        return open[file.path]?.get() ?: UserModel(file, background = true).also { open[file.path] = WeakReference(it) }
    }

    /** The keyboard ends: its words are written, and read from the file again next time. */
    fun close(model: UserModel) {
        model.onNewWord = null
        model.flush()
        open.values.removeAll { it.get().let { m -> m == null || m === model } }
    }
}
