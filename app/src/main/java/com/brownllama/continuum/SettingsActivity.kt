package com.brownllama.continuum

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.InputFilter
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.edit
import androidx.core.os.bundleOf
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.preference.EditTextPreference
import androidx.preference.MultiSelectListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.PreferenceGroup
import com.brownllama.continuum.keyboard.AnimalActs
import com.brownllama.continuum.keyboard.Effect
import com.brownllama.continuum.keyboard.Species
import com.brownllama.continuum.prediction.Language
import com.brownllama.continuum.prediction.Mode
import com.brownllama.continuum.stats.TypingStats
import com.brownllama.continuum.update.UpdateFlow
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.textfield.TextInputLayout
import java.io.File
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date

/** The app's launcher screen. */
class SettingsActivity : AppCompatActivity(), PreferenceFragmentCompat.OnPreferenceStartFragmentCallback {

    private lateinit var toolbar: MaterialToolbar

    /** Asks for photo access (Screenshots in clipboard); the Typing page then shows whether it was given. */
    private val screenshotAccess = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        screenshotsStore().edit { putBoolean(ASKED, true) }
        (supportFragmentManager.findFragmentById(R.id.prefs) as? ScreenFragment)?.showScreenshotAccess()
    }

    /** Settings → Save a backup / Restore a backup: the file is picked here, then [BackupFlow] asks for the password. */
    private val backups by lazy { BackupFlow(this, onSaved = ::refreshMenu) }

    /** The main page's summaries again (e.g. when the last backup was saved). */
    private fun refreshMenu() {
        (supportFragmentManager.findFragmentById(R.id.prefs) as? ScreenFragment)?.refreshMenu()
    }

    /** Starts saving a backup: the file is picked first. */
    internal fun startBackup() = saveBackup.launch("continuum-backup-${java.time.LocalDate.now()}.continuum")
    internal val saveBackup = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        uri?.let(backups::save)
    }
    internal val openBackup = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(backups::restore)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // A backup restored just before the app started again: in place before anything is read.
        Backup.applyStaged(filesDir)
        if (savedInstanceState == null && intent.getBooleanExtra(EXTRA_RESTORED, false)) {
            Toast.makeText(this, R.string.restored, Toast.LENGTH_LONG).show()
        }
        val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(this)
        Prefs.migrateAnimals(prefs)
        keepScreenshotsOn(prefs)
        setContentView(R.layout.activity_settings)
        toolbar = findViewById(R.id.toolbar)
        toolbar.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }
        findViewById<Button>(R.id.enable).setOnClickListener {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        }
        findViewById<Button>(R.id.select).setOnClickListener {
            (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
        }
        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction().replace(R.id.prefs, ScreenFragment.of(ScreenFragment.ROOT)).commit()
        }
        supportFragmentManager.addOnBackStackChangedListener { updateToolbar() }
        updateToolbar()
    }

    /** Where it is noted that photo access was asked for once (shared with the keyboard's screenshot mark). */
    private fun screenshotsStore() = getSharedPreferences("screenshots", MODE_PRIVATE)

    /** Asks Android for photo access. */
    fun askForScreenshots() {
        val refusedForGood = screenshotsStore().getBoolean(ASKED, false) &&
            !shouldShowRequestPermissionRationale(SCREENSHOT_PERMISSION)
        if (!refusedForGood) return screenshotAccess.launch(SCREENSHOT_PERMISSION)
        Toast.makeText(this, R.string.screenshots_settings, Toast.LENGTH_LONG).show()
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
    }

    /** A menu row (a Preference with app:fragment) was tapped: open its page. */
    override fun onPreferenceStartFragment(caller: PreferenceFragmentCompat, pref: Preference): Boolean {
        val fragment: Fragment = when (pref.fragment) {
            ScreenFragment::class.java.name -> ScreenFragment.of(pref.key)
            else -> supportFragmentManager.fragmentFactory.instantiate(classLoader, pref.fragment ?: return false)
        }
        supportFragmentManager.beginTransaction()
            .replace(R.id.prefs, fragment)
            .addToBackStack(pref.title?.toString())
            .commit()
        return true
    }

    /** The open page's title, with a back arrow below the main menu. */
    private fun updateToolbar() {
        val depth = supportFragmentManager.backStackEntryCount
        toolbar.title = if (depth == 0) getString(R.string.app_name) else supportFragmentManager.getBackStackEntryAt(depth - 1).name
        // The main page's title is a headline; a page's, a title beside its back arrow.
        toolbar.setTitleTextAppearance(
            this,
            if (depth == 0) com.google.android.material.R.style.TextAppearance_Material3_HeadlineMedium
            else com.google.android.material.R.style.TextAppearance_Material3_TitleLarge,
        )
        if (depth == 0) toolbar.navigationIcon = null else toolbar.setNavigationIcon(R.drawable.ic_back)
    }

    override fun onResume() {
        super.onResume()
        updateStatus()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) updateStatus() // e.g. after the system keyboard picker closes
    }

    /** Shows the setup card until Continuum is the current keyboard, with only the step still needed. */
    private fun updateStatus() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        val enabled = imm.enabledInputMethodList.any { it.packageName == packageName }
        val current = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            ?.startsWith("$packageName/") == true
        findViewById<View>(R.id.setup_card).visibility = if (current) View.GONE else View.VISIBLE
        findViewById<View>(R.id.enable).visibility = if (enabled) View.GONE else View.VISIBLE
        findViewById<TextView>(R.id.status).setText(if (enabled) R.string.status_enabled else R.string.status_disabled)
    }

    /** One settings page, chosen by the "screen" argument (a key of [SCREENS]). */
    class ScreenFragment : PreferenceFragmentCompat() {
        private val screen get() = requireArguments().getString(ARG_SCREEN) ?: ROOT

        override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
            setPreferencesFromResource(SCREENS.getValue(screen), rootKey)
            alignTitles(preferenceScreen)
            when (screen) {
                "typing" -> {
                    findPreference<Preference>("clear_learned_action")?.setOnPreferenceClickListener {
                        confirmForget()
                        true
                    }
                    findPreference<Preference>("screenshots_permission")?.setOnPreferenceClickListener {
                        (requireActivity() as SettingsActivity).askForScreenshots()
                        true
                    }
                    findPreference<Preference>(Prefs.SCREENSHOTS)?.setOnPreferenceChangeListener { _, on ->
                        // Switched on without access: ask for it right away.
                        if (on == true && !requireContext().canSeeScreenshots()) {
                            (requireActivity() as SettingsActivity).askForScreenshots()
                        }
                        view?.post { showScreenshotAccess() }
                        true
                    }
                    findPreference<Preference>(Prefs.CLIPBOARD)?.setOnPreferenceChangeListener { _, _ ->
                        view?.post { showScreenshotAccess() }
                        true
                    }
                }
                ROOT -> {
                    findPreference<Preference>("backup_save")?.setOnPreferenceClickListener {
                        (requireActivity() as SettingsActivity).startBackup()
                        true
                    }
                    findPreference<Preference>("backup_reminder")?.setOnPreferenceClickListener {
                        confirmBackup()
                        true
                    }
                    findPreference<Preference>("backup_restore")?.setOnPreferenceClickListener {
                        (requireActivity() as SettingsActivity).openBackup.launch(arrayOf("*/*"))
                        true
                    }
                    findPreference<Preference>("reset")?.setOnPreferenceClickListener {
                        confirmReset()
                        true
                    }
                    findPreference<Preference>("update")?.setOnPreferenceClickListener {
                        UpdateFlow(requireActivity() as AppCompatActivity).start()
                        true
                    }
                    findPreference<Preference>("version")?.summary = runCatching {
                        requireContext().packageManager.getPackageInfo(requireContext().packageName, 0).versionName
                    }.getOrNull()
                }
                "animation" -> {
                    findPreference<MultiSelectListPreference>(Prefs.ANIMAL_KINDS)?.summaryProvider =
                        Preference.SummaryProvider<MultiSelectListPreference> { p ->
                            // The picked animals, in the list's order.
                            p.entryValues.indices.filter { p.entryValues[it] in p.values }.map { p.entries[it] }
                                .joinToString(", ").ifEmpty { getString(R.string.pref_animal_kinds_none) }
                        }
                    findPreference<MultiSelectListPreference>(Prefs.ANIMAL_ACTS)?.summaryProvider =
                        Preference.SummaryProvider<MultiSelectListPreference> { p ->
                            // The picked acts, in the list's order; all of them (the default) said so.
                            val picked = p.entryValues.indices.filter { p.entryValues[it] in p.values }
                            when (picked.size) {
                                0 -> getString(R.string.pref_animal_acts_none)
                                p.entryValues.size -> getString(R.string.pref_animal_acts_all)
                                else -> picked.joinToString(", ") { p.entries[it] }
                            }
                        }
                    findPreference<MultiSelectListPreference>(Prefs.ANIMAL_CARS)?.summaryProvider =
                        Preference.SummaryProvider<MultiSelectListPreference> { p ->
                            // The picked cars, in the list's order; all of them (the default) said so.
                            val picked = p.entryValues.indices.filter { p.entryValues[it] in p.values }
                            when (picked.size) {
                                0 -> getString(R.string.pref_animal_cars_none)
                                p.entryValues.size -> getString(R.string.pref_animal_acts_all)
                                else -> picked.joinToString(", ") { p.entries[it] }
                            }
                        }
                }
                "seasons_page" -> findPreference<Preference>("season_try_now")?.setOnPreferenceClickListener {
                    pickSeasonEffect()
                    true
                }
                "shortcuts" -> {
                    findPreference<Preference>("shortcut_add")?.setOnPreferenceClickListener {
                        editShortcut(null)
                        true
                    }
                    showShortcuts()
                }
                "stats" -> findPreference<Preference>("stats_reset")?.setOnPreferenceClickListener {
                    confirmStatsReset()
                    true
                }
                "gifs" -> findPreference<EditTextPreference>(Prefs.KLIPY_KEY)?.apply {
                    // Show whether a key is set, not the key itself.
                    summaryProvider = Preference.SummaryProvider<EditTextPreference> {
                        getString(if (it.text.isNullOrBlank()) R.string.pref_klipy_key_unset else R.string.pref_klipy_key_set)
                    }
                    setOnBindEditTextListener {
                        it.isSingleLine = true
                        it.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                    }
                }
            }
        }

        override fun onResume() {
            super.onResume()
            if (screen == ROOT) updateMenuSummaries()
            if (screen == "stats") showStats()
            showScreenshotAccess() // e.g. back from the app's system page
        }

        /** The Typing page's "Allow photo access" row: shown while screenshots are wanted but can't be seen. */
        fun showScreenshotAccess() {
            val row = findPreference<Preference>("screenshots_permission") ?: return
            row.isVisible = prefs.getBoolean(Prefs.CLIPBOARD, Prefs.CLIPBOARD_DEFAULT) &&
                prefs.getBoolean(Prefs.SCREENSHOTS, Prefs.SCREENSHOTS_DEFAULT) &&
                !requireContext().canSeeScreenshots()
        }

        /** Fills the statistics page: per mode, the last 7 days and everything since counting began. */
        private fun showStats() {
            val stats = TypingStats.get(requireContext())
            // Before anything was counted, counting starts today.
            val day = stats.since.takeIf { it > 0 } ?: (System.currentTimeMillis() / DAY_MS).toInt()
            val since = DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(day * DAY_MS))
            findPreference<PreferenceGroup>("stats_all")?.title = getString(R.string.stats_since, since)
            fill("stats_week", stats.counts(WEEK))
            fill("stats_all", stats.counts(null))
        }

        /** Fills group [key] with one row per count in [counts]. */
        private fun fill(key: String, counts: Map<Mode, TypingStats.Counts>) {
            val group = findPreference<PreferenceGroup>(key) ?: return
            group.removeAll()
            val n = NumberFormat.getIntegerInstance()
            // Adds a row that only shows a value.
            fun row(title: String, summary: String?) = group.addPreference(
                Preference(requireContext()).apply {
                    this.title = title
                    this.summary = summary
                    isSelectable = false
                    isPersistent = false
                    isIconSpaceReserved = false
                },
            )
            var any = false
            for (mode in Mode.entries) {
                val c = counts[mode] ?: continue
                if (c.words == 0L && c.predictions == 0L) continue
                any = true
                val name = getString(if (mode == Mode.MINI) R.string.stats_mode_mini else R.string.stats_mode_full)
                val lines = ArrayList<String>()
                if (c.words > 0) lines += getString(R.string.stats_mode_summary, pct(c.kept, c.words), pct(c.picked, c.words), pct(c.fixed, c.words))
                if (c.predictions > 0) lines += getString(R.string.stats_predictions, n.format(c.predictions))
                if (c.splits > 0) lines += getString(R.string.stats_splits, n.format(c.splits), n.format(c.splitsUndone))
                if (c.tapsLearned > 0) lines += getString(R.string.stats_taps, n.format(c.tapsLearned))
                row(getString(R.string.stats_mode_title, name, n.format(c.words)), lines.joinToString("\n"))
            }
            if (!any) row(getString(R.string.stats_none), null)
        }

        /** [part] of [whole] in whole percent; the three shares of a mode add up to about 100. */
        private fun pct(part: Long, whole: Long) = if (whole == 0L) 0 else Math.round(part * 100.0 / whole).toInt()

        /** Asks first, then sets the typing statistics back to zero. */
        private fun confirmStatsReset() {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.stats_reset_confirm_title)
                .setMessage(R.string.stats_reset_confirm_message)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.stats_reset_confirm) { _, _ ->
                    TypingStats.get(requireContext()).reset()
                    showStats()
                    Toast.makeText(requireContext(), R.string.stats_reset_done, Toast.LENGTH_SHORT).show()
                }
                .show()
        }

        override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
            super.onViewCreated(view, savedInstanceState)
            setDivider(null) // sections are cards ([SettingsCards]), not lines
            listView.addItemDecoration(SettingsCards { preferenceScreen })
            listView.clipToPadding = false
            listView.setPadding(0, 0, 0, (24 * resources.displayMetrics.density).toInt())
        }

        private val prefs get() = preferenceManager.sharedPreferences!!

        /** The text key [key] expands to, or null if it has none. */
        private fun shortcutText(key: Char) = prefs.getString(Prefs.shortcut(key), null)?.takeIf(String::isNotEmpty)

        /** Lists the saved shortcuts (a–z, then 0–9); "Add shortcut" goes once all keys are used. */
        private fun showShortcuts() {
            val list = findPreference<PreferenceGroup>("shortcut_list") ?: return
            list.removeAll()
            val used = Prefs.SHORTCUT_KEYS.filter { shortcutText(it) != null }
            for (key in used) {
                list.addPreference(
                    Preference(requireContext()).apply {
                        title = getString(R.string.pref_shortcut_title, key)
                        summary = shortcutText(key)
                        isPersistent = false
                        isIconSpaceReserved = false
                        isSingleLineTitle = true
                        setOnPreferenceClickListener {
                            editShortcut(key)
                            true
                        }
                    },
                )
            }
            list.isVisible = used.isNotEmpty()
            findPreference<Preference>("shortcut_add")?.isVisible = used.length < Prefs.SHORTCUT_KEYS.length
        }

        /** Adds a shortcut ([current] null) or edits the one saved for [current]. */
        private fun editShortcut(current: Char?) {
            val view = layoutInflater.inflate(R.layout.dialog_shortcut, null)
            val keyLayout = view.findViewById<TextInputLayout>(R.id.key_layout)
            val keyField = view.findViewById<EditText>(R.id.key)
            val textField = view.findViewById<EditText>(R.id.text)
            // Only a-z / 0-9, stored lowercase (##E and ##e are the same shortcut).
            keyField.filters = arrayOf(
                InputFilter { src, start, end, _, _, _ ->
                    src.subSequence(start, end).filter { it.lowercaseChar() in Prefs.SHORTCUT_KEYS }.toString().lowercase()
                },
                InputFilter.LengthFilter(1),
            )
            current?.let {
                keyField.setText(it.toString())
                textField.setText(shortcutText(it))
            }
            val builder = MaterialAlertDialogBuilder(requireContext())
                .setTitle(if (current == null) R.string.shortcut_new else R.string.shortcut_edit)
                .setView(view)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.shortcut_save) { _, _ ->
                    val key = keyField.text.single()
                    prefs.edit {
                        if (current != null && current != key) remove(Prefs.shortcut(current))
                        putString(Prefs.shortcut(key), textField.text.toString())
                    }
                    showShortcuts()
                }
            if (current != null) builder.setNeutralButton(R.string.shortcut_delete) { _, _ -> deleteShortcut(current) }
            val dialog = builder.show()
            val save = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            /** Whether the key is free; enables Save once there's text too. */
            fun validate(): Boolean {
                val key = keyField.text.firstOrNull()
                val taken = key != null && key != current && shortcutText(key) != null
                keyLayout.error = if (taken) getString(R.string.shortcut_key_taken, key) else null
                save.isEnabled = key != null && !taken && textField.text.isNotEmpty()
                return key != null && !taken
            }
            keyField.doAfterTextChanged {
                // A new shortcut's free key typed: on to its text.
                if (validate() && current == null) textField.requestFocus()
            }
            textField.doAfterTextChanged { validate() }
            validate()
            (if (current == null) keyField else textField).apply {
                requestFocus()
                setSelection(text.length)
            }
            dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        }

        /** Deletes the shortcut for [key], with an undo. */
        private fun deleteShortcut(key: Char) {
            val text = shortcutText(key) ?: return
            prefs.edit { remove(Prefs.shortcut(key)) }
            showShortcuts()
            Snackbar.make(requireView(), getString(R.string.shortcut_deleted, key), Snackbar.LENGTH_LONG)
                .setAction(R.string.undo) {
                    prefs.edit { putString(Prefs.shortcut(key), text) }
                    showShortcuts()
                }
                .show()
        }

        /** "Try one now": the list of every effect, by the titles of its switches. */
        private fun pickSeasonEffect() {
            val effects = Effect.entries.toList()
            val names = effects.map { findPreference<Preference>(it.pref)?.title ?: it.key }
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.pref_season_try)
                .setItems(names.toTypedArray()) { _, i -> trySeasonEffect(effects[i], names[i]) }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }

        /** Opens the keyboard on a field of its own, with [effect] (called [name]) showing. */
        private fun trySeasonEffect(effect: Effect, name: CharSequence) {
            val prefs = preferenceManager.sharedPreferences ?: return
            prefs.edit { putString(Prefs.SEASON_TRY, effect.key) }
            val field = EditText(requireContext()).apply { setHint(R.string.season_try_field) }
            val side = (24 * resources.displayMetrics.density).toInt()
            val box = FrameLayout(requireContext()).apply {
                setPadding(side, side / 3, side, 0)
                addView(field)
            }
            val dialog = MaterialAlertDialogBuilder(requireContext())
                .setTitle(name)
                .setView(box)
                .setPositiveButton(R.string.season_try_done, null)
                // Closed before the keyboard ever opened: it is not left waiting for some other time.
                .setOnDismissListener { prefs.edit { remove(Prefs.SEASON_TRY) } }
                .create()
            dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
            dialog.show()
            field.requestFocus()
        }

        /** Rows without an icon don't reserve space for one, so their titles line up with the edge. */
        private fun alignTitles(group: PreferenceGroup) {
            val accent = MaterialColors.getColor(requireContext(), androidx.appcompat.R.attr.colorPrimary, 0)
            for (i in 0 until group.preferenceCount) {
                val p = group.getPreference(i)
                val icon = p.icon
                if (icon == null) p.isIconSpaceReserved = false else p.icon = icon.mutate().apply { setTint(accent) }
                if (p is PreferenceGroup) alignTitles(p)
            }
        }

        /** The menu rows show the current values of their page, e.g. "Nord · QWERTZ". */
        private fun updateMenuSummaries() {
            val prefs = preferenceManager.sharedPreferences ?: return
            // The name shown for [value], from the [names] array beside its [values] array.
            fun label(names: Int, values: Int, value: String?): String {
                val i = resources.getStringArray(values).indexOf(value).coerceAtLeast(0)
                return resources.getStringArray(names)[i]
            }
            findPreference<Preference>("appearance")?.summary =
                label(R.array.theme_names, R.array.theme_values, prefs.getString(Prefs.THEME, Prefs.THEME_CHAMELEON)) +
                " · " + label(R.array.layout_names, R.array.layout_values, prefs.getString(Prefs.LAYOUT, Prefs.LAYOUT_DEFAULT))
            findPreference<Preference>("animation")?.summary =
                if (!prefs.getBoolean(Prefs.ANIMALS, Prefs.ANIMALS_DEFAULT)) getString(R.string.summary_animation_off)
                else {
                    // "1 animal", "5 animals": counted in words, not just numbers.
                    val animals = Species.picked(prefs.getStringSet(Prefs.ANIMAL_KINDS, null)).size
                    val acts = prefs.getStringSet(Prefs.ANIMAL_ACTS, null)?.count { it in AnimalActs.KEYS } ?: AnimalActs.KEYS.size
                    getString(
                        R.string.summary_animation_on,
                        resources.getQuantityString(R.plurals.summary_animals, animals, animals),
                        resources.getQuantityString(R.plurals.summary_acts, acts, acts),
                        label(R.array.animal_frequency_names, R.array.animal_frequency_values, prefs.getString(Prefs.ANIMAL_FREQUENCY, "always")),
                    )
                }
            findPreference<Preference>("seasons_page")?.summary =
                if (!prefs.getBoolean(Prefs.SEASONS, Prefs.SEASONS_DEFAULT)) getString(R.string.summary_animation_off)
                else {
                    val n = Effect.entries.count { prefs.getBoolean(it.pref, true) }
                    getString(
                        R.string.summary_seasons_on,
                        label(R.array.season_names, R.array.season_values, prefs.getString(Prefs.SEASON, Prefs.SEASON_AUTO)),
                        resources.getQuantityString(R.plurals.summary_season_effects, n, n),
                    )
                }
            findPreference<Preference>("size")?.summary = getString(
                R.string.summary_size,
                prefs.getInt(Prefs.MINI_HEIGHT, Prefs.MINI_HEIGHT_DEFAULT),
                prefs.getInt(Prefs.FULL_HEIGHT, Prefs.FULL_HEIGHT_DEFAULT),
                prefs.getInt(Prefs.BAR_HEIGHT, Prefs.BAR_HEIGHT_DEFAULT),
            )
            val hold = prefs.getInt(Prefs.HOLD_MS, Prefs.HOLD_MS_DEFAULT)
            val keyHold = prefs.getInt(Prefs.KEY_HOLD_MS, Prefs.KEY_HOLD_MS_DEFAULT)
            findPreference<Preference>("typing")?.summary = getString(
                if (prefs.getBoolean(Prefs.AUTOCORRECT, Prefs.AUTOCORRECT_DEFAULT)) R.string.summary_typing_on else R.string.summary_typing_off, hold, keyHold,
            )
            findPreference<Preference>("gestures")?.setSummary(R.string.summary_gestures)
            findPreference<Preference>("shortcuts")?.setSummary(R.string.summary_shortcuts)
            findPreference<Preference>("gifs")?.setSummary(
                when {
                    !prefs.getBoolean(Prefs.SHOW_GIFS, Prefs.SHOW_GIFS_DEFAULT) -> R.string.summary_gifs_hidden
                    prefs.getString(Prefs.KLIPY_KEY, null).isNullOrBlank() -> R.string.summary_gifs_off
                    else -> R.string.summary_gifs_on
                },
            )
            findPreference<Preference>("guide")?.setSummary(R.string.summary_guide)
            showBackupReminder(prefs)
            val week = TypingStats.get(requireContext()).counts(WEEK).values
            val words = week.sumOf { it.words }
            findPreference<Preference>("stats")?.summary = if (words == 0L) getString(R.string.summary_stats_empty)
                else getString(R.string.summary_stats, pct(week.sumOf { it.kept }, words))
        }

        /** The main page's summaries again, if this is it. */
        fun refreshMenu() {
            if (screen == ROOT && isAdded) updateMenuSummaries()
        }

        /** When the last backup was saved, and the reminder to save one once it is due ([BackupReminder]). */
        private fun showBackupReminder(prefs: SharedPreferences) {
            val now = System.currentTimeMillis()
            val last = BackupReminder.lastSaved(prefs)
            val saved = if (last == null) getString(R.string.backup_never)
                else getString(R.string.backup_last, DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(last)))
            findPreference<Preference>("backup_save")?.summary = getString(R.string.backup_save_summary) + "\n" + saved
            findPreference<Preference>("backup_reminder_cat")?.isVisible = BackupReminder.due(prefs, now)
            findPreference<Preference>("backup_reminder")?.summary = reminderText(last, now)
        }

        /** Why to save a backup now: how old the last one is, and what would be lost without one. */
        private fun reminderText(last: Long?, now: Long): String {
            if (last == null) return getString(R.string.backup_reminder_none)
            val days = BackupReminder.days(last, now)
            return resources.getQuantityString(R.plurals.backup_reminder_old, days, days)
        }

        /** The reminder was tapped: save a backup now, or be asked again in a week. */
        private fun confirmBackup() {
            val prefs = preferenceManager.sharedPreferences ?: return
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.backup_reminder_ask)
                .setMessage(reminderText(BackupReminder.lastSaved(prefs), System.currentTimeMillis()))
                .setNeutralButton(R.string.backup_reminder_later) { _, _ ->
                    BackupReminder.later(prefs, System.currentTimeMillis())
                    updateMenuSummaries()
                }
                .setPositiveButton(R.string.backup_save_title) { _, _ -> (requireActivity() as SettingsActivity).startBackup() }
                .show()
        }

        /** The IME owns the learned words, so it's asked to clear them through a preference change. */
        private fun confirmForget() {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.clear_confirm_title)
                .setMessage(R.string.clear_confirm_message)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.clear_confirm) { _, _ ->
                    preferenceManager.sharedPreferences?.edit { putLong(Prefs.CLEAR_LEARNED, System.currentTimeMillis()) }
                    // What the next-word networks learned, also when the keyboard isn't running.
                    Language.entries.forEach { File(requireContext().filesDir, it.mineFile).delete() }
                    Toast.makeText(requireContext(), R.string.cleared, Toast.LENGTH_SHORT).show()
                }
                .show()
        }

        /** Clears every setting ([Prefs.RESETTABLE]), so the keyboard and each page fall back to their defaults. */
        private fun confirmReset() {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.reset_confirm_title)
                .setMessage(R.string.reset_confirm_message)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.reset_confirm) { _, _ ->
                    preferenceManager.sharedPreferences?.edit { Prefs.RESETTABLE.forEach { remove(it) } }
                    updateMenuSummaries()
                    Toast.makeText(requireContext(), R.string.reset_done, Toast.LENGTH_SHORT).show()
                }
                .show()
        }

        companion object {
            const val ROOT = "root"
            private const val ARG_SCREEN = "screen"
            /** The statistics page's short window, in days. */
            private const val WEEK = 7
            private const val DAY_MS = 24L * 60 * 60 * 1000

            /** Page name (the menu row's key) → its preferences XML. */
            private val SCREENS: Map<String, Int> = mapOf(
                ROOT to R.xml.prefs_root,
                "appearance" to R.xml.prefs_appearance,
                "animation" to R.xml.prefs_animation,
                "seasons_page" to R.xml.prefs_seasons,
                "size" to R.xml.prefs_size,
                "typing" to R.xml.prefs_typing,
                "gestures" to R.xml.prefs_gestures,
                "shortcuts" to R.xml.prefs_shortcuts,
                "gifs" to R.xml.prefs_gifs,
                "stats" to R.xml.prefs_stats,
                "guide" to R.xml.prefs_guide,
            )

            /** The page named [screen]. */
            fun of(screen: String) = ScreenFragment().apply { arguments = bundleOf(ARG_SCREEN to screen) }
        }
    }

    companion object {
        /** Set once Android asked for photo access: refused for good, only its settings page can still give it. */
        private const val ASKED = "asked"
        /** The app started again after a backup was restored ([BackupFlow]): say so. */
        const val EXTRA_RESTORED = "restored"
    }
}
