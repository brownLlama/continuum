package com.brownllama.continuum

import android.content.SharedPreferences
import androidx.core.content.edit
import com.brownllama.continuum.keyboard.Species

/** SharedPreferences keys (the settings pages are res/xml/prefs_*.xml). */
object Prefs {
    /** The last mode switched to by gesture, "mini" (the default) or "full"; not a setting. */
    const val MODE = "mode"
    const val LAYOUT = "layout"
    const val LAYOUT_DEFAULT = "qwertz"
    /** A key of KeyboardTheme.PRESETS, "chameleon" (the default): each app's own colour, or "random". */
    const val THEME = "theme"
    const val THEME_CHAMELEON = "chameleon"
    /** A different dark palette (KeyboardTheme.WADA) each time the keyboard opens. */
    const val THEME_RANDOM = "random"
    /* Slider defaults sit in the middle of their slider's range (res/xml/prefs_*.xml), so there's as much room to go up as down. */

    /** Keyboard heights in percent of the base size, per mode (settings sliders). */
    const val MINI_HEIGHT = "mini_height"
    const val MINI_HEIGHT_DEFAULT = 70
    const val FULL_HEIGHT = "full_height"
    const val FULL_HEIGHT_DEFAULT = 80
    const val BAR_HEIGHT = "bar_height"
    const val BAR_HEIGHT_DEFAULT = 140

    /** Space between the keys and the bottom of the screen, in dp. */
    const val BOTTOM_SPACE = "bottom_space_dp"
    const val BOTTOM_SPACE_DEFAULT = 25
    /** One-handed: which side the keyboard keeps to, "left", "right" or "none" (full width); not a setting. */
    const val DOCK = "dock"
    /** A one-handed keyboard's width, in percent of the screen (settings slider). */
    const val DOCK_WIDTH = "dock_width"
    const val DOCK_WIDTH_DEFAULT = 70
    /** Hide the system's keyboard-switch / hide-keyboard buttons under the keys (Android 16+). */
    const val HIDE_SYSTEM_BUTTONS = "hide_system_buttons"
    /** Now and then an animal walks across the keys (see keyboard/Animals.kt): whether, and which. */
    const val ANIMALS = "animals"
    const val ANIMALS_DEFAULT = true
    /** The language typed in, a [com.brownllama.continuum.prediction.Language.code]: "en" or "de". */
    const val LANGUAGE = "language"
    /** German and English read at once, whichever [LANGUAGE] is chosen. */
    const val BOTH_LANGUAGES = "both_languages"
    const val BOTH_LANGUAGES_DEFAULT = false

    /** Species keys (Species.key); every one by default. */
    const val ANIMAL_KINDS = "animal_kinds"

    /** Older versions saved other animals' names ([Species.picked]). */
    fun migrateAnimals(prefs: SharedPreferences) {
        val saved = prefs.getStringSet(ANIMAL_KINDS, null) ?: return
        if (saved.all { Species.named(it) != null }) return
        prefs.edit { putStringSet(ANIMAL_KINDS, Species.picked(saved).map { it.key }.toSet()) }
    }
    /** AnimalFrequency.key: "always" (the default), "sometimes" or "rarely". */
    const val ANIMAL_FREQUENCY = "animal_frequency"
    /** What the visiting animals may do: AnimalActs.KEYS; every one by default. */
    const val ANIMAL_ACTS = "animal_acts"
    /** Which cars the animals may drive: Cars.Style keys; every one by default. */
    const val ANIMAL_CARS = "animal_cars"
    /** The seasons and special days on the keyboard (see keyboard/Seasons.kt); each effect's own switch is Effect.pref. */
    const val SEASONS = "seasons"
    const val SEASONS_DEFAULT = true
    /** Season.key, or "auto" (the default): by the date. */
    const val SEASON = "season"
    const val SEASON_AUTO = "auto"
    /** The seasons of the southern hemisphere. */
    const val SEASON_SOUTH = "season_south"
    /** SeasonFrequency.key: "often", "sometimes" (the default) or "rarely". */
    const val SEASON_FREQUENCY = "season_frequency"
    /** "Try one now": the Effect.key shown the next time the keyboard opens. */
    const val SEASON_TRY = "season_try"
    const val AUTOCORRECT = "autocorrect"
    const val AUTOCORRECT_DEFAULT = false
    const val AUTOCAPS = "autocaps"
    const val AUTOCAPS_DEFAULT = false

