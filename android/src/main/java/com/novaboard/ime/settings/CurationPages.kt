package com.novaboard.ime.settings

import android.graphics.Color
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.novaboard.ime.AppConfig
import com.novaboard.ime.R
import com.novaboard.ime.backup.PersonalDictionaryStore
import com.novaboard.ime.backup.WordSetStore

/**
 * The curation and list pages of Settings — personal dictionary, autocorrect
 * exceptions, blocked words, personal bigrams, and text-expansion snippets —
 * as extension functions on [MainActivity], which keeps the home screen,
 * preference pages, and page-stack machinery. Writes go through the stores;
 * the IME service watches the preference keys and applies changes live.
 *
 * Rows render through a [RecyclerView]: only the visible rows become views, so
 * a personal dictionary of thousands (or, at the user's chosen limit, far
 * more) opens without building a view per word.
 */

/** One curation row: a title, optional subtitle/count, and its delete action. */
private class CurationRow(
    val title: String,
    val subtitle: String? = null,
    val trailing: String? = null,
    val deleteDescriptionRes: Int,
    val onDelete: () -> Unit,
)

private class CurationAdapter(
    private val activity: MainActivity,
    private val rows: List<CurationRow>,
) : RecyclerView.Adapter<CurationAdapter.Holder>() {

    class Holder(val root: LinearLayout, val title: TextView, val subtitle: TextView,
                 val trailing: TextView, val delete: ImageButton) :
        RecyclerView.ViewHolder(root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val title =
            TextView(activity).apply {
                textSize = 16f
                setTextColor(activity.getColor(R.color.kb_key_text))
            }
        val subtitle =
            TextView(activity).apply {
                textSize = 13f
                setTextColor(activity.getColor(R.color.kb_toolbar_icon))
            }
        val labels =
            LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams =
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                addView(title)
                addView(subtitle)
            }
        val trailing =
            TextView(activity).apply {
                textSize = 12f
                setTextColor(activity.getColor(R.color.kb_toolbar_icon))
                setPadding(0, 0, activity.dp(8), 0)
            }
        val delete =
            ImageButton(activity).apply {
                setImageResource(R.drawable.ic_delete)
                contentDescription = activity.getString(R.string.action_delete)
                setBackgroundColor(Color.TRANSPARENT)
                setColorFilter(activity.getColor(R.color.kb_toolbar_icon))
                minimumWidth = activity.dp(40)
                minimumHeight = activity.dp(40)
                setPadding(activity.dp(8), activity.dp(8), activity.dp(8), activity.dp(8))
            }
        val root =
            LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, activity.dp(6), 0, activity.dp(6))
                layoutParams =
                    RecyclerView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    )
                addView(labels)
                addView(trailing)
                addView(delete)
            }
        return Holder(root, title, subtitle, trailing, delete)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val row = rows[position]
        holder.title.text = row.title
        holder.subtitle.text = row.subtitle
        holder.subtitle.visibility =
            if (row.subtitle == null) android.view.View.GONE else android.view.View.VISIBLE
        holder.trailing.text = row.trailing
        holder.trailing.visibility =
            if (row.trailing == null) android.view.View.GONE else android.view.View.VISIBLE
        holder.delete.contentDescription = activity.getString(row.deleteDescriptionRes)
        holder.delete.setOnClickListener { row.onDelete() }
    }

    override fun getItemCount(): Int = rows.size
}

/**
 * A full-height virtualised list of [rows] for a curation page, with a search
 * field filtering by title/subtitle once the list is long enough to need one.
 * The query survives page rebuilds (delete/add) via [initialQuery] /
 * [onQueryChanged] held by the page.
 */
