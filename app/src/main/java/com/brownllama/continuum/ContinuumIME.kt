package com.brownllama.continuum

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.text.Editable
import android.text.InputType
import android.text.SpannableStringBuilder
import android.text.TextWatcher
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InlineSuggestionsRequest
import android.view.inputmethod.InlineSuggestionsResponse
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.annotation.RequiresApi
import androidx.core.content.FileProvider
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import com.brownllama.continuum.clipboard.ClipboardHistory
import com.brownllama.continuum.gif.Gif
import com.brownllama.continuum.gif.GifFeed
import com.brownllama.continuum.keyboard.Emoji
import com.brownllama.continuum.keyboard.EmojiGroup
import com.brownllama.continuum.keyboard.EmojiHistory
import com.brownllama.continuum.keyboard.KeyLayout
import com.brownllama.continuum.keyboard.KeyboardView
import com.brownllama.continuum.keyboard.KeyboardView.Shift
import com.brownllama.continuum.keyboard.endSeason
import com.brownllama.continuum.prediction.ConversationMemory
import com.brownllama.continuum.prediction.DecodeResult
import com.brownllama.continuum.prediction.Dictionary
import com.brownllama.continuum.prediction.Language
import com.brownllama.continuum.prediction.Mode
import com.brownllama.continuum.prediction.NetLesson
import com.brownllama.continuum.prediction.NextWordNet
import com.brownllama.continuum.prediction.Tap
import com.brownllama.continuum.prediction.TouchModel
import com.brownllama.continuum.prediction.UserModel
import com.brownllama.continuum.prediction.WordDecoder
import com.brownllama.continuum.stats.TypingStats
import com.brownllama.continuum.theme.AppThemes
import com.brownllama.continuum.theme.KeyboardTheme
import java.io.File
import java.util.EnumMap
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/** The keyboard service. */
open class ContinuumIME : InputMethodService(), KeyboardView.Listener,
    SharedPreferences.OnSharedPreferenceChangeListener {

    // ---- services and data ------------------------------------------------------------------

    internal lateinit var prefs: SharedPreferences
    /** The language typed in now (the swipe up and left, or Settings → Typing → Language). */
    internal var language = Language.EN
    internal val users = EnumMap<Language, UserModel>(Language::class.java)
    internal lateinit var user: UserModel
    /** Setting "German and English together": both word lists are read at once ([TwoLanguages]). */
    internal var bothLanguages = false
    /** With [bothLanguages]: the language each of the last words was learned in. */
    internal val learnedIn = object : LinkedHashMap<String, Language>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Language>?) = size > LEARNED_IN_WORDS
    }
    /** With [bothLanguages]: how likely the text last typed in each app was going on in English (in memory only). */
    internal val appEnglish = HashMap<String, Float>()
    internal lateinit var touch: TouchModel
    /** What the conversation in each app is about (in memory only; see [ConversationMemory]). */
    internal val conversation = ConversationMemory()
    /** Setting "Learn how you tap": the decoder reads taps by [touch], and it keeps learning. */
    internal var touchOn = Prefs.TOUCH_ADAPT_DEFAULT
    internal var pendingTouch: PendingTouch? = null
    /** Taps of the word being typed that backspace deleted, by their place in the word (the first one deleted at each place). */
    internal val deletedTaps = HashMap<Int, Tap>()

    internal lateinit var stats: TypingStats
    internal var pendingWord: PendingWord? = null
    /** The next committed word is a fix: a word was taken back or deleted, and this one is typed (or picked) in its place. */
    internal var fixing = false
    /** The full keyboard was opened from mini mode and no word typed in it yet: the next one is likely spelled out on purpose. */
    internal var spellingOut = false
    /** The bar shows a deleted word and its alternatives ([showDeletedWord]). */
    internal var deletedShown = false
    internal lateinit var appThemes: AppThemes
    /** The "Random" theme's palette while the keyboard is open (see [applyTheme]). */
    internal var randomTheme: KeyboardTheme? = null
    /** The keyboard was hidden since [randomTheme] was picked: the next opening picks another. */
    internal var newRandomTheme = true
    internal var currentPackage: String? = null
    /** Word-list loads under way (main thread); [ensureDictionary] reads it again only when none is. */
    internal var dictLoads = 0
    /** A text field has the keyboard (between [onStartInputView] and [onFinishInputView]). */
    internal var typingActive = false
    /** Saves what was learned, a moment after the last new word (see [SAVE_DELAY_MS]). */
    internal val saveLearned = Runnable { users.values.forEach { it.save() } }
    /** Saves everything learned once typing has stopped for a while (see [SAVE_IDLE_MS]). */
    internal val saveIdle = Runnable {
        users.values.forEach { it.save() }
        touch.save()
        stats.save()
    }
    /** Where the app says the cursor (or the ends of the selection) is, as the position in its text; -1 when unknown. */
    internal var selStart = -1
    /** In the cursor mode, after a double tap. */
    internal var selecting = false
    internal var selBaseStart = -1
    internal var selBaseEnd = -1
    internal var selOff = 0
    internal var selUp = 0
    internal var selDown = 0
    internal var selEnd = -1
    @Volatile internal var decoder: WordDecoder? = null
    /** The next-word networks read so far, kept when the language changes so what they learned stays with them. */
    internal val nets = java.util.concurrent.ConcurrentHashMap<Language, NextWordNet>()
    /** Words waiting to be learned by the next-word networks ([teachNet]), oldest first. */
    internal val netLessons = ArrayDeque<NetLesson>()
    /** Counts "forget what was learned": a lesson set out before it is dropped. */
    @Volatile internal var netEpoch = 0
    /** Tasks teaching the networks, or writing what they learned, that aren't done yet ([releaseNets]). */
    internal val netWork = java.util.concurrent.atomic.AtomicInteger()
    internal lateinit var emojiHistory: EmojiHistory
    internal lateinit var clipboard: ClipboardHistory
    /** Thumbnails of the clipboard's pictures, by file name (see [showClips]). */
    internal val clipThumbs = HashMap<String, android.graphics.Bitmap>()
    /** Copied pictures being saved right now, by source (see [captureClip]), so none is saved twice. */
    internal val copyingImages = HashSet<Int>()
    /** Counts the password manager's answers, so late ones are told apart; and whether they are put away in this field. */
    internal var inlineTurn = 0
    internal var inlineDismissed = false
    /** Drops a copied code when its time is up ([ClipboardHistory.QUICK_MS]). */
    internal val expireClips = Runnable {
        clipboard.expire()
        if (view?.panel == KeyboardView.Panel.CLIPBOARD) showClips()
    }
    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener { captureClip(fresh = true) }
    private var emojiGroups: List<EmojiGroup> = emptyList()
    /** Every emoji in [emojiGroups], i.e. the ones the font can draw. */
    internal var drawableEmoji: Set<String> = emptySet()
    internal lateinit var gifs: GifFeed
    internal var view: KeyboardView? = null
    internal val main = Handler(Looper.getMainLooper())

    // ---- settings and the current field --------------------------------------------------------

    /** The mode last switched to by gesture; [mode] is what's shown now (forced to full in password / number fields). */
    internal var prefMode = Mode.MINI
    internal var layout = KeyLayout.QWERTZ
    internal var mode = Mode.MINI
    /** Decode words and show suggestions. */
    internal var predict = true
    /** Learn from what's typed. */
    internal var learning = true
    /** The field asks for no suggestions (a user name, a code): full mode types what was tapped, uncorrected. */
    internal var exactField = false
    /** The field that has focus is a password, number or incognito field. */
    internal var privateField = false
    /** Setting "Clipboard history": off keeps nothing and shows nothing. */
    internal var clipboardOn = Prefs.CLIPBOARD_DEFAULT
    /** Setting "Screenshots in clipboard" (see [captureScreenshots]). */
    internal var screenshotsOn = Prefs.SCREENSHOTS_DEFAULT
    private val screenshotObserver = newScreenshotObserver()
    /** Full mode's autocorrect switch; mini mode always uses the decoder's best word. */
    internal var autocorrect = true
    internal var autoCaps = true
    internal var capsAllowed = true
    /** The field takes an email address (full mode then has "@" in place of ","). */
    internal var emailField = false
    /** Web address or email field: the empty bar offers [URL_BAR] / [EMAIL_BAR] (see [showPredictions]). */
    internal var addressBar: List<String> = emptyList()
    /** The bar shows [addressBar]. */
    internal var addressBarShown = false

    // ---- the word being typed -------------------------------------------------------------

    internal val taps = ArrayList<Tap>()
    /** The mode the current word was started in (the decoder needs to know how to read its taps). */
    internal var tapMode = Mode.MINI
    internal var result: DecodeResult? = null
    /** What the suggestion bar shows, left to right; [defaultSlot] is what space commits. */
    internal var slots = listOf("", "", "")
    /** Usually [DEFAULT_SLOT]; 0 while a reopened word leads the bar. */
    internal var defaultSlot = DEFAULT_SLOT
    internal var shift = Shift.OFF
    /** The current word starts a sentence (so a capital first letter is not part of its spelling). */
    internal var wordSentenceStart = false
    internal var lastShiftTap = 0L
    /** Key of the word before the cursor, for the decoder and next-word predictions; null at the start of a sentence. */
    internal var prevWord: String? = null
        set(value) {
            field = value
            prevWord2 = null
        }
    /** Key of the word before [prevWord], for two-word predictions. */
    internal var prevWord2: String? = null
    /** When we last set composing text; selection updates arriving sooner may be stale. */
    internal var lastEditTime = 0L
    /** Whether the field lets the keyboard read its text (see [refreshContext]): null until it has answered with some. */
    internal var textReadable: Boolean? = null
    /** The bar shows next-word predictions (not a word's alternatives, punctuation or a deleted word). */
    internal var predictionsShown = false

    internal var lastCommit: LastCommit? = null
    /** The word before the one being typed, kept when this one started, to be read again once it is known ([fixBefore]). */
    internal var previousCommit: LastCommit? = null
    /** The last fix of a word before ([fixBefore]), which the bar offers to undo while it stands. */
    internal var afterFix: AfterFix? = null

    internal var lastExpansion: Expansion? = null

    /** The composing text the decoder last showed (what the word looks like in the field). */
    internal var composingText = ""
    /** The field dropped [composingText]'s composing span but kept the text: it is swapped by hand (see showWord). */
    internal var plainWord = false
    /** The field the keyboard was last started for (see fieldKey). */
    internal var currentField: String? = null
    /** The word being typed goes on from these letters, which were in the field already ([wordToContinue]); null: it doesn't. */
    internal var wordStem: String? = null
    /** Where the word being typed starts in the field, or -1 if not known. */
    internal var wordStart = -1
    /** While a word is being backspaced away: the word as it was when deleting started, then its alternatives. */
    internal var deletedSlots: List<String>? = null

    /** The current word follows a number directly ("16" + "th"). */
    internal var afterNumber: String? = null

    /** Set when a joiner is typed right after a word; [wordGlue] once the next word starts. */
    internal var pendingGlue: Glue? = null
    internal var wordGlue: Glue? = null
    /** True when the character before the cursor is a space we inserted automatically. */
    internal var autoSpace = false
    /** The bar shows [PUNCTUATION_BAR] after a double-space period (see [showPunctuationBar]). */
    internal var punctuationBar = false
    /** The next punctuation pick replaces the double-space "." (only the first one does). */
    internal var replacePeriod = false

    // ---- GIF search -----------------------------------------------------------------------

    /** The GIF search text. */
    internal val query = SpannableStringBuilder()
    /** Edits [query]; set only while the search is open. */
    internal var queryEditor: InputConnection? = null
    internal var fieldState: FieldState? = null
    /** Searches as you type, once typing pauses for [LIVE_SEARCH_MS]. */
    internal val liveSearch = Runnable { if (queryEditor != null) gifs.search(query.toString(), live = true) }

    // ---- service lifecycle ------------------------------------------------------------------

    override fun onCreate() {
        super.onCreate()
        // A backup restored just before the app started again: in place before anything is read.
        Backup.applyStaged(filesDir)
        running = java.lang.ref.WeakReference(this)
        prefs = PreferenceManager.getDefaultSharedPreferences(this)
        Prefs.migrateAnimals(prefs)
        keepScreenshotsOn(prefs)
        // As it was when the keyboard last ran: only switching it on starts afresh (see applyClipboardPrefs).
        screenshotsOn = prefs.getBoolean(Prefs.SCREENSHOTS, Prefs.SCREENSHOTS_DEFAULT)
        prefs.registerOnSharedPreferenceChangeListener(this)
        // The files are read in the background; whoever needs one first waits for the rest of it.
        language = Language.named(prefs.getString(Prefs.LANGUAGE, null))
        bothLanguages = prefs.getBoolean(Prefs.BOTH_LANGUAGES, Prefs.BOTH_LANGUAGES_DEFAULT)
        user = userFor(language)
        touch = TouchModel(File(filesDir, "touch_model.tsv"), DiskIo.executor)
        stats = TypingStats.get(this)
        emojiHistory = EmojiHistory(File(filesDir, "emoji_usage.tsv"), DiskIo.executor)
        clipboard = ClipboardHistory(File(filesDir, "clipboard.tsv"), io = DiskIo.executor)
        applyClipboardPrefs()
        // Stickers were removed: drop the images v0.0.24 kept for them (photos the user picked, and copies made for sending).
        DiskIo.executor.execute {
            File(filesDir, "stickers").deleteRecursively()
            File(cacheDir, "stickers").deleteRecursively()
        }
        getSystemService(ClipboardManager::class.java)?.addPrimaryClipChangedListener(clipListener)
        runCatching {
            contentResolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, screenshotObserver)
        }
        appThemes = AppThemes(this)
        gifs = GifFeed(this, prefs)
        val loader = Executors.newSingleThreadExecutor()
        dictLoads++
        loader.execute {
            loadDictionaryNow(language, bothLanguages)
            val groups = Emoji.groups(this)
            val drawable = groups.flatMapTo(HashSet()) { it.emoji }
            main.post {
                emojiGroups = groups
                drawableEmoji = drawable
                view?.emojiGroups = groups
            }
        }
        // The thread finishes loading, then ends instead of idling for the life of the service.
        loader.shutdown()
    }

    /** The swipe up and left: the other language. */
    override fun onLanguageToggle() {
        val next = language.other
        prefs.edit { putString(Prefs.LANGUAGE, next.code) }
        applyLanguage()
        // A screen reader says it (the hint on the keyboard is only drawn).
        if (touchExploring()) Toast.makeText(this, next.label, Toast.LENGTH_SHORT).show()
    }

    override fun onDestroy() {
        prefs.unregisterOnSharedPreferenceChangeListener(this)
        getSystemService(ClipboardManager::class.java)?.removePrimaryClipChangedListener(clipListener)
        contentResolver.unregisterContentObserver(screenshotObserver)
        gifs.shutdown()
        main.removeCallbacksAndMessages(null)
        flushTouch()
        touch.save()
        stats.save()
        users.values.forEach { LearnedWords.close(it) }
        if (running?.get() === this) running = null
        super.onDestroy()
    }

    companion object {
        /** The keyboard while it runs (the settings, in the same process, ask it to save before a backup). */
        @Volatile internal var running: java.lang.ref.WeakReference<ContinuumIME>? = null
    }

    /** Android is short of memory: drop the GIF previews (unless they're on screen). */
    @Suppress("DEPRECATION") // TRIM_MEMORY_RUNNING_LOW: still sent on the Android versions that have it.
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level < TRIM_MEMORY_RUNNING_LOW) return
        if (level >= TRIM_MEMORY_BACKGROUND) releaseDictionary()
        val v = view
        if (v != null && v.panel == KeyboardView.Panel.GIF) return
        v?.releaseGifs()
        gifs.release()
    }

    override fun onCreateInputView(): View {
        val v = KeyboardView(this, this)
        view = v
        gifs.view = v
        v.emojiGroups = emojiGroups
        v.frequentEmoji = emojiHistory.top(FREQUENT_EMOJI)
        v.shift = shift
        v.emailField = emailField
        applyPrefs()
        return v
    }

    /** For tests: whether the dictionary has loaded, what the suggestion bar shows, the GIF search text. */
    internal val isReady: Boolean get() = decoder != null
    internal val suggestionSlots: List<String> get() = slots
    internal val gifQuery: String get() = query.toString()
    /** For tests: how often [word] has been typed in the current language. */
    internal fun learnedCount(word: String): Int = Dictionary.keyOf(word)?.let { k -> if (bothLanguages) users.values.sumOf { it.count(k) } else user.count(k) } ?: 0
    /** For tests: how [touch] has learned this user taps, in the current layout and mode. */
    internal fun touchShape(): TouchModel.Shape? = touch.shape(layout, mode)

    /** For tests: the clipboard history as kept, whether or not the panel may show it. */
    internal val clipTexts: List<String> get() = clipboard.texts()

    /** The editor connection; a seam so tests can drive the service against a real text field. */
    internal open fun inputConnection(): InputConnection? = currentInputConnection

    /** Where typing goes: the GIF search query while it's open ([onGifSearchOpen]), else the app. */
    internal fun editor(): InputConnection? = queryEditor ?: inputConnection()

    @RequiresApi(Build.VERSION_CODES.R)
    override fun onCreateInlineSuggestionsRequest(uiExtras: Bundle): InlineSuggestionsRequest? = inlineRequest()

    @RequiresApi(Build.VERSION_CODES.R)
    override fun onInlineSuggestionsResponse(response: InlineSuggestionsResponse): Boolean {
        // A new field's answer can come right before onStartInput, which puts the old field's away: after that, then.
        main.post { showInline(response.inlineSuggestions) }
        return true
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    /** The input view includes transparent space on top for the zoom popup (KeyboardView.overlayH). */
    private val windowLocation = IntArray(2)

    override fun onComputeInsets(outInsets: Insets) {
        super.onComputeInsets(outInsets)
        val v = view ?: return
        if (!isInputViewShown || v.height == 0) return
        val loc = windowLocation
        v.getLocationInWindow(loc)
        val kbTop = loc[1] + v.overlayH.roundToInt()
        outInsets.contentTopInsets = kbTop
        outInsets.visibleTopInsets = kbTop
        outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_REGION
        outInsets.touchableRegion.set(0, kbTop, v.width, loc[1] + v.height)
    }

    /** Settings changed (the settings screen writes them while the keyboard may be open). */
    override fun onSharedPreferenceChanged(p: SharedPreferences?, key: String?) {
        if (key == Prefs.CLEAR_LEARNED) {
            conversation.clear()
            Language.entries.forEach { userFor(it).clear() }
            forgetNets()
            pendingTouch = null
            touch.clear()
        }
        applyPrefs()
    }

    /** A field got focus (the keyboard may not be showing yet): note whether it is private. */
    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        if (!restarting) awaitInline()
        privateField = attribute != null && isPrivate(attribute)
    }

    /** The keyboard is shown for a (new) text field: reset the word and adapt to the field's type. */
    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        if (continueAfterRestart(info, restarting)) return
        currentField = fieldKey(info)
        view?.closeGifSearch()
        privateField = isPrivate(info)
        captureClip() // something may have been copied while the keyboard wasn't running
        captureScreenshots() // or a screenshot taken
        currentPackage = info.packageName
        selStart = info.initialSelStart
        selEnd = info.initialSelEnd
        typingActive = true
        applyPrefs()
        ensureDictionary()
        taps.clear()
        deletedTaps.clear()
        fixing = false
        plainWord = false
        result = null
        lastCommit = null
        previousCommit = null
        afterFix = null
        lastExpansion = null
        autoSpace = false
        prevWord = null
        textReadable = null

        val cls = info.inputType and InputType.TYPE_MASK_CLASS
        val variation = info.inputType and InputType.TYPE_MASK_VARIATION
        val password = isPassword(info)
        val address = cls == InputType.TYPE_CLASS_TEXT && variation in ADDRESS_VARIATIONS
        emailField = cls == InputType.TYPE_CLASS_TEXT && variation in EMAIL_VARIATIONS
        addressBar = when {
            emailField -> EMAIL_BAR
            address -> URL_BAR
            else -> emptyList()
        }
        val numeric = isNumeric(info)

        predict = !(password || numeric)
        // The keyboard stayed open and is now on a password: what showed of the season goes.
        if (!predict) view?.endSeason()
        capsAllowed = predict && !address
        exactField = predict && cls == InputType.TYPE_CLASS_TEXT &&
            (info.inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) != 0
        // Pieces of email and web addresses are not words.
        learning = predict && !exactField && !address && (info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) == 0
        // Every field opens in the mode last chosen; a screen reader needs full mode's real keys.
        mode = if (!touchExploring()) prefMode else Mode.FULL
        pendingGlue = null
        wordGlue = null
        deletedSlots = null

        view?.let { v ->
            v.mode = mode
            if (numeric) v.showPanel(KeyboardView.Panel.SYMBOLS)
            v.enterAction = enterAction(info)
            v.emailField = emailField
        }
        // Caps lock stays on in the next field (it's still shown on shift); anything else starts over.
        if (shift != Shift.LOCK) setShift(Shift.OFF)
        updateAutoShift()
        startLanguages()
        noteFieldText()
        showPredictions()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        view?.closeGifSearch()
        // The app may already have finished the composing text itself (it does on the back gesture).
        finishComposing(keepShown = true)
        typingActive = false
        noteAppLanguage()
        users.values.forEach { it.save() }
        flushNetLessons()
        flushTouch()
        touch.save()
        stats.save()
    }

    /** The field lost focus (or its app went away). */
    override fun onFinishInput() {
        super.onFinishInput()
        taps.clear()
        deletedTaps.clear()
        result = null
        privateField = false
        currentField = null
    }

    /** The cursor moved. */
    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int,
        candidatesStart: Int, candidatesEnd: Int,
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        // While searching GIFs the word being typed is in the query, not the app's field.
        if (queryEditor != null) return
        selStart = newSelStart
        selEnd = newSelEnd
        if (taps.isEmpty()) {
            // The cursor may have been put somewhere else: once it rests, the bar's predictions follow it.
            if (predictionsShown && (newSelStart != oldSelStart || newSelEnd != oldSelEnd)) {
                main.removeCallbacks(followCursor)
                main.postDelayed(followCursor, FOLLOW_CURSOR_MS)
            }
            return
        }
        if (plainWord) {
            // Our own swaps report no composing text; only a cursor away from the word ends it.
            if (SystemClock.uptimeMillis() - lastEditTime <= STALE_UPDATE_MS || wordBeforeCursor(newSelStart, newSelEnd)) return
        } else if (candidatesStart == -1 && wordBeforeCursor(newSelStart, newSelEnd)) {
            // The app took the composing span off but left the word: keep typing it as plain text.
            plainWord = true
            return
        }
        // Updates for our own edits can arrive late; only trust "composing vanished" once things settle.
        val composingGone = candidatesStart == -1 && SystemClock.uptimeMillis() - lastEditTime > STALE_UPDATE_MS
        val cursorOutside = candidatesStart != -1 && (newSelStart != candidatesEnd || newSelEnd != candidatesEnd)
        if (plainWord || composingGone || cursorOutside) {
            plainWord = false
            taps.clear()
            deletedTaps.clear()
            result = null
            editor()?.finishComposingText()
            lastCommit = null
            autoSpace = false
            updateAutoShift()
            showPredictions()
        }
    }

    // ---- KeyboardView.Listener ------------------------------------------------------------

    override fun onLetterTap(tap: Tap) = handleLetterTap(tap)

    /** Not in password or number fields, not while searching GIFs. */
    override fun animalMayVisit() = predict && queryEditor == null

    override fun onText(text: String) = handleText(text)

    /** Deletes the last tap, reopens the word just committed, or deletes a character. */
    override fun onBackspace() = handleBackspace()

    /** The tree is carried sideways: the cursor moves [steps] characters. */
    override fun onCursorMove(steps: Int) = handleCursorMove(steps)

    /** The tree is carried up or down: the cursor moves [lines] lines (negative: up). */
    override fun onCursorLines(lines: Int) = handleCursorLines(lines)

    /** A double tap in the cursor mode: selects the word at the cursor. */
    override fun onSelectWord() = handleSelectWord()

    /** A triple tap in the cursor mode: selects everything. */
    override fun onSelectAll() = handleSelectAll()

    /** Copy or cut the selection to the clipboard. */
    override fun onSelectionAction(cut: Boolean) = handleSelectionAction(cut)

    /** The selecting is over. */
    override fun onSelectionEnd(collapse: Boolean) = handleSelectionEnd(collapse)

    /** Swipe left: drops the word being typed, or deletes the selected text or else the word before the cursor. */
    override fun onDeleteWord() = handleDeleteWord()

    /** Commits the word being typed, or types a space; a second space after a word makes a full stop. */
    override fun onSpace(tap: Tap?) = handleSpace(tap)

    /** Runs the field's action (search, send, go…) if it has one, otherwise types a newline. */
    override fun onEnter() = handleEnter()

    /** Off → on (one capital) → double tap: caps lock → off. */
    override fun onShift() = handleShift()

    override fun onSuggestion(slot: Int) = handleSuggestion(slot)

    override fun onModeToggle() = handleModeToggle()

    /** Full mode's bar switch. */
    override fun onAutocorrectToggle() = handleAutocorrectToggle()

    /** Removes a word from suggestions for good (see [UserModel.forget]). */
    override fun onForgetSuggestion(slot: Int) = handleForgetSuggestion(slot)

    /** Types the emoji and counts it for the panel's "frequently used" section. */
    override fun onEmoji(emoji: String) = handleEmoji(emoji)

    override fun onClipboardOpen() = handleClipboardOpen()

    override fun onClipPicked(index: Int) = handleClipPicked(index)

    override fun onClipClear() = handleClipClear()

    override fun onClipPin(index: Int) = handleClipPin(index)

    override fun onClipDelete(index: Int) = handleClipDelete(index)

    override fun onDockChange(dock: KeyboardView.Dock) =
        prefs.edit { putString(Prefs.DOCK, dock.name.lowercase()) }

    override fun onPickInputMethod() {
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
    }

    /** Shift's ⚙ popup: finish the word and open the settings app. */
    override fun onOpenSettings() {
        finishComposing()
        requestHideSelf(0)
        startActivity(Intent(this, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    override fun onGifSearch(query: String) = gifs.search(query)

    override fun onGifMore() = gifs.more()

    override fun onGifPicked(index: Int) = handleGifPicked(index)

    /** The GIF search field was tapped. */
    override fun onGifSearchOpen() = handleGifSearchOpen()

    /** The search keyboard closed: the word in progress stays in the query, typing goes to the app again. */
    override fun onGifSearchClose() = handleGifSearchClose()

    /** Shows the query in the search field and schedules a live search. */
    internal val queryWatcher = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
        override fun afterTextChanged(s: Editable?) {
            view?.gifQuery = query.toString()
            main.removeCallbacks(liveSearch)
            if (queryEditor != null) main.postDelayed(liveSearch, LIVE_SEARCH_MS)
        }
    }

    /** Inserts a GIF into the app the way messaging apps expect. */
    internal fun sendGif(gif: Gif) = deliverGif(gif)

    /** The cursor was moved while nothing was being typed: fill the bar for where it is now. */
    private val followCursor = Runnable {
        if (taps.isEmpty() && queryEditor == null && predictionsShown) showPredictions()
    }

    // ---- window ---------------------------------------------------------------------------

    /** Re-applies the system-buttons setting, which only takes effect on a visible window, and a new random theme. */
    override fun onWindowShown() {
        super.onWindowShown()
        if (newRandomTheme) applyTheme() // shown again without a new field ([onStartInputView] does it otherwise)
        showSystemButtons(!prefs.getBoolean(Prefs.HIDE_SYSTEM_BUTTONS, true))
        view?.keyboardShown()
    }

    /** The keyboard went away: stop the animals. */
    override fun onWindowHidden() {
        super.onWindowHidden()
        newRandomTheme = true
        view?.keyboardHidden()
        view?.releaseGifs(force = true)
        gifs.release()
        // The clipboard's thumbnails are decoded again the next time the panel opens.
        clipThumbs.clear()
    }
}
