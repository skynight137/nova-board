package com.novaboard.ime.settings

import android.graphics.Color
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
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
 */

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
    val content =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(24))
        }
    fun rebuild() {
        content.removeAllViews()
        val words = PersonalDictionaryStore.load(this)
        if (words.isEmpty()) {
            content.addView(
                TextView(this).apply {
                    text = getString(R.string.personal_dictionary_empty)
                    textSize = 14f
                    setTextColor(getColor(R.color.kb_toolbar_icon))
                    setPadding(0, dp(8), 0, dp(8))
                }
            )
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
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(4), 0, dp(8))
            }
        header.addView(
            TextView(this).apply {
                text = resources.getQuantityString(R.plurals.personal_dictionary_word_count, words.size, words.size)
                textSize = 13f
                setTextColor(getColor(R.color.kb_toolbar_icon))
                layoutParams =
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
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
            Button(this).apply {
                text = getString(R.string.delete_all_words)
                setOnClickListener {
                    AlertDialog.Builder(activity)
                        .setTitle(R.string.delete_all_words)
                        .setMessage(R.string.delete_all_words_confirmation)
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(R.string.delete) { _, _ ->
                            PersonalDictionaryStore.clear(activity)
                            Toast.makeText(
                                    activity,
                                    R.string.personal_dictionary_cleared,
                                    Toast.LENGTH_SHORT,
                                )
                                .show()
                            rebuild()
                        }
                        .show()
                }
            }
        )
        content.addView(header)
        for ((word, count) in PersonalDictionaryStore.sortedEntries(words)) {
            val row =
                LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(6), 0, dp(6))
                }
            row.addView(
                TextView(this).apply {
                    text = word
                    textSize = 16f
                    setTextColor(getColor(R.color.kb_key_text))
                    layoutParams =
                        LinearLayout.LayoutParams(
                            0,
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            1f,
                        )
                }
            )
            row.addView(
                TextView(this).apply {
                    text = count.toString()
                    textSize = 12f
                    setTextColor(getColor(R.color.kb_toolbar_icon))
                    setPadding(0, 0, dp(8), 0)
                }
            )
            row.addView(
                ImageButton(this).apply {
                    setImageResource(R.drawable.ic_delete)
                    contentDescription = getString(R.string.delete_word)
                    setBackgroundColor(Color.TRANSPARENT)
                    setColorFilter(getColor(R.color.kb_toolbar_icon))
                    minimumWidth = dp(40)
                    minimumHeight = dp(40)
                    setPadding(dp(8), dp(8), dp(8), dp(8))
                    setOnClickListener {
                        val updated =
                            PersonalDictionaryStore.load(activity).toMutableMap()
                        updated.remove(word)
                        PersonalDictionaryStore.save(activity, updated)
                        rebuild()
                    }
                }
            )
            content.addView(row)
        }
    }
    rebuild()
    showSettingsContentPage(R.string.personal_dictionary, content, includePreview = false)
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
                else resources.getQuantityString(R.plurals.autocorrect_exceptions_summary, count, count)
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
    val content =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(24))
        }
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
            content.addView(
                TextView(this).apply {
                    text = getString(R.string.autocorrect_exceptions_empty)
                    textSize = 14f
                    setTextColor(getColor(R.color.kb_toolbar_icon))
                    setPadding(0, dp(8), 0, dp(8))
                }
            )
            content.addView(
                addWordButton(R.string.add_exception) { word ->
                    addException(word)
                    rebuild()
                }
            )
            return
        }
        val header =
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(4), 0, dp(8))
            }
        header.addView(
            TextView(this).apply {
                text = resources.getQuantityString(R.plurals.autocorrect_exceptions_summary, words.size, words.size)
                textSize = 13f
                setTextColor(getColor(R.color.kb_toolbar_icon))
                layoutParams =
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
        )
        header.addView(
            addWordButton(R.string.add_exception) { word ->
                addException(word)
                rebuild()
            }
        )
        header.addView(
            Button(this).apply {
                text = getString(R.string.clear_autocorrect_exceptions)
                setOnClickListener {
                    AlertDialog.Builder(activity)
                        .setTitle(R.string.clear_autocorrect_exceptions)
                        .setMessage(R.string.clear_autocorrect_exceptions_confirmation)
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(R.string.delete) { _, _ ->
                            WordSetStore.save(
                                activity,
                                AppConfig.AUTOCORRECT_EXCEPTIONS,
                                emptySet(),
                            )
                            Toast.makeText(
                                    activity,
                                    R.string.autocorrect_exceptions_cleared,
                                    Toast.LENGTH_SHORT,
                                )
                                .show()
                            rebuild()
                        }
                        .show()
                }
            }
        )
        content.addView(header)
        for (word in words.sorted()) {
            val row =
                LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(6), 0, dp(6))
                }
            row.addView(
                TextView(this).apply {
                    text = word
                    textSize = 16f
                    setTextColor(getColor(R.color.kb_key_text))
                    layoutParams =
                        LinearLayout.LayoutParams(
                            0,
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            1f,
                        )
                }
            )
            row.addView(
                ImageButton(this).apply {
                    setImageResource(R.drawable.ic_delete)
                    contentDescription = getString(R.string.delete_exception)
                    setBackgroundColor(Color.TRANSPARENT)
                    setColorFilter(getColor(R.color.kb_toolbar_icon))
                    minimumWidth = dp(40)
                    minimumHeight = dp(40)
                    setPadding(dp(8), dp(8), dp(8), dp(8))
                    setOnClickListener {
                        val updated =
                            WordSetStore.load(
                                activity,
                                AppConfig.AUTOCORRECT_EXCEPTIONS,
                            ) - word
                        WordSetStore.save(
                            activity,
                            AppConfig.AUTOCORRECT_EXCEPTIONS,
                            updated,
                        )
                        rebuild()
                    }
                }
            )
            content.addView(row)
        }
    }
    rebuild()
    showSettingsContentPage(R.string.autocorrect_exceptions, content, includePreview = false)
}

