// The seasons and special days, drawn: what falls and floats, what stands in the grass, what hangs from the bar.
package com.brownllama.continuum.keyboard

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/** Where things are, in sprite pixels from the top left of the suggestion bar. */
internal class Stage {
    var cols = 0f
    /** The bottom of the suggestion bar, and the top and bottom of the grass. */
    var sky = 0f
    var ground = 0f
    var bottom = 0f
    /** Where what stands in the grass has its foot, as the tree has; 0 without room for it. */
    var base = 0f
    /** The row of the animals' feet. */
    var feet = 0f
    var light = false
    /** The tree and the pine sapling (empty: not there). */
    val tree = RectF()
    val pine = RectF()
    /** The stretch of the grass between the pine and the mushroom, where there is room for things. */
    var from = 0f
    var to = 0f
}

/** Draws a [Show]. It has a clock of its own that stands still while the keyboard rests, so everything freezes and goes on. */
internal class Scenery(private val u: Float, private val random: Random = Random.Default) {
    /** What falls or floats. */
    private enum class Kind { FLAKE, BIG_FLAKE, PETAL, LEAF, SEED, DROP, CRUMB }

    /** One of them: where it is and how fast it goes (sprite pixels, per second), since [born] on the clock. */
    private class Bit(val kind: Kind, var x: Float, var y: Float, var vx: Float, val vy: Float, val color: Int, val born: Long, val phase: Float)

    /** A foot's or tyre's print in the snow. */
    private class Print(val col: Int, val tyre: Boolean, val at: Long)

    var show: Show? = null
        private set
    val stage = Stage()
    private val paint = Paint()
    private val bits = ArrayList<Bit>()
    private val prints = ArrayDeque<Print>()
    /** The part of the next bit of each kind that is due. */
    private val owed = FloatArray(Kind.entries.size)

    /** Ms the show has been running, and the time (uptime ms) it was last moved on. */
    internal var clock = 0L
        private set
    private var lastAt = 0L
    /** When the next frame is due (ms), or [REST]. */
    private var next = REST
    /** The order this show's things take their places in ([spot]). */
    private val order = IntArray(SPOTS) { it }
    /** A swipe's gust: how hard it still blows, and which way (sprite pixels a second). */
    private var puff = 0f
    /** When the bells were last rung, and the leaf pile was last jumped into. */
    private var rungAt = -LONG_AGO
    private var scatteredAt = -LONG_AGO
    /** When the snow on each letter was shaken off. */
    private val shakenAt = LongArray(26)
    private val seed get() = order[0] * 31 + order[1] * 7

    /** How many things are in the air, for tests. */
    internal val airborne get() = bits.size

    /** Whether the show has [e]. */
    fun has(e: Effect) = show?.contains(e) == true

    /** Starts [show] at [now] (uptime ms). */
    fun start(show: Show, now: Long) {
        this.show = show
        bits.clear()
        prints.clear()
        owed.fill(0f)
        clock = 0L
        lastAt = now
        puff = 0f
        rungAt = -LONG_AGO
        scatteredAt = -LONG_AGO
        shakenAt.fill(0L)
        order.shuffle(random)
    }

    /** Ends it. */
    fun stop() {
        show = null
        bits.clear()
        prints.clear()
    }

    /** A number in 0..1 for [i], the same all through the show. */
    private fun chance(i: Int, salt: Int) = GrassField.noise(i + seed * 101, salt)

    // ---- how far things have come ------------------------------------------------------------

    /** How deep the settled snow is (0: none .. 5), deeper the longer it falls. */
    fun snowLevel(): Int = when {
        !has(Effect.SNOW_SETTLES) -> 0
        has(Effect.SNOWFALL) -> min(5L, 2 + clock / LEVEL_MS).toInt()
        else -> 3
    }

    /** How many leaves lie in the grass (0: none .. 5). */
    fun leafLevel(): Int = when {
        has(Effect.LEAF_PILE) -> min(5L, 2 + clock / LEVEL_MS).toInt()
        has(Effect.AUTUMN_TREE) -> 1
        else -> 0
    }

    /** How much snow lies on letter [i] (0..25): 0 none, 1 a little, 2 a heap. Only some letters get any. */
    fun capLevel(i: Int): Int {
        if (!has(Effect.SNOW_KEYS) || i !in 0..25 || chance(i, 61) > CAP_SHARE) return 0
        val lain = clock - shakenAt[i] - (chance(i, 62) * CAP_MS).toLong() + if (shakenAt[i] == 0L) CAP_MS else 0L
        return if (lain < CAP_MS) 0 else if (lain < 2 * CAP_MS) 1 else 2
    }

    /** The column of the leaf pile, where an animal jumps in; -1 for none (or just scattered). */
    fun heapColumn(): Int = if (has(Effect.LEAF_PILE) && stage.base > 0f && clock - scatteredAt > REGROW_MS) spot(0).toInt() else -1

    // ---- what fingers and animals do ----------------------------------------------------------

    /** Letter [i] was tapped, at ([x], [y]): its snow falls off. */
    fun shake(i: Int, x: Float, y: Float) {
        val level = capLevel(i)
        if (level == 0) return
        shakenAt[i] = max(1L, clock)
        repeat(3 + 2 * level) { add(Kind.CRUMB, x + between(-3f, 3f), y + between(-1f, 1f), between(-9f, 9f), between(16f, 30f), snow()) }
    }

