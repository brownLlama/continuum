package com.brownllama.continuum.keyboard

import com.brownllama.continuum.traced
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import android.text.StaticLayout
import android.text.TextPaint
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.OverScroller
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withTranslation
import androidx.core.view.ViewCompat
import com.brownllama.continuum.Prefs
import com.brownllama.continuum.R
import com.brownllama.continuum.prediction.Language
import com.brownllama.continuum.prediction.Mode
import com.brownllama.continuum.prediction.Tap
import com.brownllama.continuum.theme.KeyboardTheme
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The whole keyboard surface: one custom-drawn View. */
@SuppressLint("ViewConstructor")
class KeyboardView(context: Context, internal val listener: Listener) : ViewGroup(context) {

    /** What the user did, in editing terms. */
    interface Listener {
        /** A touch on the letters, to be decoded into a word (see [Tap] for the coordinates). */
        fun onLetterTap(tap: Tap)
        /** Whether an animal may visit now (not in a password field…), see [Animal]. */
        fun animalMayVisit(): Boolean
        /** Literal text to type: a digit, a symbol, or a long-press character. */
        fun onText(text: String)
        /** An emoji picked from the emoji panel. */
        fun onEmoji(emoji: String)
        /** Backspace tapped: one letter. */
        fun onBackspace()
        /** Swipe left, or backspace held (repeatedly, faster and faster). */
        fun onDeleteWord()
        /** In the cursor mode, sliding sideways: move the cursor [steps] characters (negative: left). */
        fun onCursorMove(steps: Int)
        /** In the cursor mode, sliding up or down: move the cursor [lines] lines (negative: up). */
        fun onCursorLines(lines: Int)
        /** In the cursor mode, a double tap: select the word the cursor is in or next to; false if there is none. */
        fun onSelectWord(): Boolean
        /** In the cursor mode, a triple tap: select everything. */
        fun onSelectAll()
        /** The selection is copied ([cut] false) or cut to the clipboard, and the selection ends. */
        fun onSelectionAction(cut: Boolean)
        /** Selecting is over: moves are plain cursor moves again. */
        fun onSelectionEnd(collapse: Boolean)
        /** Space key (with where it was tapped, in full mode's key units, see [Tap]) or swipe right (no [tap]). */
        fun onSpace(tap: Tap? = null)
        /** Enter key or swipe up and right. */
        fun onEnter()
        /** Swipe up and left (a wide sector, see [gesture]): switch between English and German. */
        fun onLanguageToggle()
        /** Shift tapped. */
        fun onShift()
        /** Suggestion [slot] (an index into the list given to [setSuggestions]) was tapped. */
        fun onSuggestion(slot: Int)
        /** The user confirmed removing suggestion [slot] (long-press → Remove). */
        fun onForgetSuggestion(slot: Int)
        /** Switch between mini and full mode (swipe up in mini, down from the bar in full). */
        fun onModeToggle()
        /** Full mode's autocorrect switch in the bar. */
        fun onAutocorrectToggle()
        /** Long press on the space bar, or shift's menu: show the system keyboard picker. */
        fun onPickInputMethod()
        /** Shift held, then released on the menu's settings icon: open Continuum's settings. */
        fun onOpenSettings()
        /** Show GIFs for [query] (empty: trending) through [setGifs]. */
        fun onGifSearch(query: String)
        /** The GIF grid was scrolled near its end: append the next page, if any. */
        fun onGifMore()
        /** GIF [index] (in the order given to [setGifs]) was tapped. */
        fun onGifPicked(index: Int)
        /** The GIF search field was tapped: typing now edits the query (shown through [gifQuery]). */
        fun onGifSearchOpen()
        /** The search keyboard closed ([closeGifSearch]): typing goes to the app again. */
        fun onGifSearchClose()
        /** The clipboard panel opened: send the copies through [setClips]. */
        fun onClipboardOpen()
        /** Clip [index] (in the order given to [setClips]) was tapped: paste it. */
        fun onClipPicked(index: Int)
        /** The clipboard panel's bin: delete every clip that isn't pinned. */
        fun onClipClear()
        /** Clip [index] was held, and its pin tapped: pin it, or no longer. */
        fun onClipPin(index: Int)
        /** Clip [index] was held, and its bin tapped: delete just this one. */
        fun onClipDelete(index: Int)
        /** The keyboard was moved to a side or back to full width (the sapling, the mushroom, the forest): remember it. */
        fun onDockChange(dock: Dock)
    }

    enum class Shift { OFF, ON, LOCK }

    /** One-handed: the keyboard narrowed to [dockPercent] of the screen against the left or right edge. */
    enum class Dock { NONE, LEFT, RIGHT }

    /** What fills the keyboard below the bar. */
    enum class Panel {
        LETTERS, SYMBOLS, SYMBOLS2, EMOJI, GIF, CLIPBOARD;

        /** Emoji, GIF and clipboard panels are full-keyboard sized in either mode and replace the bar. */
        val big get() = this == EMOJI || this == GIF || this == CLIPBOARD
    }

    /** One GIF in the panel: [image] (usually animated) arrives once its preview has downloaded. */
    class GifTile(val aspect: Float) {
        var image: Drawable? = null
    }

    // ---- state set by the IME (mostly from settings) --------------------------------------