/**
 * The words the user blocked from suggestions (long-press in the strip), with
 * per-word unblock and unblock-all. Writes go through [WordSetStore]; the service
 * watches the key and applies changes live, no IME restart needed.
 */
internal fun MainActivity.showBlockedWordsPage() {
    val activity = this
    val content =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(24))
        }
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
            content.addView(
                TextView(this).apply {
                    text = getString(R.string.blocked_words_empty)
                    textSize = 14f
                    setTextColor(getColor(R.color.kb_toolbar_icon))
                    setPadding(0, dp(8), 0, dp(8))
                }
            )
            content.addView(
                addWordButton(R.string.add_blocked_word) { word ->
                    blockWord(word)
                    rebuild()
                }
            )
            return
        }
        val header =
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(4), 0, dp(8))
            }
        header.addView(
            TextView(this).apply {
                text = resources.getQuantityString(R.plurals.blocked_word_count, words.size, words.size)
                textSize = 13f
                setTextColor(getColor(R.color.kb_toolbar_icon))
                layoutParams =
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
        )
        header.addView(
            addWordButton(R.string.add_blocked_word) { word ->
                blockWord(word)
                rebuild()
            }
        )
        header.addView(
            Button(this).apply {
                text = getString(R.string.unblock_all_words)
                setOnClickListener {
                    AlertDialog.Builder(activity)
                        .setTitle(R.string.unblock_all_words)
                        .setMessage(R.string.unblock_all_words_confirmation)
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(R.string.delete) { _, _ ->
                            WordSetStore.save(
                                activity,
                                AppConfig.BLOCKED_WORDS,
                                emptySet(),
                            )
                            Toast.makeText(
                                    activity,
                                    R.string.blocked_words_cleared,
                                    Toast.LENGTH_SHORT,
                                )
                                .show()
                            rebuild()
                        }
                        .show()
                }
            }
        )
        content.addView(header)
        for (word in words.sorted()) {
            val row =
                LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(6), 0, dp(6))
                }
            row.addView(
                TextView(this).apply {
                    text = word
                    textSize = 16f
                    setTextColor(getColor(R.color.kb_key_text))
                    layoutParams =
                        LinearLayout.LayoutParams(
                            0,
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            1f,
                        )
                }
            )
            row.addView(
                ImageButton(this).apply {
                    setImageResource(R.drawable.ic_delete)
                    contentDescription = getString(R.string.unblock_word)
                    setBackgroundColor(Color.TRANSPARENT)
                    setColorFilter(getColor(R.color.kb_toolbar_icon))
                    minimumWidth = dp(40)
                    minimumHeight = dp(40)
                    setPadding(dp(8), dp(8), dp(8), dp(8))
                    setOnClickListener {
                        val updated =
                            WordSetStore.load(activity, AppConfig.BLOCKED_WORDS) -
                                word
                        WordSetStore.save(activity, AppConfig.BLOCKED_WORDS, updated)
                        rebuild()
                    }
                }
            )
            content.addView(row)
        }
    }
    rebuild()
    showSettingsContentPage(R.string.blocked_words, content, includePreview = false)
}

/**
 * The learned word pairs behind next-word prediction, strongest first, with
 * per-pair delete and delete-all. Writes go through [PersonalDictionaryStore];
 * the service watches the key and reloads live.
 */
