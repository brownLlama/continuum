package com.brownllama.continuum

import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.text.InputType
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.preference.PreferenceManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.Executor

/**
 * Settings → Save a backup / Restore a backup ([Backup]): the file is picked first (by the settings), then the password
 * asked for; locking and unlocking take about a second, off the main thread.
 */
internal class BackupFlow(
    private val activity: AppCompatActivity,
    private val io: Executor = Executor { Thread(it, "backup").apply { isDaemon = true }.start() },
    /** A backup was saved (the main page shows when). */
    private val onSaved: () -> Unit = {},
) {
    private val main = Handler(Looper.getMainLooper())
    private val prefs = PreferenceManager.getDefaultSharedPreferences(activity)

    /** Saves a backup to [uri], locked with a password asked for now (twice). */
    fun save(uri: Uri) = askPassword(R.string.backup_lock_title, twice = true) { password ->
        // Everything the keyboard learned so far goes in.
        val saved = ContinuumIME.running?.get()?.saveEverything()
        val settings = prefs.all
        val dir = activity.filesDir
        val resolver = activity.contentResolver
        val busy = busy(R.string.backup_locking)
        io.execute {
            val ok = runCatching {
                saved?.invoke() ?: DiskIo.drain()
                // "wt" empties a file written over; a few storage apps only take "w" (the file is new anyway).
                val out = runCatching { resolver.openOutputStream(uri, "wt") }.getOrNull() ?: resolver.openOutputStream(uri, "w")
                out!!.use { Backup.write(dir, settings, password, it) }
            }.isSuccess
            password.fill(' ')
            main.post {
                busy.dismiss()
                toast(if (ok) R.string.backup_saved else R.string.backup_failed)
                if (ok) {
                    BackupReminder.saved(prefs, System.currentTimeMillis())
                    onSaved()
                }
            }
        }
    }

    /** Reads the backup at [uri] with a password asked for now, and asks before restoring it. */
    fun restore(uri: Uri) = askPassword(R.string.restore_unlock_title, twice = false) { password ->
        val resolver = activity.contentResolver
        val busy = busy(R.string.restore_unlocking)
        io.execute {
            val read = runCatching { resolver.openInputStream(uri)!!.use { Backup.read(it, password) } }
            password.fill(' ')
            main.post {
                busy.dismiss()
                read.fold(::confirm) { e ->
                    toast(
                        when (e) {
                            is Backup.WrongPassword -> R.string.restore_wrong
                            is Backup.NotABackup -> R.string.restore_not
                            else -> R.string.restore_failed
                        },
                    )
                }
            }
        }
    }

    /** Asks before [c] replaces what was learned here; then restores it and starts the app again. */
    private fun confirm(c: Backup.Contents) {
        if (activity.isFinishing || activity.isDestroyed) return
        val saved = if (c.savedAt > 0) DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(c.savedAt)) else "?"
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.restore_confirm_title)
            .setMessage(activity.getString(R.string.restore_confirm_message, saved))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.restore_confirm) { _, _ ->
                // Not written (no room left?): nothing here has changed.
                if (runCatching { Backup.stage(activity.filesDir, prefs, c) }.isFailure) return@setPositiveButton toast(R.string.restore_failed)
                // Nothing still in memory may outlive the restore: the app starts again, and its files go in first.
                activity.startActivity(
                    Intent(activity, SettingsActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                        .putExtra(SettingsActivity.EXTRA_RESTORED, true),
                )
                Process.killProcess(Process.myPid())
            }
            .show()
    }

    /** Asks for a password ([twice] to save: typed again, and at least [Backup.MIN_PASSWORD] characters), then [then]. */
    private fun askPassword(title: Int, twice: Boolean, then: (CharArray) -> Unit) {
        val pad = (20 * activity.resources.displayMetrics.density).toInt()
        fun field(hint: Int) = EditText(activity).apply {
            setHint(hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            isSingleLine = true
        }
        val first = field(R.string.backup_password)
        val second = field(R.string.backup_password_again)
        val error = TextView(activity).apply { setTextColor(activity.getColor(android.R.color.holo_red_dark)) }
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
            addView(first, LinearLayout.LayoutParams(-1, -2))
            if (twice) addView(second, LinearLayout.LayoutParams(-1, -2))
            addView(error, LinearLayout.LayoutParams(-1, -2))
        }
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(title)
            .setMessage(if (twice) R.string.backup_lock_message else R.string.restore_unlock_message)
            .setView(box)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok, null)
            .show()
        // Checked before the dialog closes, so a mistake can be put right.
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val p = first.text.toString()
            val problem = when {
                twice && p.length < Backup.MIN_PASSWORD ->
                    activity.resources.getQuantityString(R.plurals.backup_password_short, Backup.MIN_PASSWORD, Backup.MIN_PASSWORD)
                twice && p != second.text.toString() -> activity.getString(R.string.backup_password_differs)
                p.isEmpty() -> activity.resources.getQuantityString(R.plurals.backup_password_short, 1, 1)
                else -> null
            }
            if (problem != null) {
                error.text = problem
                return@setOnClickListener
            }
            dialog.dismiss()
            then(p.toCharArray())
        }
    }

    /** A dialog saying what is being done, until dismissed. */
    private fun busy(message: Int): AlertDialog {
        val pad = (24 * activity.resources.displayMetrics.density).toInt()
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(pad, pad, pad, pad / 2)
            addView(TextView(activity).apply { setText(message) }, LinearLayout.LayoutParams(-1, -2))
            addView(
                ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply { isIndeterminate = true },
                LinearLayout.LayoutParams(-1, -2).apply { topMargin = pad / 2 },
            )
        }
        return MaterialAlertDialogBuilder(activity).setView(box).setCancelable(false).show()
    }

    private fun toast(message: Int) = Toast.makeText(activity, message, Toast.LENGTH_LONG).show()
}
