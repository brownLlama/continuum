package com.brownllama.continuum.update

import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.text.format.Formatter
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.net.toUri
import com.brownllama.continuum.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.concurrent.Executor

/**
 * Settings → Check for updates: looks for a newer release on GitHub and says so. "Update" downloads
 * the release's APK, checks it against the release's SHA256SUMS.txt and hands it to Android's
 * installer, which asks you to confirm ([Installer]). The first time, Android asks you to allow
 * Continuum to install its updates. Runs only when the user taps the row, and can be cancelled.
 */
class UpdateFlow(
    private val activity: AppCompatActivity,
    private val client: UpdateClient = UpdateClient(),
    private val io: Executor = Executor { Thread(it, "update").apply { isDaemon = true }.start() },
    private val installed: String? = Updater.installedVersion(activity),
    private val open: (String) -> Unit = { url -> activity.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) },
    private val mayInstall: () -> Boolean = { Installer.mayInstall(activity) },
    private val askToAllow: () -> Unit = { Installer.askToAllow(activity) },
    private val apkFile: java.io.File = Installer.apkFile(activity),
    private val install: (java.io.File) -> Unit = { Installer.install(activity.applicationContext, it) },
) {
    private val main = Handler(Looper.getMainLooper())
    private var dialog: AlertDialog? = null
    @Volatile private var cancelled = false

    fun start() {
        cancelled = false
        working(activity.getString(R.string.update_checking), null)
        io.execute {
            val result = runCatching { client.latest() }
            main.post { if (usable()) result.fold(::onLatest) { fail() } }
        }
    }

    private fun usable() = !cancelled && !activity.isFinishing && !activity.isDestroyed

    private fun onLatest(release: Release) {
        dismiss()
        if (!Versions.isNewer(installed, release.version)) {
            MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.update_latest_title)
                .setMessage(activity.getString(R.string.update_latest_message, installed ?: "?"))
                .setPositiveButton(android.R.string.ok, null)
                .show().also { dialog = it }
            return
        }
        val size = if (release.apkBytes > 0) Formatter.formatShortFileSize(activity, release.apkBytes) else "?"
        MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.update_available_title, release.version))
            .setMessage(activity.getString(R.string.update_available_message, installed ?: "?", size))
            .setPositiveButton(R.string.update_install) { _, _ -> update(release) }
            .setNegativeButton(R.string.update_later, null)
            .setNeutralButton(R.string.update_whats_new) { _, _ -> runCatching { open(release.pageUrl) } }
            .show().also { dialog = it }
    }

    /** Downloads and checks [release]'s APK, then hands it to Android's installer. */
    private fun update(release: Release) {
        if (!mayInstall()) {
            runCatching { askToAllow() }
            MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.update_allow_title)
                .setMessage(R.string.update_allow_message)
                .setPositiveButton(android.R.string.ok, null)
                .show().also { dialog = it }
            return
        }
        cancelled = false
        val bar = working(activity.getString(R.string.update_downloading, release.version), release.apkBytes)
        io.execute {
            val result = runCatching {
                val apk = client.download(
                    release, apkFile,
                    progress = { done -> main.post { bar.progress = percent(done, release.apkBytes) } },
                    cancelled = { cancelled },
                )
                if (!cancelled) install(apk)
            }
            apkFile.takeIf { result.isFailure || cancelled }?.delete()
            main.post {
                if (!usable()) return@post
                dismiss()
                result.exceptionOrNull()?.let { fail(R.string.update_download_failed) }
            }
        }
    }

    private fun percent(done: Long, total: Long) = if (total > 0) (done * 100 / total).toInt().coerceIn(0, 100) else 0

    private fun fail(message: Int = R.string.update_check_failed) {
        dismiss()
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.update_failed_title)
            .setMessage(message)
            .setPositiveButton(android.R.string.ok, null)
            .show().also { dialog = it }
    }

    /**
     * A dialog with [text], a progress bar (sliding, or filling up for a download of [bytes]), and
     * Cancel. Returns the bar.
     */
    private fun working(text: String, bytes: Long?): ProgressBar {
        dismiss()
        val pad = (24 * activity.resources.displayMetrics.density).toInt()
        val message = TextView(activity).apply { this.text = text }
        val progress = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = bytes == null || bytes <= 0
            max = 100
        }
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(pad, pad / 2, pad, 0)
            addView(message, LinearLayout.LayoutParams(-1, -2))
            addView(progress, LinearLayout.LayoutParams(-1, -2).apply { topMargin = pad / 2 })
        }
        dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.update_title)
            .setView(box)
            .setNegativeButton(android.R.string.cancel) { _, _ -> cancelled = true }
            .setOnCancelListener { cancelled = true }
            .show()
        return progress
    }

    private fun dismiss() {
        dialog?.dismiss()
        dialog = null
    }
}
