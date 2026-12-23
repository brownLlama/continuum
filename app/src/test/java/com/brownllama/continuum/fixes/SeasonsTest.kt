package com.brownllama.continuum.fixes

import com.brownllama.continuum.keyboard.Effect
import com.brownllama.continuum.keyboard.Festivals
import com.brownllama.continuum.keyboard.Season
import com.brownllama.continuum.keyboard.SeasonFrequency
import com.brownllama.continuum.keyboard.SeasonSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import kotlin.random.Random

/** The seasons and special days: which day is which, how often anything shows, and the switches. */
class SeasonsTest {
    private fun day(y: Int, m: Int, d: Int) = LocalDate.of(y, m, d)
    /** The days of [year] that [e] belongs to. */
    private fun days(year: Int, e: Effect) =
        generateSequence(day(year, 1, 1)) { it.plusDays(1) }.takeWhile { it.year == year }.filter { e in Festivals.on(it) }.toList()

    @Test fun `the season follows the date, half a year apart in the south`() {
        assertEquals(Season.WINTER, Season.on(day(2026, 12, 1), south = false))
        assertEquals(Season.WINTER, Season.on(day(2027, 2, 28), south = false))
        assertEquals(Season.SPRING, Season.on(day(2027, 3, 1), south = false))
        assertEquals(Season.SUMMER, Season.on(day(2027, 8, 31), south = false))
        assertEquals(Season.AUTUMN, Season.on(day(2027, 9, 1), south = false))
        assertEquals(Season.SUMMER, Season.on(day(2026, 12, 23), south = true))
        assertEquals(Season.WINTER, Season.on(day(2026, 7, 1), south = true))
        for (south in listOf(false, true)) {
            var before = -1f
            for (d in 0L until 91L) {
                val at = Season.progress((if (south) day(2027, 3, 1) else day(2026, 9, 1)).plusDays(d), south)
                assertTrue("$d: $at", at in 0f..1f && at > before)
                before = at
            }
        }
    }

    @Test fun `Dashain and Tihar 2026 fall on their days`() {
        assertEquals(listOf(day(2026, 10, 18)), days(2026, Effect.FULPATI))
        assertEquals(listOf(day(2026, 10, 19)), days(2026, Effect.ASHTAMI))
        assertEquals(listOf(day(2026, 10, 20)), days(2026, Effect.NAVAMI))
        // Tika from Vijaya Dashami to the full moon.
        assertEquals((21..25).map { day(2026, 10, it) }, days(2026, Effect.DASHAMI))
        assertEquals(listOf(day(2026, 10, 25)), days(2026, Effect.KOJAGRAT))
        assertEquals((11..25).map { day(2026, 10, it) }, days(2026, Effect.KITES))
        assertEquals(days(2026, Effect.KITES), days(2026, Effect.SWING))
        assertEquals(listOf(day(2026, 11, 7)), days(2026, Effect.KAAG))
        assertEquals(listOf(day(2026, 11, 8)), days(2026, Effect.KUKUR))
        assertEquals(listOf(day(2026, 11, 8)), days(2026, Effect.LAXMI))
        assertEquals(listOf(day(2026, 11, 9), day(2026, 11, 10)), days(2026, Effect.GAI))
        assertEquals(listOf(day(2026, 11, 11)), days(2026, Effect.BHAI_TIKA))
        assertEquals((7..11).map { day(2026, 11, it) }, days(2026, Effect.DIYAS))
    }

    @Test fun `the barley grows from Ghatasthapana until it is picked`() {
        assertEquals(0, Festivals.jamaraDay(day(2026, 10, 10)))
        assertEquals((1..10).toList(), (11..20).map { Festivals.jamaraDay(day(2026, 10, it)) })
        assertEquals(0, Festivals.jamaraDay(day(2026, 10, 21)))
        assertEquals((11..20).map { day(2026, 10, it) }, days(2026, Effect.JAMARA))
    }

    @Test fun `every year of the table has all the days, in order and as far apart as the moon puts them`() {
        for (y in 2026..2050) {
            fun first(e: Effect) = days(y, e).also { assertTrue("$y: no $e", it.isNotEmpty()) }.first()
            val order = listOf(Effect.JAMARA, Effect.FULPATI, Effect.ASHTAMI, Effect.NAVAMI, Effect.DASHAMI, Effect.KOJAGRAT, Effect.KAAG, Effect.KUKUR, Effect.LAXMI, Effect.GAI, Effect.BHAI_TIKA)
            for ((a, b) in order.zipWithNext()) assertTrue("$y: $a after $b", !first(a).isAfter(first(b)))
            fun apart(a: Effect, b: Effect) = first(b).toEpochDay() - first(a).toEpochDay()
            assertTrue("$y", apart(Effect.JAMARA, Effect.DASHAMI) in 8..11)
            assertTrue("$y", apart(Effect.DASHAMI, Effect.KOJAGRAT) in 3..6)
            assertTrue("$y", apart(Effect.KOJAGRAT, Effect.LAXMI) in 13..16)
            assertTrue("$y", apart(Effect.LAXMI, Effect.BHAI_TIKA) in 2..3)
            assertTrue("$y: ${first(Effect.JAMARA)}", first(Effect.JAMARA) in day(y, 9, 15)..day(y, 10, 20))
        }
        // Outside it there are only the days that need no moon.
        assertEquals(emptyList<LocalDate>(), days(2051, Effect.LAXMI))
        assertEquals(8, days(2051, Effect.CHRISTMAS).size)
    }