    var mode = Mode.MINI
        set(value) {
            val from = if (field != value) lookToSwitchFrom() else switching
            if (field != value) markPanelChange(MODE_FADE_MS, dpu(MODE_SLIDE_DP))
            field = value
            switching = from
            if (from != null) panelChangedAt = 0L // it has its own way of coming in
            glows.clear()
            if (panel == Panel.GIF) stopGifs()
            // A mode switch while searching GIFs keeps the search open, in the new mode.
            panel = Panel.LETTERS
            requestLayout()
            relayout()
        }
    var panel = Panel.LETTERS
        internal set
    var theme = KeyboardTheme.NORD_DARK
        set(value) { if (field != value) { field = value; invalidate() } }
    /** Height multipliers from the settings sliders, one per mode. */
    var miniScale = 1f
        set(value) { if (field != value) { field = value; requestLayout(); relayout() } }
    var fullScale = 1f
        set(value) { if (field != value) { field = value; requestLayout(); relayout() } }
    internal val scale get() = if (mode == Mode.MINI && !panel.big) miniScale else fullScale
    /** Suggestion bar height multiplier (settings slider), on top of the mode's scale. */
    var barScale = 1f
        set(value) { if (field != value) { field = value; requestLayout(); relayout() } }
    /** Space between the keys and whatever system bar is under them (settings slider). */
    var bottomSpaceDp = Prefs.BOTTOM_SPACE_DEFAULT.toFloat()
        set(value) { if (field != value) { field = value; requestLayout(); invalidate() } }
    /** Height in px of the system bars under the keyboard (the navigation bar even while hidden, see [takeSystemBars]). */
    internal var systemBottom = 0
    var layout = KeyLayout.QWERTZ
        set(value) { if (field != value) { field = value; relayout() } }
    /** Whether the emoji panel has the GIF tab (setting "Show GIFs"). */
    var showGifs = Prefs.SHOW_GIFS_DEFAULT
        set(value) {
            if (field == value) return
            field = value
            if (!value && panel == Panel.GIF) {
                closeGifSearch()
                showPanel(Panel.EMOJI)
            }
            relayout()
        }
    /** Swipe thresholds (settings sliders), see [isSwipe]. */
    var swipeMinDp = Prefs.SWIPE_MIN_DEFAULT.toFloat()
    var swipeLongDp = Prefs.SWIPE_LONG_DEFAULT.toFloat()
    var swipeSpeed = Prefs.SWIPE_SPEED_DEFAULT / 100f
    var swipeStraightness = Prefs.SWIPE_STRAIGHTNESS_DEFAULT / 100f
    /** How long a hold takes to open the zoom, shift's menu or the keyboard switch (settings slider). */
    var holdMs = Prefs.HOLD_MS_DEFAULT.toLong()
    /** How long a key is held before its small character comes up instead of the key (settings slider). */
    var keyHoldMs = Prefs.KEY_HOLD_MS_DEFAULT.toLong()
    /** Settings "Vibrate on keys": 0 off, else the strength (1..100) of a tick on each key press. */
    var vibration: Int
        get() = keyVibration.strength
        set(value) { keyVibration.strength = value }
    internal val keyVibration = KeyVibration(context)
    var shift = Shift.OFF
        set(value) { field = value; invalidate(); accessibility.changed() }
    /** State of full mode's bar switch. */
    var autocorrectOn = true
        set(value) { if (field != value) { field = value; invalidate(); accessibility.changed() } }
    /** The field takes an email address: full mode's "," key becomes "@". */
    var emailField = false
        set(value) { if (field != value) { field = value; relayout() } }
    /** Settings "Animal visits" and "Animals": which may walk across the keys now and then (none: off). */
    internal var animals: List<Species> = Species.ALL
        set(value) {
            field = value
            if (value.isNotEmpty()) scheduleAnimal() else endAnimal(cancel = true)
        }
    /** Setting "How often". */
    internal var animalFrequency = AnimalFrequency.ALWAYS
        set(value) {
            if (field == value) return
            field = value
            nextAnimalAt = 0L
            scheduleAnimal()
        }

    /** The seasons' settings; switched off (or an effect that shows now), it is gone at once. */
    internal var seasons = SeasonSettings()
        set(value) {
            field = value
            val show = scenery.show ?: return
            if (!seasonTried && (!value.on || show.effects.any { it !in value.effects })) endSeason()
        }
    /** The effect tried out from the settings is showing: nothing is left to try. */
    internal var onSeasonTried: () -> Unit = {}

    /** The keyboard opened ([ContinuumIME.onWindowShown], and the window turning visible). */
    fun keyboardShown() {
        // Each time, as Android does for its own buttons under the keyboard: what the window last said may be stale.
        takeSystemBars(rootWindowInsets)
        // And again once a switch from a full-screen app (the keyboard was already open there) has settled.
        timer.removeCallbacks(recheckBars)
        BARS_SETTLE_MS.forEach { timer.postDelayed(recheckBars, it) }
        meadow.regrow()
        startSeason()
        wakeWind()
        // Opened again one-handed: a new forest beside it.
        if (dock != Dock.NONE) forest.reseed()
        if (animalFrequency.gapMs == null) nextAnimalAt = 0L
        scheduleAnimal(randomBetween(animalFrequency.openMs))
    }

    /** The keyboard went away: the cursor mode ends, and so does any animal visit. */
    fun keyboardHidden() {
        timer.removeCallbacks(recheckBars)
        endModeSwitch()
        entrance = null
        breezes.clear()
        setCursorMode(false)
        endAnimal(cancel = true)
        endSeason()
        seasonRolled = false
    }
    /** The editor's action (EditorInfo.IME_ACTION_*), drawn on the enter key; NONE = plain enter arrow. */
    var enterAction = EditorInfo.IME_ACTION_NONE
        set(value) { field = value; invalidate(); accessibility.changed() }

    /** Suggestions, left to right; as many as fit. */
    var suggestions: List<String> = listOf("", "", "")
        private set
    var highlightSlot = -1
        private set

    /** Replaces the bar's words (empty strings are blank slots) and scrolls it back to the start. */
    fun setSuggestions(slots: List<String>, highlight: Int) {
        suggestions = slots
        highlightSlot = highlight
        layoutSuggestions()
        barScroll = 0f
        scroller.forceFinished(true)
        confirmForget = -1
        invalidate()
        accessibility.changed()
    }

    /** Suggestion index awaiting "Remove from suggestions?" confirmation in the bar. */
    internal var confirmForget = -1
    /** A suggestion held and being dragged to the trash can ([startForgetDrag]). */
    internal var forgetWord: String? = null
    internal var forgetPointer: Pointer? = null
    internal var forgetX = 0f
    internal var forgetY = 0f
    internal var forgetAt = 0L
    internal var overTrash = false
    /** The word just dropped in the bin, and when: it goes in, the lid claps shut, the dusk lifts ([FORGET_GONE_MS]). */
    internal var forgetGone: String? = null
    internal var forgetGoneAt = 0L
    internal val removeRect = RectF()
    internal val cancelRect = RectF()

    /** Emoji panel content after "frequently used", tab by tab (see [Emoji]). */
    var emojiGroups: List<EmojiGroup> = emptyList()
        set(value) { field = value; if (panel == Panel.EMOJI) relayout() }
    /** The user's most used emoji. */
    var frequentEmoji: List<String> = Emoji.DEFAULT_FREQUENT
    internal var frequentShown = frequentEmoji