private fun MainActivity.curationList(
    rows: List<CurationRow>,
    initialQuery: String,
    onQueryChanged: (String) -> Unit,
): LinearLayout {
    val activity = this
    val list =
        RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(activity)
            layoutParams =
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    0,
                    1f,
                )
        }
    fun applyQuery(query: String) {
        val q = query.trim().lowercase()
        val visible =
            if (q.isEmpty()) rows
            else
                rows.filter {
                    it.title.lowercase().contains(q) ||
                        (it.subtitle?.lowercase()?.contains(q) == true)
                }
        list.adapter = CurationAdapter(activity, visible)
    }
    applyQuery(initialQuery)
    return LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams =
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f,
            )
        if (rows.size >= SEARCH_THRESHOLD) {
            addView(
                EditText(activity).apply {
                    hint = getString(R.string.curation_search_hint)
                    setSingleLine(true)
                    setText(initialQuery)
                    setSelection(text.length)
                    addTextChangedListener(
                        object : TextWatcher {
                            override fun beforeTextChanged(
                                s: CharSequence?,
                                start: Int,
                                count: Int,
                                after: Int,
                            ) {}

                            override fun onTextChanged(
                                s: CharSequence?,
                                start: Int,
                                before: Int,
                                count: Int,
                            ) {}

                            override fun afterTextChanged(s: Editable?) {
                                val query = s?.toString().orEmpty()
                                onQueryChanged(query)
                                applyQuery(query)
                            }
                        }
                    )
                }
            )
        }
        addView(list)
    }
}

private const val SEARCH_THRESHOLD = 8

private fun MainActivity.curationContent(): LinearLayout =
    LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(8), dp(16), dp(8))
    }

private fun MainActivity.emptyText(textRes: Int): TextView =
    TextView(this).apply {
        text = getString(textRes)
        textSize = 14f
        setTextColor(getColor(R.color.kb_toolbar_icon))
        setPadding(0, dp(8), 0, dp(8))
    }

private fun MainActivity.curationHeader(countText: String): LinearLayout =
    LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dp(4), 0, dp(8))
        addView(
            TextView(this@curationHeader).apply {
                text = countText
                textSize = 13f
                setTextColor(getColor(R.color.kb_toolbar_icon))
                layoutParams =
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
        )
    }

private fun MainActivity.clearAllButton(
    titleRes: Int,
    messageRes: Int,
    clearedRes: Int,
    onClear: () -> Unit,
): Button {
    val activity = this
    return Button(this).apply {
        text = getString(titleRes)
        setOnClickListener {
            AlertDialog.Builder(activity)
                .setTitle(titleRes)
                .setMessage(messageRes)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.delete) { _, _ ->
                    onClear()
                    Toast.makeText(activity, clearedRes, Toast.LENGTH_SHORT).show()
                }
                .show()
        }
    }
}

/**
 * An "add a word" button for the curation pages: opens a one-field dialog,
 * validates via [WordSetStore.normalizeWord], and hands the normalised word to
 * [onAdd] (which persists and rebuilds its page).
 */
internal fun MainActivity.addWordButton(titleRes: Int, onAdd: (String) -> Unit): Button {
    val activity = this
    return Button(this).apply {
        text = getString(titleRes)
        setOnClickListener {
            val field =
                EditText(activity).apply {
                    hint = getString(R.string.word_hint)
                    setSingleLine(true)
                }
            val container =
                LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(20), dp(8), dp(20), 0)
                    addView(field)
                }
            AlertDialog.Builder(activity)
                .setTitle(titleRes)
                .setView(container)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok) { _, _ ->
                    val word = WordSetStore.normalizeWord(field.text.toString())
                    if (word == null) {
                        Toast.makeText(
                                activity,
                                R.string.word_invalid,
                                Toast.LENGTH_LONG,
                            )
                            .show()
                    } else {
                        onAdd(word)
                    }
                }
                .show()
        }
    }
}

/**
 * The learned-words management page: every word in the personal dictionary, most-used
 * first, each with its own delete button, plus add and delete-all actions. Writes go
 * through [PersonalDictionaryStore]; the IME service watches the preference key and
 * reloads, so changes apply without restarting anything.
 */
