// Word lists and learned words per language: loading them and switching language.
package com.brownllama.continuum

import com.brownllama.continuum.prediction.Decoder
import com.brownllama.continuum.prediction.Dictionary
import com.brownllama.continuum.prediction.Language
import com.brownllama.continuum.prediction.NextWordNet
import com.brownllama.continuum.prediction.SoundIndex
import com.brownllama.continuum.prediction.TwoLanguages
import com.brownllama.continuum.prediction.UserModel
import java.io.File
import java.util.concurrent.Executors

/** The learned words of [l], read on first use. */
internal fun ContinuumIME.userFor(l: Language): UserModel = users.getOrPut(l) {
    LearnedWords.of(this, l).also { m ->
        // New words are written a moment later (and when the keyboard closes), not one write each.
        m.onNewWord = {
            main.removeCallbacks(saveLearned)
            main.postDelayed(saveLearned, SAVE_DELAY_MS)
        }
    }
}

/** The learned words the word with this [key] was last learned in; with one language at a time, always [ContinuumIME.user]. */
internal fun ContinuumIME.userOf(key: String): UserModel = learnedIn[key]?.takeIf { bothLanguages }?.let(::userFor) ?: user

/** The language a word being learned is of: the one it was read in, else the one it likely is. */
internal fun ContinuumIME.languageOf(word: String, key: String): Language {
    val d = decoder as? TwoLanguages ?: return language
    val read = result?.let { r -> (r.words + r.completions + r.corrections).filter { it.key == key } }.orEmpty()
    return (read.firstOrNull { it.display.equals(word, ignoreCase = true) } ?: read.firstOrNull())?.language ?: d.languageOf(key)
}

/** With both languages: a new text is likely in the main one, or in the one last typed in this app. */
internal fun ContinuumIME.startLanguages() {
    val d = decoder as? TwoLanguages ?: return
    val english = appEnglish[currentPackage]?.let { 0.5f + (it - 0.5f) * (2 * APP_LANGUAGE_SHARE - 1) }
        ?: if (language.english) MAIN_LANGUAGE_SHARE else 1 - MAIN_LANGUAGE_SHARE
    d.prior = english
    d.readAfter(emptyList())
}

/** Leaving a field: remembers which language was typed in it, for the next one in this app. */
internal fun ContinuumIME.noteAppLanguage() {
    val d = decoder as? TwoLanguages ?: return
    val pkg = currentPackage ?: return
    if (learning && prevWord != null) appEnglish[pkg] = d.share(Language.EN)
}

/**
 * Reads the word list of [l], and with [both] the other one's too (on the loading thread), and, if that is still what is
 * wanted, starts using it.
 */
internal fun ContinuumIME.loadDictionaryNow(l: Language, both: Boolean) {
    val d = runCatching { Dictionary.load(this, l) }.getOrNull()
    val second = if (both) runCatching { Dictionary.load(this, l.other) }.getOrNull() else null
    val sounds = listOfNotNull(d, second).firstOrNull { it.language.english }?.let(::SoundIndex)
    val nets = listOfNotNull(l, l.other.takeIf { both }).associateWith { x -> nets[x] ?: readNet(x) }
    main.post {
        dictLoads--
        if (d == null || l != language || both != bothLanguages) return@post
        val first = Decoder(d, userFor(l)).also { it.net = nets[l]; if (l.english) it.sounds = sounds }
        val other = second?.let { Decoder(it, userFor(l.other)).also { o -> o.net = nets[l.other]; if (l.other.english) o.sounds = sounds } }
        // English is always the first of the two (see [ContinuumIME.appEnglish]).
        decoder = when {
            other == null -> first
            l.english -> TwoLanguages(first, other)
            else -> TwoLanguages(other, first)
        }
        startLanguages()
        applyTouchPrefs()
        if (taps.isNotEmpty()) redecode() else showPredictions()
    }
}

/** Reads the next-word network of [l], with what it learned from the user before, and keeps it in [ContinuumIME.nets]. */
private fun ContinuumIME.readNet(l: Language): NextWordNet? {
    val n = runCatching { assets.open(l.netAsset).use(NextWordNet::read) }.getOrNull() ?: return null
    val mine = File(filesDir, l.mineFile)
    if (mine.exists()) runCatching { mine.inputStream().use(n::readMine) }
    return nets.putIfAbsent(l, n) ?: n
}

/** Reads the word list of [l] on a thread of its own, which ends when it's done ([loadDictionaryNow]). */
internal fun ContinuumIME.loadDictionaryInBackground(l: Language) {
    dictLoads++
    val loader = Executors.newSingleThreadExecutor()
    val both = bothLanguages
    loader.execute { loadDictionaryNow(l, both) }
    loader.shutdown()
}

/** Lets go of the word list, the decoder and the next-word networks while no field has the keyboard and the app is cached. */
internal fun ContinuumIME.releaseDictionary() {
    if (typingActive || taps.isNotEmpty() || dictLoads > 0) return
    decoder = null
    result = null
    releaseNets()
}

/** A field opened the keyboard: read the word list again if [releaseDictionary] let it go. */
internal fun ContinuumIME.ensureDictionary() {
    if (decoder == null && dictLoads == 0) loadDictionaryInBackground(language)
}

/** The language was changed, or reading both at once: from here on words are read from, and learned in, what is chosen now. */
internal fun ContinuumIME.applyLanguage() {
    val wanted = Language.named(prefs.getString(Prefs.LANGUAGE, null))
    val both = prefs.getBoolean(Prefs.BOTH_LANGUAGES, Prefs.BOTH_LANGUAGES_DEFAULT)
    if (wanted == language && both == bothLanguages) return
    if (taps.isNotEmpty()) {
        finishComposing()
        taps.clear()
    }
    flushTouch()
    user.save()
    val old = language
    language = wanted
    user = userFor(wanted)
    prevWord = null
    lastCommit = null
    pendingGlue = null
    wordGlue = null
    afterNumber = null
    deletedTaps.clear()
    result = null
    appEnglish.clear()
    if (both && bothLanguages && decoder is TwoLanguages) {
        // Both lists are in use already: only the main language changes.
        startLanguages()
    } else {
        bothLanguages = both
        learnedIn.clear()
        decoder = null
        loadDictionaryInBackground(wanted)
    }
    showPredictions()
    // A small animated hint (and the language label) shows which language it is now.
    if (old != wanted) view?.showLanguageHint(old, wanted)
}
