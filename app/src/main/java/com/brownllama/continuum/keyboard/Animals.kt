package com.brownllama.continuum.keyboard

import android.graphics.Canvas
import android.graphics.RectF
import androidx.core.graphics.withClip
import androidx.core.graphics.withTranslation
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random

/** Setting "How often" for the visiting animals. */
internal enum class AnimalFrequency(val key: String, val gapMs: LongRange?, val openMs: LongRange) {
    ALWAYS("always", null, 1_000L..2_000L),
    SOMETIMES("sometimes", 3 * 60_000L..6 * 60_000L, 2_000L..6_000L),
    RARELY("rarely", 45 * 60_000L..75 * 60_000L, 2_000L..6_000L);

    companion object {
        /** The frequency saved as [key] ("always" if unknown). */
        fun named(key: String?) = entries.firstOrNull { it.key == key } ?: ALWAYS
    }
}

/** What a visiting animal does at a stop. */
internal enum class Pose(val key: String, val ms: LongRange) {
    STAND("stand", 700L..2_200L), LOOK("look", 1_000L..2_200L), BLINK("blink", 1_000L..2_200L),
    LIEDOWN("liedown", 3_000L..5_000L), SLEEP("sleep", 4_000L..6_000L), LOVE("love", 1_500L..2_500L),
    SING("sing", 2_500L..4_000L), HOP("hop", 1_440L..1_441L), SPIN("spin", 2_400L..3_000L),
}

/** Setting "Acts" (Settings → Animation): what the visiting animals may do. */
internal class AnimalActs(val poses: Set<Pose>, val drive: Boolean, val hurry: Boolean, val turn: Boolean) {
    /** Whether anything is picked that happens on foot: else, with [drive] picked, every visit is a drive. */
    val walks: Boolean get() = poses.isNotEmpty() || hurry || turn

    companion object {
        const val DRIVE = "drive"
        const val HURRY = "hurry"
        const val TURN = "turn"
        /** The acts at stops that can be picked (standing is what is left when none are). */
        private val POSES = Pose.entries - Pose.STAND
        /** Every act's key, in the settings list's order. */
        val KEYS = POSES.map { it.key } + listOf(DRIVE, HURRY, TURN)
        val ALL = AnimalActs(POSES.toSet(), drive = true, hurry = true, turn = true)

        /** The acts of a saved choice (null: nothing saved, so all of them). */
        fun picked(saved: Set<String>?): AnimalActs = if (saved == null) ALL else AnimalActs(
            POSES.filter { it.key in saved }.toSet(), DRIVE in saved, HURRY in saved, TURN in saved,
        )
    }
}

/** What a season or festival adds to the animals' visits (nothing, most of the time); see [dressAnimals]. */
internal class Extras(
    /** What each of them wears. */
    val outfit: (Species) -> Outfit? = { null },
    /** The sheep bring a lamb. */
    val lamb: Boolean = false,
    /** Alex catches a snowflake on his nose. */
    val snowflake: Boolean = false,
    /** The cars wear a marigold garland. */
    val garland: Boolean = false,
    /** The grid column Schimba naps at, in the tree's shade (-1: nowhere). */
    val shade: Int = -1,
    /** The grid column of a pile of leaves to jump into (-1: none), and what to do when one does. */
    val heap: () -> Int = { -1 },
    val onHeap: () -> Unit = {},
)

/** The animal walking across the keys now and then. */
internal class Animal(private val px: Float) {

    var visiting = false
        private set

    /** The flowers in the grass it walks on; null (or no grass under it) and it eats nothing. */
    var meadow: Meadow? = null

    /** What it may do (setting "Acts"), and the cars it may drive (setting "Cars"; none: it doesn't drive). */
    var acts = AnimalActs.ALL
    var cars: List<Cars.Style> = Cars.Style.entries

    /** What the season adds. */
    var extras = Extras()
    /** This visit's snowflake is on its way or caught, its nap taken; where its lamb is (px). */
    private var catching = false
    private var caught = false
    private var napped = false
    private var lambX = 0f

    /** Which animal it is, which way it goes and where its feet are, for its prints in the snow. */
    internal val kind: Species get() = species
    internal val heading: Int get() = dir

