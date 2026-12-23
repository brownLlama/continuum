package com.brownllama.continuum

import android.content.SharedPreferences
import androidx.core.content.edit
import com.brownllama.continuum.prediction.Language
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * A backup in one file locked with a password, to restore here or on another phone: the learned words of both
 * languages, what the next-word networks learned, how the user taps, the emoji used, the typing statistics, and the
 * settings (the text shortcuts and the KLIPY key among them). Not the clipboard.
 *
 * The file: [MAGIC], a version, the PBKDF2 rounds, a salt and an IV, then a ZIP (settings.json and files/…) locked with
 * AES-256-GCM, its key made from the password by PBKDF2 with HMAC-SHA256; the header is checked along with it.
 */
internal object Backup {
    private val MAGIC = "CNTMBAK1".toByteArray()
    private const val VERSION = 1
    /** PBKDF2 rounds: about a second on a phone, so guessing passwords is slow. */
    const val ROUNDS = 600_000
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    /** The most a backup may unpack to: far more than the files ever hold. */
    private const val MOST_BYTES = 64L shl 20
    /** Passwords shorter than this are refused when saving. */
    const val MIN_PASSWORD = 8

    /** The files a backup holds, in the app's files folder. */
    val FILES: List<String> = Language.entries.flatMap { listOf(it.userFile, it.mineFile) } +
        listOf("touch_model.tsv", "emoji_usage.tsv", "typing_stats.tsv")

    /** Settings that stay this phone's own: requests to the keyboard, its anonymous GIF ID, photo access, its backups. */
    val OWN = setOf(Prefs.CLEAR_LEARNED, Prefs.GIF_CUSTOMER_ID, Prefs.SCREENSHOTS, Prefs.BACKUP_SAVED_AT, Prefs.BACKUP_DUE)

    /** Where a restored backup waits for the app's next start ([applyStaged]), and its list of files. */
    private const val STAGED = "restore"
    private const val LIST = "files.txt"
    private const val SAVED_AT = "saved_at"

    /** The password is wrong, or the file was changed or damaged (AES-GCM can't tell which). */
    class WrongPassword : Exception()
    class NotABackup : Exception()

    /** What a backup holds: the settings, its files by name, and when it was saved (ms). */
    class Contents(val prefs: Map<String, Any>, val files: Map<String, ByteArray>, val savedAt: Long)

