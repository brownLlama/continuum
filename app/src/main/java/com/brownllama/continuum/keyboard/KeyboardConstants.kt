// Sizes, times and tables shared by the keyboard view's files.
package com.brownllama.continuum.keyboard

import kotlin.math.exp

/** The pause in typing a visit starts in. */
internal const val ANIMAL_IDLE_MS = 1_500L
/** The strip always has at least this many slots, so a lone word still sits where it would among three. */
internal const val MIN_SLOTS = 3
/** The narrowest a suggestion slot gets, as a share of the strip (so up to six short words fit). */
internal const val MIN_SLOT_FRACTION = 1f / 6
internal const val EMOJI_COLUMNS = 8
internal const val GIF_COLUMNS = 3
/** Slowest GIF frame interval while typing a search (see [invalidateDrawable]). */
internal const val GIF_TYPING_FRAME_MS = 80L
internal const val CLIP_COLUMNS = 2
/** What a screen reader reads of a clip, at most. */
internal const val CLIP_PREVIEW_CHARS = 300
/** What a card lays out of a long copy, at most (more never fits on one card). */
internal const val CLIP_CARD_CHARS = 3000
/** The clipboard panel is this much taller than the other panels ... */
internal const val CLIP_PANEL_SCALE = 1.5f
/** ... as long as it takes no more than this share of the screen's height. */
internal const val CLIP_PANEL_MAX_SCREEN = 0.45f
/** The shortest a clip card gets (a one-word clip, a thin strip of a picture). */
internal const val CLIP_MIN_CARD_DP = 48f
/** A text card grows up to this many times the panel's visible height (scrolled to read); only a longer copy is cut off. */
internal const val CLIP_TEXT_MAX_SCREENS = 3
/** The up-and-left swipe's sector, as across ÷ up: 0.4 is about 22° off vertical, 1.73 about 60° (see [gesture]). */
internal const val LANGUAGE_MIN_SLOPE = 0.4f
internal const val LANGUAGE_MAX_SLOPE = 1.73f
/** The language hint: grows in, the highlight slides, it stays a moment, and fades out. */
internal const val LANG_HINT_MS = 1_300L
internal const val LANG_IN_MS = 160L
internal const val LANG_SLIDE_DELAY_MS = 90L
internal const val LANG_SLIDE_MS = 260L
internal const val LANG_OUT_MS = 320L
/** Long-press choices on the period key. */
internal const val PERIOD_ALTS = ",!?"
/** Radius of the emoji / GIF panels' floating ✕. */
internal const val CLOSE_RADIUS_DP = 14f
/** Its gap to the panel's right edge and (smaller, so it sits low) to its bottom edge. */
internal const val CLOSE_SIDE_DP = 12f
internal const val CLOSE_BOTTOM_DP = 4f
/** Its opacity (0..255): 50%, so the GIFs, emoji and clips under it show through. */
internal const val CLOSE_ALPHA = 128
/** Height of the GIF strip in the search header. */
internal const val GIF_STRIP_DP = 92f
/** Shift and backspace are drawn smaller than other icons, to match the lowercase letters. */
internal const val SMALL_ICON = 0.7f
/** How long a popup takes to fade and scale in (see [popIn]). */
internal const val POP_MS = 110L
/** Shift's hold menu, left to right. */
internal const val MENU_SETTINGS = 0
internal const val MENU_KEYBOARDS = 1
/** One-handed: moves the keyboard to the next side (see [nextDock]). */
internal const val MENU_ONE_HAND = 2
/** How long the keyboard takes to slide to a side for one hand, or back to full width. */
internal const val DOCK_SLIDE_MS = 260L
internal val SHIFT_MENU = intArrayOf(MENU_SETTINGS, MENU_KEYBOARDS, MENU_ONE_HAND)
/** The finger glow: fade in / out times, peak opacity (0..255) and reach to each side, in letters. */
internal const val GLOW_IN_MS = 90L
internal const val GLOW_OUT_MS = 260L
internal const val GLOW_ALPHA = 46f
internal const val GLOW_HALF_SLOTS = 2.6f
/** A bell curve sampled across the glow, so it fades smoothly to nothing at its edges. */
internal val GLOW_POSITIONS = FloatArray(13) { it / 12f }
internal val GLOW_STOPS = FloatArray(13) { i ->
    val d = (i / 12f - 0.5f) * 2f
    ((exp(-3f * d * d) - exp(-3f)) / (1f - exp(-3f))).coerceAtLeast(0f)
}
/** How long new content takes to fade in after a panel or mode switch. */
internal const val FADE_MS = 160L
/** Switching between mini and full mode: a slightly longer fade, rising this far into place. */
internal const val MODE_FADE_MS = 260L
internal const val MODE_SLIDE_DP = 10f
/** Letters with a German form, offered when a held letter is held a little longer. */
internal val GERMAN = mapOf('a' to "ä", 'o' to "ö", 'u' to "ü", 's' to "ß")
/**
 * How long to keep holding (after the zoom or the hint popup is up) before the German letter
 * is offered: long enough to slide on to a number or symbol first without it getting in the way.
 */