    private var species = Species.SCHIBU
    private var x = 0f
    private var feet = 0f
    private var dir = 1
    private var frame = 0
    private var frameMs = 0L
    private var stopsLeft = 0
    /** Where the next stop is (x), or null when there are no stops left. */
    private var stopAt: Float? = null
    /** While stopped: since when, until when, what it is doing and which of its looks ([variant]). */
    private var stopStart = 0L
    private var stopUntil = 0L
    private var pose = Pose.STAND
    private var variant = 0
    /** Walked back a little after a stop: at the next one it turns round again and goes on. */
    private var turnedBack = false
    /** Trotting or running ([pace] times its walk) until [paceUntil]. */
    private var pace = 1f
    private var paceUntil = 0L
    /** This visit is a drive, since [driveStart] (for its puffs of exhaust), in [car] painted [carPaint]. */
    private var driving = false
    private var driveStart = 0L
    private var car = 0
    private var carPaint = Cars.PAINTS[0]
    private var lastAt = 0L
    /** No smoothing: hard pixel edges. */
    private val paint = pixelPaint()
    private val dst = RectF()
    /** Where the grass behind it begins (y); with none, below everything. */
    var grassTop = Float.MAX_VALUE
    /** How many sprite pixels its feet are above the ground of the grass (0: not on grass). */
    private var groundRows = 0
    /** The flower it is eating, since [eatStart], with its head [dip] rows down. */
    private var meal: Flower? = null
    private var eatStart = 0L
    private var dip = 0

    /** The car it drives this visit, for tests. */
    internal val carStyle: Cars.Style get() = Cars.Style.entries[car]

    /** The flower it is eating, for tests. */
    internal val eating: Flower? get() = meal

    /** What it is doing at a stop (null: walking or eating), for tests. */
    internal fun posing(now: Long): Pose? = if (meal == null && now < stopUntil) pose else null

    /** Whether this visit is in the car, how fast it goes, and whether it is walking back, for tests. */
    internal val inCar: Boolean get() = driving
    internal val speedNow: Float get() = pace
    internal val goingBack: Boolean get() = turnedBack

    /** The grid column (of [px]-wide columns from the left edge) of its sprite's left edge. */
    internal val gridLeft: Int get() = floor(x / px).toInt()

    /** The grid column its mouth is in. */
    internal val mouthColumn: Int get() = gridLeft + mouthOffset()

    /** Where the mouth is in the sprite as it faces now. */
    private fun mouthOffset() = if (dir > 0) species.mouthCol else W - 1 - species.mouthCol

    /** Starts a visit of [kind] across [width], feet on [feetY]. */
    fun start(
        kind: Species, width: Float, feetY: Float, now: Long, groundRows: Int = 0,
        drive: Boolean = acts.drive && cars.isNotEmpty() && (!acts.walks || Random.nextInt(DRIVE_ONE_IN) == 0),
    ) {
        species = extras.outfit(kind)?.let(kind::wearing) ?: kind
        catching = false
        caught = false
        napped = false
        dir = if (Random.nextBoolean()) 1 else -1
        // Just out of sight: a car is longer than the animal in it.
        x = if (dir > 0) -(W + (if (drive) CAR_MORE else 0)) * px else width + (if (drive) CAR_MORE else 0) * px
        feet = feetY
        lambX = lambPlace()
        frame = 0
        frameMs = 0L
        // A drive goes straight across: no stops.
        stopsLeft = if (drive) 0 else 1 + Random.nextInt(3)
        stopUntil = 0L
        turnedBack = false
        driving = drive
        driveStart = now
        car = (cars.randomOrNull() ?: Cars.Style.entries.random()).ordinal
        carPaint = kind.carPaints.random()
        lastAt = now
        this.groundRows = groundRows
        meal = null
        planStop(width)
        maybeHurry(now)
        visiting = true
    }

    /** Gone at once (the keyboard changed under it). */
    fun end() {
        visiting = false
        meal?.bites = 0
        meal = null
    }

    /** Where the next stop is, a little way on across [width]; none once the stops are used up. */
    private fun planStop(width: Float) {
        stopAt = if (stopsLeft-- > 0) x + dir * width * (0.12f + Random.nextFloat() * 0.23f) else null
    }

    /** Setting off: sometimes it trots (1.5×) or runs (2×) for a second or two, then walks again. */
    private fun maybeHurry(now: Long) {
        pace = 1f
        if (!driving && acts.hurry && Random.nextFloat() < HURRY_CHANCE) {
            pace = if (Random.nextBoolean()) 1.5f else 2f
            paceUntil = now + 1_000L + Random.nextLong(1_500L)
        }
    }

