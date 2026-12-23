package com.brownllama.continuum.fixes

import android.graphics.Canvas
import android.text.InputType
import androidx.preference.PreferenceManager
import com.brownllama.continuum.Prefs
import com.brownllama.continuum.keyboard.Animal
import com.brownllama.continuum.keyboard.Cars
import com.brownllama.continuum.keyboard.Effect
import com.brownllama.continuum.keyboard.Extras
import com.brownllama.continuum.keyboard.Outfit
import com.brownllama.continuum.keyboard.Pose
import com.brownllama.continuum.keyboard.Scenery
import com.brownllama.continuum.keyboard.Species
import com.brownllama.continuum.keyboard.Wind
import com.brownllama.continuum.keyboard.drawSeasonBack
import com.brownllama.continuum.keyboard.drawSeasonFront
import com.brownllama.continuum.keyboard.guests
import com.brownllama.continuum.keyboard.seasonVisitor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import java.time.LocalDate
import kotlin.random.Random

/** The seasons and special days on the real keyboard. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h800dp-xxhdpi")
class SeasonShowTest {
    private val looper get() = shadowOf(android.os.Looper.getMainLooper())

    /** A keyboard on a real screen: nothing of the season shows where it can't be seen. */
    private fun keyboard(vararg prefs: Pair<String, Any>): Keyboard {
        val k = Keyboard(mapOf<String, Any>(Prefs.BOTTOM_SPACE to 25, Prefs.MODE to "full", Prefs.LAYOUT to "qwerty") + prefs)
        k.waitReady(); k.focus()
        val screen = org.robolectric.Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        screen.setContentView(k.view)
        k.idle(); k.layoutView()
        assertTrue(k.view.isShown)
        return k
    }

    private fun prefs(k: Keyboard) = PreferenceManager.getDefaultSharedPreferences(k.context)

    /** The keyboard closes and opens again. */
    private fun reopen(k: Keyboard) {
        k.view.keyboardHidden()
        k.view.keyboardShown()
    }

    /** Opens it with [e] to try out. */
    private fun trying(e: Effect, vararg prefs: Pair<String, Any>): Keyboard = keyboard(Prefs.SEASONS to false, *prefs).also { tryOut(it, e) }

    /** Opens [k] again with [e] to try out. */
    private fun tryOut(k: Keyboard, e: Effect) {
        prefs(k).edit().putString(Prefs.SEASON_TRY, e.key).commit()
        k.idle()
        reopen(k)
        assertTrue("$e shows", k.view.scenery.has(e))
    }

    /** [ms] go by, the scenery drawn all the while; what its two layers last asked for. */
    private fun pass(k: Keyboard, ms: Long): Pair<Long, Long> {
        var last = 0L to 0L
        repeat((ms / 40).toInt()) {
            looper.idleFor(Duration.ofMillis(40))
            // A canvas a frame: a test canvas keeps all that is drawn on it.
            last = k.view.drawSeasonBack(Canvas()) to k.view.drawSeasonFront(Canvas())
        }
        return last
    }

    @Test fun `it is decided once for each opening, and most times nothing shows`() {
        val k = keyboard()
        k.view.seasonDate = { LocalDate.of(2026, 11, 8) }
        k.view.seasonRandom = Random(11)
        var shown = 0
        repeat(400) {
            reopen(k)
            val show = k.view.scenery.show
            if (show != null) shown++
            // Told again that it is open (Android does): the same show, or still none.
            k.view.keyboardShown()
            assertTrue(k.view.scenery.show === show)
        }
        assertTrue("$shown of 400", shown in 120..230)
        k.view.keyboardHidden()
        assertNull(k.view.scenery.show)
    }

    @Test fun `switched off, nothing shows, and what shows is gone at once`() {
        val k = keyboard(Prefs.SEASONS to false)
        repeat(50) { reopen(k); assertNull(k.view.scenery.show) }
        prefs(k).edit().putBoolean(Prefs.SEASONS, true).putString(Prefs.SEASON, "winter").putString(Prefs.SEASON_FREQUENCY, "often").commit()
        k.idle()
        k.view.seasonDate = { LocalDate.of(2026, 7, 14) }
        while (!k.view.scenery.has(Effect.SNOWFALL)) reopen(k)
        prefs(k).edit().putBoolean(Effect.SNOWFALL.pref, false).commit()
        k.idle()
        assertNull(k.view.scenery.show)
        repeat(60) { reopen(k); assertFalse(k.view.scenery.has(Effect.SNOWFALL)) }
    }

    @Test fun `one tried out shows once`() {
        val k = trying(Effect.KITES)
        assertNull(prefs(k).getString(Prefs.SEASON_TRY, null))
        k.idle()
        // Its settings were read again meanwhile; it stays till the keyboard closes.
        assertTrue(k.view.scenery.has(Effect.KITES))
        repeat(20) { reopen(k); assertNull(k.view.scenery.show) }
    }

    @Test fun `not over a password`() {
        val password = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        val k = trying(Effect.SNOWFALL)
        // The keyboard stays open from one field to the next.
        k.focus(k.info(password))
        assertNull(k.view.scenery.show)
        prefs(k).edit().putString(Prefs.SEASON_TRY, "snowfall").commit()
        k.idle()
        reopen(k)
        assertNull(k.view.scenery.show)
        k.focus()
        reopen(k)
        assertTrue(k.view.scenery.has(Effect.SNOWFALL))
    }

    @Test fun `not in battery saver`() {
        val k = trying(Effect.SNOWFALL)
        val power = k.context.getSystemService(android.os.PowerManager::class.java)
        fun saver(on: Boolean) {
            shadowOf(power).setIsPowerSaveMode(on)
            k.context.sendBroadcast(android.content.Intent(android.os.PowerManager.ACTION_POWER_SAVE_MODE_CHANGED))
            k.idle()
        }
        saver(true)
        assertNull(k.view.scenery.show)
        prefs(k).edit().putString(Prefs.SEASON_TRY, "snowfall").commit()
        k.idle()
        reopen(k)
        assertNull(k.view.scenery.show)
        saver(false)
        reopen(k)
        assertTrue(k.view.scenery.has(Effect.SNOWFALL))
    }

    @Test fun `every effect comes to rest after the last touch, and goes on with the next`() {
        val k = keyboard(Prefs.SEASONS to false)
        for (e in Effect.entries) {
            tryOut(k, e)
            pass(k, 2_000)
            // What is in the air lands first (at most half a minute).
            val rested = pass(k, Wind.REST_AFTER_MS + 32_000)
            assertEquals("$e", Scenery.REST to Scenery.REST, rested)
            val clock = k.view.scenery.clock
            pass(k, 5_000)
            assertEquals("$e stands still", clock, k.view.scenery.clock)
            k.tap(500f, k.view.height * 0.5f)
            pass(k, 400)
            assertTrue("$e goes on", k.view.scenery.clock > clock)
        }
    }

    @Test fun `falling snow does not redraw what is in front of the letters`() {
        val k = trying(Effect.SNOWFALL)
        val (back, front) = pass(k, 1_000)
        assertTrue("$back", back in 1..Scenery.FRAME_MS)
        assertEquals(Scenery.REST, front)
        assertTrue(k.view.scenery.airborne > 10)
    }

    @Test fun `typing is as ever while something shows`() {
        val k = keyboard(Prefs.SEASONS to false)
        val plain = keysTap(k, "hello")
        for (e in listOf(Effect.SNOW_KEYS, Effect.SPROUTS, Effect.ASHTAMI, Effect.SWING, Effect.HALLOWEEN)) {
            k.focus()
            tryOut(k, e)
            pass(k, 1_000)
            assertEquals("$e", plain, keysTap(k, "hello"))
        }
        assertEquals("hello", plain)
    }

    /** Taps [word] on the keys with a finger; what is in the field then. */
    private fun keysTap(k: Keyboard, word: String): String {
        for (ch in word) {
            val key = k.view.keys.first { it.label == ch.toString() || it.label == ch.uppercase() }
            k.tap(key.face.centerX() + k.view.kbLeft, k.view.overlayH + k.view.gifHeaderH + key.face.centerY())
        }
        return k.text.lowercase()
    }

    @Test fun `a tap shakes the snow off a letter`() {
        val k = trying(Effect.SNOW_KEYS)
        pass(k, 13_000)
        val snowy = ('a'..'z').filter { k.view.scenery.capLevel(it - 'a') == 2 }
        assertTrue("$snowy", snowy.size in 4..24)
        val before = k.view.scenery.airborne
        keysTap(k, snowy.first().toString())
        assertEquals(0, k.view.scenery.capLevel(snowy.first() - 'a'))
        assertEquals(2, k.view.scenery.capLevel(snowy.last() - 'a'))
        assertTrue(k.view.scenery.airborne > before)
    }

    @Test fun `a swipe sends the seeds flying and still does what it does`() {
        val k = trying(Effect.DANDELIONS)
        val before = k.view.scenery.airborne
        k.edit.setText("one two"); k.edit.setSelection(7)
        k.swipe(-300f, 0f)
        assertTrue(k.view.scenery.airborne >= before + 9)
        assertNotEquals("one two", k.text)
    }

    @Test fun `to try a day of the animals out, one comes though they are switched off`() {
        val k = trying(Effect.GAI, Prefs.ANIMALS to false)
        assertEquals("cow", k.view.seasonVisitor()!!.key)
        assertEquals(Species.ALL, k.view.guests)
        reopen(k)
        assertEquals(emptyList<Species>(), k.view.guests)
        // On the day itself the setting holds.
        assertEquals(emptyList<Species>(), trying(Effect.KITES, Prefs.ANIMALS to false).view.guests)
    }

    @Test fun `every outfit is whole in every pose and car, and stays on the animal`() {
        for (s in Species.ALL + Species.COW) for (o in Outfit.entries) {
            val worn = s.wearing(o)
            if (worn === s) {
                assertTrue("${s.key} has no $o", o == Outfit.SCARF || o == Outfit.SUNGLASSES)
                continue
            }
            val what = "${s.key} in $o"
            assertTrue(what, worn === s.wearing(o))
            assertNotEquals(what, s.stand, worn.stand)
            for ((i, f) in worn.frames.withIndex()) {
                assertEquals("$what $i", s.height, f.size)
                for ((y, row) in f.withIndex()) {
                    assertEquals("$what $i row $y", Species.W, row.length)
                    for ((x, ch) in row.withIndex()) {
                        if (ch == '.' || ch == '#') continue
                        assertNotNull("$what $i: '$ch'", runCatching { worn.color(ch) }.getOrNull())
                        assertTrue("$what $i: '$ch' in the margin at $x,$y", x in 1 until Species.W - 1)
                        // Nothing hangs in the air: each pixel has another beside it.
                        val near = (-1..1).sumOf { dy -> (-1..1).count { dx -> (dx != 0 || dy != 0) && f.getOrNull(y + dy)?.getOrNull(x + dx).let { it != null && it != '.' && it != '#' } } }
                        assertTrue("$what $i: '$ch' alone at $x,$y", near > 0)
                    }
                }
            }
            for (style in worn.cars) for (f in style) for (row in f) assertEquals(what, Cars.W, row.length)
        }
        // Each wears it on some occasion.
        assertEquals(1, Species.ALL.count { it.wearing(Outfit.SCARF) !== it })
        assertEquals(1, Species.ALL.count { it.wearing(Outfit.SUNGLASSES) !== it })
        for (o in listOf(Outfit.TIKA, Outfit.SEVEN_COLORS)) assertEquals(5, Species.ALL.count { it.wearing(o) !== it })
        assertFalse(Species.COW in Species.ALL)
    }

    @Test fun `with all a season adds, every visit still comes to its end`() {
        var jumps = 0
        for (s in Species.ALL + Species.COW) for (drive in listOf(false, true)) repeat(4) {
            var heap = 40
            val poses = HashSet<Pose>()
            val animal = Animal(6f)
            animal.extras = Extras(
                outfit = { Outfit.TIKA }, lamb = true, snowflake = true, garland = true, shade = 100,
                heap = { heap }, onHeap = { heap = -1; jumps++ },
            )
            animal.start(s, 1080f, 300f, now = 0L, groundRows = 3, drive = drive)
            var now = 0L
            while (animal.visiting && now < 5 * 60_000L) {
                now += 40
                animal.draw(Canvas(), 1080f, now)
                animal.posing(now)?.let { poses += it }
            }
            assertFalse("${s.key} leaves", animal.visiting)
            if (drive) assertEquals("${s.key} drives through", emptySet<Pose>(), poses)
            else assertEquals("${s.key} found the leaves", -1, heap)
        }
        assertEquals(6 * 4, jumps)
    }
}
