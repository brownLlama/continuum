package com.brownllama.continuum.prediction

import com.brownllama.continuum.DiskIo
import com.brownllama.continuum.Loading
import com.brownllama.continuum.keyboard.KeyLayout
import java.io.File
import java.util.Locale
import java.util.concurrent.Executor
import kotlin.math.sqrt

/**
 * Where this user's taps land: for each letter, how far from its key's centre they usually are, and in mini mode how widely
 * they spread.
 */
class TouchModel(private val file: File, private val io: Executor? = null) {

    /**
     * How far each letter's taps land from its key's centre, by letter code: across ([dx]) and down ([dy], full mode), and
     * how widely they spread around there ([spread], times the usual; mini mode).
     */
    class Shape(
        val dx: FloatArray, val dy: FloatArray, val rowY: FloatArray? = null, val rowSpread: Float = 1f, val spread: Float = 1f,
    )

    /** A running mean of where taps landed, over about the latest [n] of them. */
    private class Mean {
        var n = 0f
        var dx = 0f
        var dy = 0f

        /** Takes in one tap's offset, averaging over at most [max]. */
        fun add(x: Float, y: Float, max: Float) {
            n = minOf(n + 1f, max)
            dx += (x - dx) / n
            dy += (y - dy) / n
        }
    }

    /** A running mean and variance of one row's tap heights, over about the latest [MAX_ROW_N]. */
    private class Height {
        var n = 0f
        var mean = 0f
        var variance = 0f

        /** Takes in one tap's height. */
        fun add(y: Float) {
            n = minOf(n + 1f, MAX_ROW_N)
            val d = y - mean
            mean += d / n
            variance += (d * (y - mean) - variance) / n
        }
    }

    private class Group {
        val letters = Array(26) { Mean() }
        /** Mini mode: tap heights by keyboard row. */
        val rows = Array(3) { Height() }
        /** All letters together. */
        val all = Mean()
        /** How widely taps spread around where they usually land: their mean square distance, over about the latest [MAX_SPREAD_N]. */
        var spreadN = 0f
        var spread = 0f
        /** [build]'s result, until the next [learn]. */
        var shape: Shape? = null
    }

    /** How the phone is held: the keyboard across it for both hands, or kept to one side for one. */
    enum class Hold { BOTH, LEFT, RIGHT }

    /**
     * How the phone is held now, for [shape]. A thumb reaching across a keyboard kept to one side lands elsewhere than
     * two hands do: each learns on its own, one hand only how it differs from both, so it starts out as both do.
     */
    @Volatile var hold = Hold.BOTH

    private val groups = HashMap<String, Group>()
    private var dirty = 0

    private val loading = Loading(io) { load() }

    /** How [layout], [mode] and [hold] are named in the file: both hands as before there was a choice. */
    private fun groupKey(layout: KeyLayout, mode: Mode, hold: Hold = Hold.BOTH) =
        layout.id + "/" + mode.name.lowercase(Locale.ROOT) + if (hold == Hold.BOTH) "" else "/" + hold.name.lowercase(Locale.ROOT)

    /** How this user taps on [layout] in [mode] held as [hold], or null while nothing has been learned there. */
    fun shape(layout: KeyLayout, mode: Mode, hold: Hold = this.hold): Shape? {
        loading.await()
        val both = groups[groupKey(layout, mode)]?.let { g -> g.shape ?: build(g, mode, null).also { g.shape = it } }
        if (hold == Hold.BOTH) return both
        val g = groups[groupKey(layout, mode, hold)] ?: return both
        return g.shape ?: build(g, mode, both).also { g.shape = it }
    }

