package com.brownllama.continuum.prediction

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.nio.ByteBuffer

/**
 * The next-word model after two words in a row ("on my" → "way", "good night" → "sleep"): for each
 * pair of words it has a row for, the words likelier after both than after the last alone, by how
 * much (ln of the ratio), and how much likelier or less likely all the others are (the row's
 * backoff). It sharpens the one-word model ([Dictionary.context]); where it has no row, that model
 * is used as it is. Words are entries of the dictionary it was read for; the start of a sentence
 * is entry -1 ("<s> i": after a sentence that begins with "I").
 *
 * Read from `next_words3.tsv` (see [read]); [Dictionary.load] keeps a binary copy like its own.
 */
class TripleModel private constructor(
    /** The rows' two words, packed by [pack], ascending. */
    private val rows: LongArray,
    private val backoffs: FloatArray,
    /** Row r's followers are `rowStart[r] until rowStart[r + 1]`. */
    private val rowStart: IntArray,
    private val followers: IntArray,
    /** ln(ratio) × [SCALE] per follower, 0..255. */
    private val ratios: ByteArray,
) {
    val size: Int get() = rows.size

    /** The row for [first] then [second] (entries; [first] -1 for the start of a sentence), or -1. */
    fun row(first: Int, second: Int): Int = if (second < 0) -1 else rows.binarySearch(pack(first, second)).coerceAtLeast(-1)

    fun backoff(row: Int): Float = backoffs[row]

    /** Calls [each] with every follower of [row] and its ln(ratio). */
    inline fun forEachFollower(row: Int, each: (entry: Int, lnRatio: Float) -> Unit) {
        for (j in rangeOf(row)) each(follower(j), ratio(j))
    }

    @PublishedApi internal fun rangeOf(row: Int) = rowStart[row] until rowStart[row + 1]
    @PublishedApi internal fun follower(j: Int) = followers[j]
    @PublishedApi internal fun ratio(j: Int) = (ratios[j].toInt() and 0xFF) / SCALE

    /** The binary form [fromBytes] reads back. */
    fun toBytes(): ByteArray {
        val bytes = ByteArrayOutputStream(rows.size * 16 + followers.size * 5)
        DataOutputStream(bytes).use { o ->
            o.writeInt(FORMAT)
            o.writeInt(rows.size); for (v in rows) o.writeLong(v)
            for (v in backoffs) o.writeFloat(v)
            for (v in rowStart) o.writeInt(v)
            o.writeInt(followers.size); for (v in followers) o.writeInt(v)
            o.write(ratios)
        }
        return bytes.toByteArray()
    }

    companion object {
        private const val FORMAT = 0x4D33_0001
        private const val SCALE = 32f
        /** A row's backoff stays within this (ln): a pair of words never rules out every other word. */
        private const val MIN_BACKOFF = -3f
        private const val MAX_BACKOFF = 0.5f

        private fun pack(first: Int, second: Int): Long = ((first + 1).toLong() shl 32) or second.toLong()

        /**
         * Reads `w1 w2<TAB>backoff<TAB>w3 ratio w3 ratio …` rows (keys; "<s>" as w1 for the start of a
         * sentence; "#" lines are comments) for [dict]'s entries. Rows or followers with words it
         * doesn't have are left out.
         */
        fun read(input: InputStream, dict: Dictionary): TripleModel {
            class Row(val key: Long, val backoff: Float, val followers: IntArray, val ratios: ByteArray)
            val out = ArrayList<Row>()
            input.bufferedReader().useLines { lines ->
                for (line in lines) {
                    if (line.isEmpty() || line[0] == '#') continue
                    val t1 = line.indexOf('\t')
                    val t2 = line.indexOf('\t', t1 + 1)
                    if (t1 < 0 || t2 < 0) continue
                    val pair = line.substring(0, t1)
                    val sp = pair.indexOf(' ')
                    if (sp < 0) continue
                    val a = pair.substring(0, sp)
                    val first = if (a == UserModel.START) -1 else dict.indexOf(a).takeIf { it >= 0 } ?: continue
                    val second = dict.indexOf(pair.substring(sp + 1)).takeIf { it >= 0 } ?: continue
                    val backoff = line.substring(t1 + 1, t2).toFloatOrNull()?.coerceIn(MIN_BACKOFF, MAX_BACKOFF) ?: continue
                    val f = line.substring(t2 + 1).split(' ')
                    val ids = ArrayList<Int>(f.size / 2)
                    val rs = ArrayList<Byte>(f.size / 2)
                    var i = 0
                    while (i + 1 < f.size) {
                        val idx = dict.indexOf(f[i])
                        val r = f[i + 1].toFloatOrNull()
                        if (idx >= 0 && r != null && r > 0f) {
                            ids += idx
                            rs += (r * SCALE).toInt().coerceIn(0, 255).toByte()
                        }
                        i += 2
                    }
                    if (ids.isNotEmpty()) out += Row(pack(first, second), backoff, ids.toIntArray(), rs.toByteArray())
                }
            }
            out.sortBy { it.key }
            // Two rows can share their words once keys meet the dictionary (rare): the first is kept.
            val rows = ArrayList<Row>(out.size)
            for (r in out) if (rows.isEmpty() || rows.last().key != r.key) rows += r
            val starts = IntArray(rows.size + 1)
            for ((i, r) in rows.withIndex()) starts[i + 1] = starts[i] + r.followers.size
            val followers = IntArray(starts[rows.size])
            val ratios = ByteArray(starts[rows.size])
            for ((i, r) in rows.withIndex()) {
                r.followers.copyInto(followers, starts[i])
                r.ratios.copyInto(ratios, starts[i])
            }
            return TripleModel(
                LongArray(rows.size) { rows[it].key }, FloatArray(rows.size) { rows[it].backoff }, starts, followers, ratios,
            )
        }

        fun fromBytes(bytes: ByteArray): TripleModel {
            val b = ByteBuffer.wrap(bytes)
            require(b.int == FORMAT) { "unknown format" }
            val n = b.int
            val rows = LongArray(n) { b.long }
            val backoffs = FloatArray(n) { b.float }
            val starts = IntArray(n + 1) { b.int }
            val m = b.int
            val followers = IntArray(m) { b.int }
            val ratios = ByteArray(m).also { b.get(it) }
            return TripleModel(rows, backoffs, starts, followers, ratios)
        }
    }
}