    /** The bells ring. */
    fun ring() {
        rungAt = clock
    }

    /** A swipe from ([x], [y]), [right] or left: seeds fly up, leaves whirl. */
    fun swipe(x: Float, y: Float, right: Boolean) {
        val way = if (right) 1f else -1f
        if (has(Effect.DANDELIONS)) repeat(9) {
            add(Kind.SEED, x + between(-6f, 6f), y + between(-4f, 6f), way * between(4f, 16f), -between(9f, 20f), 0)
        }
        if (has(Effect.GUSTS)) {
            puff = way * PUFF
            repeat(12) {
                add(Kind.LEAF, x + between(-10f, 10f), y + between(-6f, 10f), way * between(2f, 10f), between(8f, 15f), leafColor())
            }
        }
    }

    /** An animal jumped into the leaf pile: the leaves fly. */
    fun scatter() {
        val x = spot(0)
        scatteredAt = clock
        repeat(22) { add(Kind.LEAF, x + between(-8f, 8f), stage.base - between(3f, 16f), between(-16f, 16f), between(3f, 9f), leafColor()) }
    }

    /** An animal (or its car) is at column [col] of the snow. */
    fun track(col: Int, tyre: Boolean) {
        if (!has(Effect.FOOTPRINTS) || snowLevel() == 0) return
        val last = prints.lastOrNull()
        if (last != null && last.tyre == tyre && abs(last.col - col) < if (tyre) 2 else STRIDE) return
        prints.addLast(Print(col, tyre, clock))
        while (prints.size > MOST_PRINTS) prints.removeFirst()
    }

    // ---- the clock -----------------------------------------------------------------------------

    /** Moves everything on to [now]; [awake] is false once nobody has touched the keyboard for a while: then nothing new comes. */
    private fun tick(now: Long, awake: Boolean) {
        val passed = (now - lastAt).coerceAtLeast(0L)
        lastAt = now
        next = REST
        if (!awake && bits.isEmpty()) return
        clock += min(passed, MAX_PAUSE_MS)
        val dt = min(passed, MAX_STEP_MS) / 1000f
        if (awake) spawn(dt)
        move(dt, now)
        if (bits.isNotEmpty()) soon(FRAME_MS)
    }

    /** The next frame is due in [ms] at the latest. */
    private fun soon(ms: Long) {
        next = if (next < 0) ms else min(next, ms)
    }

    /** What the seasons let fall in [dt] seconds. */
    private fun spawn(dt: Float) {
        val s = show ?: return
        // As many as are due of [kind], at [rate] a second, each added by [one].
        fun due(kind: Kind, rate: Float, one: () -> Unit) {
            owed[kind.ordinal] += rate * dt
            while (owed[kind.ordinal] >= 1f) {
                owed[kind.ordinal] -= 1f
                if (bits.size < MOST_BITS) one()
            }
            soon(FRAME_MS)
        }
        val wide = stage.cols
        if (Effect.SNOWFALL in s) {
            if (clock < 200 && bits.isEmpty()) repeat(26) { flake(between(stage.sky, stage.ground)) }
            due(Kind.FLAKE, 8f) { flake(stage.sky) }
        }
        if (Effect.BLOSSOM in s) due(Kind.PETAL, 3f) {
            val petal = SeasonSprites.PETAL_COLORS.random(random)
            // From the tree when there is one, and a few on the wind.
            if (!stage.tree.isEmpty && random.nextFloat() < 0.6f) fromTree(Kind.PETAL, petal)
            else add(Kind.PETAL, between(0f, wide), stage.sky, between(-7f, 1f), between(7f, 12f), petal)
        }
        if (Effect.FULPATI in s) due(Kind.PETAL, 7f) {
            add(Kind.PETAL, between(0f, wide), stage.sky + 5f, between(-2f, 2f), between(9f, 16f), SeasonSprites.MARIGOLDS.random(random))
        }
        if (Effect.AUTUMN_TREE in s) due(Kind.LEAF, 2.2f) {
            if (!stage.tree.isEmpty && random.nextFloat() < 0.5f) fromTree(Kind.LEAF, leafColor())
            else add(Kind.LEAF, between(0f, wide * 1.1f), stage.sky, between(-9f, 1f), between(9f, 15f), leafColor())
        }
        if (Effect.DANDELIONS in s) due(Kind.SEED, 0.4f) {
            add(Kind.SEED, between(0f, wide), stage.ground, between(-3f, 5f), -between(6f, 11f), 0)
        }
        if (Effect.SHOWER in s && clock in RAIN_FROM..RAIN_TO) due(Kind.DROP, 55f) {
            add(Kind.DROP, between(-6f, wide), stage.sky, 14f, between(95f, 130f), if (stage.light) 0xFF5B8FC4.toInt() else 0xFF9CC4EE.toInt())
        }
    }

    /** A snowflake at height [y]. */
    private fun flake(y: Float) {
        val big = random.nextFloat() < 0.28f
        add(if (big) Kind.BIG_FLAKE else Kind.FLAKE, between(-4f, stage.cols), y, between(-2f, 2f), if (big) between(12f, 17f) else between(8f, 14f), snow())
    }

