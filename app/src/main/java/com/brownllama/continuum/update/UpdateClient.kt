package com.brownllama.continuum.update

import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * The newest release on GitHub: its [version], its page, the link to its APK and to the
 * release's checksums ([sumsUrl], `SHA256SUMS.txt`), which the download is checked against.
 */
class Release(val version: String, val pageUrl: String, val apkUrl: String, val apkBytes: Long, val sumsUrl: String? = null)

/** Something went wrong with the check; [message] is for the log, the user gets a plain sentence. */
class UpdateException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Reads version numbers like "0.0.37" (a leading "v" is fine). */
object Versions {
    /** The numbers of [text], or null if it is not a plain dotted version. */
    fun parse(text: String?): List<Int>? {
        val parts = text?.trim()?.removePrefix("v")?.split('.') ?: return null
        if (parts.isEmpty() || parts.size > 4) return null
        return parts.map { it.toIntOrNull()?.takeIf { n -> n >= 0 } ?: return null }
    }

    /** Whether [latest] is a higher version than [installed]; false when either is not a version. */
    fun isNewer(installed: String?, latest: String?): Boolean {
        val a = parse(installed) ?: return false
        val b = parse(latest) ?: return false
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return y > x
        }
        return false
    }
}

/** The one thing the check needs from the network; replaced in tests. */
interface Transport {
    /** The text at an https [url] (at most [maxBytes] of it). */
    fun getText(url: String, maxBytes: Long): String

    /**
     * Copies what is at an https [url] into [out] (at most [maxBytes]), telling [progress] the bytes
     * so far; stops with [UpdateException] once [cancelled] says so.
     */
    fun download(url: String, out: OutputStream, maxBytes: Long, progress: (Long) -> Unit, cancelled: () -> Boolean)
}

/**
 * Asks GitHub for the newest release of the app and, when you tap Update, downloads its APK and
 * checks it against the release's SHA256SUMS.txt before Android's installer gets it ([Installer]).
 * Android also installs it only if it is signed with the same key as the app it replaces.
 *
 * Nothing is sent but the requests for the release and its files (no identifiers), and only when
 * the user asks. Calls block, so run them off the main thread.
 */
class UpdateClient(private val net: Transport = HttpsTransport) {
    /** The latest release, or [UpdateException] if it can't be read or has no APK. */
    fun latest(): Release = try {
        parseRelease(net.getText(LATEST_URL, MAX_JSON_BYTES))
    } catch (e: UpdateException) {
        throw e
    } catch (e: Exception) {
        throw UpdateException("could not read the latest release", e)
    }

    /**
     * Downloads [release]'s APK into [dest] and checks it against the release's SHA256SUMS.txt;
     * [dest] is deleted unless it matches. Throws [UpdateException] if anything is off.
     */
    fun download(release: Release, dest: File, progress: (Long) -> Unit = {}, cancelled: () -> Boolean = { false }): File {
        val sumsUrl = release.sumsUrl ?: throw UpdateException("the release has no $SUMS_NAME")
        dest.parentFile?.mkdirs()
        dest.delete()
        try {
            val expected = try {
                parseSums(net.getText(sumsUrl, MAX_SUMS_BYTES))
            } catch (e: UpdateException) {
                throw e
            } catch (e: Exception) {
                throw UpdateException("could not read $SUMS_NAME", e)
            }
            val digest = MessageDigest.getInstance("SHA-256")
            try {
                dest.outputStream().use { file ->
                    val out = object : OutputStream() {
                        override fun write(b: Int) { file.write(b); digest.update(b.toByte()) }
                        override fun write(b: ByteArray, off: Int, len: Int) { file.write(b, off, len); digest.update(b, off, len) }
                    }
                    net.download(release.apkUrl, out, MAX_APK_BYTES, progress, cancelled)
                }
            } catch (e: UpdateException) {
                throw e
            } catch (e: Exception) {
                throw UpdateException("could not download the update", e)
            }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            if (actual != expected) throw UpdateException("the download doesn't match $SUMS_NAME")
            return dest
        } catch (e: UpdateException) {
            dest.delete()
            throw e
        }
    }