    /** The user kept the word with letters-only [key], typed with [taps] on [layout] in [mode] held as [hold]. */
    fun learn(layout: KeyLayout, mode: Mode, taps: List<Tap>, key: String, hold: Hold = Hold.BOTH): Boolean {
        loading.await()
        if (taps.size != key.length || key.any { it !in 'a'..'z' }) return false
        val now = shape(layout, mode, hold)
        val used = ArrayList<Int>(taps.size)
        val r = Array(taps.size) { FloatArray(2) }
        for (i in taps.indices) {
            if (taps[i].exact >= 0) continue
            if (!residual(layout, mode, taps[i], key[i] - 'a', now, r[i])) return false
            used += i
        }
        if (used.size < MIN_TAPS) return false
        val both = if (hold == Hold.BOTH) null else shape(layout, mode, Hold.BOTH)
        val group = groups.getOrPut(groupKey(layout, mode, hold)) { Group() }
        for (i in used) take(group, layout, mode, taps[i], key[i] - 'a', r[i], now, both)
        changed()
        return true
    }

    /** The user deleted [tap] and typed [letter] in its place: it was meant for [letter]. */
    fun learnTap(layout: KeyLayout, mode: Mode, tap: Tap, letter: Char, hold: Hold = Hold.BOTH): Boolean {
        loading.await()
        if (tap.exact >= 0 || letter !in 'a'..'z') return false
        val r = FloatArray(2)
        val now = shape(layout, mode, hold)
        if (!residual(layout, mode, tap, letter - 'a', now, r)) return false
        val both = if (hold == Hold.BOTH) null else shape(layout, mode, Hold.BOTH)
        take(groups.getOrPut(groupKey(layout, mode, hold)) { Group() }, layout, mode, tap, letter - 'a', r, now, both)
        changed()
        return true
    }

    /**
     * Takes [tap] on letter [c], [r] from its key's centre, into [group]; with [both] (one hand), as how far it is from
     * where both hands' taps land, which is where one hand starts out.
     */
    private fun take(group: Group, layout: KeyLayout, mode: Mode, tap: Tap, c: Int, r: FloatArray, now: Shape?, both: Shape?) {
        if (mode == Mode.MINI) spread(group, c, r, now)
        if (both != null) {
            r[0] -= both.dx[c] / Decoder.sigmaX(mode)
            r[1] -= both.dy[c] / Decoder.sigmaY(mode)
        }
        add(group, c, r)
        if (mode == Mode.MINI) height(group, layout, c, tap)
    }

    /** Mini mode: [tap], meant for letter [c], landed this high in [c]'s row. */
    private fun height(group: Group, layout: KeyLayout, c: Int, tap: Tap) {
        if (tap.y.isFinite()) group.rows[layout.rowOf[c]].add(tap.y)
    }

    /** Where [tap] landed from letter [c]'s key centre, in default spreads, into [out]. */
    private fun residual(layout: KeyLayout, mode: Mode, tap: Tap, c: Int, now: Shape?, out: FloatArray): Boolean {
        val sx = Decoder.sigmaX(mode)
        val sy = Decoder.sigmaY(mode)
        val rx = (tap.x - centreX(layout, mode, c)) / sx
        val ry = if (mode == Mode.FULL) (tap.y - layout.fullY[c]) / sy else 0f
        out[0] = rx
        out[1] = ry
        val ex = rx - (now?.dx?.get(c) ?: 0f) / sx
        val ey = ry - (now?.dy?.get(c) ?: 0f) / sy
        val limit = OUTLIER * OUTLIER
        return ex * ex + ey * ey <= limit || rx * rx + ry * ry <= limit
    }

    /** Mini mode: takes in how far tap [r] on letter [c] is from where [now] says the letter's taps land. */
    private fun spread(group: Group, c: Int, r: FloatArray, now: Shape?) {
        val e = r[0] - (now?.dx?.get(c) ?: 0f) / Decoder.sigmaX(Mode.MINI)
        group.spreadN = minOf(group.spreadN + 1f, MAX_SPREAD_N)
        group.spread += (e * e - group.spread) / group.spreadN
    }

    /** Takes in tap [r] on letter [c]. */
    private fun add(group: Group, c: Int, r: FloatArray) {
        group.letters[c].add(r[0], r[1], MAX_LETTER_N)
        group.all.add(r[0], r[1], MAX_ALL_N)
    }

