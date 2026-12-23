// The special days: Dashain and Tihar day by day, and Christmas, New Year, Halloween and Easter.
package com.brownllama.continuum.keyboard

import java.time.LocalDate

/** Which special days a date is, as the effects that belong to them. */
internal object Festivals {
    /** The columns of [NEPALI]. */
    private const val GHATASTHAPANA = 0
    private const val FULPATI = 1
    private const val ASHTAMI = 2
    private const val NAVAMI = 3
    private const val DASHAMI = 4
    private const val KOJAGRAT = 5
    private const val KAAG = 6
    private const val KUKUR = 7
    private const val LAXMI = 8
    private const val GORU = 9
    private const val BHAI = 10

    /**
     * Dashain's and Tihar's days by year, as month and day (1011: 11 October), in the order above. They follow the moon:
     * worked out from the lunar day at sunrise in Kathmandu (Laxmi Puja and Kojagrat Purnima: at dusk), which gives the
     * published days of 2026 and 2027. Nepal's calendar committee has the last word, and may be a day off in a later year.
     */
    private val NEPALI = mapOf(
        2026 to intArrayOf(1011, 1018, 1019, 1020, 1021, 1025, 1107, 1108, 1108, 1110, 1111),
        2027 to intArrayOf(930, 1006, 1007, 1009, 1010, 1015, 1027, 1028, 1029, 1030, 1031),
        2028 to intArrayOf(919, 925, 926, 927, 928, 1003, 1016, 1017, 1017, 1018, 1019),
        2029 to intArrayOf(1008, 1013, 1014, 1015, 1016, 1021, 1104, 1105, 1105, 1107, 1107),
        2030 to intArrayOf(928, 1003, 1004, 1005, 1006, 1010, 1025, 1025, 1026, 1027, 1028),
        2031 to intArrayOf(1017, 1022, 1023, 1024, 1025, 1029, 1112, 1113, 1114, 1115, 1116),
        2032 to intArrayOf(1005, 1011, 1012, 1013, 1014, 1018, 1101, 1102, 1102, 1104, 1105),
        2033 to intArrayOf(924, 1001, 1002, 1003, 1004, 1008, 1021, 1022, 1022, 1024, 1025),
        2034 to intArrayOf(1013, 1019, 1020, 1022, 1023, 1027, 1108, 1109, 1110, 1112, 1113),
        2035 to intArrayOf(1002, 1008, 1009, 1010, 1012, 1016, 1029, 1030, 1030, 1101, 1102),
        2036 to intArrayOf(920, 926, 927, 928, 929, 1004, 1017, 1018, 1019, 1020, 1021),
        2037 to intArrayOf(1009, 1015, 1016, 1017, 1018, 1023, 1105, 1106, 1107, 1108, 1109),
        2038 to intArrayOf(929, 1004, 1005, 1006, 1007, 1012, 1026, 1027, 1027, 1028, 1029),
        2039 to intArrayOf(1018, 1024, 1024, 1025, 1026, 1031, 1114, 1115, 1115, 1117, 1117),
        2040 to intArrayOf(1007, 1012, 1013, 1014, 1015, 1019, 1102, 1103, 1104, 1105, 1106),
        2041 to intArrayOf(926, 1002, 1003, 1004, 1005, 1009, 1022, 1023, 1024, 1026, 1027),
        2042 to intArrayOf(1015, 1021, 1022, 1023, 1024, 1028, 1110, 1111, 1112, 1113, 1114),
        2043 to intArrayOf(1004, 1010, 1011, 1012, 1013, 1018, 1030, 1031, 1101, 1102, 1103),
        2044 to intArrayOf(922, 928, 929, 930, 1001, 1006, 1019, 1019, 1020, 1021, 1022),
        2045 to intArrayOf(1011, 1017, 1018, 1019, 1020, 1025, 1107, 1107, 1108, 1109, 1110),
        2046 to intArrayOf(930, 1006, 1007, 1008, 1009, 1014, 1027, 1028, 1029, 1030, 1031),
        2047 to intArrayOf(920, 925, 926, 927, 928, 1003, 1017, 1018, 1018, 1019, 1020),
        2048 to intArrayOf(1008, 1014, 1014, 1015, 1016, 1021, 1104, 1105, 1105, 1107, 1107),
        2049 to intArrayOf(928, 1003, 1004, 1005, 1006, 1010, 1024, 1025, 1026, 1027, 1028),
        2050 to intArrayOf(1016, 1023, 1023, 1024, 1025, 1029, 1112, 1113, 1114, 1115, 1116),
    )