    companion object {
        const val APK_NAME = "Continuum.apk"
        const val SUMS_NAME = "SHA256SUMS.txt"
        const val REPO = "brownLlama/continuum"
        const val LATEST_URL = "https://api.github.com/repos/$REPO/releases/latest"
        /** Only links into this repository's releases are ever opened. */
        private const val DOWNLOAD_PREFIX = "https://github.com/$REPO/releases/download/"
        private const val PAGE_PREFIX = "https://github.com/$REPO/releases/"
        private const val MAX_JSON_BYTES = 1L * 1024 * 1024
        private const val MAX_SUMS_BYTES = 64L * 1024
        private const val MAX_APK_BYTES = 200L * 1024 * 1024

        /** The APK's SHA-256 (lowercase hex) in a `sha256sum` listing. */
        fun parseSums(text: String): String {
            for (line in text.lineSequence()) {
                val parts = line.trim().split(Regex("\\s+"))
                if (parts.size == 2 && parts[1].removePrefix("*") == APK_NAME) {
                    val hash = parts[0].lowercase()
                    if (hash.length == 64 && hash.all { it in '0'..'9' || it in 'a'..'f' }) return hash
                }
            }
            throw UpdateException("$SUMS_NAME has no hash for $APK_NAME")
        }

        /** Reads GitHub's "latest release" answer. */
        fun parseRelease(json: String): Release {
            val o = try { JSONObject(json) } catch (e: org.json.JSONException) { throw UpdateException("unreadable answer", e) }
            val tag = o.optString("tag_name")
            if (Versions.parse(tag) == null) throw UpdateException("odd version: $tag")
            val page = o.optString("html_url").takeIf { it.startsWith(PAGE_PREFIX) } ?: "${PAGE_PREFIX}latest"
            var apk: String? = null
            var sums: String? = null
            var size = -1L
            val assets = o.optJSONArray("assets")
            for (i in 0 until (assets?.length() ?: 0)) {
                val a = assets!!.getJSONObject(i)
                val url = a.optString("browser_download_url")
                if (!url.startsWith(DOWNLOAD_PREFIX)) continue
                when (a.optString("name")) {
                    APK_NAME -> {
                        apk = url
                        size = a.optLong("size", -1L)
                    }
                    SUMS_NAME -> sums = url
                }
            }
            return Release(tag.removePrefix("v"), page, apk ?: throw UpdateException("the release has no $APK_NAME"), size, sums)
        }
    }
}

/** The real network: https only, with timeouts and a cap on size. */
object HttpsTransport : Transport {
    private const val TIMEOUT_MS = 15_000

    override fun getText(url: String, maxBytes: Long): String {
        val c = open(url)
        try {
            if (c.responseCode !in 200..299) throw UpdateException("HTTP ${c.responseCode}")
            return String(readCapped(c.inputStream, maxBytes), Charsets.UTF_8)
        } finally {
            c.disconnect()
        }
    }

    override fun download(url: String, out: OutputStream, maxBytes: Long, progress: (Long) -> Unit, cancelled: () -> Boolean) {
        val c = open(url)
        try {
            if (c.responseCode !in 200..299) throw UpdateException("HTTP ${c.responseCode}")
            // GitHub sends the file from its download host: still https, or nothing is read.
            if (c.url.protocol != "https") throw UpdateException("redirected away from https")
            val buf = ByteArray(64 * 1024)
            var total = 0L
            c.inputStream.use { input ->
                while (true) {
                    if (cancelled()) throw UpdateException("cancelled")
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > maxBytes) throw UpdateException("download too large")
                    out.write(buf, 0, n)
                    progress(total)
                }
            }
        } finally {
            c.disconnect()
        }
    }

    private fun open(url: String): HttpURLConnection {
        require(runCatching { URL(url).protocol == "https" }.getOrDefault(false)) { "not an https URL" }
        return (URL(url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            // GitHub wants a user agent; this says nothing about the phone or its owner.
            setRequestProperty("User-Agent", "Continuum-update-check")
            if (url.startsWith("https://api.github.com/")) setRequestProperty("Accept", "application/vnd.github+json")
        }
    }

    private fun readCapped(input: InputStream, max: Long): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8 * 1024)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > max) throw UpdateException("answer too large")
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}