    /** Switches what's shown below the bar (letters, numbers or emoji). */
    fun showPanel(p: Panel) {
        if (panel == p) return
        if (p.big) closeGifSearch()
        // To or from a panel the keyboard grows or shrinks to its new height.
        val from = if (p.big != panel.big && p != Panel.GIF) lookToSwitchFrom(glide = false) else null
        if (p.big && !panel.big) startEntrance(p) else entrance = null
        endModeSwitch()
        // The emoji and GIF panels are full-keyboard sized even in mini mode.
        val resize = p.big != panel.big
        val oldHeight = keyboardHeight
        markPanelChange()
        if (panel == Panel.GIF) stopGifs()
        panel = p
        switching = from
        if (from != null) panelChangedAt = 0L
        if (!gifSearching) gridScroller.forceFinished(true)
        if (p == Panel.EMOJI) {
            frequentShown = frequentEmoji
            emojiScroll = 0f
        }
        // The clipboard panel is taller than the emoji and GIF panels.
        if (resize || keyboardHeight != oldHeight || from != null) requestLayout()
        relayout()
        if (p == Panel.GIF && gifTiles.isEmpty()) listener.onGifSearch(gifQuery)
        if (p == Panel.CLIPBOARD) {
            clipScroll = 0f
            listener.onClipboardOpen()
        }
    }

    // ---- geometry -------------------------------------------------------------------------

    internal val density = resources.displayMetrics.density
    /** dp → px, scaled by the current mode's height slider. */
    internal fun dp(v: Float) = v * density * scale
    /** dp → px, unscaled. */
    internal fun dpu(v: Float) = v * density

    internal val barH get() = dp(BAR_DP) * barScale
    internal val stripH get() = dp(26f)
    internal val miniRowH get() = dp(56f)
    internal val fullRowH get() = dp(46f)
    internal val pad get() = dpu(6f)

    /** Zoom popup size; it rises above the keyboard into [overlayH]. */
    internal val zoomCellW get() = dp(30f)
    internal val zoomSymH get() = dp(40f)
    internal val zoomLetH get() = dp(62f)

    /** Transparent space above the keyboard that popups can draw into. */
    val overlayH: Float get() = max(0f, zoomSymH + zoomLetH - barH) + dpu(8f) + max(0f, switchGap)

    /** The switch between full and mini mode under way, if any ([drawModeSwitch]). */
    internal var switching: ModeSwitch? = null
    /** How much taller the keyboard was before that switch; the view keeps the taller of its two sizes until it is over. */
    private val switchGap get() = switching?.let { it.oldHeight - keyboardHeight } ?: 0f
    /** Where the keyboard begins for the app above it, from the top of the view: a switch's smaller size until it is over, so
     *  the app moves once, and out of sight behind the keyboard. */
    val insetTop: Float get() = overlayH + max(0f, -switchGap)

    /** Height of the keyboard itself (bar + body), without the overlay, the GIF search header or the space below it. */
    val keyboardHeight: Float get() = barH + bodyHeight()

    /** The GIF search header above the bar: [☺ | search field | ⌄] over a strip of GIFs. */
    internal val gifStripH get() = dpu(GIF_STRIP_DP)
    val gifHeaderH: Float get() = if (gifSearching) barH + gifStripH else 0f

    /** Height of everything below the bar: mini mode's two rows, or four rows (the clipboard taller). */
    internal fun bodyHeight(): Float = when {
        mode == Mode.MINI && !panel.big -> stripH + miniRowH
        panel == Panel.CLIPBOARD -> max(fullRowH * 4, min(fullRowH * 4 * CLIP_PANEL_SCALE, resources.displayMetrics.heightPixels * CLIP_PANEL_MAX_SCREEN))
        else -> fullRowH * 4
    }

    // ---- layout (recomputed by relayout) ----------------------------------------------------

    /** Keys in the bar (y < barH) and below it; hit-tested separately. */
    internal val barKeys = ArrayList<Key>()
    /** The GIF search header's keys (y < 0, see [gifHeaderH]). */
    internal val headerKeys = ArrayList<Key>()
    internal val suggestionArea = RectF()
    /** How far the suggestion strip is scrolled sideways, in px. */
    internal var barScroll = 0f
    internal val scroller = OverScroller(context)
    /** Left edge of each suggestion slot along the strip (before scrolling), plus the end of the last one. */
    internal var slotEdges = FloatArray(1)
    internal val maxBarScroll get() = max(0f, slotEdges.last() - suggestionArea.width())

    /** The same in both modes, by full mode's bar; less only where mini mode's is set too low for it. */
    private val textSize get() = min(BAR_DP * density * fullScale * barScale * 0.46f, barH * 0.6f)
    /** The words in the bar: a little smaller in mini mode. */
    internal val suggestionTextSize get() = textSize * if (mode == Mode.MINI) MINI_SUGGESTIONS else 1f
    /** Letters, digits and symbols on the keys, the same in both modes. */
    internal val keyTextSize get() = textSize * KEY_TEXT
    internal val suggestionPad get() = barH * 0.45f

    internal val keys = ArrayList<Key>()
    /** Mini mode's symbol strip and letter row. */
    internal val stripRect = RectF()
    internal val letterRect = RectF()
    /** Emoji panel: "frequently used" + [emojiGroups], each starting a new grid row ([emojiSectionRow]). */
    internal var emojiSections: List<EmojiGroup> = emptyList()
    internal var emojiSectionRow = IntArray(0)
    internal var emojiRows = 0
    internal val emojiRect = RectF()
    internal var emojiCellW = 1f
    internal var emojiRowH = 1f
    internal var emojiScroll = 0f
    /** Flings the emoji or the GIF grid, whichever is showing (see [gridScroll]). */
    internal val gridScroller = OverScroller(context)
    /** Every finger's points, for the speed a scroll is flung at (see [flingSpeed]). */
    internal val velocity: VelocityTracker = VelocityTracker.obtain()
    internal val maxEmojiScroll get() = max(0f, emojiRows * emojiRowH + dpu(56f) - emojiRect.height())