    /** After a stop: on its way, or, sometimes (with room on the keys), back a little way first. */
    private fun goOn(width: Float, now: Long) {
        when {
            turnedBack -> {
                dir = -dir
                turnedBack = false
                planStop(width)
            }
            acts.turn && Random.nextFloat() < TURN_CHANCE && (x - dir * width * 0.2f).let { it >= 0f && it + W * px <= width } -> {
                dir = -dir
                turnedBack = true
                stopAt = x + dir * width * (0.08f + Random.nextFloat() * 0.1f)
            }
            else -> planStop(width)
        }
        maybeHurry(now)
    }

    /** Whether a lamb comes along. */
    private val lamb get() = extras.lamb && !driving && (species.key == "nibu" || species.key == "scheepu")
    /** Where the lamb wants to be (px): right behind. */
    private fun lambPlace() = if (dir > 0) x - (SeasonSprites.LAMB[0].w + 1) * px else x + (W + 1) * px

    /** Stops here and now for [ms], doing [what]. */
    private fun stopFor(what: Pose, ms: Long, now: Long) {
        pose = what
        variant = 0
        stopStart = now
        stopUntil = now + ms
        pace = 1f
    }

    /** What the season has in its way: a pile of leaves to jump into, or Schimba's place in the shade. */
    private fun seasonStop(before: Int, now: Long) {
        if (driving || groundRows <= 0) return
        val middle = gridLeft + W / 2
        // Whether it just came past column [col].
        fun passed(col: Int) = col >= 0 && col in min(before, middle)..max(before, middle) && before != middle
        if (passed(extras.heap())) {
            stopFor(Pose.HOP, 2 * HOP_MS, now)
            extras.onHeap()
        } else if (!napped && species.key == "schimba" && passed(extras.shade)) {
            napped = true
            stopFor(Pose.SLEEP, NAP_MS, now)
        }
    }

    /** Walking speed in sprite pixels a second, at the current pace. */
    private fun speed() = species.speed * pace
    /** How long each walking frame shows, at the current pace. */
    private fun legMs() = (species.frameMs / pace).toLong()