    /** A leaf or petal letting go of the tree. */
    private fun fromTree(kind: Kind, color: Int) {
        val t = stage.tree
        val crown = t.height() * 0.6f
        add(kind, between(t.left + 2, t.right - 2), t.top + between(crown * 0.2f, crown), between(-9f, 0f), between(7f, 12f), color)
    }

    private fun add(kind: Kind, x: Float, y: Float, vx: Float, vy: Float, color: Int) {
        bits += Bit(kind, x, y, vx, vy, color, clock, random.nextFloat())
    }

    private fun between(a: Float, b: Float) = a + (b - a) * random.nextFloat()
    private fun leafColor() = SeasonSprites.LEAF_COLORS.random(random)
    /** White, or on a light keyboard, where that would not show, a pale blue. */
    private fun snow() = if (stage.light) 0xFFA9C6E2.toInt() else 0xFFF4F8FF.toInt()

    /** Moves what is in the air on by [dt] seconds, on the grass's own wind and a swipe's gust; what has landed is gone. */
    private fun move(dt: Float, now: Long) {
        puff *= 0.5f.pow(dt / PUFF_HALF_S)
        if (abs(puff) < 1f) puff = 0f
        val it = bits.iterator()
        while (it.hasNext()) {
            val b = it.next()
            val age = (clock - b.born) / 1000f
            val light = when (b.kind) { Kind.DROP, Kind.CRUMB -> 0f; Kind.LEAF, Kind.PETAL -> 1f; else -> 0.7f }
            val wind = Wind.push(b.x.toInt(), stage.cols.toInt(), now) * WIND * light
            // It rocks from side to side as it goes; a gust also lifts it.
            val rock = sin(age * 2.1f + b.phase * 6.28f) * 5f * light
            val lift = if (b.kind == Kind.LEAF) abs(puff) * (0.35f + 0.5f * b.phase) * (0.6f + 0.4f * sin(age * 5f)) else 0f
            b.x += (b.vx + wind + rock + if (b.kind == Kind.LEAF) puff * (0.5f + b.phase) else 0f) * dt
            b.y += (b.vy - lift) * dt
            val floor = if (b.kind == Kind.CRUMB) stage.ground else stage.ground + (stage.base - stage.ground).coerceAtLeast(2f) * b.phase
            if (b.y > floor || b.y < stage.sky - 6f || b.x < -12f || b.x > stage.cols + 24f || age > MOST_S) it.remove()
        }
    }

    // ---- behind the letters --------------------------------------------------------------------

    /**
     * Everything behind the letters, on the grass: at [now], the canvas in keyboard coordinates. [front] draws the
     * grass's front tufts from one column to another again, over what stands there. Returns when to draw next, or [REST].
     */
    fun drawBack(c: Canvas, now: Long, awake: Boolean, front: (Int, Int) -> Unit): Long {
        val s = show ?: return REST
        tick(now, awake)
        if (Effect.KOJAGRAT in s) moon(c, awake)
        if (Effect.SHOWER in s) rainbow(c, awake)
        if (Effect.NEW_YEAR in s) fireworks(c, FIREWORKS, awake)
        if (Effect.LAXMI in s) fireworks(c, 4, awake)
        if (Effect.KITES in s) kites(c, now, awake)
        hanging(c, s, awake)
        if (stage.base > 0f) standing(c, s, awake, front)
        for (b in bits) draw(c, b)
        prints(c, awake)
        return next
    }

    /** One thing in the air. */
    private fun draw(c: Canvas, b: Bit) {
        val age = clock - b.born
        when (b.kind) {
            Kind.FLAKE, Kind.CRUMB -> dot(c, b.x, b.y, b.color, 190)
            Kind.BIG_FLAKE -> {
                rect(c, floor(b.x) - 1, floor(b.y), 3f, 1f, b.color, 170)
                rect(c, floor(b.x), floor(b.y) - 1, 1f, 3f, b.color, 170)
            }
            Kind.PETAL -> if ((age / 260 + (b.phase * 4).toInt()) % 2 == 0L) rect(c, b.x, b.y, 2f, 1f, b.color, 215) else rect(c, b.x, b.y, 1f, 2f, b.color, 215)
            Kind.LEAF -> {
                val turn = SeasonSprites.LEAF_TURNS[((age / 190 + (b.phase * 4).toInt()) % 4).toInt()]
                for ((r, row) in turn.withIndex()) for ((k, ch) in row.withIndex()) if (ch != '.') dot(c, floor(b.x) + k, floor(b.y) + r, b.color, 220)
            }
            Kind.SEED -> {
                val white = if (stage.light) 0xFF8E9BA8.toInt() else 0xFFF6F3EC.toInt()
                // A tuft of down, open at the top, on its stalk.
                for (side in intArrayOf(-1, 1)) dot(c, floor(b.x) + side, floor(b.y), white, 200)
                dot(c, b.x, floor(b.y) - 1, white, 130)
                dot(c, b.x, floor(b.y) + 1, white, 200)
                dot(c, b.x, floor(b.y) + 2, 0xFFA8843F.toInt(), 230)
            }
            Kind.DROP -> rect(c, b.x, b.y, 1f, 4f, b.color, 130)
        }
    }