    @Test fun `the other special days`() {
        assertEquals(listOf(day(2026, 4, 5), day(2027, 3, 28), day(2028, 4, 16), day(2038, 4, 25)), listOf(2026, 2027, 2028, 2038).map(Festivals::easter))
        assertEquals((26..29).map { day(2027, 3, it) }, days(2027, Effect.EASTER))
        assertEquals((20..27).map { day(2026, 12, it) }, days(2026, Effect.CHRISTMAS))
        assertEquals(listOf(day(2026, 1, 1), day(2026, 12, 31)), days(2026, Effect.NEW_YEAR))
        assertEquals((29..31).map { day(2026, 10, it) }, days(2026, Effect.HALLOWEEN))
        assertEquals(emptySet<Effect>(), Festivals.on(day(2026, 7, 14)))
    }

    @Test fun `most times nothing shows, on a special day too`() {
        for (f in SeasonFrequency.entries) {
            val settings = SeasonSettings(on = true, frequency = f)
            val dice = Random(7)
            val n = 20_000
            val ordinary = (1..n).count { settings.pick(day(2026, 7, 14), dice) != null } / n.toFloat()
            assertEquals("${f.key}: an ordinary day", f.chance, ordinary, 0.02f)
            val laxmi = (1..n).count { settings.pick(day(2026, 11, 8), dice)?.contains(Effect.LAXMI) == true } / n.toFloat()
            assertEquals("${f.key}: Laxmi Puja", f.chance, laxmi, 0.02f)
        }
        assertTrue(SeasonSettings().frequency.chance < 0.5f)
    }

    @Test fun `every effect shows at some time, only in its own season or on its own days`() {
        val settings = SeasonSettings(on = true, frequency = SeasonFrequency.OFTEN)
        val dice = Random(3)
        val seen = HashSet<Effect>()
        for (d in 0L until 365L) repeat(12) {
            val date = day(2026, 1, 1).plusDays(d)
            val show = settings.pick(date, dice) ?: return@repeat
            seen += show.effects
            for (e in show.effects) {
                if (e.season != null) assertEquals("$e on $date", Season.on(date, false), e.season) else assertTrue("$e on $date", e in Festivals.on(date))
            }
        }
        assertEquals(Effect.entries.toSet(), seen)
    }

    @Test fun `an effect that is switched off never shows`() {
        for (off in Effect.entries) {
            val settings = SeasonSettings(on = true, frequency = SeasonFrequency.OFTEN, effects = Effect.entries.toSet() - off)
            val dice = Random(off.ordinal)
            val dates = if (off.season == null) days(2026, off) else (0L until 12L).map { day(2026, 1, 15).plusMonths(it) }
            for (date in dates) repeat(60) { assertFalse("$off on $date", settings.pick(date, dice)?.contains(off) == true) }
        }
        val dice = Random(1)
        repeat(300) {
            assertNull(SeasonSettings(on = true, frequency = SeasonFrequency.OFTEN, effects = emptySet()).pick(day(2026, 11, 8), dice))
            assertNull(SeasonSettings(on = false, frequency = SeasonFrequency.OFTEN).pick(day(2026, 11, 8), dice))
        }
    }

    @Test fun `a season picked by hand shows whatever the date`() {
        val settings = SeasonSettings(on = true, season = Season.WINTER, frequency = SeasonFrequency.OFTEN)
        val dice = Random(5)
        val shows = (1..100).mapNotNull { settings.pick(day(2026, 7, 14), dice) }
        assertTrue(shows.isNotEmpty())
        for (s in shows) assertTrue("${s.effects}", s.effects.all { it.season == Season.WINTER })
    }

    @Test fun `trying one out shows it at once, whatever the date and the switches`() {
        for (e in Effect.entries) {
            val show = SeasonSettings(on = false, effects = emptySet(), trying = e).pick(day(2026, 7, 14), Random(1))
            assertNotNull(e.key, show)
            assertTrue(e.key, e in show!!)
        }
    }

    @Test fun `the settings page has a switch for every effect, on at first`() {
        val page = File("src/main/res/xml/prefs_seasons.xml").readText()
        val strings = File("src/main/res/values/strings.xml").readText()
        val switches = Regex("<SwitchPreferenceCompat(.*?)/>", RegexOption.DOT_MATCHES_ALL).findAll(page).map { it.groupValues[1] }.toList()
        for (e in Effect.entries) {
            val own = switches.filter { "app:key=\"${e.pref}\"" in it }
            assertEquals(e.pref, 1, own.size)
            assertTrue(e.pref, "app:defaultValue=\"true\"" in own[0] && "@string/${e.pref}\"" in own[0] && "@string/${e.pref}_summary\"" in own[0])
            assertTrue(e.pref, "name=\"${e.pref}\"" in strings && "name=\"${e.pref}_summary\"" in strings)
        }
        // Those, the main switch and the southern hemisphere's.
        assertEquals(Effect.entries.size + 2, switches.size)
        fun values(name: String) = Regex("<string-array name=\"$name\"[^>]*>(.*?)</string-array>", RegexOption.DOT_MATCHES_ALL).find(strings)!!.groupValues[1]
            .let { Regex("<item>(.*?)</item>").findAll(it).map { m -> m.groupValues[1] }.toList() }
        assertEquals(SeasonFrequency.entries.map { it.key }, values("season_frequency_values"))
        assertEquals(setOf("auto") + Season.entries.map { it.key }, values("season_values").toSet())
        assertEquals(values("season_values").size, values("season_names").size)
    }
}