    /** Moves on to [now] and draws. */
    fun draw(c: Canvas, width: Float, now: Long): Long {
        if (!visiting) return -1
        val s = species
        val dt = (now - lastAt).coerceIn(0L, MAX_STEP_MS)
        lastAt = now
        var next: Long
        val eaten = meal
        if (eaten != null) {
            val t = now - eatStart
            if (t < EAT_MS) {
                eaten.bites = (t * Flower.BITES / EAT_MS).toInt()
                next = CHEW_MS - t % CHEW_MS
            } else {
                // All gone: walk on.
                eaten.gone = true
                meal = null
                next = 1L
            }
        } else if (now < stopUntil) {
            // A still pose changes at the next tick; hopping, chasing its tail and the floaters move smoothly.
            val step = if (pose == Pose.HOP || pose == Pose.SPIN || pose.floats()) FAST_MS else TICK_MS
            next = min(stopUntil - now, step - (now - stopStart) % step)
        } else {
            if (stopUntil != 0L) {
                stopUntil = 0L
                catching = false
                goOn(width, now)
            }
            if (pace != 1f && now >= paceUntil) pace = 1f
            val mouthBefore = mouthColumn
            val middleBefore = gridLeft + W / 2
            x += dir * speed() * px * dt / 1000f
            frameMs += dt
            while (frameMs >= legMs()) {
                frameMs -= legMs()
                frame = (frame + 1) % s.cycle.size
            }
            val stop = stopAt
            if (stop != null && (if (dir > 0) x >= stop else x <= stop)) {
                // Anything it may do (nothing picked: it stands).
                pose = acts.poses.randomOrNull() ?: Pose.STAND
                variant = Random.nextInt(3)
                stopStart = now
                stopUntil = now + pose.ms.first + Random.nextLong(pose.ms.last - pose.ms.first)
                pace = 1f
                // In winter, at his first stop, something cold comes down.
                if (extras.snowflake && !caught && species.key == "alex") {
                    caught = true
                    catching = true
                    stopFor(Pose.BLINK, CATCH_MS, now)
                }
            } else {
                seasonStop(middleBefore, now)
            }
            // Gone when all of it is out of sight (a car's front and back reach past the animal's).
            val more = if (driving) CAR_MORE * px else if (lamb) (SeasonSprites.LAMB[0].w + 2) * px else 0f
            if (if (dir > 0) x > width + more else x < -W * px - more) return (-1L).also { visiting = false }
            // Its mouth came to a flower: it stops right there, mouth on it, and eats it (not from the car).
            val flower = if (groundRows > 0 && !driving) meadow?.reached(mouthBefore, mouthColumn, dir) else null
            if (flower != null) {
                x = (flower.col - mouthOffset()) * px
                flower.from = dir
                meal = flower
                eatStart = now
                pace = 1f
                // Low enough that the mouth is on the flower's head (and, bobbing, still above its feet).
                dip = (s.mouthLift + groundRows - flower.row).coerceIn(1, minOf(Species.MAX_DIP, s.mouthLift - 2))
                next = 1L
            } else {
                next = if (stopUntil > now) 1L else min(legMs() - frameMs, (1000f / speed()).toLong()).coerceAtLeast(1L)
                // The car's exhaust drifts on its own.
                if (driving) next = min(next, FAST_MS)
            }
        }
        val stopped = meal == null && now < stopUntil
        val t = now - stopStart
        val tick = (t / TICK_MS).toInt()
        val face: List<String>
        var lift = 0
        var shift = 0
        var facing = dir
        when {
            // Chewing: the head bobs one row further down and back up.
            meal != null -> face = s.graze(dip + ((now - eatStart) / CHEW_MS % 2).toInt())
            driving -> {
                // Rolling smoothly along: only the wheels turn.
                face = s.cars[car][frame % 2]
            }
            !stopped -> face = s.cycle[frame]
            pose == Pose.HOP -> {
                // Three hops: crouch, up, hang, down, land in a crouch.
                val step = ((t % HOP_MS) * HOP_LIFT.size / HOP_MS).toInt()
                lift = HOP_LIFT[step]
                face = if (lift == 0) s.crouch else s.cycle[0]
            }
            pose == Pose.SPIN && t < stopUntil - stopStart - DIZZY_MS -> {
                // Round and round after its tail: running a tight circle, turning as it goes.
                val a = 2 * Math.PI * t / SPIN_MS
                shift = (SPIN_REACH * kotlin.math.sin(a)).roundToInt()
                facing = if (kotlin.math.cos(a) >= 0) dir else -dir
                face = s.cycle[(t / SPIN_LEG_MS % s.cycle.size).toInt()]
            }
            else -> face = still(s, tick, ((stopUntil - now) / TICK_MS).toInt())
        }
        // Whole sprite pixels only, so it stays crisp.
        val wide = face[0].length
        val carBack = if (wide == W) 0 else if (facing > 0) Cars.BACK else wide - W - Cars.BACK
        val left = (floor(x / px) + shift - carBack) * px
        val top = feet - (face.size + lift) * px
        paint.color = OPAQUE
        paint.alpha = ALPHA
        dst.set(left, top, left + wide * px, top + face.size * px)
        val picture = s.picture(face, left = facing < 0, if (driving) carPaint else null)
        c.drawBitmap(picture, null, dst, paint)
        // The labels show through it, but not the grass behind it: there it is painted again, solid.
        if (grassTop < dst.bottom) c.withClip(dst.left, max(grassTop, dst.top), dst.right, dst.bottom) {
            paint.alpha = 255
            drawBitmap(picture, null, dst, paint)
        }
        if (stopped) {
            if (pose.floats()) floaters(c, s, left, top, t)
            if (pose == Pose.SPIN && t >= stopUntil - stopStart - DIZZY_MS) stars(c, s, left, top, t)
        }
        if (driving && !stopped && meal == null) exhaust(c, left, wide, now - driveStart)
        if (driving && extras.garland) garland(c, face, left, top, facing)
        if (stopped && catching) next = min(next, snowflake(c, s, left, top, t))
        if (lamb) next = min(next, follow(c, dt))
        return max(1L, next)
    }

    /** The lamb trots after its mother, catching up whenever it falls behind; ms until it next moves. */
    private fun follow(c: Canvas, dt: Long): Long {
        val gap = lambPlace() - lambX
        val step = species.speed * LAMB_PACE * px * dt / 1000f
        val moving = kotlin.math.abs(gap) > px
        if (moving) lambX += gap.coerceIn(-step, step)
        val art = SeasonSprites.LAMB[if (moving) 1 + floor(lambX / px / LAMB_STEP).toInt().mod(2) else 0]
        c.withTranslation(0f, feet) {
            art.draw(this, paint, px, lambX / px, -art.h.toFloat(), flip = if (moving) gap < 0 else dir < 0, alpha = 255)
        }
        return if (moving) FAST_MS else Long.MAX_VALUE
    }