internal const val GERMAN_WAIT_MS = 700L
/** How long a suggestion is held before it can be dragged to the trash can (a normal Android long press). */
internal const val FORGET_HOLD_MS = 500L
/** How near the bin (its middle) the dragged word has to be to go in when let go. */
internal const val BIN_REACH_DP = 56f
/** A word dropped in the bin: how long it takes to go in, the lid to clap shut and the dusk to lift. */
internal const val FORGET_GONE_MS = 650L
/** How far above the finger the dragged word floats, so the finger doesn't hide it. */
internal const val FORGET_LIFT_DP = 40f
/**
 * Holding backspace: after [REPEAT_DELAY_MS] it deletes a whole word, then the next one
 * [DELETE_WORD_FIRST_MS] later, each gap [DELETE_WORD_SPEEDUP] of the one before, down to
 * [DELETE_WORD_MIN_MS]: slow enough at first to stop after a word or two, fast enough to clear a
 * paragraph in a few seconds.
 */
internal const val REPEAT_DELAY_MS = 400L
internal const val DELETE_WORD_FIRST_MS = 250f
internal const val DELETE_WORD_SPEEDUP = 0.8f
internal const val DELETE_WORD_MIN_MS = 60f

/** In the cursor mode: the finger travels this far (dp) sideways for each character the cursor moves. */
internal const val CURSOR_STRIDE_DP = 4f
/** In the cursor mode: one line up or down for this much finger travel (dp). */
internal const val CURSOR_LINE_DP = 26f
/** Kept clear above Android's gesture bar (dp), where its swipes begin: the tree stands above it. */
internal const val GESTURE_BAR_MARGIN_DP = 6f
/** A finger this near (dp) the sides of the tree's bottom still taps it. */
internal const val TREE_SLACK_DP = 16f
/** How tall the tree is, in dp (it rises over the keys). */
internal const val TREE_HEIGHT_DP = 60f
/** Cursor moves made in the cursor mode are collected for this long (about a frame) and sent together. */
internal const val CURSOR_FLUSH_MS = 16L
/** Two taps on the tree this close together (ms) are a double tap; a tap is a touch shorter than [TAP_MAX_MS]. */
internal const val DOUBLE_TAP_MS = 400L
internal const val TAP_MAX_MS = 300L
/** The cursor mode turns itself off after this long (ms) with no finger on the keyboard. */
internal const val CURSOR_MODE_TIMEOUT_MS = 6_000L
/** The tree stands this far (dp) from the right edge, clear of Android's back swipe. */
internal const val TREE_RIGHT_GAP_DP = 24f
/** The cursor mode is night: the veil's colour, how much of everything under it it hides (of 255), and the number of stars. */
internal const val NIGHT = 0xFF070B1E.toInt()
internal const val CURSOR_VEIL_ALPHA = 232
internal const val STARS = 20
/** The night redraws about this often (ms): 30 frames a second. */
internal const val FIREFLY_FRAME_MS = 33L
/** At night the tree is a lamp: the warm haze round its apples reaches this far (dp) (its light on the grass reaches the far end of the keyboard), and the lit grass and animal are drawn this far (dp) up over the keys (for the animal's head). */
internal const val NIGHT_HAZE_REACH_DP = 190f
internal const val NIGHT_GLOW_RISE_DP = 60f
/** The copy and cut choices appear this long (ms) after the last finger lifts, a touch longer than a double tap's window. */
internal const val CHOOSE_DELAY_MS = 450L
/** They sit this far (dp) either side of where the finger lifted, at least this far (dp) from the screen's edges, and a finger within this radius (dp) chooses one. */
internal const val SPOT_GAP_DP = 80f
internal const val SPOT_EDGE_DP = 56f
internal const val SPOT_TOUCH_DP = 44f
/**
 * The jars: [JAR_W] sprite pixels wide and [JAR_ROWS] high, with the name on a paper sticker ([STICKER_W] by [STICKER_H], its top left
 * at column [STICKER_COL], row [STICKER_ROW]) stuck on the glass. When one is chosen the lid stays open for
 * [JAR_LID_MS] while the fireflies pour in, clicks shut at [JAR_SHUT_MS] (when the other jar starts to fade, for
 * [JAR_OTHER_FADE_MS]), the chosen jar fades from [JAR_FADE_MS], and at [JAR_TOTAL_MS] the cursor mode ends (all ms).
 */
internal const val JAR_W = 18
internal const val JAR_ROWS = 22
internal const val STICKER_W = 14
internal const val STICKER_H = 7
internal const val STICKER_COL = 2
internal const val STICKER_ROW = 9
internal const val JAR_LID_MS = 700L
internal const val JAR_SHUT_MS = 820L
internal const val JAR_FADE_MS = 1250L
internal const val JAR_TOTAL_MS = 1450L
internal const val JAR_OTHER_FADE_MS = 300L
/** Colours: the copy jar's pale blue and the cut jar's warm red-orange, the lid's metal, the paper label and its ink. */
internal const val LID_LIGHT = 0xFFC3CAD6.toInt()
internal const val LID_DARK = 0xFF8D96A6.toInt()
internal const val TAG_PAPER = 0xFFF3E6C8.toInt()
internal const val TAG_INK = 0xFF3A2A1A.toInt()
internal const val COPY_ICON = 0xFFBFE0FF.toInt()
internal const val CUT_ICON = 0xFFFF9A78.toInt()
