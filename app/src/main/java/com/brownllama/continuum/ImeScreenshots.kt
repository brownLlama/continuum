// Screenshots into the clipboard panel: a new screenshot shows up there like a copied picture.
package com.brownllama.continuum

import android.Manifest
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.edit
import com.brownllama.continuum.keyboard.KeyboardView

/**
 * The permission that lets the keyboard see new screenshots: photos (Android 13+), or storage
 * before. Android 14's "Select photos" doesn't do: it never includes pictures taken later.
 */
val SCREENSHOT_PERMISSION: String =
    if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES else Manifest.permission.READ_EXTERNAL_STORAGE

fun Context.canSeeScreenshots(): Boolean =
    checkSelfPermission(SCREENSHOT_PERMISSION) == PackageManager.PERMISSION_GRANTED

/** At most this many screenshots are picked up at once (e.g. those taken while the keyboard wasn't running). */
private const val SCREENSHOTS_AT_ONCE = 3
/** How far back the very first look goes, in seconds. */
private const val FIRST_LOOK_BACK_S = 60L
/** A burst of changes to the photo library is looked at once, this long after the last one. */
private const val SCREENSHOT_SETTLE_MS = 400L
/**
 * A screenshot put in the clipboard is watched this long (seconds), for the two ways an edit
 * shows: from the screenshot toolbar, the phone saves the edit as a new picture (which comes in
 * like any screenshot) and deletes the original, which then leaves the clipboard too; from the
 * Gallery, it saves the edit over the original (same picture, changed file), and the clipboard's
 * copy is swapped for the edited one, in its place.
 */
private const val REPLACED_WINDOW_S = 30 * 60L
/** At most this many recent screenshots are watched that way. */
private const val WATCHED_MAX = 10

/** The clipboard's source id for the screenshot with MediaStore id [id] (see ClipboardHistory.addImage). */
private fun screenshotSource(id: Long) = "screenshot|$id".hashCode()

/**
 * Watches the photo library while the keyboard runs. Android doesn't say when a screenshot is
 * taken; it only saves it as a picture, which this sees (see [captureScreenshots]).
 */
internal fun ContinuumIME.newScreenshotObserver() = object : ContentObserver(main) {
    private val look = Runnable { captureScreenshots() }
    override fun onChange(selfChange: Boolean, uri: Uri?) {
        main.removeCallbacks(look)
        main.postDelayed(look, SCREENSHOT_SETTLE_MS)
    }
}

/**
 * Adds screenshots taken since the last look to the clipboard history, as copied pictures. Only
 * pictures in a "Screenshots" folder are looked at, and only their files are read: nothing else
 * in the photo library is opened, kept or sent anywhere. Taken while a password or private field
 * has focus, a screenshot is passed over.
 *
 * A screenshot put in the clipboard lately that is no longer in the photo library is taken out
 * of the clipboard ([REPLACED_WINDOW_S]): after an edit, only the edited picture stays.
 *
 * Which screenshots were already seen is kept in [SEEN] (the time and id of the
 * newest), so each is picked up once; the first look starts a minute back and switching the setting on
 * starts from then, so older screenshots never come in.
 */
internal fun ContinuumIME.captureScreenshots() {
    if (!clipboardOn || !screenshotsOn || !canSeeScreenshots()) return
    // The first look also takes a screenshot from just before it: often the one that set it off.
    val (seenTime, seenId) = screenshotsSeen() ?: startScreenshotsFrom(System.currentTimeMillis() / 1000 - FIRST_LOOK_BACK_S)
    val skip = privateField
    val resolver = contentResolver
    val nowS = System.currentTimeMillis() / 1000
    val watched = watchedScreenshots().filter { nowS - it.at <= REPLACED_WINDOW_S }
    DiskIo.executor.execute {
        // How the watched screenshots are now: gone from the photo library, or changed (null: can't ask).
        val now = runCatching { versions(resolver, watched.map { it.id }) }.getOrNull()
        val gone = if (now == null) emptyList() else watched.filter { it.id !in now }.map { it.id }
        val changed = if (now == null) emptyList() else watched.filter { w -> now[w.id].let { it != null && it != w.version } }
        val found = ArrayList<Watched>() // newest first; at = time added, in seconds
        runCatching {
            resolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DATE_ADDED, *VERSION_COLUMNS),
                "${MediaStore.Images.Media.BUCKET_DISPLAY_NAME} LIKE 'Screenshot%' AND " +
                    "${MediaStore.Images.Media.DATE_ADDED} >= ? AND ${MediaStore.Images.Media._ID} > ?",
                arrayOf(seenTime.toString(), seenId.toString()),
                "${MediaStore.Images.Media._ID} DESC",
            )?.use { c ->
                while (c.moveToNext() && found.size < SCREENSHOTS_AT_ONCE) found += Watched(c.getLong(0), c.getLong(1), version(c, 2))
            }
        }
        if (found.isEmpty() && gone.isEmpty() && changed.isEmpty()) return@execute
        main.post {
            var keep = watched.filter { it.id !in gone }.map { w -> now?.get(w.id)?.let { w.copy(version = it) } ?: w }
            var shown = false
            for (id in gone) shown = clipboard.removeImage(screenshotSource(id)) || shown
            // Edited in place: the clipboard's copy is swapped for the edited picture, where it was.
            for (w in changed) if (clipboard.hasImage(screenshotSource(w.id))) addPicture(screenshotUri(w.id), screenshotSource(w.id), replace = true)
            if (shown && view?.panel == KeyboardView.Panel.CLIPBOARD) showClips()
            if (found.isNotEmpty()) {
                val newest = found.first()
                seenStore().edit { putString(SEEN, "${newest.at}:${newest.id}") }
                if (!skip && clipboardOn && screenshotsOn) {
                    // Oldest first, so the newest ends up on top of the panel.
                    for (w in found.asReversed()) addPicture(screenshotUri(w.id), screenshotSource(w.id))
                    keep = keep + found.asReversed().map { it.copy(at = nowS) }
                }
            }
            watchScreenshots(keep.takeLast(WATCHED_MAX))
        }
    }
}