    /** What hangs under the bar: garlands of marigolds, strings of lights, bells. */
    private fun hanging(c: Canvas, s: Show, awake: Boolean) {
        val garland = Effect.DIYAS in s || Effect.FULPATI in s || Effect.LAXMI in s
        if (garland) for (x in 0..stage.cols.toInt()) {
            val y = stage.sky + sag(x, GARLAND_SPAN, 3f)
            // Marigolds, a leaf between every few; bunches where it is tied up.
            val tied = x % GARLAND_SPAN < 2
            val color = if (x % 7 == 3) 0xFF4C9A4A.toInt() else if (x / 2 % 2 == 0) 0xFFF08A2E.toInt() else 0xFFFFC533.toInt()
            rect(c, x.toFloat(), y, 1f, if (tied) 5f else 2f, color, 225)
        }
        if (Effect.LAXMI in s) {
            // Bulbs hang from the garland.
            for (k in 0..(stage.cols / BULB_EVERY).toInt()) {
                val x = k * BULB_EVERY + 5
                bulb(c, x.toFloat(), stage.sky + 3f + sag(x, GARLAND_SPAN, 3f), SeasonSprites.BULBS[k % 5], (clock / LIGHTS_MS + k * 3) % 4 != 0L)
            }
            if (awake) soon(LIGHTS_MS)
        }
        if (Effect.ASHTAMI in s) {
            // They sway a little by themselves, and swing when a key is tapped.
            val rung = (clock - rungAt) / 1000f
            val swing = 0.6f + 4f * max(0f, 1f - rung / 1.6f)
            val n = (stage.cols / 34).toInt().coerceAtLeast(1)
            for (k in 0 until n) {
                val x = (k + 0.5f) * stage.cols / n
                val shift = swing * sin(clock / 1000f * (if (rung < 1.6f) 11f else 2f) + k)
                line(c, x, stage.sky, x + shift * 0.5f, stage.sky + 4, 0xFF9C7A2E.toInt(), 220)
                SeasonSprites.BELL.draw(c, paint, u, x + shift - 2, stage.sky + 4, alpha = 230)
            }
            if (awake) soon(if (rung < 1.6f) FRAME_MS else SLOW_MS)
        }
    }

    /** How far a string tied up every [span] columns hangs down at column [x], [deep] in its middle. */
    private fun sag(x: Int, span: Int, deep: Float): Float {
        val t = (x % span) / span.toFloat() * 2 - 1
        return floor(deep * (1 - t * t))
    }

    /** A bulb, with its light round it when [lit]. */
    private fun bulb(c: Canvas, x: Float, y: Float, color: Int, lit: Boolean) {
        if (lit) {
            rect(c, x - 1, y, 3f, 1f, color, 80)
            rect(c, x, y - 1, 1f, 3f, color, 80)
        }
        dot(c, x, y, color, if (lit) 255 else 110)
    }

    /** What stands in the grass, front tufts drawn over it again by [front]. */
    private fun standing(c: Canvas, s: Show, awake: Boolean, front: (Int, Int) -> Unit) {
        // One thing [w] wide in the middle of place [k], drawn by [draw] from its left edge.
        fun place(k: Int, w: Int, draw: (Float) -> Unit) {
            val left = floor(spot(k) - w / 2f)
            draw(left)
            front(left.toInt(), left.toInt() + w)
        }
        if (Effect.MUSHROOMS in s) for (k in 0 until 4) {
            val art = SeasonSprites.MUSHROOMS[k % 3]
            val x = floor(stage.from + (stage.to - stage.from) * (k + 0.15f + 0.7f * chance(k, 71)) / 4)
            // One after another they come up out of the ground.
            val up = ((clock - 600L * k) / 160).coerceIn(0L, art.h.toLong()).toInt()
            art.draw(c, paint, u, x, stage.base - up, shown = up)
            front(x.toInt(), x.toInt() + art.w)
            if (up < art.h && awake) soon(SLOW_MS)
        }
        if (Effect.LEAF_PILE in s) heap(c, floor(spot(0)), awake)
        if (Effect.EASTER in s) for (k in SeasonSprites.EGGS.indices) {
            val egg = SeasonSprites.EGGS[k]
            val x = floor(stage.from + (stage.to - stage.from) * (k + 0.1f + 0.7f * chance(k, 72)) / SeasonSprites.EGGS.size)
            egg.draw(c, paint, u, x, stage.base - egg.h)
            front(x.toInt(), x.toInt() + egg.w)
        }
        if (Effect.HALLOWEEN in s) {
            for (k in 0..1) place(1 + k * 2, 13) {
                val dim = chance((clock / 170).toInt() + k * 57, 73) < 0.35f
                val art = if (dim) SeasonSprites.PUMPKIN_DIM else SeasonSprites.PUMPKIN
                art.draw(c, paint, u, it, stage.base - art.h)
            }
            if (awake) soon(170L)
        }
        if (Effect.SWING in s) swing(c, spot(2), awake)
        if (Effect.JAMARA in s) place(1, 11) { jamara(c, it, s.jamaraDay, awake) }
        if (Effect.DIYAS in s || Effect.LAXMI in s) {
            val n = if (Effect.LAXMI in s) 8 else 5
            for (k in 0 until n) diya(c, floor(stage.from + (stage.to - stage.from) * (k + 0.5f) / n) - 3, k)
            if (awake) soon(FLAME_MS)
        }
        if (Effect.KAAG in s) SeasonSprites.PLATE.draw(c, paint, u, plateLeft(), stage.base - 3)
    }

