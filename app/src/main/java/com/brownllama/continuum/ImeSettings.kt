// Applying the settings to the keyboard service.
package com.brownllama.continuum

import android.content.SharedPreferences
import androidx.core.content.edit
import com.brownllama.continuum.keyboard.AnimalActs
import com.brownllama.continuum.keyboard.AnimalFrequency
import com.brownllama.continuum.keyboard.Cars
import com.brownllama.continuum.keyboard.Effect
import com.brownllama.continuum.keyboard.KeyLayout
import com.brownllama.continuum.keyboard.KeyboardView
import com.brownllama.continuum.keyboard.Season
import com.brownllama.continuum.keyboard.SeasonFrequency
import com.brownllama.continuum.keyboard.SeasonSettings
import com.brownllama.continuum.keyboard.Species
import com.brownllama.continuum.prediction.Mode
import com.brownllama.continuum.prediction.TouchModel
import com.brownllama.continuum.theme.KeyboardTheme

/** Colours the keyboard by the Theme setting. */
internal fun ContinuumIME.applyTheme() {
    val v = view ?: return
    val pref = prefs.getString(Prefs.THEME, Prefs.THEME_CHAMELEON)
    val theme = if (pref == Prefs.THEME_RANDOM) {
        randomTheme?.takeUnless { newRandomTheme }
            ?: KeyboardTheme.randomCombo(randomTheme).also { randomTheme = it; newRandomTheme = false }
    } else {
        KeyboardTheme.PRESETS[pref] ?: appThemes.themeFor(currentPackage)
    }
    v.theme = theme
    styleNavigationBar(theme)
}

/** Reads every setting and pushes the visual ones to the view. */
internal fun ContinuumIME.applyPrefs() {
    applyLanguage()
    prefMode = if (prefs.getString(Prefs.MODE, "mini") == "full") Mode.FULL else Mode.MINI
    autocorrect = prefs.getBoolean(Prefs.AUTOCORRECT, Prefs.AUTOCORRECT_DEFAULT)
    autoCaps = prefs.getBoolean(Prefs.AUTOCAPS, Prefs.AUTOCAPS_DEFAULT)
    layout = KeyLayout.named(prefs.getString(Prefs.LAYOUT, Prefs.LAYOUT_DEFAULT))
    applyClipboardPrefs()
    applyTouchPrefs()
    val v = view ?: return
    v.layout = layout
    v.languageCode = language.code
    v.showGifs = prefs.getBoolean(Prefs.SHOW_GIFS, Prefs.SHOW_GIFS_DEFAULT)
    v.autocorrectOn = autocorrect
    applyTheme()
    showSystemButtons(!prefs.getBoolean(Prefs.HIDE_SYSTEM_BUTTONS, true))
    v.miniScale = prefs.getInt(Prefs.MINI_HEIGHT, Prefs.MINI_HEIGHT_DEFAULT) / 100f
    v.fullScale = prefs.getInt(Prefs.FULL_HEIGHT, Prefs.FULL_HEIGHT_DEFAULT) / 100f
    v.barScale = prefs.getInt(Prefs.BAR_HEIGHT, Prefs.BAR_HEIGHT_DEFAULT) / 100f
    v.bottomSpaceDp = prefs.getInt(Prefs.BOTTOM_SPACE, Prefs.BOTTOM_SPACE_DEFAULT).coerceIn(0, 50).toFloat()
    v.dockPercent = prefs.getInt(Prefs.DOCK_WIDTH, Prefs.DOCK_WIDTH_DEFAULT).coerceIn(50, 90)
    v.dock = when (prefs.getString(Prefs.DOCK, null)) {
        "left" -> KeyboardView.Dock.LEFT
        "right" -> KeyboardView.Dock.RIGHT
        else -> KeyboardView.Dock.NONE
    }
    touch.hold = holdOf(v.dock)
    v.swipeMinDp = prefs.getInt(Prefs.SWIPE_MIN, Prefs.SWIPE_MIN_DEFAULT).toFloat()
    v.swipeLongDp = prefs.getInt(Prefs.SWIPE_LONG, Prefs.SWIPE_LONG_DEFAULT).toFloat()
    v.swipeSpeed = prefs.getInt(Prefs.SWIPE_SPEED, Prefs.SWIPE_SPEED_DEFAULT) / 100f
    v.swipeStraightness = prefs.getInt(Prefs.SWIPE_STRAIGHTNESS, Prefs.SWIPE_STRAIGHTNESS_DEFAULT) / 100f
    v.holdMs = prefs.getInt(Prefs.HOLD_MS, Prefs.HOLD_MS_DEFAULT).toLong()
    v.keyHoldMs = prefs.getInt(Prefs.KEY_HOLD_MS, Prefs.KEY_HOLD_MS_DEFAULT).toLong()
    v.vibration = if (!prefs.getBoolean(Prefs.VIBRATE, Prefs.VIBRATE_DEFAULT)) 0 else
        prefs.getInt(Prefs.VIBRATE_STRENGTH, Prefs.VIBRATE_STRENGTH_DEFAULT)
    v.animalFrequency = AnimalFrequency.named(prefs.getString(Prefs.ANIMAL_FREQUENCY, null))
    v.animal.acts = AnimalActs.picked(prefs.getStringSet(Prefs.ANIMAL_ACTS, null))
    v.animal.cars = Cars.picked(prefs.getStringSet(Prefs.ANIMAL_CARS, null))
    v.animals = if (!prefs.getBoolean(Prefs.ANIMALS, Prefs.ANIMALS_DEFAULT)) emptyList() else {
        Species.picked(prefs.getStringSet(Prefs.ANIMAL_KINDS, null))
    }
    v.seasons = seasonSettings(prefs)
    v.onSeasonTried = { prefs.edit { remove(Prefs.SEASON_TRY) } }
}