    /** Day [column] of the Nepali festivals in [year], or null outside the table. */
    private fun nepali(year: Int, column: Int): LocalDate? =
        NEPALI[year]?.get(column)?.let { LocalDate.of(year, it / 100, it % 100) }

    /** Easter Sunday of [year] (the Gregorian computus). */
    internal fun easter(year: Int): LocalDate {
        val a = year % 19
        val b = year / 100
        val c = year % 100
        val h = (19 * a + b - b / 4 - (b - (b + 8) / 25 + 1) / 3 + 15) % 30
        val l = (32 + 2 * (b % 4) + 2 * (c / 4) - h - c % 4) % 7
        val m = (a + 11 * h + 22 * l) / 451
        val n = h + l - 7 * m + 114
        return LocalDate.of(year, n / 31, n % 31 + 1)
    }

    /** How far along Dashain's barley sprouts are on [date]: 1 on the day they are sown, up to 10; 0 on any other day. */
    fun jamaraDay(date: LocalDate): Int {
        val sown = nepali(date.year, GHATASTHAPANA) ?: return 0
        val picked = nepali(date.year, DASHAMI) ?: return 0
        return if (date < sown || date >= picked) 0 else (date.toEpochDay() - sown.toEpochDay()).toInt().coerceAtMost(9) + 1
    }

    /** The effects of the special days that [date] is. */
    fun on(date: LocalDate): Set<Effect> {
        val y = date.year
        val found = LinkedHashSet<Effect>()
        // Whether [date] is within [from]..[to].
        fun within(from: LocalDate?, to: LocalDate?) = from != null && to != null && date >= from && date <= to
        // Whether [date] is day [column] of the Nepali festivals.
        fun isDay(column: Int) = date == nepali(y, column)

        if (within(LocalDate.of(y, 12, 20), LocalDate.of(y, 12, 27))) found += Effect.CHRISTMAS
        if (date.monthValue == 12 && date.dayOfMonth == 31 || date.dayOfYear == 1) found += Effect.NEW_YEAR
        if (within(LocalDate.of(y, 10, 29), LocalDate.of(y, 10, 31))) found += Effect.HALLOWEEN
        val easter = easter(y)
        if (within(easter.minusDays(2), easter.plusDays(1))) found += Effect.EASTER

        // Dashain: from the sowing of the barley to the full moon, with kites and swings all through.
        if (within(nepali(y, GHATASTHAPANA), nepali(y, KOJAGRAT))) found += listOf(Effect.KITES, Effect.SWING)
        if (jamaraDay(date) > 0) found += Effect.JAMARA
        if (isDay(FULPATI)) found += Effect.FULPATI
        if (isDay(ASHTAMI)) found += Effect.ASHTAMI
        if (isDay(NAVAMI)) found += Effect.NAVAMI
        // Tika is given from Vijaya Dashami until the full moon.
        if (within(nepali(y, DASHAMI), nepali(y, KOJAGRAT))) found += Effect.DASHAMI
        if (isDay(KOJAGRAT)) found += Effect.KOJAGRAT

        // Tihar: the crows' day, the dogs' day, Laxmi Puja, the cows' and oxen's days, Bhai Tika.
        if (within(nepali(y, KAAG), nepali(y, BHAI))) found += Effect.DIYAS
        if (isDay(KAAG)) found += Effect.KAAG
        if (isDay(KUKUR)) found += Effect.KUKUR
        if (isDay(LAXMI)) found += Effect.LAXMI
        if (within(nepali(y, LAXMI)?.plusDays(1), nepali(y, GORU))) found += Effect.GAI
        if (isDay(BHAI)) found += Effect.BHAI_TIKA
        return found
    }
}