    // GIF panel.
    internal val gifTiles = ArrayList<GifTile>()
    /** Shown in place of the grid when there are no tiles (loading, nothing found, no key, error). */
    internal var gifMessage: String? = null
    /** The search text, as the IME's query editor holds it (kept when going back to the grid). */
    var gifQuery = ""
        set(value) { field = value; invalidate() }
    /** The keyboard is showing under the search header (see [openGifSearch]). */
    var gifSearching = false
        internal set
    /** GIFs are on screen: the GIF panel, or the search header's strip. */
    internal val showsGifs get() = panel == Panel.GIF || gifSearching
    internal var gifScroll = 0f
    internal val gifRect = RectF()
    internal var gifCellW = 1f
    internal var gifCellH = 1f
    /** Asked the IME for the next page and waiting for it (cleared by setGifs). */
    private var gifMoreRequested = false
    internal val gifGap get() = dpu(4f)
    private val gifRows get() = (gifTiles.size + GIF_COLUMNS - 1) / GIF_COLUMNS
    /** While searching, the GIFs sit in one row that scrolls sideways; [gifScroll] is then horizontal. */
    internal val stripCellH get() = gifStripH - 2 * gifGap
    internal val stripCellW get() = stripCellH * 1.3f
    internal val maxGifScroll get() =
        if (gifSearching) max(0f, 2 * pad + gifTiles.size * (stripCellW + gifGap) - gifGap - gifRect.width())
        else max(0f, gifRows * (gifCellH + gifGap) + dpu(56f) - gifRect.height())