/** The seasons' page as it is set. */
internal fun seasonSettings(prefs: SharedPreferences) = SeasonSettings(
    on = prefs.getBoolean(Prefs.SEASONS, Prefs.SEASONS_DEFAULT),
    season = Season.named(prefs.getString(Prefs.SEASON, null)),
    south = prefs.getBoolean(Prefs.SEASON_SOUTH, false),
    frequency = SeasonFrequency.named(prefs.getString(Prefs.SEASON_FREQUENCY, null)),
    effects = Effect.entries.filter { prefs.getBoolean(it.pref, true) }.toSet(),
    trying = Effect.named(prefs.getString(Prefs.SEASON_TRY, null)),
)

/** "Learn how you tap": off, taps are read against the key centres and nothing more is learned. */
internal fun ContinuumIME.applyTouchPrefs() {
    touchOn = prefs.getBoolean(Prefs.TOUCH_ADAPT, Prefs.TOUCH_ADAPT_DEFAULT)
    if (!touchOn) pendingTouch = null
    decoder?.touch = if (touchOn) touch else null
}

/** The last committed word was kept (another word started, or the field was left). */
internal fun ContinuumIME.flushTouch(): Unit = traced("flushTouch") {
    pendingWord?.let {
        stats.word(it.mode, it.outcome)
        if (it.split) stats.split(it.mode)
    }
    pendingWord = null
    val p = pendingTouch ?: return
    pendingTouch = null
    if (!touchOn) return
    var learned = 0
    if (touch.learn(p.layout, p.mode, p.taps, p.key, p.hold)) learned += p.taps.count { it.exact < 0 }
    for ((tap, letter) in p.fixed) if (touch.learnTap(p.layout, p.mode, tap, letter, p.hold)) learned++
    if (learned > 0) stats.tapsLearned(p.mode, learned)
}

/** The clipboard settings: with the history off, what was kept goes too. */
internal fun ContinuumIME.applyClipboardPrefs() {
    clipboardOn = prefs.getBoolean(Prefs.CLIPBOARD, Prefs.CLIPBOARD_DEFAULT)
    clipboard.keepMs = (prefs.getString(Prefs.CLIPBOARD_KEEP, null)?.toLongOrNull() ?: Prefs.CLIPBOARD_KEEP_DEFAULT)
        .coerceIn(1L, Prefs.CLIPBOARD_KEEP_DEFAULT) * HOUR_MS
    if (!clipboardOn) clipboard.clear(pinned = true)
    val screenshots = prefs.getBoolean(Prefs.SCREENSHOTS, Prefs.SCREENSHOTS_DEFAULT)
    // Switched on: from now on, not the screenshots taken while it was off.
    if (screenshots && !screenshotsOn) startScreenshotsFrom()
    screenshotsOn = screenshots
}

/** How the phone is held with the keyboard kept to [dock]: one hand on that side, or both across it. */
internal fun holdOf(dock: KeyboardView.Dock) = when (dock) {
    KeyboardView.Dock.LEFT -> TouchModel.Hold.LEFT
    KeyboardView.Dock.RIGHT -> TouchModel.Hold.RIGHT
    KeyboardView.Dock.NONE -> TouchModel.Hold.BOTH
}