    /** The middle of the [k]th of the show's places in the grass. */
    private fun spot(k: Int): Float = stage.from + (stage.to - stage.from) * (order[k % SPOTS] + 0.5f) / SPOTS

    /** The pile of leaves about column [x]: it grows, and once jumped into, starts again. */
    private fun heap(c: Canvas, x: Float, awake: Boolean) {
        if (awake) soon(GROW_MS)
        val high = min(9.5f, if (scatteredAt < 0) 6f + clock / 5000f else 1f + (clock - scatteredAt) / (REGROW_MS / 6f))
        for (dx in -10..10) {
            val rows = (high * (1 - dx * dx / 115f) + 0.6f * chance(dx + 20, 77)).toInt()
            for (r in 0 until rows) dot(c, x + dx, stage.base - 1 - r, SeasonSprites.LEAF_COLORS[(GrassField.noise(dx * 31 + r, 74) * 4).toInt()], 255)
        }
    }

    /** The barley sprouts in their pot, taller each [day] of Dashain, swaying a little. */
    private fun jamara(c: Canvas, left: Float, day: Int, awake: Boolean) {
        val top = stage.base - SeasonSprites.POT.h
        for (k in 0 until 5) {
            val high = (day * (0.7f + 0.5f * chance(k, 75))).toInt().coerceAtLeast(1)
            // A gap between any two, fanning out; every other one is a shade darker.
            for (r in -2 until high) {
                val lean = (k - 2) * (2f + r / 10f) + sin(clock / 900.0 + k * 0.5).toFloat() * r / 9f
                val color = if (r >= high * 0.7f) 0xFFEDE67C.toInt() else if (k % 2 == 0) 0xFFC3D65A.toInt() else 0xFF93AE3C.toInt()
                dot(c, left + 5 + lean, top - 1 - r, color, 255)
            }
        }
        SeasonSprites.POT.draw(c, paint, u, left, top)
        if (awake) soon(SLOW_MS)
    }

    /** An oil lamp with its left edge at [left]; the flame flickers, and lights the grass round it. */
    private fun diya(c: Canvas, left: Float, k: Int) {
        val top = stage.base - SeasonSprites.DIYA.h
        val flicker = chance((clock / FLAME_MS).toInt() * 13 + k, 76)
        val glow = 0xFFFFC24A.toInt()
        rect(c, left - 1, top - 5, 9f, 6f, glow, 26)
        rect(c, left + 1, top - 7, 5f, 10f, glow, if (flicker < 0.5f) 34 else 22)
        SeasonSprites.DIYA.draw(c, paint, u, left, top)
        SeasonSprites.FLAMES[if (flicker < 0.6f) 0 else 1].draw(c, paint, u, left + 2, top - 3, flip = k % 2 == 0)
    }

    /** The bamboo swing of Dashain, a lamb on it. */
    private fun swing(c: Canvas, x: Float, awake: Boolean) {
        val base = stage.base
        val high = min(30f, base - stage.sky - 6f)
        if (high < 14f) return
        val bamboo = 0xFF9DAE4F.toInt()
        val dark = 0xFF6F7E33.toInt()
        for (side in intArrayOf(-1, 1)) {
            line(c, x + side * 10, base - 1, x + side * 2, base - high, bamboo, 215)
            line(c, x + side * 7, base - 1, x - side, base - high - 1, dark, 215)
        }
        val angle = 0.5f * sin(clock / 620f)
        val rope = high - 7f
        val sx = x + rope * sin(angle)
        val sy = base - high + rope * cos(angle)
        line(c, x - 1, base - high + 1, sx - 4, sy, 0xFFCDBF9F.toInt(), 200)
        line(c, x + 1, base - high + 1, sx + 4, sy, 0xFFCDBF9F.toInt(), 200)
        SeasonSprites.LAMB[0].draw(c, paint, u, sx - 6, sy - 6, flip = cos(clock / 620f) < 0)
        rect(c, sx - 5, sy, 11f, 1f, 0xFF8A5A33.toInt(), 255)
        if (awake) soon(FRAME_MS)
    }

    /** Kites on their strings, over the wind. */
    private fun kites(c: Canvas, now: Long, awake: Boolean) {
        val room = stage.ground - stage.sky
        for (k in 0 until 3) {
            val t = clock / 1000f
            val gust = Wind.push((stage.cols * 0.5f).toInt(), stage.cols.toInt(), now)
            val x = stage.cols * (0.2f + 0.29f * k) + 7f * sin(t * 0.55f + k * 2.1f) + 9f * gust
            val y = stage.sky + room * (0.14f + 0.13f * ((k * 2 + 1) % 3)) + 5f * sin(t * 0.8f + k * 1.3f)
            // The string, down to whoever flies it, somewhere below.
            line(c, x + 4, y + 8, x - 16f + 12 * k, stage.ground, if (stage.light) 0xFF8E9BA8.toInt() else 0xFFD6D1C6.toInt(), 70)
            for (r in 0 until 7) dot(c, x + 4 + 1.6f * sin(t * 4f - r * 0.9f + k), y + 9 + r, if (r % 3 == 2) 0xFFFFD84A.toInt() else 0xFFD6303F.toInt(), 190)
            SeasonSprites.KITES[(k + seed) % SeasonSprites.KITES.size].draw(c, paint, u, x, y, alpha = 165)
        }
        if (awake) soon(FRAME_MS)
    }