    // Clipboard panel.
    /** Per card, its text; null for a picture (its thumbnail in [clipImages]). */
    internal var clips: List<String?> = emptyList()
    /** Per card, the picture's thumbnail; null for text, or while it is still being decoded. */
    internal var clipImages: List<Bitmap?> = emptyList()
    /** Per card, the picture's height ÷ width as kept with it; 0 if not known (then its thumbnail's, or square). */
    internal var clipAspects: List<Float> = emptyList()
    /** Per card, whether it is pinned. */
    internal var clipPinned: List<Boolean> = emptyList()
    /** The card that was held, showing its pin and its bin; -1 for none. */
    internal var clipMenu = -1
    internal val clipImagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    /** Each thumbnail as a shader, so a picture is drawn with rounded corners in one step (no clip path). */
    internal val clipShaders = HashMap<Bitmap, BitmapShader>()
    /** Scratch for drawing a picture card: where the picture goes, and how its shader is placed there. */
    internal val clipDst = RectF()
    internal val clipMatrix = Matrix()
    internal var clipScroll = 0f
    internal val clipRect = RectF()
    internal var clipCellW = 1f
    /** Each card's place, unscrolled, from the top of the panel's body (see [layoutClipCards]). */
    internal val clipCards = ArrayList<RectF>()
    /** How tall the two columns of cards are together: the longer one. */
    internal var clipContentH = 0f
    /** A picture card is at most as tall as the panel shows at once, so a whole picture is always seen. */
    internal val clipMaxCardH get() = max(dpu(CLIP_MIN_CARD_DP), clipRect.height() - 2 * gifGap)
    /** A text card may be taller, up to [CLIP_TEXT_MAX_SCREENS] of that (a long text is scrolled through). */
    internal val clipMaxTextH get() = clipMaxCardH * CLIP_TEXT_MAX_SCREENS
    internal val clipInset get() = dpu(10f)
    internal val maxClipScroll get() = max(0f, clipContentH + dpu(56f) - clipRect.height())
    /** Laid-out card text, per clip; rebuilt when the clips, the card width or the panel's height change. */
    internal val clipLayouts = HashMap<String, StaticLayout>()
    /** The card width and tallest card [clipLayouts] were laid out for. */
    internal var clipLayoutsW = 0f
    internal var clipLayoutsH = 0f
    internal val clipPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)

    /** Shown in place of the cards when there are none; null: the usual "nothing copied yet" hint. */
    internal var clipMessage: String? = null

    /** The copies to show, newest first. */
    fun setClips(
        texts: List<String?>, emptyMessage: String? = null,
        images: List<Bitmap?> = emptyList(), aspects: List<Float> = emptyList(), pinned: List<Boolean> = emptyList(),
    ) {
        clips = texts
        clipPinned = pinned
        clipMenu = -1
        clipImages = images
        clipAspects = aspects
        clipShaders.keys.retainAll(images.filterNotNullTo(HashSet()))
        clipMessage = emptyMessage
        clipLayouts.clear()
        layoutClipCards()
        clipScroll = clipScroll.coerceIn(0f, maxClipScroll)
        invalidate()
        accessibility.changed()
    }

    /** The pictures' thumbnails, decoded after [setClips] (in the same order); ignored if the cards changed meanwhile. */
    fun setClipImages(images: List<Bitmap?>) {
        if (images.size != clips.size) return
        clipImages = images
        clipShaders.keys.retainAll(images.filterNotNullTo(HashSet()))
        layoutClipCards()
        clipScroll = clipScroll.coerceIn(0f, maxClipScroll)
        invalidate()
    }

    /** The scroll position of whichever grid is showing (emoji, GIF or clipboard). */
    internal var gridScroll: Float
        get() = when {
            showsGifs -> gifScroll
            panel == Panel.CLIPBOARD -> clipScroll
            else -> emojiScroll
        }
        set(value) {
            when {
                showsGifs -> gifScroll = value
                panel == Panel.CLIPBOARD -> clipScroll = value
                else -> emojiScroll = value
            }
            if (showsGifs) maybeLoadMoreGifs()
        }
    internal val maxGridScroll get() = when {
        showsGifs -> maxGifScroll
        panel == Panel.CLIPBOARD -> maxClipScroll
        else -> maxEmojiScroll
    }

    /** New GIF results ([append] adds a page to the current ones). */
    fun setGifs(tiles: List<GifTile>, message: String?, append: Boolean) {
        if (!append) {
            stopGifs()
            gifTiles.clear()
            gifScroll = 0f
            gridScroller.forceFinished(true)
        }
        gifTiles += tiles
        gifMessage = message
        gifMoreRequested = false
        invalidate()
        accessibility.changed()
    }

    /** A tile's preview has loaded; animated previews redraw the view through [invalidateDrawable]. */
    fun setGifImage(tile: GifTile, image: Drawable) {
        if (tile !in gifTiles) return
        tile.image = image
        image.callback = this
        invalidate()
    }

    override fun verifyDrawable(who: Drawable): Boolean =
        super.verifyDrawable(who) || showsGifs && gifTiles.any { it.image === who }

    /** Each GIF frame redraws the whole view. */
    override fun invalidateDrawable(drawable: Drawable) {
        if (!verifyDrawable(drawable)) return super.invalidateDrawable(drawable)
        if (!gifSearching) return invalidate()
        if (gifFramePending) return
        gifFramePending = true
        val wait = GIF_TYPING_FRAME_MS - (SystemClock.uptimeMillis() - lastDrawAt)
        if (wait <= 0) postOnAnimation(gifFrame) else postDelayed(gifFrame, wait)
    }
    private var gifFramePending = false
    private val gifFrame = Runnable { gifFramePending = false; invalidate() }
    /** When [onDraw] last ran, for [invalidateDrawable]. */
    private var lastDrawAt = 0L

    /** Drops the GIF images to give memory back, unless the GIF panel is showing. */
    fun releaseGifs(force: Boolean = false) {
        if (force) {
            closeGifSearch()
            if (panel == Panel.GIF) showPanel(Panel.LETTERS)
        }
        if (panel == Panel.GIF) return
        stopGifs()
        for (t in gifTiles) t.image?.callback = null
        gifTiles.clear()
        gifScroll = 0f
        gifMessage = null
        gifMoreRequested = false
    }

    /** Pauses every GIF (they animate only while visible, see [drawGifGrid]). */
    private fun stopGifs() {
        for (t in gifTiles) (t.image as? Animatable)?.takeIf { it.isRunning }?.stop()
    }

    /** Asks for the next page of GIFs once the grid is scrolled near its end. */
    private fun maybeLoadMoreGifs() {
        val ahead = if (gifSearching) stripCellW * 2 else gifCellH * 1.5f
        if (gifMoreRequested || gifTiles.isEmpty() || gifScroll < maxGifScroll - ahead) return
        gifMoreRequested = true
        listener.onGifMore()
    }

    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        takeSystemBars(insets)
        return super.onApplyWindowInsets(insets)
    }

    /** Makes room under the keys for the system bars ([systemBottom]); with none in [insets], asks the screen
     *  ([screenNavigationBar]): after a full-screen video the window can say 0 until shown again. */
    private fun takeSystemBars(insets: WindowInsets?) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        // The navigation bar counts even while a full-screen app hides it.
        // The caption bar (Android's keyboard buttons) counts only when shown, so hiding them gives the room back.
        val fromWindow = insets?.let {
            max(
                it.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars()).bottom,
                it.getInsets(WindowInsets.Type.captionBar()).bottom,
            )
        } ?: 0
        val bottom = if (fromWindow > 0) fromWindow else screenNavigationBar()
        if (bottom != systemBottom) {
            systemBottom = bottom
            requestLayout()
        }
    }

    private val recheckBars = Runnable { takeSystemBars(rootWindowInsets) }

    /** The navigation bar at the bottom of the screen as Android counts it now, shown or not; 0 if it can't say. A seam for tests. */
    internal var screenNavigationBar: () -> Int = {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) 0 else runCatching {
            context.getSystemService(WindowManager::class.java)?.currentWindowMetrics?.windowInsets
                ?.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars())?.bottom ?: 0
        }.getOrDefault(0)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val height = overlayH + gifHeaderH + keyboardHeight + dpu(bottomSpaceDp) + systemBottom
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), height.roundToInt())
    }

    /** The grass as a layer of its own, so the wind redraws only the grass. */
    private inner class GrassLayer : View(context) {
        init {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        override fun onDraw(canvas: Canvas): Unit = traced("drawGrass") {
            // Into keyboard coordinates, as the keyboard's own drawing is.
            canvas.translate(0f, overlayH + gifHeaderH - top)
            drawForest(canvas, behindGrass = true)
            drawGrass(canvas)
        }
    }

    internal val grassLayer: View = GrassLayer().also { addView(it) }

    /** Where [grassLayer] goes: from the top of the grass to the bottom of the view. */
    private fun placeGrassLayer() {
        val h = grassHeight
        val top = if (h <= 0) height else (height - h - ceil(3 * spritePx).toInt()).coerceAtLeast(0)
        if (grassLayer.left == 0 && grassLayer.top == top && grassLayer.right == width && grassLayer.bottom == height) return
        grassLayer.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(height - top, MeasureSpec.EXACTLY))
        grassLayer.layout(0, top, width, height)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        placeGrassLayer()
        placeSeasonLayers()
    }

    /** Redraws the keyboard, its grass layer included. */
    override fun invalidate() {
        super.invalidate()
        // Null while the view is being constructed (a setter may redraw before the layer exists).
        @Suppress("SENSELESS_COMPARISON")
        if (grassLayer != null) grassLayer.invalidate()
        @Suppress("SENSELESS_COMPARISON")
        if (scenery != null && scenery.show != null) {
            seasonBack.invalidate()
            seasonFront.invalidate()
        }
    }

    /** Every touch is the keyboard's own: the grass layer only draws. */
    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean = true

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = relayout()

    // ---- one-handed ------------------------------------------------------------------------------

    /** Which side the keyboard keeps to (see [Dock]); set from the settings and by [setDockFromView]. */
    var dock = Dock.NONE
        set(value) {
            if (field == value) return
            startDockSlide()
            dockFrom = field
            field = value
            // A new forest each time it grows.
            if (value != Dock.NONE) forest.reseed()
            relayout()
        }

    /** Where the keyboard was before [dock] last changed (the forest fading out goes there). */
    internal var dockFrom = Dock.NONE

    /** The slide from one place to another ([startDockSlide]). */
    internal var slide = 1f
    /** When it began; 0 if the keyboard went there at once. */
    internal var slideAt = 0L
        private set
    private var slideFromLeft = 0f
    private var slideFromWidth = 0f

    /** The keyboard is to move: it slides there from where it is drawn now (even mid-slide), over [DOCK_SLIDE_MS]. */
    internal fun startDockSlide() {
        if (!animating || width == 0) {
            slide = 1f
            slideAt = 0L
            return
        }
        slideFromLeft = kbLeft
        slideFromWidth = kbWidth
        slideAt = SystemClock.uptimeMillis()
        slide = 0f
        invalidate()
    }

    /** A frame of the slide: how far along it is now, and the keys laid out there. */
    private fun stepDockSlide() {
        if (slide >= 1f) return
        slide = ((SystemClock.uptimeMillis() - slideAt) / DOCK_SLIDE_MS.toFloat()).coerceIn(0f, 1f)
        relayout()
        if (slide < 1f) return postInvalidateOnAnimation()
        // Back at full width, the pine and the mushroom come up out of the grass again.
        if (!narrowed) for (m in listOf(sapling, mushroom)) m.sprout(SystemClock.uptimeMillis())
    }

    /** [slide], eased: to a side it goes a touch too far and comes back; to full width it sets off gently, after the sinking trees. */
    internal val slideEased get() = if (narrowed) springy(slide, 1f) else slide * slide * (3f - 2f * slide)

    /** How wide a docked keyboard is, in percent of the screen. */
    var dockPercent = 70
        set(value) {
            if (field == value) return
            field = value
            if (dock != Dock.NONE) relayout()
        }

    /** The keyboard is narrower than the screen: docked to a side. */
    internal val narrowed get() = dock != Dock.NONE

    /** A docked keyboard's width: [dockPercent] of the screen. */
    internal val dockedWidth get() = (width * dockPercent / 100f).roundToInt().toFloat()

    /** Where [dock] puts the keys: their width and left edge. */
    private val placeWidth get() = if (!narrowed) width.toFloat() else dockedWidth
    private val placeLeft get() = if (dock == Dock.RIGHT) width - placeWidth else 0f

    /** The keys' width: the screen's, or [dockPercent] of it when [narrowed]; in between while sliding. */
    internal val kbWidth: Float
        get() = if (slide >= 1f) placeWidth else (slideFromWidth + (placeWidth - slideFromWidth) * slideEased).roundToInt().toFloat()

    /** The keys' left edge on the screen: everything but the meadow is drawn and touched from here. */
    internal val kbLeft: Float
        get() = if (slide >= 1f) placeLeft else (slideFromLeft + (placeLeft - slideFromLeft) * slideEased).roundToInt().toFloat()

    /** The view moved the keyboard (sapling, mushroom, forest): takes effect now, and is remembered. */
    internal fun setDockFromView(d: Dock) {
        dock = d
        listener.onDockChange(d)
    }

    // Mini mode slots: slot i holds the i-th letter of KeyLayout.miniOrder and the i-th strip symbol.
    internal val slotW get() = letterRect.width() / 26f

    internal val pointers = LinkedHashMap<Int, Pointer>()

    internal val glows = ArrayList<Glow>()
    /** The lines of light behind fingers sweeping left or right ([breezeMoved]). */
    internal val breezes = ArrayList<Breeze>()
    /** The emoji or clipboard panel coming in ([startEntrance]), and where the last finger lifted (y from the bottom edge). */
    internal var entrance: Entrance? = null
    internal var liftX = -1f
    internal var liftFromBottom = 0f
    internal val timer = Handler(Looper.getMainLooper())
    internal val slop get() = dpu(14f)
    /** Event time of the touch event being handled. */
    internal var touchTime = 0L

    /** Offers the German form of the zoom's letter once the finger rests on it a while longer. */
    internal val zoomGerman = Runnable {
        val z = zoom ?: return@Runnable
        if (z.numbers || z.row != 1) return@Runnable
        val g = GERMAN[layout.miniOrder[z.slot]] ?: return@Runnable
        z.german = germanCase(g)
        z.germanSlot = z.slot
        invalidate()
    }

    /** [g] in the current case: Ä Ö Ü with shift; ß has no everyday capital, so it stays ß. */
    internal fun germanCase(g: String) = if (g == "ß") g else upper(g)

    internal var zoom: Zoom? = null

    /** Shifts touches into keyboard coordinates (y = 0 at the top of the bar), see the class comment. */
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val e = MotionEvent.obtain(event)
        e.offsetLocation(0f, -overlayH - gifHeaderH)
        handleTouch(e)
        e.recycle()
        return true
    }

    /** Leaves the search keyboard for the GIF grid (enter, ⌄, ☺), or does nothing when not searching. */
    fun closeGifSearch() {
        if (!gifSearching) return
        markPanelChange()
        gifSearching = false
        panel = Panel.GIF
        gifScroll = 0f
        gridScroller.forceFinished(true)
        zoom = null
        requestLayout()
        relayout()
        listener.onGifSearchClose()
    }

    // ---- accessibility -----------------------------------------------------------------------

    internal val accessibility = KeyboardAccessibility(this) { accessNodes() }

    init {
        ViewCompat.setAccessibilityDelegate(this, accessibility)
    }

    /** Touch exploration (TalkBack) moves a finger over the keys as hover events. */
    override fun dispatchHoverEvent(event: MotionEvent): Boolean =
        accessibility.dispatchHoverEvent(event) || super.dispatchHoverEvent(event)

    /** Everything showing that a screen reader can name and activate, top to bottom. */
    private fun accessNodes(): List<AccessNode> = buildAccessNodes()

    // ---- visiting animals --------------------------------------------------------------------

    /** 1.5 dp per sprite pixel, in whole screen pixels so it stays crisp: the animals' and the grass's. */
    internal val spritePx = max(1f, ceil(1.5f * density - 0.5f))
    /** The flowers in the grass, which the animals eat. */
    internal val meadow = Meadow()
    internal val animal = Animal(spritePx).also { it.meadow = meadow }
    /** The tree at the right of the grass: tapped twice it turns the cursor mode on and off ([treeTapped]). */
    internal val tree = Tree(spritePx)
    /** One-handed: the pine sapling (left) and the mushroom (right) in the grass, and the forest beside a docked keyboard. */
    internal val sapling = Marker.sapling()
    internal val mushroom = Marker.mushroom()
    internal val forest = Forest()
    internal val forestRect = RectF()
    internal var lastMarkerTapped: Marker? = null
    internal var lastMarkerTapAt = 0L
    internal var lastForestTapAt = 0L
    /** The cursor mode: the keys are a trackpad, a finger sliding anywhere moves the cursor ([cursorMove]). */
    internal var cursorMode = false
        private set
    internal var lastTreeTapAt = 0L
    /** Selecting text in the cursor mode (see [Selection]). */
    internal var selection = Selection.NONE
    internal var tapCount = 0
    internal var lastTapUpAt = 0L
    internal var lastTapX = 0f
    internal var lastTapY = 0f
    internal var spotCopyX = 0f
    internal var spotCutX = 0f
    internal var spotY = 0f
    /** The jar the fireflies were poured into (1 copy, 2 cut, 0 none) and when. */
    internal var jarChosen = 0
    internal var jarAt = 0L
    internal val jarClick = Runnable { jarClicked() }
    internal val jarDone = Runnable { jarFinished() }
    internal val chooseTick = Runnable { startChoosing() }
    /** In the cursor mode: where the sliding finger is (keyboard coordinates), and the night's fireflies that gather round it. */
    internal var cursorFingerX = -1f
    internal var cursorFingerY = -1f
    internal val fireflies = Fireflies(spritePx)
    /** The tree's light at night: a lamp beside the road, lighting the grass and the animal near it ([drawCursorMode]). */
    internal val nightLight = NightLight()
    internal val cursorTimeout = Runnable { cursorModeIdle() }

    /** Turns the cursor mode on or off (the tree shows which); off by itself after a while without a touch. */
    internal fun setCursorMode(on: Boolean) {
        if (cursorMode == on) return
        if (!on) {
            endSelection(collapse = false)
            dropJars()
        }
        cursorMode = on
        tree.active = on
        tapCount = 0
        lastTapUpAt = 0L
        cursorFingerX = -1f
        cursorFingerY = -1f
        if (on) fireflies.reset(width.toFloat(), grassBottom, SystemClock.uptimeMillis())
        timer.removeCallbacks(cursorTimeout)
        if (on) timer.postDelayed(cursorTimeout, CURSOR_MODE_TIMEOUT_MS) else flushCursorMoves()
        keyVibration.tap()
        invalidate()
    }

    /** The mode times out only when no finger is sliding: while one is, it asks again later. */
    private fun cursorModeIdle() {
        if (pointers.values.any { it.area == Area.CURSOR }) timer.postDelayed(cursorTimeout, CURSOR_MODE_TIMEOUT_MS)
        else setCursorMode(false)
    }

    /** Cursor steps and lines the sliding finger has made since the last frame. */
    internal var pendingSteps = 0
    internal var pendingLines = 0
    internal var cursorFlushPending = false
    internal val flushCursor = Runnable { flushCursorMoves() }
    internal val animalCheck = Runnable { maybeStartAnimal() }
    /** The wind's next frame: redraws only the grass layer. */
    internal val windTick = Runnable {
        if (!isShown) return@Runnable
        if (animal.visiting) invalidate() else grassLayer.invalidate()
    }
    /** The grass under the keys, where the animals walk ([drawGrass], [drawGrassFront], [animalFeet]). */
    internal val grass = Grass(spritePx)
    internal var lastTouchAt = 0L
    /** The wind has died down until the next touch ([Wind.REST_AFTER_MS]). */
    internal var windRests = false

    // ---- the seasons (see KeyboardSeasons.kt) -----------------------------------------------

    /** What shows of the season or a special day while the keyboard is open this time, if anything. */
    internal val scenery = Scenery(spritePx)
    /** Whether that has been decided since the keyboard opened, and whether it is an effect being tried out. */
    internal var seasonRolled = false
    internal var seasonTried = false
    /** Letters tapped since the show began. */
    internal var seasonTaps = 0
    /** Today, and the dice; seams for tests. */
    internal var seasonDate: () -> java.time.LocalDate = java.time.LocalDate::now
    internal var seasonRandom: kotlin.random.Random = kotlin.random.Random.Default

    /** The scenery as two layers of its own, behind the letters and in front of them, so that a snowflake redraws no key. */
    internal inner class SeasonLayer(private val front: Boolean) : View(context) {
        private val again = Runnable { invalidate() }

        init {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            visibility = GONE
        }

        override fun onDraw(canvas: Canvas): Unit = traced("drawSeason") {
            timer.removeCallbacks(again)
            canvas.translate(0f, overlayH + gifHeaderH)
            val next = if (front) drawSeasonFront(canvas) else drawSeasonBack(canvas)
            if (next >= 0) timer.postDelayed(again, next)
        }

        /** Shows or hides it; hidden, it asks for no more frames. */
        fun show(on: Boolean) {
            visibility = if (on) VISIBLE else GONE
            if (!on) timer.removeCallbacks(again)
        }
    }

    internal val seasonBack = SeasonLayer(front = false).also { addView(it) }
    internal val seasonFront = SeasonLayer(front = true).also { addView(it) }

    // ---- the language hint ------------------------------------------------------------------

    /** The language typed in now ("en", "de"), shown quietly at the bottom right of the mini keys and on the space bar. */
    internal var languageCode: String = Language.EN.code
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    internal var langHintAt = 0L
    internal var langFrom: Language? = null
    internal var langTo: Language? = null

    /** True while the hint after a language change is showing. */
    internal val languageHintShowing: Boolean
        get() = langTo != null && SystemClock.uptimeMillis() - langHintAt < LANG_HINT_MS

    /** Shows the language hint for a switch from [from] to [to]. */
    fun showLanguageHint(from: Language, to: Language) {
        langFrom = from
        langTo = to
        langHintAt = SystemClock.uptimeMillis()
        languageCode = to.code
        invalidate()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) keyboardShown() else keyboardHidden()
    }

    /** The system's battery saver is on: the wind stays still ([drawGrass]). */
    internal var powerSave = false
        private set
    private val powerSaveReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = readPowerSave()
    }

    /** Reads whether battery saver is on, and redraws if that changed. */
    private fun readPowerSave() {
        val on = context.getSystemService(PowerManager::class.java)?.isPowerSaveMode ?: false
        if (on == powerSave) return
        powerSave = on
        if (on) endSeason()
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // Android makes a new keyboard view after the screen turns (a landscape video, then a portrait app) and
        // sends it no insets until they change: it would sit on 0, keys and grass low. Take the window's own now.
        takeSystemBars(rootWindowInsets)
        runCatching {
            ContextCompat.registerReceiver(
                context, powerSaveReceiver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
        }
        readPowerSave()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        runCatching { context.unregisterReceiver(powerSaveReceiver) }
        endAnimal(cancel = true)
        endSeason()
        seasonRolled = false
        timer.removeCallbacks(windTick)
        timer.removeCallbacks(cursorTimeout)
        timer.removeCallbacks(chooseTick)
        for (p in pointers.values) {
            timer.removeCallbacks(p.longPress)
            p.repeat?.let(timer::removeCallbacks)
        }
        pointers.clear()
        zoom = null
        endForgetDrag()
    }

    // ---- drawing --------------------------------------------------------------------------
    // Paints, paths and rects are reused across frames; every draw function sets what it needs.

    private val fonts = KeyFonts(context)
    internal val regular = fonts.regular
    internal val medium = fonts.medium
    internal val bold = fonts.bold
    /** Emoji are drawn with the system font, which has them. */
    internal val emojiFace: Typeface = Typeface.DEFAULT

    /** The bar and the keys share one surface. */
    internal val barFill get() = theme.background
    /** Soft surfaces (the suggestion pill, space bar, active tab): a little lighter than the background. */
    internal val softFill get() = if (theme.isLight) ColorUtils.blendARGB(theme.background, Color.WHITE, 0.75f) else theme.keyFill
    internal val softPressedFill get() = ColorUtils.blendARGB(softFill, theme.text, 0.16f)
    internal val hintColor get() = ColorUtils.blendARGB(theme.dim, theme.background, 0.3f)
    internal val stripColor get() = ColorUtils.blendARGB(theme.dim, theme.background, 0.35f)

    /** The row [k]'s colour follows: a letter's keyboard row, or a symbol page key's own. */
    internal fun keyRow(k: Key): Int = if (k.kind == Kind.LETTER) layout.row(k.label[0]) else k.row

    /** The colour of [s] on a key of row [row] (-1: none). */
    internal fun charColor(s: String, row: Int): Int {
        val t = theme
        val numbers = t.numberRow ?: return t.text
        val ch = s.firstOrNull()?.lowercaseChar() ?: return t.text
        return when {
            ch in 'a'..'z' && s.length == 1 -> t.rowColor(layout.row(ch))
            ch.isDigit() -> numbers
            row in 0..2 -> t.rowColor(row)
            else -> t.text
        }
    }

    /** A key's corner hint: its [charColor], dimmed, in the colourful themes; else [hintColor]. */
    internal fun hintColorFor(hint: String, row: Int): Int =
        if (theme.numberRow == null) hintColor else ColorUtils.blendARGB(charColor(hint, row), theme.background, 0.3f)
    /** The hairlines between suggestions: just visible on the bar in every theme. */
    internal val dividerColor get() = ColorUtils.blendARGB(theme.background, theme.text, if (theme.isLight) 0.2f else 0.16f)
    internal val icons = KeyIcons(density, fonts)

    // ---- motion (off when the system's animations are off, or offscreen as in tests)

    /** When the shown panel or mode last changed; the new content fades in from then. */
    internal var panelChangedAt = 0L
    /** How long that fade lasts, and how far (px) the new content rises into place meanwhile. */
    internal var fadeMs = FADE_MS
    internal var fadeSlide = 0f

    internal val animating get() = isAttachedToWindow && ValueAnimator.areAnimatorsEnabled()

    internal val popupRadius get() = dpu(14f)
    internal val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = regular }
    internal val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    /** What pixel art is painted with: nothing smoothed, so neighbouring pixels meet without a seam. */
    internal val pixels = pixelPaint()
    internal val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    internal val path = Path()
    internal val tmp = RectF()
    /** Scratch for [text]'s font metrics: reading `text.fontMetrics` would allocate for every label drawn. */
    internal val metrics = Paint.FontMetrics()
    /** Scratch rects for hit tests (grid cells, the shift menu), so touches and frames allocate nothing. */
    internal val hitRect = RectF()
    internal val nearRect = RectF()
    /** Where shift's menu is drawn (its hit test uses [hitRect] meanwhile). */
    internal val menuRect = RectF()

    /** Key labels follow shift. */
    internal fun upper(s: String) = if (shift != Shift.OFF) s.uppercase() else s

    /** Advances the suggestion strip's and the emoji grid's fling animations. */
    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            barScroll = scroller.currX.toFloat()
            postInvalidateOnAnimation()
        }
        if (gridScroller.computeScrollOffset()) {
            gridScroll = (if (gifSearching) gridScroller.currX else gridScroller.currY).toFloat()
            postInvalidateOnAnimation()
        }
    }

    /** Shift and backspace: the suggestions' colour in the colourful themes, so the bar's ends match its words. */
    internal val iconColor get() = when {
        theme.numberRow != null -> theme.suggestion
        theme.accentIcons -> theme.accent
        else -> theme.text
    }

    /** Draws the whole keyboard. */
    override fun dispatchDraw(canvas: Canvas): Unit = traced("drawKeyboard") {
        lastDrawAt = SystemClock.uptimeMillis()
        stepDockSlide()
        stepModeSwitch()
        val header = gifHeaderH
        val edge = switchEdge
        canvas.translate(0f, overlayH + header)
        fill.color = theme.background
        canvas.drawRect(0f, -header - edge, width.toFloat(), height - overlayH - header, fill)
        if (edge != 0f) canvas.clipRect(0f, -edge, width.toFloat(), height.toFloat())
        // The grass under the keys stays put while the content above it fades in.
        fitGround()
        placeGrassLayer()
        if (grassLayer.width > 0 && grassLayer.height > 0) {
            canvas.withTranslation(0f, -overlayH - header) { drawChild(this, grassLayer, drawingTime) }
        }
        val season = scenery.show != null
        if (season) canvas.withTranslation(0f, -overlayH - header) { drawChild(this, seasonBack, drawingTime) }
        // After a switch (letters / numbers / emoji / GIF) the new content fades in.
        val fade = progress(panelChangedAt, fadeMs)
        if (fade >= 1f) {
            drawContent(canvas)
            if (season) canvas.withTranslation(0f, -overlayH - header) { drawChild(this, seasonFront, drawingTime) }
            return
        }
        val eased = 1f - (1f - fade) * (1f - fade)
        val save = canvas.saveLayerAlpha(null, (255 * eased).toInt())
        canvas.translate(0f, (1f - eased) * fadeSlide)
        drawContent(canvas)
        canvas.restoreToCount(save)
    }

    /** The bar's two edge fades (left, right), built once per position and colour rather than every frame. */
    internal val fades = arrayOfNulls<Shader>(2)
    internal val fadeL = FloatArray(2)
    internal val fadeR = FloatArray(2)
    internal val fadeColor = IntArray(2)

    internal var glowCache: Shader? = null
    internal var glowColor = 0
    internal var glowHalf = 0f
}