    /** Something was learned: the shapes are worked out again (one hand's go by both hands'), saved now and then. */
    private fun changed() {
        for (g in groups.values) g.shape = null
        if (++dirty >= SAVE_EVERY) save()
    }

    /** Forgets everything learned (with the learned words). */
    fun clear() {
        loading.await()
        groups.clear()
        dirty = 0
        DiskIo.write(file, "", io)
    }

    /** Writes what changed since the last save. */
    fun save() {
        loading.await()
        if (dirty == 0) return
        dirty = 0
        val text = buildString {
            // One line of the file.
            fun line(kind: String, name: String, letter: Char?, m: Mean) {
                append(kind).append('\t').append(name).append('\t')
                if (letter != null) append(letter).append('\t')
                append(m.n).append('\t').append(m.dx).append('\t').append(m.dy).append('\n')
            }
            for ((name, g) in groups) {
                line("a", name, null, g.all)
                if (g.spreadN > 0f) append("s\t").append(name).append('\t').append(g.spreadN).append('\t').append(g.spread).append('\n')
                g.letters.forEachIndexed { c, m -> if (m.n > 0f) line("l", name, 'a' + c, m) }
                g.rows.forEachIndexed { r, h ->
                    if (h.n > 0f) append("r\t").append(name).append('\t').append(r).append('\t')
                        .append(h.n).append('\t').append(h.mean).append('\t').append(h.variance).append('\n')
                }
            }
        }
        DiskIo.write(file, text, io)
    }

    /** Reads what was learned before. */
    private fun load() {
        if (!file.exists()) return
        runCatching {
            file.forEachLine { line ->
                val p = line.split('\t')
                if (p.size == 6 && p[0] == "r") {
                    val r = p[2].toIntOrNull()?.takeIf { it in 0..2 } ?: return@forEachLine
                    val v = p.subList(3, 6).map { it.toFloatOrNull()?.takeIf { f -> f.isFinite() } ?: return@forEachLine }
                    groups.getOrPut(p[1]) { Group() }.rows[r].apply { n = v[0].coerceIn(0f, MAX_ROW_N); mean = v[1]; variance = maxOf(0f, v[2]) }
                    return@forEachLine
                }
                if (p.size == 4 && p[0] == "s") {
                    val v = p.subList(2, 4).map { it.toFloatOrNull()?.takeIf { f -> f.isFinite() } ?: return@forEachLine }
                    groups.getOrPut(p[1]) { Group() }.apply { spreadN = v[0].coerceIn(0f, MAX_SPREAD_N); spread = maxOf(0f, v[1]) }
                    return@forEachLine
                }
                val (m, max, at) = when {
                    p.size == 5 && p[0] == "a" -> Triple(groups.getOrPut(p[1]) { Group() }.all, MAX_ALL_N, 2)
                    p.size == 6 && p[0] == "l" && p[2].length == 1 && p[2][0] in 'a'..'z' ->
                        Triple(groups.getOrPut(p[1]) { Group() }.letters[p[2][0] - 'a'], MAX_LETTER_N, 3)
                    else -> return@forEachLine
                }
                val n = p[at].toFloatOrNull()?.takeIf { it.isFinite() } ?: return@forEachLine
                val dx = p[at + 1].toFloatOrNull()?.takeIf { it.isFinite() } ?: return@forEachLine
                val dy = p[at + 2].toFloatOrNull()?.takeIf { it.isFinite() } ?: return@forEachLine
                m.n = n.coerceIn(0f, max)
                m.dx = dx
                m.dy = dy
            }
        }
    }