    /** [most] fireworks, one after another: a rocket rises and bursts into sparks that sink and fade. */
    private fun fireworks(c: Canvas, most: Int, awake: Boolean) {
        val room = stage.ground - stage.sky
        for (k in max(0, (clock / ROCKET_EVERY_MS).toInt() - 3)..(clock / ROCKET_EVERY_MS).toInt()) {
            if (k >= most) break
            val t = clock - k * ROCKET_EVERY_MS - (chance(k, 81) * 300).toLong()
            val x = stage.cols * (0.12f + 0.76f * chance(k, 82))
            val y = stage.sky + room * (0.16f + 0.34f * chance(k, 83))
            val color = SeasonSprites.SPARKS[(chance(k, 84) * SeasonSprites.SPARKS.size).toInt()]
            if (t in 0 until ROCKET_MS) {
                val up = t / ROCKET_MS.toFloat()
                val at = stage.ground + (y - stage.ground) * (1 - (1 - up) * (1 - up))
                rect(c, x, at, 1f, 3f, 0xFFFFE9A8.toInt(), 190)
            } else if (t in ROCKET_MS until ROCKET_MS + BURST_MS) {
                val p = (t - ROCKET_MS) / BURST_MS.toFloat()
                val reach = (9f + 7f * chance(k, 85)) * (1 - (1 - p) * (1 - p))
                val alpha = (225 * (1 - p * p)).toInt()
                for (ring in 1..2) for (i in 0 until 7 * ring) {
                    val a = 2 * PI * i / (7 * ring) + k
                    dot(c, x + (reach * ring / 2 * cos(a)).toFloat(), y + (reach * ring / 2 * sin(a)).toFloat() + 6 * p * p, if (ring == 1) 0xFFFFF4D0.toInt() else color, alpha)
                }
            }
        }
        if (awake && clock < (most + 2) * ROCKET_EVERY_MS) soon(FRAME_MS)
    }

    /** Kojagrat's full moon, rising. */
    private fun moon(c: Canvas, awake: Boolean) {
        val up = (clock / 5000f).coerceIn(0f, 1f).let { 1 - (1 - it) * (1 - it) }
        val x = floor(stage.cols * 0.62f)
        val y = floor(stage.ground + (stage.sky + 20f - stage.ground) * up)
        val color = if (stage.light) 0xFFE8C24E.toInt() else 0xFFFFF1C2.toInt()
        disc(c, x, y, 18.4f, color, 20)
        disc(c, x, y, 15.4f, color, 24)
        disc(c, x, y, 12.4f, color, 112)
        for ((dx, dy, r) in MOON_SPOTS) disc(c, x + dx, y + dy, r, 0xFFC9B070.toInt(), 70)
        if (awake && up < 1f) soon(FRAME_MS)
    }

    /** A disc of pixels, one run a row (so a see-through one is even). */
    private fun disc(c: Canvas, x: Float, y: Float, r: Float, color: Int, alpha: Int) {
        for (dy in -r.toInt()..r.toInt()) {
            val half = floor(kotlin.math.sqrt(max(0f, r * r - dy * dy)))
            rect(c, x - half, y + dy, 2 * half + 1, 1f, color, alpha)
        }
    }

    /** After the shower, the rainbow: it comes, stands a while and fades. */
    private fun rainbow(c: Canvas, awake: Boolean) {
        val t = clock - RAIN_TO + 1500
        if (awake && t < RAINBOW_MS) soon(if (t < 0) SLOW_MS else 2 * FRAME_MS)
        if (t !in 0 until RAINBOW_MS) return
        val shown = min(1f, min(t / 2500f, (RAINBOW_MS - t) / 3000f))
        val room = stage.ground - stage.sky
        val rx = stage.cols * 0.46f
        for (x in 0..stage.cols.toInt() step 2) {
            val d = (x - stage.cols / 2) / rx
            for ((band, color) in SeasonSprites.RAINBOW.withIndex()) {
                val r = 1f - band * 0.045f
                if (abs(d) >= r) continue
                rect(c, x.toFloat(), floor(stage.ground - room * 0.82f * kotlin.math.sqrt(r * r - d * d)), 2f, 4f, color, (74 * shown).toInt())
            }
        }
    }

    /** The prints in the snow, filling up again. */
    private fun prints(c: Canvas, awake: Boolean) {
        while (prints.isNotEmpty() && clock - prints.first().at > PRINT_MS) prints.removeFirst()
        if (prints.isEmpty()) return
        for (p in prints) {
            val alpha = (200 * (1 - (clock - p.at) / PRINT_MS.toFloat())).toInt()
            // A foot leaves two toes and a heel; a tyre, its tread.
            if (p.tyre) dot(c, p.col.toFloat(), stage.feet, PRINT_COLOR, alpha)
            else {
                rect(c, p.col.toFloat(), stage.feet, 2f, 1f, PRINT_COLOR, alpha)
                dot(c, p.col + 2f, stage.feet - 1, PRINT_COLOR, alpha)
            }
        }
        if (awake) soon(SLOW_MS)
    }

    // ---- over the letters ----------------------------------------------------------------------