private fun screenshotUri(id: Long) = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)

/** A screenshot put in the clipboard: its MediaStore [id], when (seconds), and its file's [version]. */
private data class Watched(val id: Long, val at: Long, val version: String)

/** What tells an edited picture from the one copied: when its file last changed, and its size. */
private val VERSION_COLUMNS = arrayOf(MediaStore.Images.Media.DATE_MODIFIED, MediaStore.Images.Media.SIZE)

private fun version(c: android.database.Cursor, from: Int) = "${c.getLong(from)}/${c.getLong(from + 1)}"

/** The [version] of each of the screenshots [ids] still in the photo library (those gone are left out). */
private fun versions(resolver: ContentResolver, ids: List<Long>): Map<Long, String> {
    if (ids.isEmpty()) return emptyMap()
    val out = HashMap<Long, String>()
    resolver.query(
        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
        arrayOf(MediaStore.Images.Media._ID, *VERSION_COLUMNS),
        "${MediaStore.Images.Media._ID} IN (${ids.joinToString(",") { "?" }})",
        ids.map { it.toString() }.toTypedArray(),
        null,
    )?.use { c -> while (c.moveToNext()) out[c.getLong(0)] = version(c, 1) } ?: error("no answer")
    return out
}

/** Screenshots put in the clipboard lately, oldest first ("id:time:version", the version blank if not known). */
private fun ContinuumIME.watchedScreenshots(): List<Watched> =
    seenStore().getString(WATCHED, null).orEmpty().split(',').mapNotNull { entry ->
        val parts = entry.split(':')
        val id = parts.getOrNull(0)?.toLongOrNull() ?: return@mapNotNull null
        val at = parts.getOrNull(1)?.toLongOrNull() ?: return@mapNotNull null
        Watched(id, at, parts.getOrNull(2).orEmpty())
    }

private fun ContinuumIME.watchScreenshots(list: List<Watched>) =
    seenStore().edit { putString(WATCHED, list.joinToString(",") { "${it.id}:${it.at}:${it.version}" }) }

/** The newest screenshot already seen: its time added (seconds) and id; null before the first look. */
private fun ContinuumIME.screenshotsSeen(): Pair<Long, Long>? {
    val parts = seenStore().getString(SEEN, null)?.split(':') ?: return null
    val time = parts.getOrNull(0)?.toLongOrNull() ?: return null
    val id = parts.getOrNull(1)?.toLongOrNull() ?: return null
    return time to id
}

/** Screenshots added from [time] (seconds) on are picked up, older ones never; returns the new mark. */
internal fun ContinuumIME.startScreenshotsFrom(time: Long = System.currentTimeMillis() / 1000): Pair<Long, Long> {
    seenStore().edit { putString(SEEN, "$time:0") }
    return time to 0L
}

/**
 * Where [SEEN] is kept: a file of its own, not the settings, so noting a screenshot doesn't make
 * the keyboard read every setting again (and "Reset to defaults" leaves it alone).
 */
private fun Context.seenStore() = getSharedPreferences("screenshots", Context.MODE_PRIVATE)

/** "time:id" of the newest screenshot already looked at (see [captureScreenshots]). */
private const val SEEN = "seen"
/** "id:time:version,…" of the screenshots put in the clipboard lately (see [REPLACED_WINDOW_S]). */
private const val WATCHED = "watched"
