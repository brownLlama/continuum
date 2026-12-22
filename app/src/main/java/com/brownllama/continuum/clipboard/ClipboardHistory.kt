package com.brownllama.continuum.clipboard

import com.brownllama.continuum.DiskIo
import com.brownllama.continuum.Loading
import java.io.File
import java.util.concurrent.Executor

/** What the user copied, newest first, for the clipboard panel: texts and pictures. */
class ClipboardHistory(
    private val file: File,
    private val now: () -> Long = System::currentTimeMillis,
    private val io: Executor? = null,
    /** Where copied pictures are kept, one file each. */
    val imageDir: File = File(file.absoluteFile.parentFile, IMAGE_DIR),
) {

    /** One copy: its [text], or a picture [image] file. */
    class Clip(
        val text: String?, val image: File?, val width: Int = 0, val height: Int = 0, val source: Int = 0, val pinned: Boolean = false,
    )

    /** [image]: the picture's file name in [imageDir] (then [text] is null); [source]: which clip it came from. */
    private class Item(
        val text: String?, val time: Long, val image: String? = null, val source: Int = 0,
        val width: Int = 0, val height: Int = 0,
        /** Kept until it is deleted or unpinned, ahead of the others. */
        val pinned: Boolean = false,
    ) {
        /** This copy, pinned or not, as if copied at [time]. */
        fun pinned(pinned: Boolean, time: Long) = Item(text, time, image, source, width, height, pinned)

        /** A code or a card number: gone after [QUICK_MS]. */
        val quick = text != null && isQuick(text)
    }

    private val items = ArrayList<Item>()

    /** How long a copy is kept (setting "Keep copies for"). */
    @Volatile var keepMs = KEEP_MS

    /** When the clip to keep out was copied (0: none, or its time isn't known); saved with the history. */
    private var skippedTime = 0L
    /** That clip's text hash, for clips without a time. */
    private var skippedHash: Int? = null

    private val loading = Loading(io) {
        if (file.exists()) runCatching {
            file.forEachLine { line ->
                val tab = line.indexOf('\t')
                val head = line.substring(0, tab.coerceAtLeast(0))
                when (head) {
                    SKIP -> skippedTime = line.substring(tab + 1).toLongOrNull() ?: 0L
                    IMAGE -> readImage(line)?.let { items += it }
                    PINNED -> line.split('\t', limit = 3).takeIf { it.size == 3 }?.let { p ->
                        items += Item(unescape(p[2]), p[1].toLongOrNull() ?: return@forEachLine, pinned = true)
                    }
                    else -> {
                        val time = head.toLongOrNull() ?: return@forEachLine
                        items += Item(unescape(line.substring(tab + 1)), time)
                    }
                }
            }
        }
        // Pictures no item refers to (a copy cut short, a crash) go too.
        val kept = items.mapNotNullTo(HashSet()) { it.image }
        imageDir.listFiles()?.forEach { if (it.name !in kept) it.delete() }
        // Expired copies leave the file as well, not only the list.
        if (prune()) save()
    }

    /** An "image" line: "image", the time, the source. */
    private fun readImage(line: String): Item? {
        val parts = line.split('\t')
        if (parts.size !in listOf(4, 6, 7)) return null
        val time = parts[1].toLongOrNull() ?: return null
        val source = parts[2].toIntOrNull() ?: return null
        val name = parts[3]
        if (name.isEmpty() || '/' in name || !File(imageDir, name).isFile) return null
        val width = parts.getOrNull(4)?.toIntOrNull()?.coerceAtLeast(0) ?: 0
        val height = parts.getOrNull(5)?.toIntOrNull()?.coerceAtLeast(0) ?: 0
        return Item(null, time, name, source, width, height, pinned = parts.getOrNull(6) == PINNED)
    }

    /** The copied texts, newest first (pictures left out). */
    fun texts(): List<String> = clips().mapNotNull { it.text }

    /** Every copy, texts and pictures, pinned ones first, then newest first: the clipboard panel's cards, in its order. */
    fun clips(): List<Clip> {
        loading.await()
        if (prune()) save()
        return items.map { Clip(it.text, it.image?.let { name -> File(imageDir, name) }, it.width, it.height, it.source, it.pinned) }
    }

    /** Adds [text] at the top, below the pinned ones (or moves it there). */
    fun add(text: String) {
        loading.await()
        val clip = text.take(MAX_LENGTH)
        if (clip.isBlank()) return
        val top = firstUnpinned()
        if (items.getOrNull(top)?.text == clip || items.any { it.pinned && it.text == clip }) return
        items.removeAll { it.text == clip }
        items.add(top, Item(clip, now()))
        prune()
        save()
    }

    /** Where the pinned copies end. */
    private fun firstUnpinned() = items.indexOfFirst { !it.pinned }.let { if (it < 0) items.size else it }

    /** Pins copy [index] (of [clips]), ahead of the others until it is deleted, or lets it go again. */
    fun setPinned(index: Int, pinned: Boolean) {
        loading.await()
        val item = items.getOrNull(index) ?: return
        if (item.pinned == pinned) return
        items.removeAt(index)
        // Let go, it is as if copied now: not gone at once because it is old.
        items.add(if (pinned) 0 else firstUnpinned(), item.pinned(pinned, now()))
        prune()
        save()
    }

    /** Deletes copy [index] (of [clips]). */
    fun remove(index: Int) {
        loading.await()
        if (index !in items.indices) return
        forget(listOf(items.removeAt(index)))
        save()
    }

    /** Drops what has expired, now rather than when the panel next opens (for codes, see [QUICK_MS]). */
    fun expire() {
        loading.await()
        if (prune()) save()
    }

    /** Whether the picture of the clip with this [source] (see [addImage]) is already kept. */
    fun hasImage(source: Int): Boolean {
        loading.await()
        return items.any { it.image != null && it.source == source }
    }

    /** Adds a picture at the top: [image], a file already in [imageDir]. */
    fun addImage(image: File, source: Int, width: Int = 0, height: Int = 0) {
        loading.await()
        if (hasImage(source)) {
            image.delete()
            return
        }
        items.add(firstUnpinned(), Item(null, now(), image.name, source, width, height))
        prune()
        save()
    }

    /** The picture of the clip [source] identifies changed (a screenshot edited in place). */
    fun replaceImage(image: File, source: Int, width: Int = 0, height: Int = 0) {
        loading.await()
        val i = items.indexOfFirst { it.image != null && it.source == source }
        if (i < 0) return addImage(image, source, width, height)
        val old = items[i]
        items[i] = Item(null, old.time, image.name, source, width, height, old.pinned)
        forget(listOf(old))
        save()
    }

    /** Removes the picture copied from the clip [source] identifies (see [addImage]); true if one was kept. */
    fun removeImage(source: Int): Boolean {
        loading.await()
        val gone = items.filter { it.image != null && it.source == source }
        if (gone.isEmpty()) return false
        items.removeAll(gone)
        forget(gone)
        save()
        return true
    }

    /** Deletes every clip, pictures too, but for the pinned ones; those as well with [pinned]. */
    fun clear(pinned: Boolean = false) {
        loading.await()
        val gone = items.filter { pinned || !it.pinned }
        if (gone.isEmpty()) return
        items.removeAll(gone)
        forget(gone)
        save()
    }

    /** Keeps a clip out of the history for good. */
    fun skip(time: Long, hash: Int) {
        loading.await()
        if (time == skippedTime && hash == skippedHash) return
        val timeChanged = time != skippedTime
        skippedTime = time
        skippedHash = hash
        if (timeChanged) save()
    }

    /** Whether the clip copied at [time] with text hash [hash] is the one [skip] set aside. */
    fun isSkipped(time: Long, hash: Int): Boolean {
        loading.await()
        return if (skippedTime != 0L) time == skippedTime else skippedHash != null && hash == skippedHash
    }

    /** Drops expired and surplus items (the oldest pictures first, past [MAX_IMAGES]); true if anything was dropped. */
    private fun prune(): Boolean {
        val now = now()
        val gone = ArrayList<Item>()
        items.removeAll { i ->
            val keep = if (i.quick) minOf(keepMs, QUICK_MS) else keepMs
            (!i.pinned && i.time < now - keep).also { old -> if (old) gone += i }
        }
        while (items.size - firstUnpinned() > MAX_ITEMS) gone += items.removeAt(items.lastIndex)
        var pictures = items.count { it.image != null }
        for (i in items.indices.reversed()) {
            if (pictures <= MAX_IMAGES) break
            if (items[i].image != null && !items[i].pinned) {
                gone += items.removeAt(i)
                pictures--
            }
        }
        forget(gone)
        return gone.isNotEmpty()
    }

    /** Deletes the picture files of items that left the history. */
    private fun forget(gone: List<Item>) {
        val names = gone.mapNotNull { it.image }
        if (names.isEmpty()) return
        DiskIo.run(Runnable { names.forEach { File(imageDir, it).delete() } }, io)
    }

    /** Writes the history to its file (in the background). */
    private fun save() {
        val text = buildString {
            if (skippedTime != 0L) append(SKIP).append('\t').append(skippedTime).append('\n')
            for (item in items) {
                if (item.image != null) {
                    append(IMAGE).append('\t').append(item.time).append('\t').append(item.source).append('\t').append(item.image)
                        .append('\t').append(item.width).append('\t').append(item.height)
                    if (item.pinned) append('\t').append(PINNED)
                    append('\n')
                } else {
                    if (item.pinned) append(PINNED).append('\t')
                    append(item.time).append('\t').append(escape(item.text.orEmpty())).append('\n')
                }
            }
        }
        DiskIo.write(file, text, io)
    }

    companion object {
        /** Copies kept at most, besides the pinned ones. */
        const val MAX_ITEMS = 30
        /** Of [MAX_ITEMS], at most this many pictures (they take far more room than text). */
        const val MAX_IMAGES = 10
        /** A copied picture larger than this isn't kept. */
        const val MAX_IMAGE_BYTES = 10L * 1024 * 1024
        /** The longest (and default) time a copy is kept. */
        const val KEEP_MS = 7L * 24 * 60 * 60 * 1000
        /** How long a one-time code or a card number is kept: long enough to paste it. */
        const val QUICK_MS = 10L * 60 * 1000
        /** The file's line for a pinned text, and the last part of a pinned picture's. */
        private const val PINNED = "pin"
        /** The file's line for the clip to keep out: "skip", a tab, the time it was copied. */
        private const val SKIP = "skip"
        /** The file's line for a picture (see [readImage]). */
        private const val IMAGE = "image"
        /** The pictures' folder, next to the history's file. */
        const val IMAGE_DIR = "clip_images"
        /** Longer copies are kept only up to this many characters. */
        const val MAX_LENGTH = 10_000

        /** Whether [text] is just a code ("123456", "G-481 902") or a payment card's number, which shouldn't lie around. */
        fun isQuick(text: String): Boolean {
            val t = text.trim()
            if (CODE.matches(t)) return true
            if (!CARD.matches(t)) return false
            val digits = t.filter { it.isDigit() }
            return digits.length in 13..19 && passesLuhn(digits)
        }

        private val CODE = Regex("(?:[A-Z]{1,2}-)?(?:\\d{4,8}|\\d{3}[ -]\\d{3}|\\d{4}[ -]\\d{4})")
        private val CARD = Regex("\\d(?:[ -]?\\d){12,18}")

        /** The check digit every payment card's number ends with. */
        private fun passesLuhn(digits: String): Boolean {
            var sum = 0
            for ((i, c) in digits.reversed().withIndex()) {
                val d = (c - '0') * (if (i % 2 == 1) 2 else 1)
                sum += if (d > 9) d - 9 else d
            }
            return sum % 10 == 0
        }

        /** The picture types kept, by MIME type, with the file extension each is saved under. */
        private val TYPES = linkedMapOf(
            "image/png" to "png",
            "image/jpeg" to "jpg",
            "image/gif" to "gif",
            "image/webp" to "webp",
            "image/heic" to "heic",
            "image/heif" to "heic",
            "image/bmp" to "bmp",
        )

        /** The extension a picture of type [mime] is saved under; null for a type that isn't kept. */
        fun extensionFor(mime: String?): String? = TYPES[mime?.lowercase()]

        /** A kept picture's MIME type, from its extension; null if it isn't one. */
        fun mimeOf(image: File): String? = TYPES.entries.firstOrNull { it.value == image.extension }?.key

        /** One line per item: backslashes, tabs and line breaks are escaped. */
        private fun escape(s: String) = s.replace("\\", "\\\\").replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t")

        /** Undoes [escape]. */
        private fun unescape(s: String): String {
            val out = StringBuilder(s.length)
            var i = 0
            while (i < s.length) {
                val c = s[i]
                if (c == '\\' && i + 1 < s.length) {
                    out.append(
                        when (s[i + 1]) {
                            'n' -> '\n'
                            'r' -> '\r'
                            't' -> '\t'
                            else -> s[i + 1]
                        },
                    )
                    i += 2
                } else {
                    out.append(c)
                    i++
                }
            }
            return out.toString()
        }
    }
}
