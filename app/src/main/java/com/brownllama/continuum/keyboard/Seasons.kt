// What the seasons and the special days bring to the keyboard, and what shows this time it is open.
package com.brownllama.continuum.keyboard

import java.time.LocalDate
import kotlin.random.Random

/** The seasons; [key]: the value in the setting "Season". */
internal enum class Season(val key: String) {
    SPRING("spring"), SUMMER("summer"), AUTUMN("autumn"), WINTER("winter");

    companion object {
        /** The season saved as [key]; null for "auto" (by the date). */
        fun named(key: String?) = entries.firstOrNull { it.key == key }

        /** Months since December (north) or June (south of the equator): three to a season, winter first. */
        private fun months(date: LocalDate, south: Boolean) = (date.monthValue + if (south) 6 else 0) % 12

        /** The season on [date], a half year on in the [south]. */
        fun on(date: LocalDate, south: Boolean): Season = when (months(date, south) / 3) {
            0 -> WINTER
            1 -> SPRING
            2 -> SUMMER
            else -> AUTUMN
        }

        /** How far through its season [date] is: 0 on the first day, nearly 1 on the last. */
        fun progress(date: LocalDate, south: Boolean): Float =
            (months(date, south) % 3 + (date.dayOfMonth - 1f) / date.lengthOfMonth()) / 3f
    }
}

/** Everything that can show, each with a switch of its own ([pref]); [season] is null for the special days'. */
internal enum class Effect(val key: String, val season: Season? = null) {
    SNOWFALL("snowfall", Season.WINTER), SNOW_SETTLES("snow_settles", Season.WINTER), SNOW_KEYS("snow_keys", Season.WINTER),
    FOOTPRINTS("footprints", Season.WINTER), WINTER_FRIENDS("winter_friends", Season.WINTER),
    NORTHERN_LIGHTS("northern_lights", Season.WINTER),
    BLOSSOM("blossom", Season.SPRING), SPROUTS("sprouts", Season.SPRING), BUTTERFLY("butterfly", Season.SPRING),
    LAMB("lamb", Season.SPRING),
    DANDELIONS("dandelions", Season.SUMMER), BEE("bee", Season.SUMMER), SHOWER("shower", Season.SUMMER),
    SUNGLASSES("sunglasses", Season.SUMMER),
    AUTUMN_TREE("autumn_tree", Season.AUTUMN), GUSTS("gusts", Season.AUTUMN), LEAF_PILE("leaf_pile", Season.AUTUMN),
    MUSHROOMS("mushrooms", Season.AUTUMN),
    CHRISTMAS("christmas"), NEW_YEAR("new_year"), HALLOWEEN("halloween"), EASTER("easter"),
    JAMARA("jamara"), FULPATI("fulpati"), ASHTAMI("ashtami"), NAVAMI("navami"), DASHAMI("dashami"), KOJAGRAT("kojagrat"),
    KITES("kites"), SWING("swing"),
    KAAG("kaag"), KUKUR("kukur"), LAXMI("laxmi"), GAI("gai"), BHAI_TIKA("bhai_tika"), DIYAS("diyas");

    /** Where its switch is saved. */
    val pref get() = "season_$key"

    companion object {
        /** The effect with [key], or null. */
        fun named(key: String?) = entries.firstOrNull { it.key == key }
    }
}

/** Setting "How often": the [chance] that anything shows when the keyboard opens. */
internal enum class SeasonFrequency(val key: String, val chance: Float) {
    OFTEN("often", 0.5f), SOMETIMES("sometimes", 0.25f), RARELY("rarely", 0.1f);

    companion object {
        /** The frequency saved as [key] ("sometimes" if unknown). */
        fun named(key: String?) = entries.firstOrNull { it.key == key } ?: SOMETIMES
    }
}

/** What shows while the keyboard is open this time: the [effects], in a [season] that is [progress] of the way through. */
internal class Show(val effects: Set<Effect>, val season: Season, val progress: Float, val jamaraDay: Int = 0) {
    /** Whether [e] is part of it. */
    operator fun contains(e: Effect) = e in effects
}

/** The settings of the seasons' page. */
internal class SeasonSettings(
    val on: Boolean = false,
    /** The season picked, or null to go by the date. */
    val season: Season? = null,
    val south: Boolean = false,
    val frequency: SeasonFrequency = SeasonFrequency.SOMETIMES,
    /** The effects switched on. */
    val effects: Set<Effect> = Effect.entries.toSet(),
    /** "Try one now": shown the next time the keyboard opens, whatever the date and the other settings. */
    val trying: Effect? = null,
) {
    /** What shows when the keyboard opens on [date]; null (most times) for nothing. */
    fun pick(date: LocalDate, random: Random): Show? {
        trying?.let { return tryOut(it, date) }
        if (!on) return null
        val chosen = LinkedHashSet<Effect>()
        // The special day and the season each have their own chance.
        val days = Festivals.on(date).filter { it in effects }
        if (days.isNotEmpty() && random.nextFloat() < frequency.chance) chosen += days
        val now = season ?: Season.on(date, south)
        val own = effects.filter { it.season == now }
        if (own.isNotEmpty() && random.nextFloat() < frequency.chance) {
            // A different handful each time; a summer shower only now and then.
            val some = own.filter { random.nextFloat() < if (it == Effect.SHOWER) SHOWER_SHARE else SHARE }
                .ifEmpty { listOf(own.random(random)) }
            // On a festival the season keeps to the tree and the grass (snow may fall on it), so the day's own show stands out.
            chosen += if (chosen.isEmpty() || now == Season.WINTER) some else some.filter { it in STILL }
        }
        // Footprints need snow to be left in.
        if (Effect.FOOTPRINTS in chosen && Effect.SNOW_SETTLES in effects) chosen += Effect.SNOW_SETTLES
        if (chosen.isEmpty()) return null
        return Show(chosen, now, if (season == null) Season.progress(date, south) else MIDDLE, Festivals.jamaraDay(date))
    }

    /** [effect] on its own, with what it needs to be seen. */
    private fun tryOut(effect: Effect, date: LocalDate): Show {
        val with = when (effect) {
            Effect.FOOTPRINTS -> setOf(effect, Effect.SNOW_SETTLES)
            Effect.GUSTS -> setOf(effect, Effect.AUTUMN_TREE)
            else -> setOf(effect)
        }
        return Show(with, effect.season ?: season ?: Season.on(date, south), MIDDLE, JAMARA_TRY)
    }

    private companion object {
        /** The chance of each of the season's effects when the season shows. */
        const val SHARE = 0.7f
        const val SHOWER_SHARE = 0.25f
        /** How far along a picked season is. */
        const val MIDDLE = 0.5f
        /** The barley's day when tried out. */
        const val JAMARA_TRY = 8
        val STILL = setOf(Effect.BLOSSOM, Effect.AUTUMN_TREE, Effect.MUSHROOMS)
    }
}