    /** Swipe detection sliders (see KeyboardView.isSwipe). */
    const val SWIPE_MIN = "swipe_min_dp"
    const val SWIPE_MIN_DEFAULT = 25
    const val SWIPE_LONG = "swipe_long_dp"
    const val SWIPE_LONG_DEFAULT = 75
    const val SWIPE_SPEED = "swipe_speed"
    const val SWIPE_SPEED_DEFAULT = 25
    const val SWIPE_STRAIGHTNESS = "swipe_straightness"
    const val SWIPE_STRAIGHTNESS_DEFAULT = 60
    /** Hold time before the zoom opens (and shift's menu, space's keyboard switch), in ms. */
    const val HOLD_MS = "hold_ms"
    const val HOLD_MS_DEFAULT = 110
    /** Hold time before a key's small character comes up instead of the key, in ms: longer, so a slow tap types the key. */
    const val KEY_HOLD_MS = "key_hold_ms"
    const val KEY_HOLD_MS_DEFAULT = 200
    /** A short vibration on each key press, and its strength (1..100). */
    const val VIBRATE = "vibrate_keys"
    const val VIBRATE_DEFAULT = true
    const val VIBRATE_STRENGTH = "vibrate_strength"
    const val VIBRATE_STRENGTH_DEFAULT = 55
    /** Every setting "Reset to defaults" (main menu) clears, so the code's defaults apply again. */
    val RESETTABLE = listOf(
        THEME, LAYOUT, MINI_HEIGHT, FULL_HEIGHT, BAR_HEIGHT, BOTTOM_SPACE, HIDE_SYSTEM_BUTTONS,
        LANGUAGE, AUTOCORRECT, AUTOCAPS, ANIMALS, ANIMAL_KINDS, ANIMAL_FREQUENCY, ANIMAL_ACTS, ANIMAL_CARS, HOLD_MS, KEY_HOLD_MS, VIBRATE, VIBRATE_STRENGTH, SWIPE_MIN, SWIPE_LONG, SWIPE_SPEED, SWIPE_STRAIGHTNESS, SHOW_GIFS,
        CLIPBOARD, CLIPBOARD_KEEP, SCREENSHOTS, TOUCH_ADAPT,
        "haptics", "previews", "llama", "soil_dp", "grass_dp",
    )

    /** Whether copied text is kept for the clipboard panel; switching it off also deletes what was kept. */
    const val CLIPBOARD = "clipboard_history"
    const val CLIPBOARD_DEFAULT = true
    /** How long a copy is kept, in hours (a list setting, so stored as text); a week by default. */
    const val CLIPBOARD_KEEP = "clipboard_keep_hours"
    const val CLIPBOARD_KEEP_DEFAULT = 168L
    /** New screenshots show up in the clipboard panel; off until switched on, as it needs photo access (see ImeScreenshots). */
    const val SCREENSHOTS = "clipboard_screenshots"
    const val SCREENSHOTS_DEFAULT = false

    /** Learn where the user's taps land for each letter (prediction/TouchModel), and read taps by it. */
    const val TOUCH_ADAPT = "touch_adapt"
    const val TOUCH_ADAPT_DEFAULT = true

    /** Written with a timestamp to ask the IME to forget learned words (and how the user taps). */
    const val CLEAR_LEARNED = "clear_learned"

    /** When a backup was last saved on this phone (ms), and from when Settings reminds to save one ([BackupReminder]). */
    const val BACKUP_SAVED_AT = "backup_saved_at"
    const val BACKUP_DUE = "backup_due"

    /** Whether the emoji panel offers the GIF tab (off for people without a KLIPY key). */
    const val SHOW_GIFS = "show_gifs"
    const val SHOW_GIFS_DEFAULT = true
    /** GIF search: the user's free KLIPY app key and the anonymous id KLIPY asks for. */
    const val KLIPY_KEY = "klipy_key"
    const val GIF_CUSTOMER_ID = "gif_customer_id"

    /** Text shortcuts: [SHORTCUT_TRIGGER] then one of [SHORTCUT_KEYS] types the text saved under [shortcut]. */
    const val SHORTCUT_TRIGGER = "##"
    const val SHORTCUT_KEYS = "abcdefghijklmnopqrstuvwxyz0123456789"
    /** The setting holding key [key]'s text shortcut. */
    fun shortcut(key: Char) = "shortcut_${key.lowercaseChar()}"
}