internal fun MainActivity.showPersonalDictionaryPage() {
    val activity = this
    val content = curationContent()
    var query = ""
    fun rebuild() {
        content.removeAllViews()
        val words = PersonalDictionaryStore.load(this)
        if (words.isEmpty()) {
            content.addView(emptyText(R.string.personal_dictionary_empty))
            content.addView(
                addWordButton(R.string.add_word) { word ->
                    PersonalDictionaryStore.save(
                        this,
                        PersonalDictionaryStore.addWord(
                            PersonalDictionaryStore.load(this),
                            word,
                        ),
                    )
                    rebuild()
                }
            )
            return
        }
        val header =
            curationHeader(
                resources.getQuantityString(
                    R.plurals.personal_dictionary_word_count,
                    words.size,
                    words.size,
                )
            )
        header.addView(
            addWordButton(R.string.add_word) { word ->
                PersonalDictionaryStore.save(
                    this,
                    PersonalDictionaryStore.addWord(PersonalDictionaryStore.load(this), word),
                )
                rebuild()
            }
        )
        header.addView(
            clearAllButton(
                R.string.delete_all_words,
                R.string.delete_all_words_confirmation,
                R.string.personal_dictionary_cleared,
            ) {
                PersonalDictionaryStore.clear(activity)
                rebuild()
            }
        )
        content.addView(header)
        content.addView(
            curationList(
                PersonalDictionaryStore.sortedEntries(words).map({ (word, count) ->
                    CurationRow(
                        title = word,
                        trailing = count.toString(),
                        deleteDescriptionRes = R.string.delete_word,
                    ) {
                        val updated = PersonalDictionaryStore.load(activity).toMutableMap()
                        updated.remove(word)
                        PersonalDictionaryStore.save(activity, updated)
                        rebuild()
                    }
                }),
                query,
            ) { query = it }
        )
    }
    rebuild()
    showSettingsContentPage(
        R.string.personal_dictionary,
        content,
        includePreview = false,
        scrollable = false,
    )
}

/**
 * Footer row of the Typing page: how many words autocorrect has learned to leave
 * alone (from undo). Tapping opens the exceptions management page.
 */
internal fun MainActivity.addAutocorrectExceptionsRow(content: LinearLayout) {
    val count = WordSetStore.load(this, AppConfig.AUTOCORRECT_EXCEPTIONS).size
    val container =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(16), 0, dp(8))
            isClickable = true
            isFocusable = true
            setBackgroundResource(android.R.drawable.list_selector_background)
            setOnClickListener { showAutocorrectExceptionsPage() }
        }
    container.addView(
        TextView(this).apply {
            text = getString(R.string.autocorrect_exceptions)
            textSize = 16f
            setTextColor(getColor(R.color.kb_key_text))
        }
    )
    container.addView(
        TextView(this).apply {
            text =
                if (count == 0) getString(R.string.autocorrect_exceptions_none)
                else
                    resources.getQuantityString(
                        R.plurals.autocorrect_exceptions_summary,
                        count,
                        count,
                    )
            textSize = 13f
            setTextColor(getColor(R.color.kb_toolbar_icon))
            setPadding(0, dp(2), 0, 0)
        }
    )
    content.addView(container)
}

/**
 * The words autocorrect leaves alone (learned from undo, or added here), with
 * per-word delete, add, and clear-all. Writes go through [WordSetStore]; the
 * service watches the key and applies changes live.
 */
internal fun MainActivity.showAutocorrectExceptionsPage() {
    val activity = this
    val content = curationContent()
    var query = ""
    fun addException(word: String) {
        WordSetStore.save(
            this,
            AppConfig.AUTOCORRECT_EXCEPTIONS,
            WordSetStore.load(this, AppConfig.AUTOCORRECT_EXCEPTIONS) + word,
        )
    }
    fun rebuild() {
        content.removeAllViews()
        val words = WordSetStore.load(this, AppConfig.AUTOCORRECT_EXCEPTIONS)
        if (words.isEmpty()) {
            content.addView(emptyText(R.string.autocorrect_exceptions_empty))
            content.addView(
                addWordButton(R.string.add_exception) { word ->
                    addException(word)
                    rebuild()
                }
            )
            return
        }
        val header =
            curationHeader(
                resources.getQuantityString(
                    R.plurals.autocorrect_exceptions_summary,
                    words.size,
                    words.size,
                )
            )
        header.addView(
            addWordButton(R.string.add_exception) { word ->
                addException(word)
                rebuild()
            }
        )
        header.addView(
            clearAllButton(
                R.string.clear_autocorrect_exceptions,
                R.string.clear_autocorrect_exceptions_confirmation,
                R.string.autocorrect_exceptions_cleared,
            ) {
                WordSetStore.save(activity, AppConfig.AUTOCORRECT_EXCEPTIONS, emptySet())
                rebuild()
            }
        )
        content.addView(header)
        content.addView(
            curationList(
                words.sorted().map({ word ->
                    CurationRow(
                        title = word,
                        deleteDescriptionRes = R.string.delete_exception,
                    ) {
                        val updated =
                            WordSetStore.load(activity, AppConfig.AUTOCORRECT_EXCEPTIONS) - word
                        WordSetStore.save(activity, AppConfig.AUTOCORRECT_EXCEPTIONS, updated)
                        rebuild()
                    }
                }),
                query,
            ) { query = it }
        )
    }
    rebuild()
    showSettingsContentPage(
        R.string.autocorrect_exceptions,
        content,
        includePreview = false,
        scrollable = false,
    )
}

