package com.brownllama.continuum.theme

import android.graphics.Color
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.toColorInt
import kotlin.random.Random

/**
 * Colour sets for the keyboard: the fixed [PRESETS], or one built from an app's colour by [fromColor].
 * [accent] colours the shift-on state and zoom highlights, and icons too when [accentIcons].
 * [homeRow] colours the middle letter row (A S D F …) in both modes. [keyFill] backs the keypad
 * keys and the soft pills (suggestion, space bar, active tab) on dark keyboards.
 */
data class KeyboardTheme(
    val background: Int,
    val text: Int,
    /** Secondary text: the symbol strip, long-press hints, inactive tabs. */
    val dim: Int,
    val accent: Int,
    /** Text on [accent] (the "Remove" button). */
    val onAccent: Int,
    val keyPressed: Int,
    /** Popups: the zoom, key previews, the long-press picker. */
    val zoom: Int,
    /** The selected cell in a popup, and text on it. */
    val zoomSelect: Int,
    val onZoomSelect: Int,
    val keyFill: Int = ColorUtils.blendARGB(background, text, 0.13f),
    val homeRow: Int = soft(accent),
    val accentIcons: Boolean = false,
    /** The top and bottom letter rows (Q W E … and Y X C …); plain [text] unless a theme colours them. */
    val topRow: Int = text,
    val bottomRow: Int = text,
    /** The words in the suggestion bar. */
    val suggestion: Int = text,
    /**
     * Digits on keys (number mode, the number page, long-press hints, popups; the mini strip stays grey). Set only
     * by the colourful themes ([combo]): then symbols and popups take their row's colour, and shift and backspace the suggestions'.
     */
    val numberRow: Int? = null,
) {
    val isLight: Boolean get() = ColorUtils.calculateLuminance(background) > 0.5

    /** The letter colour of keyboard row [row] (0 top, 1 home, 2 bottom). */
    fun rowColor(row: Int): Int = when (row) {
        0 -> topRow
        1 -> homeRow
        else -> bottomRow
    }

    companion object {
        private fun c(hex: String) = hex.toColorInt()

        /**
         * The home-row letter colour: [color]'s hue as a soft pastel, light enough to stand out on a
         * dark keyboard without glaring. White or grey colours have no hue to tint and stay as they are.
         */
        fun soft(color: Int): Int {
            val hsl = FloatArray(3)
            ColorUtils.colorToHSL(color, hsl)
            if (hsl[1] < 0.15f) return color
            return ColorUtils.HSLToColor(floatArrayOf(hsl[0], hsl[1].coerceIn(0.45f, 0.6f), 0.74f))
        }

        /*
         * Nord palette (nordtheme.com): Polar Night nord0–3 #2E3440 #3B4252 #434C5E #4C566A,
         * Snow Storm nord4–6 #D8DEE9 #E5E9F0 #ECEFF4, Frost nord7–10 #8FBCBB #88C0D0 #81A1C1 #5E81AC.
         * The keyboard for apps without a colour of their own.
         */
        val NORD_DARK = KeyboardTheme(
            background = c("#3B4252"), text = c("#ECEFF4"), dim = c("#7B88A1"),
            accent = c("#88C0D0"), onAccent = c("#2E3440"), keyPressed = c("#434C5E"),
            zoom = c("#434C5E"), zoomSelect = c("#D8DEE9"), onZoomSelect = c("#2E3440"),
            keyFill = c("#434C5E"),
        )

        /** Nord's Snow Storm background with Polar Night letters and Frost blue. */
        val NORD_LIGHT = KeyboardTheme(
            background = c("#E5E9F0"), text = c("#2E3440"), dim = c("#616E88"),
            accent = c("#5E81AC"), onAccent = c("#ECEFF4"), keyPressed = c("#D8DEE9"),
            zoom = c("#ECEFF4"), zoomSelect = c("#5E81AC"), onZoomSelect = c("#ECEFF4"),
            keyFill = c("#ECEFF4"), homeRow = c("#5E81AC"),
        )

        /** Plain neutral greys. */
        val DARK = KeyboardTheme(
            background = c("#1E1F22"), text = c("#EDEDED"), dim = c("#8B8D91"),
            accent = c("#8AB4F8"), onAccent = c("#1E1F22"), keyPressed = c("#3A3C40"),
            zoom = c("#323438"), zoomSelect = c("#EDEDED"), onZoomSelect = c("#1E1F22"),
            keyFill = c("#2B2D31"),
        )

        val LIGHT = KeyboardTheme(
            background = c("#EEF0F3"), text = c("#1F2328"), dim = c("#6E7781"),
            accent = c("#2F6FDB"), onAccent = c("#FFFFFF"), keyPressed = c("#D0D4DA"),
            zoom = c("#FFFFFF"), zoomSelect = c("#2F6FDB"), onZoomSelect = c("#FFFFFF"),
            keyFill = c("#FFFFFF"), homeRow = c("#2F6FDB"),
        )

        // The palettes below follow each theme's published colours (draculatheme.com, gruvbox,
        // ethanschoonover.com/solarized, catppuccin.com Mocha, Tokyo Night, Atom One Dark).
        val DRACULA = KeyboardTheme(
            background = c("#282A36"), text = c("#F8F8F2"), dim = c("#8B93BD"),
            accent = c("#BD93F9"), onAccent = c("#282A36"), keyPressed = c("#44475A"),
            zoom = c("#44475A"), zoomSelect = c("#BD93F9"), onZoomSelect = c("#282A36"),
            keyFill = c("#343746"), homeRow = c("#FF79C6"),
        )

        val GRUVBOX = KeyboardTheme(
            background = c("#282828"), text = c("#EBDBB2"), dim = c("#A89984"),
            accent = c("#FABD2F"), onAccent = c("#282828"), keyPressed = c("#504945"),
            zoom = c("#3C3836"), zoomSelect = c("#FABD2F"), onZoomSelect = c("#282828"),
            keyFill = c("#3C3836"), homeRow = c("#B8BB26"),
        )

        val SOLARIZED_DARK = KeyboardTheme(
            background = c("#002B36"), text = c("#EEE8D5"), dim = c("#839496"),
            accent = c("#268BD2"), onAccent = c("#FDF6E3"), keyPressed = c("#0B4554"),
            zoom = c("#073642"), zoomSelect = c("#268BD2"), onZoomSelect = c("#FDF6E3"),
            keyFill = c("#073642"), homeRow = c("#B58900"),
        )

        val SOLARIZED_LIGHT = KeyboardTheme(
            background = c("#FDF6E3"), text = c("#073642"), dim = c("#657B83"),
            accent = c("#268BD2"), onAccent = c("#FDF6E3"), keyPressed = c("#E4DDC8"),
            zoom = c("#EEE8D5"), zoomSelect = c("#268BD2"), onZoomSelect = c("#FDF6E3"),
            keyFill = c("#EEE8D5"), homeRow = c("#CB4B16"),
        )

        val CATPPUCCIN = KeyboardTheme(
            background = c("#1E1E2E"), text = c("#CDD6F4"), dim = c("#7F849C"),
            accent = c("#CBA6F7"), onAccent = c("#1E1E2E"), keyPressed = c("#45475A"),
            zoom = c("#313244"), zoomSelect = c("#CBA6F7"), onZoomSelect = c("#1E1E2E"),
            keyFill = c("#313244"), homeRow = c("#F5C2E7"),
        )

        val TOKYO_NIGHT = KeyboardTheme(
            background = c("#1A1B26"), text = c("#C0CAF5"), dim = c("#737AA2"),
            accent = c("#7AA2F7"), onAccent = c("#1A1B26"), keyPressed = c("#33467C"),
            zoom = c("#24283B"), zoomSelect = c("#7AA2F7"), onZoomSelect = c("#1A1B26"),
            keyFill = c("#24283B"), homeRow = c("#BB9AF7"),
        )

        val ONE_DARK = KeyboardTheme(
            background = c("#282C34"), text = c("#DCDFE4"), dim = c("#7F848E"),
            accent = c("#61AFEF"), onAccent = c("#282C34"), keyPressed = c("#3E4451"),
            zoom = c("#3E4451"), zoomSelect = c("#61AFEF"), onZoomSelect = c("#282C34"),
            keyFill = c("#2F343F"), homeRow = c("#E5C07B"),
        )

        /**
         * The fixed themes of Appearance → Theme, by preference value (the `theme_values` array).
         * "chameleon", the default, isn't here: it takes each app's colour ([AppThemes]); nor is
         * "random", a [WADA] palette picked anew each time the keyboard opens.
         */
        val PRESETS: Map<String, KeyboardTheme> by lazy {
            mapOf(
                "dark" to DARK, "light" to LIGHT, "nord" to NORD_DARK, "nord_light" to NORD_LIGHT,
                "dracula" to DRACULA, "gruvbox" to GRUVBOX, "solarized_dark" to SOLARIZED_DARK,
                "solarized_light" to SOLARIZED_LIGHT, "catppuccin" to CATPPUCCIN,
                "tokyo_night" to TOKYO_NIGHT, "one_dark" to ONE_DARK,
            )
        }

        /**
         * A calm, dark palette built around one brand colour, so each app's keyboard is recognisably
         * its own without being loud: the background takes the brand's hue, muted and dark; letters are
         * a soft off-white; the accent and the home row are gentle pastels of the same hue.
         */
        fun fromColor(brand: Int): KeyboardTheme {
            val hsl = FloatArray(3)
            ColorUtils.colorToHSL(brand, hsl)
            val (h, s, l) = Triple(hsl[0], hsl[1], hsl[2])
            // Darker brands give darker keyboards, but every keyboard stays between 13% and 24% lightness.
            val bg = ColorUtils.HSLToColor(floatArrayOf(h, minOf(s * 0.42f, MAX_BACKGROUND_SATURATION), 0.13f + 0.11f * l))
            val text = ColorUtils.HSLToColor(floatArrayOf(h, 0.12f, 0.9f))
            val accent = ColorUtils.HSLToColor(floatArrayOf(h, 0.3f + 0.25f * s, 0.72f))
            val deep = ColorUtils.blendARGB(bg, Color.BLACK, 0.4f)
            return KeyboardTheme(
                background = bg, text = text, dim = ColorUtils.blendARGB(text, bg, 0.45f),
                accent = accent, onAccent = deep,
                keyPressed = ColorUtils.blendARGB(bg, Color.WHITE, 0.08f),
                zoom = ColorUtils.blendARGB(bg, Color.WHITE, 0.1f), zoomSelect = accent, onZoomSelect = deep,
                accentIcons = true,
            )
        }

        /** Keeps even the most saturated brand colours from tinting the keyboard too strongly. */
        private const val MAX_BACKGROUND_SATURATION = 0.38f

        /**
         * A dark keyboard from a three-colour combination, kept to three letter colours so it stays
         * calm: the [accent] (shift, zoom, icons, the top and bottom letter rows), the [homeRow] (the
         * middle letters and every number), and for the suggestions a light version of the
         * [background]'s own colour, turned round the colour wheel if it looks too like the other two.
         * The background is kept a dark, muted tint, easy on the eyes however bright the book's colour.
         * Letters off the rows (space, "," "." …) are an off-white with a trace of the background's hue.
         */
        fun combo(background: String, accent: String, homeRow: String): KeyboardTheme {
            val hsl = FloatArray(3)
            ColorUtils.colorToHSL(c(background), hsl)
            val bg = ColorUtils.HSLToColor(floatArrayOf(
                hsl[0], hsl[1].coerceAtMost(MAX_COMBO_SATURATION), hsl[2].coerceIn(0.11f, 0.15f),
            ))
            val text = ColorUtils.HSLToColor(floatArrayOf(hsl[0], 0.14f, 0.9f))
            val deep = ColorUtils.blendARGB(bg, Color.BLACK, 0.4f)
            val pill = ColorUtils.blendARGB(bg, text, 0.13f)
            val acc = readable(c(accent), pill)
            val home = readable(c(homeRow), pill)

            // A little quieter than the letters: the bar is glanced at, not read like the keys.
            val suggestion = readable(
                ColorUtils.blendARGB(distinct(ColorUtils.HSLToColor(floatArrayOf(hsl[0], 0.5f, 0.76f)), listOf(acc, home)), bg, 0.15f),
                pill,
            )
            return KeyboardTheme(
                background = bg, text = text, dim = ColorUtils.blendARGB(text, bg, 0.45f),
                accent = acc, onAccent = deep,
                keyPressed = ColorUtils.blendARGB(bg, Color.WHITE, 0.08f),
                zoom = ColorUtils.blendARGB(bg, Color.WHITE, 0.1f), zoomSelect = acc, onZoomSelect = deep,
                keyFill = pill, homeRow = home, accentIcons = true,
                topRow = acc, bottomRow = acc, suggestion = suggestion, numberRow = home,
            )
        }

        /** How muted a [combo] background is at most (HSL saturation), so none of them glows. */
        private const val MAX_COMBO_SATURATION = 0.22f
        /** Two [combo] colours closer than this (CIE Lab) would look alike side by side. */
        const val MIN_COLOR_DISTANCE = 20.0

        /** [color], turned round the colour wheel in steps until it is clearly apart from every [taken]. */
        private fun distinct(color: Int, taken: List<Int>): Int {
            val hsl = FloatArray(3)
            ColorUtils.colorToHSL(color, hsl)
            hsl[1] = hsl[1].coerceAtLeast(0.4f)
            hsl[2] = hsl[2].coerceIn(0.7f, 0.8f)
            var best = ColorUtils.HSLToColor(hsl)
            var bestGap = gap(best, taken)
            for (step in 1 until 18) {
                if (bestGap >= MIN_COLOR_DISTANCE) break
                val c = ColorUtils.HSLToColor(floatArrayOf((hsl[0] + 20f * step) % 360f, hsl[1], hsl[2]))
                val g = gap(c, taken)
                if (g > bestGap) { best = c; bestGap = g }
            }
            return best
        }

        /** How far [color] is from the nearest of [taken] (CIE Lab). */
        fun gap(color: Int, taken: List<Int>): Double {
            val a = DoubleArray(3).also { ColorUtils.colorToLAB(color, it) }
            val b = DoubleArray(3)
            return taken.minOf { ColorUtils.colorToLAB(it, b); ColorUtils.distanceEuclidean(a, b) }
        }

        /** [color], lightened until it reads on [on] (contrast 4.5). */
        private fun readable(color: Int, on: Int): Int {
            var c = color
            while (ColorUtils.calculateContrast(c, on) < 4.5) c = ColorUtils.blendARGB(c, Color.WHITE, 0.1f)
            return c
        }

        /**
         * The "Random" theme's palettes: dark keyboards after combinations in Sanzo Wada's
         * *A Dictionary of Color Combinations* (1933–34). Each names the book's colours it is drawn
         * from (background · accent · home row); the shades are tuned so the background stays dark
         * and the accent and home-row letters read clearly on it, rather than copied exactly.
         */
        val WADA: List<KeyboardTheme> by lazy {
            listOf(
                combo("#1C2B3A", "#E8A798", "#E6D47A"), // Prussian Blue · Hermosa Pink · Sulphur Yellow
                combo("#2E2420", "#A9C8D4", "#D9A777"), // Vandyke Brown · Light Glaucous Blue · Pinkish Cinnamon
                combo("#1F2E28", "#E8836E", "#EDE3A0"), // Dusky Green · Coral Red · Pale Lemon Yellow
                combo("#2A2233", "#C9C06B", "#B9A9D9"), // Dark Slate Purple · Olive Yellow · Lavender
                combo("#26271E", "#E89A7A", "#8CCBB5"), // Blackish Olive · Peach Red · Turquoise Green
                combo("#1E2344", "#F08A88", "#F2C57C"), // Indigo Blue · Grenadine Pink · Light Yellow Orange
                combo("#33201F", "#8FCFA5", "#E9CB8A"), // Maroon · Cobalt Green · Buff Yellow
                combo("#1A2633", "#E78A99", "#A9CDB4"), // Dark Tyrian Blue · Jasper Pink · Glaucous Green
                combo("#29281B", "#7FB3D6", "#EFA968"), // Dark Citrine · Cerulean Blue · Apricot Orange
                combo("#1F2A26", "#C79AD8", "#E3D08B"), // Deep Slate Olive · Rosolane Purple · Wax Yellow
                combo("#2C2219", "#8FCBD0", "#E79C93"), // Sepia · Calamine Blue · Rose Dorée
                combo("#2E1A28", "#EADB7A", "#86C7B3"), // Violet Carmine · Lemon Yellow · Venice Green
                combo("#1B2B2E", "#E5B266", "#D99AA2"), // Dark Greenish Glaucous · Orange Citrine · Old Rose
                combo("#2B2521", "#9ED2C0", "#D98FA6"), // Raw Umber · Light Porcelain Green · Hydrangea Red
                combo("#202036", "#D7C7A0", "#88B8E0"), // Dark Blue Violet · Pale Ochraceous · Cerulean Blue
                combo("#2D2A22", "#E07A5F", "#9DB89A"), // Olive Brown · Spinel Red · Dull Viridian Green
                combo("#14303A", "#F0B27A", "#E7A0A8"), // Peacock Blue · Orange Yellow · Corinthian Pink
                combo("#1B2840", "#E8C36A", "#9FC9A6"), // Dark Medici Blue · Naples Yellow · Tea Green
                combo("#3A1F1A", "#9EC3D1", "#E4C48C"), // Burnt Sienna · Pale King's Blue · Isabella Color
                combo("#381C22", "#B6D3A4", "#F0C9A0"), // Grenadine Red · Light Hellebore Green · Cinnamon Buff
                combo("#232D1F", "#E89A9A", "#C7B4E0"), // Andover Green · Eosine Pink · Light Mauve
                combo("#1A2236", "#EE9F7C", "#D8D49A"), // Deep Lyons Blue · Mars Orange · Chalcedony Yellow
                combo("#2F2428", "#8FC6C2", "#E8B76E"), // Dark Vinaceous · Nile Blue · Yellow Ochre
                combo("#1F2B33", "#D99AC0", "#C9D88C"), // Vandar Poel's Blue · Light Pinkish Lilac · Yellow Green
                combo("#24301F", "#F2C478", "#E39484"), // Cossack Green · Mustard Yellow · Coral Red
                combo("#33241C", "#A8C2E2", "#BFD7A8"), // Light Brown Drab · Olympic Blue · Pale Sea Green
                combo("#2A1C30", "#E9D27E", "#E59BA8"), // Dark Soft Violet · Lemon Chrome · Cameo Pink
                combo("#1D2D2A", "#EBA57A", "#B9B3E0"), // Benzol Green · Vinaceous Tawny · Grayish Lavender
                combo("#2E1E1E", "#C5B0E6", "#E9C46A"), // Etruscan Red · Lavender · Apricot Yellow
                combo("#1E2A3C", "#E5A9A0", "#B8D69C"), // Dark Greenish Blue · Orient Pink · Light Yellow Green
                combo("#2C2A1E", "#C5A8DC", "#88C4C9"), // Pale Raw Umber · Light Violet · Turquoise Blue
                combo("#341F26", "#E8C88E", "#9DCBB0"), // Pompeian Red · Buff · Cobalt Green
                combo("#182A2C", "#C8A6E4", "#F1A97C"), // Dark Slate Green · Lilac · Peach Red
                combo("#25233A", "#9FD1C2", "#EDB38A"), // Blue Violet · Venice Green · Apricot Buff
                combo("#2B2E22", "#D7A5D2", "#F0C77E"), // Dull Olive · Rosolane Pink · Orange Yellow
                combo("#36221B", "#8DB7D8", "#D9C27C"), // Mineral Red · Cerulean Blue · Olive Ochre
                combo("#1F2632", "#C6DE95", "#E7A39A"), // Neutral Slate · Pale Yellow Green · Hermosa Pink
                combo("#2D1D24", "#A7C9E8", "#EFCB92"), // Eugenia Red · Light Medici Blue · Cream Buff
                combo("#1A2E26", "#E8B088", "#D6A2C8"), // Krongberg's Green · Light Ochraceous · Pale Rose Purple
                combo("#2E2A26", "#9FC8B9", "#E79F87"), // Fawn · Glaucous Green · Light Coral Red
                combo("#202A1C", "#E1C985", "#AFC4E6"), // Lincoln Green · Light Buff · Pale Blue Violet
                combo("#301E2C", "#B4DBB0", "#EAA582"), // Violet Red · Light Green · Ochre Red
                combo("#1C2532", "#F0A1A6", "#E5D08E"), // Deep Indigo · Jasper Pink · Naples Yellow
                combo("#2F2619", "#E79AC0", "#8FCFCF"), // Raw Sienna · Hydrangea Pink · Calamine Blue
                combo("#1E3030", "#E7B4CF", "#EACB7C"), // Diamine Green · Light Pinkish Lilac · Light Yellow Orange
                combo("#2C2030", "#B7D7C4", "#E39B88"), // Dusky Purple · Pale Turquoise Green · Brick Pink
                combo("#2A281C", "#93BDE0", "#E7A5B4"), // Dark Olive · Pale Blue · Rose Pink
                combo("#3A2420", "#C1E0C6", "#E2BE88"), // Brick Red · Pale Glaucous Green · Isabella Buff
                combo("#2A1618", "#D8C9A3", "#93B9C9"), // Ox Blood Red · Pale Ochraceous Buff · Gray Blue
                combo("#2B1F1A", "#B9CFA0", "#E6A487"), // Bister · Light Celandine Green · Salmon Orange
                combo("#1E1A16", "#C9B2D8", "#D8C77C"), // Mummy Brown · Pale Lilac · Citron Yellow
                combo("#281C1C", "#8EC3B5", "#E2B2A4"), // Hay's Maroon · Light Turquoise Green · Vinaceous Pink
                combo("#31221E", "#E5B3C8", "#9FD0CC"), // Garnet Brown · Light Hydrangea Pink · Pale Turquoise Blue
                combo("#2A2524", "#E3A89A", "#9CC6D6"), // Taupe Brown · Begonia Rose · Light Cadet Blue
                combo("#241A12", "#D3C08A", "#A7C7B0"), // Seal Brown · Old Gold · Pale Dull Green
                combo("#2B2117", "#B4A6D6", "#E9B985"), // Burnt Umber · Light Bluish Violet · Light Ochre
                combo("#33231A", "#9FCAC5", "#E3C59E"), // Chestnut Brown · Pale Nile Blue · Fawn Buff
                combo("#2C1F25", "#B8D2B6", "#D9B7D6"), // Dark Vinaceous Brown · Pale Sage Green · Light Mallow Purple
                combo("#18211E", "#E3B57E", "#B9A7D3"), // Deep Slate Green · Light Orange Buff · Pale Violet
                combo("#16231B", "#E4A9AF", "#D8D290"), // Dark Ivy Green · Rose Doree Pink · Pale Olive Yellow
                combo("#1C2A1F", "#C9B4E2", "#E3B48E"), // Myrtle Green · Light Lavender Violet · Pale Apricot
                combo("#1A2724", "#9EC6E8", "#EBA6A0"), // Hunter Green · Light Cerulean · Light Peach Red
                combo("#152426", "#E5C98B", "#E19C9C"), // Teal Green · Straw Yellow · Light Jasper Red
                combo("#1D2223", "#D9A8C4", "#A9D0A9"), // Iron Gray · Mallow Pink · Light Bice Green
                combo("#1F2121", "#9BC3E0", "#E7C27B"), // Dark Gull Gray · Pale Methyl Blue · Antimony Yellow
                combo("#22201F", "#D7C2E6", "#C9D98E"), // Dark Mouse Gray · Pale Lavender · Light Sulphur Green
                combo("#1C1D2B", "#DDB48E", "#A5D0C0"), // Dark Slate Blue · Light Cinnamon · Pale Turquoise
                combo("#171C2C", "#E6A5B8", "#BFD6A2"), // Navy Blue · Light Rose · Pale Cress Green
                combo("#1A2130", "#D7D19B", "#D8A4A8"), // Dusky Blue · Chamois · Light Ashes of Roses
                combo("#1B2333", "#E5B08A", "#B4C8E6"), // Dark Delft Blue · Pale Orange · Light Phlox Blue
                combo("#182530", "#C5DCA8", "#E5ACC0"), // Antwerp Blue · Pale Chalcedony Green · Light Rosolane
                combo("#1D1B2E", "#E9C798", "#A9CBE0"), // Dark Indigo · Pale Buff Yellow · Light Columbia Blue
                combo("#211A2A", "#E8A6C4", "#E8CF86"), // Blackish Purple · Light Phlox Pink · Pale Chrome Yellow
                combo("#251B2C", "#D6CB8F", "#9FB7DD"), // Aconite Violet · Pale Citrine · Light Dull Blue
                combo("#1E1A22", "#E2A5A0", "#B9D3CB"), // Dull Violet Black · Old Pink · Pale Gull Gray Green
                combo("#2A1C2B", "#C7D7A6", "#E4BC8C"), // Cotinga Purple · Pale Fluorite Green · Warm Buff
                combo("#2B2222", "#A9C4D9", "#DCC7A4"), // Livid Brown · Pale Windsor Blue · Tilleul Buff
                combo("#1F201A", "#A8BEE6", "#E6B07C"), // Dark Olive Gray · Pale Hortense Blue · Light Apricot
                combo("#222419", "#E7AE95", "#B8BFE2"), // Deep Grayish Olive · Pale Salmon · Pale Lobelia Violet
                combo("#25241B", "#9CCBD6", "#E3C886"), // Blackish Olive Green · Pale Glaucous Blue · Primrose Yellow
                combo("#2C1A1D", "#A6D4D0", "#DFC2E3"), // Dark Indian Red · Pale Beryl Green · Pale Orchid
                combo("#2A1E16", "#E0A0B6", "#A9C8E8"), // Warm Sepia · Pink Mauve · Pale Sky Blue
                combo("#1E1812", "#B3D7A8", "#E7B3A0"), // Blackish Brown · Light Grass Green · Pale Vinaceous Fawn
                combo("#2E1F24", "#E9D59A", "#A5BFDC"), // Dark Maroon Purple · Pale Straw · Light Grayish Blue
                combo("#30251F", "#C2A9E0", "#A8D6B9"), // Dark Russet · Light Heliotrope · Pale Malachite Green
                combo("#1A221C", "#E7A9B0", "#ABCFE8"), // Blackish Green · Light Coral Pink · Light Glaucous Blue Gray
                combo("#18201F", "#E8C9A2", "#9DC5DE"), // Dark Bottle Green · Pale Cinnamon Pink · Light Bremen Blue
                combo("#1F2A2D", "#E6A07F", "#B5DCA8"), // Dark Slate Gray · Light Orange Rufous · Pale Fern Green
                combo("#20291E", "#A9B8E6", "#E9B4A5"), // Dark Grass Green · Light Phlox Violet · Pale Shrimp Pink
                combo("#1B2622", "#E8B9CF", "#CFE0A4"), // Dark Celadon Green · Pale Persian Lilac · Light Chartreuse
                combo("#141E2A", "#D5A6E0", "#E7A68E"), // Dark Prussian Blue · Light Rosy Violet · Light Salmon Buff
                combo("#1A1E30", "#E6B2A0", "#C2B9E6"), // Dark Cobalt Blue · Light Flesh · Pale Campanula Blue
                combo("#1D2329", "#ECC08A", "#D8A5B9"), // Dark Payne's Gray · Pale Orange Yellow · Light Laelia Pink
                combo("#1C2430", "#E8D59B", "#E4A4C8"), // Dark Marine Blue · Pale Straw Yellow · Light Orchid Pink
                combo("#241D33", "#E9A7A1", "#B5DCB8"), // Dark Hyssop Violet · Pale Coral Pink · Light Mint Green
                combo("#271B2D", "#E2B6A0", "#ADC9E6"), // Dark Dull Bluish Violet · Pale Ochraceous Salmon · Light Lavender Blue
                combo("#2A1F28", "#C9DD9C", "#E5A3B5"), // Dark Plum · Pale Green Yellow · Light Begonia Pink
                combo("#27262A", "#C3DA97", "#C9AEE3"), // Dark Neutral Gray · Light Yellowish Green · Pale Heliotrope
                combo("#26231C", "#D8B5E3", "#B6D8A8"), // Dark Grayish Brown · Pale Purple · Light Lettuce Green
                combo("#212519", "#ECC88B", "#C7B0E4"), // Dark Olive Green · Light Chamois · Pale Violet Gray
            )
        }

        /** A [WADA] palette chosen at random, never [previous] again (so each opening looks new). */
        fun randomCombo(previous: KeyboardTheme?, random: Random = Random.Default): KeyboardTheme {
            val choices = WADA.filter { it != previous }
            return choices[random.nextInt(choices.size)]
        }
    }
}