    /** Writes a backup of [prefs] and the [FILES] in [dir] to [out], locked with [password]. */
    fun write(dir: File, prefs: Map<String, *>, password: CharArray, out: OutputStream, rounds: Int = ROUNDS, now: Long = System.currentTimeMillis()) {
        val plain = ByteArrayOutputStream()
        ZipOutputStream(plain).use { z ->
            z.putNextEntry(ZipEntry("settings.json"))
            z.write(settingsJson(prefs, now).toByteArray())
            z.closeEntry()
            for (name in FILES) {
                val f = File(dir, name)
                if (!f.isFile) continue
                z.putNextEntry(ZipEntry("files/$name"))
                f.inputStream().use { it.copyTo(z) }
                z.closeEntry()
            }
        }
        val random = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        val head = header(rounds, salt, iv)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(password, salt, rounds), GCMParameterSpec(TAG_BITS, iv))
        cipher.updateAAD(head)
        out.write(head)
        out.write(cipher.doFinal(plain.toByteArray()))
        out.flush()
    }

    /** Reads a backup locked with [password]. */
    fun read(input: InputStream, password: CharArray): Contents {
        val d = DataInputStream(input.buffered())
        val rounds: Int
        val salt = ByteArray(SALT_BYTES)
        val iv = ByteArray(IV_BYTES)
        try {
            val magic = ByteArray(MAGIC.size).also(d::readFully)
            if (!magic.contentEquals(MAGIC) || d.readInt() != VERSION) throw NotABackup()
            rounds = d.readInt()
            if (rounds !in 1..10 * ROUNDS) throw NotABackup()
            d.readFully(salt)
            d.readFully(iv)
        } catch (_: EOFException) {
            throw NotABackup()
        }
        val body = d.readBytes()
        val plain = try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(password, salt, rounds), GCMParameterSpec(TAG_BITS, iv))
            cipher.updateAAD(header(rounds, salt, iv))
            cipher.doFinal(body)
        } catch (_: AEADBadTagException) {
            throw WrongPassword()
        } catch (_: GeneralSecurityException) {
            throw NotABackup()
        }
        var prefs: Map<String, Any> = emptyMap()
        var savedAt = 0L
        val files = HashMap<String, ByteArray>()
        var total = 0L
        ZipInputStream(plain.inputStream()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                val bytes = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                while (true) {
                    val n = z.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > MOST_BYTES) throw NotABackup()
                    bytes.write(buf, 0, n)
                }
                when {
                    e.name == "settings.json" -> {
                        val json = JSONObject(bytes.toString(Charsets.UTF_8.name()))
                        savedAt = json.optLong(SAVED_AT)
                        prefs = settingsOf(json.getJSONObject("settings"))
                    }
                    // Only the files a backup may hold, by name: nothing lands anywhere else.
                    e.name.startsWith("files/") && e.name.removePrefix("files/") in FILES -> files[e.name.removePrefix("files/")] = bytes.toByteArray()
                }
            }
        }
        return Contents(prefs, files, savedAt)
    }

    /**
     * Restores [c]: its settings now (this phone's [OWN] ones stay), its files into a folder in [dir] that the app's
     * next start moves into place ([applyStaged]), before anything reads them. The caller then starts the app again.
     */
    fun stage(dir: File, prefs: SharedPreferences, c: Contents, now: Long = System.currentTimeMillis()) {
        val staged = File(dir, STAGED)
        staged.deleteRecursively()
        staged.mkdirs()
        for ((name, bytes) in c.files) if (!DiskIo.replace(File(staged, name)) { it.write(bytes) }) throw IOException("could not write $name")
        // Written last: a folder without it is a restore that didn't finish, and is dropped.
        if (!DiskIo.replace(File(staged, LIST)) { it.write(c.files.keys.joinToString("\n").toByteArray()) }) throw IOException("could not write the list")
        // Written now (commit): the app is stopped right after.
        prefs.edit(commit = true) {
            for (k in prefs.all.keys) if (k !in OWN) remove(k)
            for ((k, v) in c.prefs) {
                if (k in OWN) continue
                @Suppress("UNCHECKED_CAST")
                when (v) {
                    is Boolean -> putBoolean(k, v)
                    is Int -> putInt(k, v)
                    is Long -> putLong(k, v)
                    is Float -> putFloat(k, v)
                    is String -> putString(k, v)
                    is Set<*> -> putStringSet(k, v as Set<String>)
                }
            }
            // Nothing learned since is missing from a backup yet: the reminder starts counting again.
            putLong(Prefs.BACKUP_DUE, now + BackupReminder.EVERY_MS)
        }
    }

    /** Moves a restored backup's files into place ([stage]); files it doesn't have go. Safe to run again after a crash. */
    @Synchronized
    fun applyStaged(dir: File) {
        val staged = File(dir, STAGED)
        if (!staged.exists()) return
        val list = File(staged, LIST)
        if (!list.exists()) {
            staged.deleteRecursively()
            return
        }
        val names = list.readLines().filter { it.isNotEmpty() }.toSet()
        for (name in FILES) {
            val from = File(staged, name)
            val to = File(dir, name)
            when {
                from.exists() -> if (!from.renameTo(to)) {
                    to.delete()
                    from.renameTo(to)
                }
                // Not in the backup: the phone's own goes too. (In it but moved already: kept.)
                name !in names -> to.delete()
            }
        }
        staged.deleteRecursively()
    }

    /** The PBKDF2-HMAC-SHA256 key for [password] and [salt]. */
    private fun key(password: CharArray, salt: ByteArray, rounds: Int): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, rounds, 256)
        try {
            return SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    private fun header(rounds: Int, salt: ByteArray, iv: ByteArray): ByteArray = ByteArrayOutputStream().also {
        DataOutputStream(it).apply {
            write(MAGIC)
            writeInt(VERSION)
            writeInt(rounds)
            write(salt)
            write(iv)
            flush()
        }
    }.toByteArray()

    /** The settings as JSON, each value with its type: ["b", true], ["s", "text"], ["set", [...]]. */
    private fun settingsJson(prefs: Map<String, *>, now: Long): String {
        val settings = JSONObject()
        for ((k, v) in prefs) {
            if (k in OWN) continue
            val typed = when (v) {
                is Boolean -> JSONArray().put("b").put(v)
                is Int -> JSONArray().put("i").put(v)
                is Long -> JSONArray().put("l").put(v)
                is Float -> JSONArray().put("f").put(v.toDouble())
                is String -> JSONArray().put("s").put(v)
                is Set<*> -> JSONArray().put("set").put(JSONArray(v.map { it.toString() }))
                else -> continue
            }
            settings.put(k, typed)
        }
        return JSONObject().put("version", VERSION).put(SAVED_AT, now).put("settings", settings).toString()
    }

    private fun settingsOf(json: JSONObject): Map<String, Any> {
        val out = HashMap<String, Any>()
        for (k in json.keys()) {
            val a = json.optJSONArray(k) ?: continue
            out[k] = when (a.optString(0)) {
                "b" -> a.getBoolean(1)
                "i" -> a.getInt(1)
                "l" -> a.getLong(1)
                "f" -> a.getDouble(1).toFloat()
                "s" -> a.getString(1)
                "set" -> a.getJSONArray(1).let { s -> (0 until s.length()).mapTo(HashSet()) { s.getString(it) } }
                else -> continue
            }
        }
        return out
    }
}

/**
 * Settings' reminder to save a backup ([Backup]): a month after the last one was saved here, or after the first month
 * the settings were opened in; "Later" asks again a week on.
 */
internal object BackupReminder {
    private const val DAY_MS = 24L * 60 * 60 * 1000
    const val EVERY_MS = 30 * DAY_MS
    const val LATER_MS = 7 * DAY_MS

    /** Whether to remind at [now]; asked for the first time, it starts counting instead. */
    fun due(prefs: SharedPreferences, now: Long): Boolean {
        val due = prefs.getLong(Prefs.BACKUP_DUE, 0L)
        if (due == 0L) {
            prefs.edit { putLong(Prefs.BACKUP_DUE, now + EVERY_MS) }
            return false
        }
        return now >= due
    }

    /** A backup was saved at [now]. */
    fun saved(prefs: SharedPreferences, now: Long) = prefs.edit {
        putLong(Prefs.BACKUP_SAVED_AT, now)
        putLong(Prefs.BACKUP_DUE, now + EVERY_MS)
    }

    /** "Later": asked again in a week. */
    fun later(prefs: SharedPreferences, now: Long) = prefs.edit { putLong(Prefs.BACKUP_DUE, now + LATER_MS) }

    /** When the last backup was saved on this phone (ms), or null for none. */
    fun lastSaved(prefs: SharedPreferences): Long? = prefs.getLong(Prefs.BACKUP_SAVED_AT, 0L).takeIf { it > 0 }

    /** Whole days from [from] to [now]. */
    fun days(from: Long, now: Long): Int = ((now - from) / DAY_MS).toInt().coerceAtLeast(0)
}