    /**
     * What flies or shines in front: at [now]. [bulbAt] gives the place of the [k]th light on the tree (null: no such
     * place), [flowers] the grass's flowers. Returns when to draw next, or [REST].
     */
    fun drawFront(c: Canvas, now: Long, awake: Boolean, bulbAt: (Int) -> Pair<Int, Int>?, flowers: List<Flower>): Long {
        val s = show ?: return REST
        tick(now, awake)
        // What is in the air is drawn behind the letters: it is no reason to draw this layer again.
        next = REST
        if (Effect.CHRISTMAS in s) christmas(c, awake, bulbAt)
        if (Effect.BUTTERFLY in s) butterfly(c, awake)
        if (Effect.BEE in s) bee(c, awake, flowers)
        if (Effect.KAAG in s) crow(c, awake)
        if (Effect.HALLOWEEN in s) bats(c, awake)
        // The snow on the letters, a little more of it now and then.
        if (Effect.SNOW_KEYS in s && awake) soon(GROW_MS)
        return next
    }

    /** Lights on the pine and the tree, each with a star on top. */
    private fun christmas(c: Canvas, awake: Boolean, bulbAt: (Int) -> Pair<Int, Int>?) {
        // Whether light [k] is lit now: a few are dark at a time.
        fun lit(k: Int) = (clock / LIGHTS_MS + k * 3) % 5 != 0L
        val pine = stage.pine
        if (!pine.isEmpty) {
            for ((k, at) in SeasonSprites.PINE_LIGHTS.withIndex()) {
                bulb(c, pine.left + at.first, pine.top + at.second, SeasonSprites.BULBS[k % 5], lit(k))
            }
            SeasonSprites.STAR.draw(c, paint, u, pine.left + 2, pine.top - 2)
        }
        val tree = stage.tree
        if (!tree.isEmpty) {
            for (k in 0 until 34) bulbAt(k)?.let { (x, y) -> bulb(c, tree.left + x, tree.top + y, SeasonSprites.BULBS[k % 5], lit(k + 3)) }
            SeasonSprites.STAR.draw(c, paint, u, floor(tree.centerX()) - 2, tree.top - 2)
        }
        if (awake) soon(LIGHTS_MS)
    }

    /** The butterfly: in on the wind, a rest on the edge of the bar with its wings opening and closing, and off again. */
    private fun butterfly(c: Canvas, awake: Boolean) {
        val round = clock % BUTTERFLY_MS
        val n = (clock / BUTTERFLY_MS).toInt()
        if (awake) soon(FRAME_MS)
        val perchX = stage.cols * (0.2f + 0.6f * chance(n, 91))
        val perchY = stage.sky - 6
        val left = chance(n, 92) < 0.5f
        val away = if (left) -10f else stage.cols + 10
        val t = round / 1000f
        val (x, y) = when {
            t < 5f -> {
                val p = t / 5f
                val calm = 1 - p
                away + (perchX - away) * p + 5 * calm * sin(t * 2.6f) to perchY + (stage.ground - perchY) * 0.5f * calm + 7 * calm * sin(t * 3.4f)
            }
            t < 10f -> perchX to perchY
            t < 15f -> {
                val p = (t - 10f) / 5f
                val out = stage.cols - away
                perchX + (out - perchX) * p + 5 * p * sin(t * 2.6f) to perchY + (stage.ground - perchY) * 0.35f * p + 7 * p * sin(t * 3.4f)
            }
            else -> return
        }
        val open = if (t in 5f..10f) (t * 1.4f).toInt() % 2 else (clock / 110 % 2).toInt()
        SeasonSprites.BUTTERFLY[open].draw(c, paint, u, x, y, alpha = 235)
    }

    /** The bee, from flower to flower, stopping at each. */
    private fun bee(c: Canvas, awake: Boolean, flowers: List<Flower>) {
        if (awake) soon(FRAME_MS)
        val leg = (clock / BEE_MS).toInt()
        val p = min(1f, clock % BEE_MS / (BEE_MS * 0.6f)).let { it * it * (3 - 2 * it) }
        // Where the bee goes on its [n]th leg: a flower's head, or, before the first, in from the side.
        fun goal(n: Int): Pair<Float, Float> {
            val f = if (n < 0 || flowers.isEmpty()) null else flowers[n % flowers.size]
            return if (f == null || f.gone) stage.cols * chance(n + 5, 93) to stage.ground - 14f
            else f.col - 3f to stage.bottom - f.row - 7f
        }
        val (x0, y0) = if (leg == 0) -8f to stage.ground - 20f else goal(leg - 1)
        val (x1, y1) = goal(leg)
        val x = x0 + (x1 - x0) * p
        val y = y0 + (y1 - y0) * p - 9 * sin(PI * p).toFloat() + sin(clock / 160.0).toFloat()
        SeasonSprites.BEE[(clock / 70 % 2).toInt()].draw(c, paint, u, x, y, flip = x1 < x0)
    }

    /** The left edge of the crow's leaf plate. */
    private fun plateLeft() = floor(spot(3)) - 3