internal fun MainActivity.showPersonalBigramsPage() {
    val activity = this
    val content =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(24))
        }
    fun rebuild() {
        content.removeAllViews()
        val entries =
            PersonalDictionaryStore.sortedBigramEntries(
                PersonalDictionaryStore.loadBigrams(this)
            )
        if (entries.isEmpty()) {
            content.addView(
                TextView(this).apply {
                    text = getString(R.string.personal_bigrams_empty)
                    textSize = 14f
                    setTextColor(getColor(R.color.kb_toolbar_icon))
                    setPadding(0, dp(8), 0, 0)
                }
            )
            return
        }
        val header =
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(4), 0, dp(8))
            }
        header.addView(
            TextView(this).apply {
                text = resources.getQuantityString(R.plurals.personal_bigram_count, entries.size, entries.size)
                textSize = 13f
                setTextColor(getColor(R.color.kb_toolbar_icon))
                layoutParams =
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
        )
        header.addView(
            Button(this).apply {
                text = getString(R.string.delete_all_pairs)
                setOnClickListener {
                    AlertDialog.Builder(activity)
                        .setTitle(R.string.delete_all_pairs)
                        .setMessage(R.string.delete_all_pairs_confirmation)
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(R.string.delete) { _, _ ->
                            PersonalDictionaryStore.saveBigrams(
                                activity,
                                emptyMap(),
                            )
                            Toast.makeText(
                                    activity,
                                    R.string.personal_bigrams_cleared,
                                    Toast.LENGTH_SHORT,
                                )
                                .show()
                            rebuild()
                        }
                        .show()
                }
            }
        )
        content.addView(header)
        for ((previous, next, count) in entries) {
            val row =
                LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(6), 0, dp(6))
                }
            row.addView(
                TextView(this).apply {
                    text = "$previous → $next"
                    textSize = 16f
                    setTextColor(getColor(R.color.kb_key_text))
                    layoutParams =
                        LinearLayout.LayoutParams(
                            0,
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                            1f,
                        )
                }
            )
            row.addView(
                TextView(this).apply {
                    text = count.toString()
                    textSize = 12f
                    setTextColor(getColor(R.color.kb_toolbar_icon))
                    setPadding(0, 0, dp(8), 0)
                }
            )
            row.addView(
                ImageButton(this).apply {
                    setImageResource(R.drawable.ic_delete)
                    contentDescription = getString(R.string.delete_pair)
                    setBackgroundColor(Color.TRANSPARENT)
                    setColorFilter(getColor(R.color.kb_toolbar_icon))
                    minimumWidth = dp(40)
                    minimumHeight = dp(40)
                    setPadding(dp(8), dp(8), dp(8), dp(8))
                    setOnClickListener {
                        val updated =
                            PersonalDictionaryStore.loadBigrams(activity)
                                .mapValues { it.value.toMutableMap() }
                                .toMutableMap()
                        updated[previous]?.remove(next)
                        if (updated[previous]?.isEmpty() == true) updated.remove(previous)
                        PersonalDictionaryStore.saveBigrams(activity, updated)
                        rebuild()
                    }
                }
            )
            content.addView(row)
        }
    }
    rebuild()
    showSettingsContentPage(R.string.personal_bigrams, content, includePreview = false)
}

/**
 * The text-expansion management page: every snippet (shortcut -> expansion) with a
 * delete button per item, plus an add dialog. Writes go through
 * [com.novaboard.ime.snippets.SnippetStore]; the IME reads the store when a word is
 * finished, so edits apply to the next typed shortcut immediately.
 */
internal fun MainActivity.showSnippetsPage() {
    val activity = this
    val content =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(24))
        }
    fun rebuild() {
        content.removeAllViews()
        val snippets = com.novaboard.ime.snippets.SnippetStore.load(this)
        val header =
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(4), 0, dp(8))
            }
        header.addView(
            TextView(this).apply {
                text = resources.getQuantityString(R.plurals.text_expansion_count, snippets.size, snippets.size)
                textSize = 13f
                setTextColor(getColor(R.color.kb_toolbar_icon))
                layoutParams =
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
        )
        header.addView(
            Button(this).apply {
                text = getString(R.string.snippet_add)
                setOnClickListener { showAddSnippetDialog { rebuild() } }
            }
        )
        content.addView(header)
        if (snippets.isEmpty()) {
            content.addView(
                TextView(this).apply {
                    text = getString(R.string.text_expansion_empty)
                    textSize = 14f
                    setTextColor(getColor(R.color.kb_toolbar_icon))
                    setPadding(0, dp(8), 0, 0)
                }
            )
            return
        }
        for ((code, expansion) in com.novaboard.ime.snippets.SnippetStore.sortedEntries(snippets)) {
            val row =
                LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(6), 0, dp(6))
                }
            val labels =
                LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams =
                        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
            labels.addView(
                TextView(this).apply {
                    text = code
                    textSize = 16f
                    setTextColor(getColor(R.color.kb_key_text))
                }
            )
            labels.addView(
                TextView(this).apply {
                    text = expansion
                    textSize = 13f
                    setTextColor(getColor(R.color.kb_toolbar_icon))
                }
            )
            row.addView(labels)
            row.addView(
                ImageButton(this).apply {
                    setImageResource(R.drawable.ic_delete)
                    contentDescription = getString(R.string.snippet_delete)
                    setBackgroundColor(Color.TRANSPARENT)
                    setColorFilter(getColor(R.color.kb_toolbar_icon))
                    minimumWidth = dp(40)
                    minimumHeight = dp(40)
                    setPadding(dp(8), dp(8), dp(8), dp(8))
                    setOnClickListener {
                        val updated =
                            com.novaboard.ime.snippets.SnippetStore.load(activity)
                                .toMutableMap()
                        updated.remove(code)
                        com.novaboard.ime.snippets.SnippetStore.save(activity, updated)
                        rebuild()
                    }
                }
            )
            content.addView(row)
        }
    }
    rebuild()
    showSettingsContentPage(R.string.text_expansion, content, includePreview = false)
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