/**
 * The words the user blocked from suggestions (long-press in the strip), with
 * per-word unblock and unblock-all. Writes go through [WordSetStore]; the service
 * watches the key and applies changes live, no IME restart needed.
 */
internal fun MainActivity.showBlockedWordsPage() {
    val activity = this
    val content = curationContent()
    var query = ""
    fun blockWord(word: String) {
        // Same purge as blocking from the strip: the word leaves the learned
        // words and pairs too, so it cannot resurface through any path.
        WordSetStore.save(
            this,
            AppConfig.BLOCKED_WORDS,
            WordSetStore.load(this, AppConfig.BLOCKED_WORDS) + word,
        )
        PersonalDictionaryStore.save(
            this,
            PersonalDictionaryStore.load(this) - word,
        )
        PersonalDictionaryStore.saveBigrams(
            this,
            PersonalDictionaryStore.purgeFromBigrams(
                PersonalDictionaryStore.loadBigrams(this),
                word,
            ),
        )
    }
    fun rebuild() {
        content.removeAllViews()
        val words = WordSetStore.load(this, AppConfig.BLOCKED_WORDS)
        if (words.isEmpty()) {
            content.addView(emptyText(R.string.blocked_words_empty))
            content.addView(
                addWordButton(R.string.add_blocked_word) { word ->
                    blockWord(word)
                    rebuild()
                }
            )
            return
        }
        val header =
            curationHeader(
                resources.getQuantityString(
                    R.plurals.blocked_word_count,
                    words.size,
                    words.size,
                )
            )
        header.addView(
            addWordButton(R.string.add_blocked_word) { word ->
                blockWord(word)
                rebuild()
            }
        )
        header.addView(
            clearAllButton(
                R.string.unblock_all_words,
                R.string.unblock_all_words_confirmation,
                R.string.blocked_words_cleared,
            ) {
                WordSetStore.save(activity, AppConfig.BLOCKED_WORDS, emptySet())
                rebuild()
            }
        )
        content.addView(header)
        content.addView(
            curationList(
                words.sorted().map({ word ->
                    CurationRow(
                        title = word,
                        deleteDescriptionRes = R.string.unblock_word,
                    ) {
                        val updated = WordSetStore.load(activity, AppConfig.BLOCKED_WORDS) - word
                        WordSetStore.save(activity, AppConfig.BLOCKED_WORDS, updated)
                        rebuild()
                    }
                }),
                query,
            ) { query = it }
        )
    }
    rebuild()
    showSettingsContentPage(
        R.string.blocked_words,
        content,
        includePreview = false,
        scrollable = false,
    )
}

/**
 * The learned word pairs behind next-word prediction, strongest first, with
 * per-pair delete and delete-all. Writes go through [PersonalDictionaryStore];
 * the service watches the key and reloads live.
 */