    /** A snowflake sinks onto the nose, [t] ms into the stop, stays a while and melts; ms until it next moves. */
    private fun snowflake(c: Canvas, s: Species, left: Float, top: Float, t: Long): Long {
        val down = (t / FLAKE_MS.toFloat()).coerceIn(0f, 1f)
        val sway = if (down < 1f) (3 * kotlin.math.sin(down * 7f)).roundToInt() else 0
        val col = (if (dir > 0) s.noseCol else W - 1 - s.noseCol) + sway
        val row = s.noseRow - 1 - ((1 - down) * 22).roundToInt()
        val fade = ((CATCH_MS - t) / 500f).coerceIn(0f, 1f)
        val art = SeasonSprites.NOSE_FLAKE
        sprite(c, art, (ALPHA * fade).toInt(), left + (col - art.w / 2) * px, top + (row - art.h / 2) * px)
        return FAST_MS
    }

    /** Marigolds along the bonnet of the car drawn as [face] at ([left], [top]), and a red tika on its nose. */
    private fun garland(c: Canvas, face: List<String>, left: Float, top: Float, facing: Int) {
        val wide = face[0].length
        var before = -1
        // Flowers two pixels wide and high, in two kinds, lit from above.
        for (i in 0 until GARLAND_COLS) {
            val col = wide - 4 - i
            val r = face.indices.firstOrNull { face[it][col] != '.' } ?: continue
            // Up to the windscreen, not up it.
            if (before >= 0 && r < before - 2) break
            before = r
            val at = if (facing > 0) col else wide - 1 - col
            // It hangs down a little in front.
            for (k in 0..if (i < 2) 4 else 2) {
                if (r + k >= face.size) break
                val bright = (i / 2 + k / 2) % 2 == 0
                val shade = k % 2 == 1 && i % 2 == 0
                paint.color = when {
                    i < 2 && k > 2 -> if (shade) 0xFF9C1226.toInt() else 0xFFE0243A.toInt()
                    bright -> if (shade) 0xFFF08A2E.toInt() else 0xFFFFC93C.toInt()
                    else -> if (shade) 0xFFB85A14.toInt() else 0xFFF08A2E.toInt()
                }
                c.drawRect(left + at * px, top + (r + k) * px, left + (at + 1) * px, top + (r + k + 1) * px, paint)
            }
        }
    }

    /** Whether the pose has something floating over the animal (Zz, a heart, a note). */
    private fun Pose.floats() = this == Pose.SLEEP || this == Pose.LOVE || this == Pose.SING

    /** [art] at [alpha], its top left at ([x0], [y0]) px. */
    private fun sprite(c: Canvas, art: Sprite, alpha: Int, x0: Float, y0: Float, flip: Boolean = false) {
        c.withTranslation(x0, y0) { art.draw(this, paint, px, 0f, 0f, flip, alpha) }
    }

    /** The column above its head, as it faces now. */
    private fun headCol(s: Species) = if (dir > 0) s.mouthCol - 6 else W - 1 - s.mouthCol + 2

    /** What floats up from its head at the stop, [t] ms in: z's asleep, hearts in love, notes singing. */
    private fun floaters(c: Canvas, s: Species, left: Float, top: Float, t: Long) {
        for (k in 0 until 2) {
            val age = t - k * FLOAT_MS / 2
            if (age < 0) continue
            val art = when (pose) {
                // A big one and a small one in turn.
                Pose.SLEEP -> SeasonSprites.ZEDS[((age / FLOAT_MS + k) % 2).toInt()]
                Pose.LOVE -> SeasonSprites.HEART
                else -> SeasonSprites.NOTE
            }
            val phase = (age % FLOAT_MS) / FLOAT_MS.toFloat()
            val rise = (phase * RISE).toInt()
            val sway = (2 * kotlin.math.sin(phase * 2 * Math.PI + k * Math.PI)).roundToInt()
            val x0 = left + (headCol(s) + sway + k * 3 * dir - 1) * px
            val y0 = top - (art.h - 1 + rise) * px
            // In quickly, out slowly.
            val alpha = (ALPHA * min(1f, phase * 6f) * (1f - phase)).toInt()
            sprite(c, art, alpha, x0, y0)
        }
    }

