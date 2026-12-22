package com.brownllama.continuum

import android.annotation.SuppressLint
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.brownllama.continuum.prediction.Dictionary
import com.brownllama.continuum.prediction.Language
import com.brownllama.continuum.prediction.UserModel
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import kotlin.concurrent.thread

/** Settings → Typing → Your words: what the keyboard learned, to look through, correct, add to and delete. */
class LearnedWordsFragment : Fragment() {
    /** What the list shows: words no word list has, every learned word, or those taken out of the suggestions. */
    internal enum class Show(val label: Int, val empty: Int) {
        OWN(R.string.words_own, R.string.words_own_empty),
        ALL(R.string.words_all, R.string.words_all_empty),
        HIDDEN(R.string.words_hidden, R.string.words_hidden_empty),
    }

    /** One row: a word as it is written, in [language]; [count] 0 for a hidden one. */
    internal class Row(val key: String, val text: String, val count: Int, val language: Language)

    internal var show = Show.OWN
        private set
    private var search = ""
    /** The word lists, to tell the user's own words from theirs; null until they are read, and once the page closes. */
    private var known: Map<Language, Dictionary?>? = null
    internal val rows = ArrayList<Row>()
    private lateinit var users: Map<Language, UserModel>
    private val adapter = Adapter()
    private lateinit var empty: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        users = Language.entries.associateWith { LearnedWords.of(requireContext(), it) }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val c = requireContext()
        val d = resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        val root = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        val field = TextInputLayout(c, null, com.google.android.material.R.attr.textInputOutlinedStyle).apply {
            hint = getString(R.string.words_search)
            endIconMode = TextInputLayout.END_ICON_CLEAR_TEXT
        }
        val input = TextInputEditText(field.context).apply {
            isSingleLine = true
            // What is looked for here is not something to learn.
            imeOptions = imeOptions or android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            doAfterTextChanged { search = it?.toString().orEmpty(); refresh() }
        }
        field.addView(input)
        root.addView(field, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(dp(16), dp(4), dp(16), 0) })
        val bar = LinearLayout(c).apply { gravity = Gravity.CENTER_VERTICAL }
        val chips = ChipGroup(c).apply { isSingleSelection = true; isSelectionRequired = true; isSingleLine = true }
        for (s in Show.entries) chips.addView(Chip(c, null, com.google.android.material.R.attr.chipStyle).apply {
            id = View.generateViewId()
            text = getString(s.label)
            isCheckable = true
            isChecked = s == show
            setOnCheckedChangeListener { _, on -> if (on) choose(s) }
        })
        bar.addView(chips, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(MaterialButton(c, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = getString(R.string.words_add)
            setOnClickListener { edit(null) }
        })
        root.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(dp(16), 0, dp(8), 0) })
        empty = TextView(c).apply { gravity = Gravity.CENTER; setPadding(dp(32), dp(32), dp(32), dp(32)) }
        root.addView(empty)
        root.addView(RecyclerView(c).apply {
            layoutManager = LinearLayoutManager(c)
            adapter = this@LearnedWordsFragment.adapter
            clipToPadding = false
            setPadding(0, 0, 0, dp(24))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        return root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        refresh()
        if (known != null) return
        val app = requireContext().applicationContext
        thread(name = "words") {
            val lists = Language.entries.associateWith { runCatching { Dictionary.load(app, it) }.getOrNull() }
            view.post { if (this.view != null) { known = lists; refresh() } }
        }
    }

    override fun onDestroyView() {
        known = null
        super.onDestroyView()
    }

    /** Shows [s]. */
    internal fun choose(s: Show) {
        show = s
        refresh()
    }

    /** Fills the list again (all of it: another choice or search is another list). */
    @SuppressLint("NotifyDataSetChanged")
    internal fun refresh() {
        val find = search.trim()
        rows.clear()
        for (l in Language.entries) {
            val user = users.getValue(l)
            if (show == Show.HIDDEN) {
                user.hidden().mapTo(rows) { Row(Dictionary.keyOf(it) ?: it, it, 0, l) }
                continue
            }
            val list = known?.get(l)
            // Until the word lists are read, nothing is said to be the user's own.
            if (show == Show.OWN && known == null) continue
            for (w in user.all()) if (show == Show.ALL || list?.contains(w.key) != true) rows += Row(w.key, w.form ?: w.key, w.count, l)
        }
        if (find.isNotEmpty()) {
            val key = Dictionary.keyOf(find)
            rows.removeAll { !it.text.contains(find, ignoreCase = true) && (key == null || key !in it.key) }
        }
        if (show != Show.HIDDEN) rows.sortWith(compareBy({ -it.count }, { it.text.lowercase() }))
        adapter.notifyDataSetChanged()
        if (!::empty.isInitialized) return
        empty.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
        empty.setText(if (find.isNotEmpty()) R.string.words_none_found else if (show == Show.OWN && known == null) R.string.words_reading else show.empty)
    }

    /** Asks what to do with [row]: write it otherwise, or delete it; null adds a word. */
    internal fun edit(row: Row?): AlertDialog? {
        val c = context ?: return null
        if (row != null && show == Show.HIDDEN) {
            return MaterialAlertDialogBuilder(c)
                .setTitle(row.text)
                .setMessage(R.string.words_hidden_message)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.words_unhide) { _, _ ->
                    users.getValue(row.language).run { unblock(row.text); save() }
                    refresh()
                }
                .show()
        }
        val field = TextInputLayout(c, null, com.google.android.material.R.attr.textInputOutlinedStyle)
        val input = TextInputEditText(field.context).apply {
            id = R.id.word_input
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setText(row?.text.orEmpty())
        }
        field.addView(input)
        val pad = (24 * resources.displayMetrics.density).toInt()
        val box = LinearLayout(c).apply { setPadding(pad, pad / 3, pad, 0); addView(field, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)) }
        val language = row?.language ?: Language.named(androidx.preference.PreferenceManager.getDefaultSharedPreferences(c).getString(Prefs.LANGUAGE, null))
        return MaterialAlertDialogBuilder(c)
            .setTitle(if (row == null) R.string.words_add else R.string.words_edit)
            .setView(box)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.words_save) { _, _ -> save(row, input.text.toString().trim(), language) }
            .apply { if (row != null) setNeutralButton(R.string.words_delete) { _, _ -> delete(row) } }
            .show()
    }

    /** Writes [row]'s word as [text], or adds [text]. */
    private fun save(row: Row?, text: String, language: Language) {
        val c = context ?: return
        val ok = text.isNotEmpty() && text.none { it.isWhitespace() || it.isDigit() } && text.length <= MAX_LETTERS &&
            users.getValue(language).let { if (row == null) it.teach(text) else it.rewrite(row.key, text) }
        if (!ok) Toast.makeText(c, R.string.words_not_a_word, Toast.LENGTH_SHORT).show()
        refresh()
    }

    /** Forgets [row]'s word. */
    private fun delete(row: Row) {
        users.getValue(row.language).delete(row.key)
        refresh()
    }

    /** The rows: the word, and how often it was typed. */
    private inner class Adapter : RecyclerView.Adapter<Adapter.Holder>() {
        inner class Holder(view: View) : RecyclerView.ViewHolder(view) {
            val word: TextView = view.findViewById(android.R.id.text1)
            val note: TextView = view.findViewById(android.R.id.text2)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val view = LayoutInflater.from(parent.context).inflate(android.R.layout.simple_list_item_2, parent, false)
            val out = android.util.TypedValue()
            parent.context.theme.resolveAttribute(android.R.attr.selectableItemBackground, out, true)
            view.setBackgroundResource(out.resourceId)
            return Holder(view).also { h -> view.setOnClickListener { rows.getOrNull(h.bindingAdapterPosition)?.let(::edit) } }
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val r = rows[position]
            holder.word.text = r.text
            holder.note.text = if (r.count == 0) r.language.label
                else resources.getQuantityString(R.plurals.words_typed, r.count, r.count, r.language.label)
        }

        override fun getItemCount() = rows.size
    }

    private companion object {
        /** The longest word that can be typed as one ([Dictionary]). */
        const val MAX_LETTERS = 30
    }
}