    /** The learned offsets as the decoder uses them; one hand's [g] holds how far they are from [both]'s. */
    private fun build(g: Group, mode: Mode, both: Shape?): Shape {
        val sx = Decoder.sigmaX(mode)
        val sy = Decoder.sigmaY(mode)
        val a = g.all
        val aw = a.n / (a.n + PRIOR_ALL)
        val gx = a.dx * aw
        val gy = a.dy * aw
        val dx = FloatArray(26)
        val dy = FloatArray(26)
        for (c in 0 until 26) {
            val l = g.letters[c]
            val w = l.n / (l.n + PRIOR_LETTER)
            val fromX = (both?.dx?.get(c) ?: 0f) / sx
            val fromY = (both?.dy?.get(c) ?: 0f) / sy
            dx[c] = (fromX + gx + (l.dx - gx) * w).coerceIn(-MAX_OFFSET, MAX_OFFSET) * sx
            dy[c] = if (mode == Mode.FULL) (fromY + gy + (l.dy - gy) * w).coerceIn(-MAX_OFFSET, MAX_OFFSET) * sy else 0f
        }
        if (mode != Mode.MINI) return Shape(dx, dy)
        val spread = spreadOf(g, both?.spread ?: 1f)
        // Each row's height, from the overall average height toward the row's own as its taps add up.
        val rows = g.rows
        val total = rows.sumOf { it.n.toDouble() }.toFloat()
        if (total < MIN_ROW_TAPS) return Shape(dx, dy, both?.rowY, both?.rowSpread ?: 1f, spread)
        val all = rows.sumOf { (it.n * it.mean).toDouble() }.toFloat() / total
        val rowY = FloatArray(3) { r -> all + (rows[r].mean - all) * rows[r].n / (rows[r].n + PRIOR_ROW) }
        val pooled = sqrt(rows.sumOf { (it.n * it.variance).toDouble() }.toFloat() / total)
        return Shape(dx, dy, rowY, maxOf(MIN_ROW_SPREAD, pooled * ROW_SPREAD_FACTOR), spread)
    }

    /** How widely [g]'s taps spread, times the usual: from [from] toward the user's own as taps add up, never quite as little. */
    private fun spreadOf(g: Group, from: Float): Float {
        val own = (SPREAD_BASE + SPREAD_SHARE * sqrt(g.spread)).coerceIn(MIN_SPREAD, MAX_SPREAD)
        return from + (own - from) * g.spreadN / (g.spreadN + PRIOR_SPREAD)
    }

    /** Where letter [c]'s key is across, in [mode]'s units. */
    private fun centreX(layout: KeyLayout, mode: Mode, c: Int) =
        if (mode == Mode.MINI) layout.miniSlot[c].toFloat() else layout.fullX[c]

    companion object {
        /** Words with fewer taps that say where a finger landed aren't used. */
        const val MIN_TAPS = 2
        /** A tap further than this many default spreads from its letter. */
        const val OUTLIER = 2.2f
        /** Taps in all before the shared offset counts half; only about the latest [MAX_ALL_N] count. */
        const val PRIOR_ALL = 20f
        const val MAX_ALL_N = 200f
        /** Taps of a letter before its own difference from the shared offset counts half. */
        const val PRIOR_LETTER = 30f
        const val MAX_LETTER_N = 60f
        /** How far a letter may move, in default spreads (about one slot in mini mode, 0.4 keys in full). */
        const val MAX_OFFSET = 0.75f
        /** Mini mode: taps before the user's own spread counts half; only about the latest [MAX_SPREAD_N] count. */
        const val PRIOR_SPREAD = 60f
        const val MAX_SPREAD_N = 400f
        /**
         * The spread reckoned with is a little more than the measured one: whoever taps precisely has rough moments, and a
         * spread too small costs more words than one too large.
         */
        const val SPREAD_BASE = 0.32f
        const val SPREAD_SHARE = 0.75f
        const val MIN_SPREAD = 0.64f
        const val MAX_SPREAD = 1.2f
        /** Mini mode heights: taps of a row before its own average height counts half. */
        const val PRIOR_ROW = 40f
        const val MAX_ROW_N = 400f
        const val MIN_ROW_TAPS = 10f
        const val ROW_SPREAD_FACTOR = 1.3f
        const val MIN_ROW_SPREAD = 0.5f
        /** Learned words between saves (and the keyboard saves when it closes, or typing stops). */
        private const val SAVE_EVERY = 50
    }
}