    /** Dizzy: three little stars going round above its head, the ones behind it fainter. */
    private fun stars(c: Canvas, s: Species, left: Float, top: Float, t: Long) {
        val art = SeasonSprites.SPARK
        for (k in 0 until 3) {
            val a = 2 * Math.PI * (t / 700.0 + k / 3.0)
            val x0 = left + (headCol(s) + (8 * kotlin.math.cos(a)).roundToInt() - 1) * px
            val y0 = top + (-5 + (2 * kotlin.math.sin(a)).roundToInt()) * px
            sprite(c, art, if (kotlin.math.sin(a) < -0.3) ALPHA * 2 / 3 else ALPHA, x0, y0)
        }
    }

    /** The car's exhaust, [t] ms into the drive: little grey puffs left behind, growing, rising and fading. */
    private fun exhaust(c: Canvas, left: Float, wide: Int, t: Long) {
        val back = if (dir > 0) 0 else wide - 1
        for (k in 0 until 3) {
            val age = (t + k * PUFF_MS / 3) % PUFF_MS
            val phase = age / PUFF_MS.toFloat()
            val art = SeasonSprites.PUFFS[(phase * SeasonSprites.PUFFS.size).toInt()]
            val away = 1 + (phase * 6).toInt()
            val x0 = left + (if (dir > 0) back - away - art.w + 1 else back + away) * px
            val y0 = feet - (3 + (phase * 4).toInt() + art.h) * px
            sprite(c, art, (ALPHA * (1f - phase)).toInt(), x0, y0)
        }
    }

    /** The frame of the stop's [pose] at [tick] (of [TICK_MS]) into it, [left] ticks before its end. */
    private fun still(s: Species, tick: Int, left: Int): List<String> = when (pose) {
        Pose.STAND -> s.stand
        Pose.LOOK, Pose.LOVE -> s.lookFrame
        Pose.BLINK -> if (tick % 8 == 3 || (variant == 1 && tick % 8 == 5)) s.blink else s.stand
        Pose.LIEDOWN, Pose.SLEEP -> when {
            tick < 2 || left < 2 -> s.sit
            pose == Pose.SLEEP -> s.sleep
            variant == 1 -> s.lieLook
            tick / 4 % 2 == 1 -> s.lieRest
            else -> s.lie
        }
        Pose.SING -> if (tick < 1) s.sit else s.sitSing
        Pose.HOP -> s.crouch
        Pose.SPIN -> s.dizzy
    }

    internal companion object {
        const val W = Species.W
        const val MAX_STEP_MS = 100L
        /** How often a still pose may change: eight times a second, as pets.nvim's pets. */
        const val TICK_MS = 125L
        /** How often what moves smoothly (hops, the tail chase, floaters, exhaust) is redrawn. */
        const val FAST_MS = 40L
        /** 92%: the animal is easy to make out, and the keys under it still show a little. */
        const val ALPHA = 235
        /** How long eating a flower takes, and how often the head bobs meanwhile (a bite every other bob). */
        const val EAT_MS = 2_000L
        const val CHEW_MS = 250L
        /** One visit in this many is in the car. */
        const val DRIVE_ONE_IN = 3
        /** How much further a car reaches than the animal in it, at either end. */
        const val CAR_MORE = Cars.W - W
        /** How often it hurries when setting off, and turns back after a stop. */
        const val HURRY_CHANCE = 0.35f
        const val TURN_CHANCE = 0.25f
        /** A hop: how long, and how many pixels up, step by step (crouched at both ends). */
        const val HOP_MS = 480L
        private val HOP_LIFT = intArrayOf(0, 3, 6, 7, 7, 6, 3, 0)
        /** Chasing its tail: one circle, how far to each side, a leg frame; and dizzy at the end. */
        const val SPIN_MS = 560L
        const val SPIN_REACH = 4.0
        const val SPIN_LEG_MS = 47L
        const val DIZZY_MS = 900L
        /** Floating z's, hearts and notes: how long each takes to rise, and how far. */
        const val FLOAT_MS = 1_500L
        const val RISE = 12
        /** Schimba's nap in the shade. */
        const val NAP_MS = 5_500L
        /** Catching a snowflake: how long in all, and how long it takes to come down. */
        const val CATCH_MS = 3_600L
        const val FLAKE_MS = 1_700L
        /** The lamb's top speed, in its mother's, and how far a step takes it. */
        const val LAMB_PACE = 1.7f
        private const val LAMB_STEP = 4
        /** How much of the car's front the garland covers. */
        const val GARLAND_COLS = 13
        /** A puff of exhaust's life. */
        const val PUFF_MS = 900L
        private const val OPAQUE = 0xFF000000.toInt()
    }
}