    /** Kaag Tihar: a crow flies in, eats the rice put out for it and flies off. */
    private fun crow(c: Canvas, awake: Boolean) {
        val t = (clock - CROW_AT_MS) / 1000f
        if (awake && t < 14f) soon(if (t < 0f) SLOW_MS else FRAME_MS)
        if (t !in 0f..14f || stage.base <= 0f) return
        val x1 = plateLeft() - 12
        val y1 = stage.base - 9
        val wings = (clock / 130 % 2).toInt()
        when {
            t < 3f -> {
                val p = t / 3f
                SeasonSprites.CROW[wings].draw(c, paint, u, -14 + (x1 + 14) * p, stage.sky + 8 + (y1 - stage.sky - 8) * p * p)
            }
            // A look round, then peck, peck.
            t < 10.5f -> SeasonSprites.CROW[if (t > 4f && (t * 2.2f).toInt() % 3 != 0) 3 else 2].draw(c, paint, u, x1, y1)
            else -> {
                val p = (t - 10.5f) / 3.5f
                SeasonSprites.CROW[wings].draw(c, paint, u, x1 + (stage.cols + 14 - x1) * p, y1 - (y1 - stage.sky) * p)
            }
        }
    }

    /** Two bats, across now and then. */
    private fun bats(c: Canvas, awake: Boolean) {
        val round = clock % BATS_MS / 1000f
        if (awake) soon(if (round < 7f) FRAME_MS else SLOW_MS)
        for (k in 0..1) {
            val p = (round - k * 0.8f) / 6f
            if (p !in 0f..1f) continue
            val y = stage.sky + 14 + k * 11 + 8 * sin(p * 9f + k)
            SeasonSprites.BAT[(clock / 120 % 2).toInt()].draw(c, paint, u, stage.cols + 8 - (stage.cols + 20) * p, y, alpha = 220)
        }
    }

    // ---- pixels --------------------------------------------------------------------------------

    /** One sprite pixel at ([x], [y]). */
    private fun dot(c: Canvas, x: Float, y: Float, color: Int, alpha: Int) = rect(c, x, y, 1f, 1f, color, alpha)

    /** [w] × [h] sprite pixels with their top left at ([x], [y]), on the grid. */
    private fun rect(c: Canvas, x: Float, y: Float, w: Float, h: Float, color: Int, alpha: Int) {
        paint.color = color
        paint.alpha = alpha.coerceIn(0, 255)
        val left = floor(x) * u
        val top = floor(y) * u
        c.drawRect(left, top, left + w * u, top + h * u, paint)
    }

    /** A line of single pixels from ([x0], [y0]) to ([x1], [y1]). */
    private fun line(c: Canvas, x0: Float, y0: Float, x1: Float, y1: Float, color: Int, alpha: Int) {
        val steps = max(abs(x1 - x0), abs(y1 - y0)).toInt().coerceAtLeast(1)
        for (i in 0..steps) dot(c, x0 + (x1 - x0) * i / steps, y0 + (y1 - y0) * i / steps, color, alpha)
    }

    companion object {
        /** Nothing to draw until something happens. */
        const val REST = -1L
        /** A frame of what falls or flies; of what only sways; of lights and flames. */
        const val FRAME_MS = 40L
        private const val SLOW_MS = 125L
        private const val LIGHTS_MS = 420L
        private const val FLAME_MS = 150L
        /** The longest step a frame may take, and the longest the clock runs on between two. */
        private const val MAX_STEP_MS = 100L
        private const val MAX_PAUSE_MS = 600L
        private const val LONG_AGO = 1_000_000L
        /** The most in the air at once, and the longest anything stays there (s). */
        private const val MOST_BITS = 110
        private const val MOST_S = 30f
        /** The snow and the leaves get deeper this often. */
        private const val LEVEL_MS = 7_000L
        /** The share of letters with snow on them, and how long a heap takes to grow by one step. */
        private const val CAP_SHARE = 0.55f
        private const val CAP_MS = 6_000L
        /** How often what only grows is drawn again; shorter than [MAX_PAUSE_MS], so the clock keeps time. */
        private const val GROW_MS = 500L
        /** How fast the wind at its strongest blows things along; a swipe's gust, and how soon half of it is gone. */
        private const val WIND = 26f
        private const val PUFF = 70f
        private const val PUFF_HALF_S = 0.45f
        /** Places for things in the grass. */
        private const val SPOTS = 5
        /** The leaf pile is back this long after a jump into it. */
        private const val REGROW_MS = 9_000L
        /** Prints: one every so many columns, how long until the snow has filled one, and the most there are. */
        private const val STRIDE = 6
        private const val PRINT_MS = 14_000L
        private const val MOST_PRINTS = 120
        private const val PRINT_COLOR = 0xFF7F9BBF.toInt()
        /** The shower, from when to when, and how long its rainbow shows. */
        private const val RAIN_FROM = 1_200L
        private const val RAIN_TO = 7_500L
        private const val RAINBOW_MS = 13_000L
        /** Fireworks: how many at New Year, how often one goes up, how long it rises and burns. */
        private const val FIREWORKS = 14
        private const val ROCKET_EVERY_MS = 1_100L
        private const val ROCKET_MS = 550L
        private const val BURST_MS = 1_300L
        private const val GARLAND_SPAN = 30
        private const val BULB_EVERY = 10
        private const val BUTTERFLY_MS = 21_000L
        private const val BEE_MS = 2_400L
        private const val CROW_AT_MS = 1_500L
        private const val BATS_MS = 12_000L
        /** The moon's darker patches: where from its middle, and how big. */
        private val MOON_SPOTS = listOf(Triple(-4f, -4f, 3.4f), Triple(4f, 1f, 2.4f), Triple(-2f, 6f, 2.4f), Triple(5f, -6f, 1.4f))
    }
}