internal fun MainActivity.showPersonalBigramsPage() {
    val activity = this
    val content = curationContent()
    var query = ""
    fun rebuild() {
        content.removeAllViews()
        val entries =
            PersonalDictionaryStore.sortedBigramEntries(
                PersonalDictionaryStore.loadBigrams(this)
            )
        if (entries.isEmpty()) {
            content.addView(emptyText(R.string.personal_bigrams_empty))
            return
        }
        val header =
            curationHeader(
                resources.getQuantityString(
                    R.plurals.personal_bigram_count,
                    entries.size,
                    entries.size,
                )
            )
        header.addView(
            clearAllButton(
                R.string.delete_all_pairs,
                R.string.delete_all_pairs_confirmation,
                R.string.personal_bigrams_cleared,
            ) {
                PersonalDictionaryStore.saveBigrams(activity, emptyMap())
                rebuild()
            }
        )
        content.addView(header)
        content.addView(
            curationList(
                entries.map({ (previous, next, count) ->
                    CurationRow(
                        title = "$previous → $next",
                        trailing = count.toString(),
                        deleteDescriptionRes = R.string.delete_pair,
                    ) {
                        val updated =
                            PersonalDictionaryStore.loadBigrams(activity)
                                .mapValues { it.value.toMutableMap() }
                                .toMutableMap()
                        updated[previous]?.remove(next)
                        if (updated[previous]?.isEmpty() == true) updated.remove(previous)
                        PersonalDictionaryStore.saveBigrams(activity, updated)
                        rebuild()
                    }
                }),
                query,
            ) { query = it }
        )
    }
    rebuild()
    showSettingsContentPage(
        R.string.personal_bigrams,
        content,
        includePreview = false,
        scrollable = false,
    )
}

/**
 * The text-expansion management page: every snippet (shortcut -> expansion) with a
 * delete button per item, plus an add dialog. Writes go through
 * [com.novaboard.ime.snippets.SnippetStore]; the IME reads the store when a word is
 * finished, so edits apply to the next typed shortcut immediately.
 */
internal fun MainActivity.showSnippetsPage() {
    val activity = this
    val content = curationContent()
    var query = ""
    fun rebuild() {
        content.removeAllViews()
        val snippets = com.novaboard.ime.snippets.SnippetStore.load(this)
        val header =
            curationHeader(
                resources.getQuantityString(
                    R.plurals.text_expansion_count,
                    snippets.size,
                    snippets.size,
                )
            )
        header.addView(
            Button(this).apply {
                text = getString(R.string.snippet_add)
                setOnClickListener { showAddSnippetDialog { rebuild() } }
            }
        )
        content.addView(header)
        if (snippets.isEmpty()) {
            content.addView(emptyText(R.string.text_expansion_empty))
            return
        }
        content.addView(
            curationList(
                com.novaboard.ime.snippets.SnippetStore.sortedEntries(snippets).map({
                    (code, expansion) ->
                    CurationRow(
                        title = code,
                        subtitle = expansion,
                        deleteDescriptionRes = R.string.snippet_delete,
                    ) {
                        val updated =
                            com.novaboard.ime.snippets.SnippetStore.load(activity).toMutableMap()
                        updated.remove(code)
                        com.novaboard.ime.snippets.SnippetStore.save(activity, updated)
                        rebuild()
                    }
                }),
                query,
            ) { query = it }
        )
    }
    rebuild()
    showSettingsContentPage(
        R.string.text_expansion,
        content,
        includePreview = false,
        scrollable = false,
    )
}

/** Collects a shortcut + expansion pair and stores it after validation. */
internal fun MainActivity.showAddSnippetDialog(onSaved: () -> Unit) {
    val codeField =
        EditText(this).apply {
            hint = getString(R.string.snippet_code)
            setSingleLine(true)
        }
    val expansionField =
        EditText(this).apply { hint = getString(R.string.snippet_expansion) }
    val container =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(codeField)
            addView(expansionField)
        }
    AlertDialog.Builder(this)
        .setTitle(R.string.snippet_add)
        .setView(container)
        .setNegativeButton(android.R.string.cancel, null)
        .setPositiveButton(android.R.string.ok) { _, _ ->
            val code = codeField.text.toString().trim()
            val expansion = expansionField.text.toString().trim()
            when {
                !com.novaboard.ime.snippets.SnippetStore.isValidCode(code) ->
                    Toast.makeText(this, R.string.snippet_code_invalid, Toast.LENGTH_LONG).show()
                expansion.isEmpty() ->
                    Toast.makeText(this, R.string.snippet_expansion_empty, Toast.LENGTH_LONG)
                        .show()
                else -> {
                    val updated =
                        com.novaboard.ime.snippets.SnippetStore.load(this).toMutableMap()
                    updated[code] = expansion
                    com.novaboard.ime.snippets.SnippetStore.save(this, updated)
                    onSaved()
                }
            }
        }
        .show()
}
