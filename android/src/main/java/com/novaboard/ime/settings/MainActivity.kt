package com.novaboard.ime.settings

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.novaboard.ime.AppConfig
import com.novaboard.ime.BuildConfig
import com.novaboard.ime.R
import com.novaboard.ime.backup.BackupCodec
import com.novaboard.ime.backup.BackupCrypto
import com.novaboard.ime.backup.BackupData
import com.novaboard.ime.backup.BackupDecryptException
import com.novaboard.ime.backup.BackupFormatException
import com.novaboard.ime.backup.BackupManager
import com.novaboard.ime.backup.PersonalDictionaryStore
import com.novaboard.ime.backup.WordSetStore
import com.novaboard.ime.clipboard.ClipboardHistoryManager
import com.novaboard.ime.hotkeys.HotkeyController
import com.novaboard.ime.hotkeys.HotkeyLayoutStore
import com.novaboard.ime.hotkeys.HotkeyMacroStore
import com.novaboard.ime.hotkeys.StandardHotkey
import com.novaboard.ime.theme.ThemeManager
import com.novaboard.ime.theme.ThemeMode
import com.novaboard.ime.util.AppLog
import com.novaboard.ime.view.KeyboardView

class MainActivity : AppCompatActivity() {
    private val settingsPageStack = ArrayDeque<View>()
    private val requestMicrophone =
        registerForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
        ) { granted ->
            val message =
                if (granted) R.string.voice_permission_granted else R.string.voice_permission_denied
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        }
    /** Passphrase for an in-flight encrypted export; consumed (and cleared) by [createBackup]. */
    private var pendingExportPassphrase: String? = null

    private val createBackup =
        registerForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.CreateDocument(
                "application/json"
            )
        ) { destination ->
            if (destination == null) return@registerForActivityResult
            runCatching {
                val plain = BackupManager.createBackup(this)
                val passphrase = pendingExportPassphrase
                pendingExportPassphrase = null
                val json =
                    if (passphrase != null) BackupCrypto.encrypt(plain, passphrase) else plain
                contentResolver.openOutputStream(destination)?.use { stream ->
                    stream.write(json.toByteArray(Charsets.UTF_8))
                } ?: error("no output stream")
            }
                .onSuccess {
                    Toast.makeText(this, R.string.backup_exported, Toast.LENGTH_SHORT).show()
                }
                .onFailure {
                    AppLog.e("MainActivity", "Failed to export backup", it)
                    Toast.makeText(this, R.string.backup_export_failed, Toast.LENGTH_LONG).show()
                }
        }
    private val openBackup =
        registerForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
        ) { source ->
            if (source == null) return@registerForActivityResult
            runCatching {
                contentResolver.openInputStream(source)?.bufferedReader()?.readText()
                    ?: error("no input stream")
            }
                .onSuccess { text ->
                    if (BackupCrypto.isEncrypted(text)) {
                        showDecryptBackupDialog(text)
                    } else {
                        decodeAndConfirmBackup(text)
                    }
                }
                .onFailure {
                    AppLog.e("MainActivity", "Failed to read backup", it)
                    Toast.makeText(this, R.string.backup_import_failed, Toast.LENGTH_LONG).show()
                }
        }

    /** Decodes a plain backup document and asks for confirmation before applying it. */
    private fun decodeAndConfirmBackup(text: String) {
        runCatching { BackupCodec.decode(text) }
            .onSuccess { data -> showImportBackupDialog(data) }
            .onFailure {
                AppLog.e("MainActivity", "Failed to decode backup", it)
                val message =
                    if (it is BackupFormatException) R.string.backup_invalid_file
                    else R.string.backup_import_failed
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            }
    }

    /** Asks for the passphrase of an encrypted backup, then continues as a plain import. */
    private fun showDecryptBackupDialog(envelopeText: String) {
        val field = passphraseField(getString(R.string.backup_passphrase))
        val container =
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(20), dp(8), dp(20), 0)
                addView(field)
            }
        AlertDialog.Builder(this)
            .setTitle(R.string.backup_encrypted_title)
            .setMessage(R.string.backup_encrypted_prompt)
            .setView(container)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.backup_decrypt_action) { _, _ ->
                runCatching { BackupCodec.decode(BackupCrypto.decrypt(envelopeText, field.text.toString())) }
                    .onSuccess { data -> showImportBackupDialog(data) }
                    .onFailure {
                        AppLog.e("MainActivity", "Failed to open encrypted backup", it)
                        val message =
                            when (it) {
                                is BackupDecryptException -> R.string.backup_wrong_passphrase
                                is BackupFormatException -> R.string.backup_invalid_file
                                else -> R.string.backup_import_failed
                            }
                        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                    }
            }
            .show()
    }

    /** A password-style text field for the backup passphrase dialogs. */
    private fun passphraseField(hint: String): EditText =
        EditText(this).apply {
            this.hint = hint
            inputType =
                android.text.InputType.TYPE_CLASS_TEXT or
                    android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine(true)
        }
    private val createReport =
        registerForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.CreateDocument("text/plain")
        ) { destination ->
            if (destination == null) return@registerForActivityResult
            runCatching {
                    AppLog.exportReport(this, destination)
                }
                .onSuccess {
                    Toast.makeText(this, R.string.app_log_exported, Toast.LENGTH_SHORT).show()
                }
                .onFailure {
                    AppLog.e("MainActivity", "Failed to export diagnostic report", it)
                    Toast.makeText(this, R.string.app_log_export_failed, Toast.LENGTH_LONG).show()
                }
        }

    /** TEMPORARY quick-delete diagnostic. Remove with every other "NovaBoardDel" reference. */
    private fun diagBuildInfo() {
        val lines =
            mutableListOf(
                "DIAG v4 built 2026-09-22 01:03 UTC | app=$packageName vc=${BuildConfig.VERSION_CODE}"
            )
        lines +=
            runCatching {
                    val m =
                        Class.forName("com.novaboard.ime.NovaBoardService")
                            .getDeclaredMethod("deletionController")
                    "deletionController -> ${m.returnType.simpleName}"
                }
                .getOrElse { "deletionController -> MISSING (${it.javaClass.simpleName})" }
        lines +=
            runCatching {
                    "currentIME=" +
                        android.provider.Settings.Secure.getString(
                            contentResolver,
                            android.provider.Settings.Secure.DEFAULT_INPUT_METHOD,
                        )
                }
                .getOrElse { "currentIME=? (${it.javaClass.simpleName})" }
        lines +=
            runCatching {
                    "enabledIMEs=" +
                        getSystemService(InputMethodManager::class.java)
                            ?.enabledInputMethodList
                            ?.joinToString(",") { it.packageName }
                }
                .getOrElse { "enabledIMEs=? (${it.javaClass.simpleName})" }
        lines.forEach { AppLog.i("NovaBoardDel", it) }
        Toast.makeText(this, lines.joinToString("\n"), Toast.LENGTH_LONG).show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        AppLog.init(this)
        AppLog.i("MainActivity", "Settings screen opened")
        diagBuildInfo()
        ThemeManager.applyStored(this)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (!closeTopSettingsPage()) finish()
                }
            },
        )
        findViewById<ImageButton>(R.id.btnBack).setOnClickListener {
            if (!closeTopSettingsPage()) finish()
        }
        if (
            intent.getBooleanExtra(EXTRA_REQUEST_MICROPHONE, false) &&
                android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M &&
                checkSelfPermission(Manifest.permission.RECORD_AUDIO) !=
                    PackageManager.PERMISSION_GRANTED
        ) {
            requestMicrophone.launch(Manifest.permission.RECORD_AUDIO)
        }

        findViewById<Button>(R.id.btnEnable).setOnClickListener {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        }
        findViewById<Button>(R.id.btnSwitch).setOnClickListener {
            val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showInputMethodPicker()
        }
        findViewById<Button>(R.id.btnExportLog).setOnClickListener { showExportLogDialog() }
        findViewById<Button>(R.id.btnClearLog).setOnClickListener { showClearLogDialog() }
        findViewById<Button>(R.id.btnExportBackup).setOnClickListener { launchBackupExport() }
        findViewById<Button>(R.id.btnImportBackup).setOnClickListener { launchBackupImport() }
        findViewById<Button>(R.id.btnCheckForUpdates).setOnClickListener {
            try {
                startActivity(
                    Intent(
                        Intent.ACTION_VIEW,
                        Uri.parse(BuildConfig.RELEASE_PAGE_URL),
                    )
                )
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(this, R.string.release_page_open_failed, Toast.LENGTH_LONG).show()
            }
        }
        findViewById<Button>(R.id.btnThemeSettings).setOnClickListener {
            showThemeDialog()
        }
        findViewById<Button>(R.id.btnLayoutSettings).setOnClickListener {
            showPreferencePage(
                R.string.layout_keys,
                listOf(
                    PreferenceSpec(
                        R.string.number_row,
                        R.string.number_row_summary,
                        AppConfig.SHOW_NUMBER_ROW,
                    ),
                    PreferenceSpec(
                        R.string.arrow_keys,
                        R.string.arrow_keys_summary,
                        AppConfig.SHOW_ARROW_KEYS,
                    ),
                    PreferenceSpec(
                        R.string.key_popups,
                        R.string.key_popups_summary,
                        AppConfig.KEY_POPUPS,
                    ),
                    PreferenceSpec(
                        R.string.lock_combo,
                        R.string.lock_combo_summary,
                        AppConfig.HOTKEY_LOCK_ENABLED,
                    ),
                ),
                onContent = { content ->
                    addChoiceRow(
                        content,
                        title = getString(R.string.one_handed_mode),
                        summary = getString(R.string.one_handed_mode_summary),
                        valueLabel = { idx ->
                            when (idx) {
                                AppConfig.ONE_HANDED_LEFT -> getString(R.string.one_handed_left)
                                AppConfig.ONE_HANDED_RIGHT -> getString(R.string.one_handed_right)
                                else -> getString(R.string.one_handed_off)
                            }
                        },
                        currentIndex = { KeyboardPreferences.getOneHandedMode(this) },
                        maxIndex = 2,
                        onPick = { idx -> KeyboardPreferences.setOneHandedMode(this, idx) },
                    )
                },
            )
        }
        findViewById<Button>(R.id.btnHotkeyOrder).setOnClickListener {
            showHotkeyOrderPage()
        }
        findViewById<ImageButton>(R.id.btnLayoutPreview).setOnClickListener {
            showLayoutPreview()
        }
        findViewById<Button>(R.id.btnTypingSettings).setOnClickListener {
            showPreferencePage(
                R.string.typing,
                listOf(
                    PreferenceSpec(
                        R.string.cursor_control,
                        R.string.cursor_control_summary,
                        AppConfig.CURSOR_CONTROL,
                    ),
                    PreferenceSpec(
                        R.string.quick_delete,
                        R.string.quick_delete_summary,
                        AppConfig.QUICK_DELETE,
                    ),
                    PreferenceSpec(
                        R.string.gesture_typing,
                        R.string.gesture_typing_summary,
                        AppConfig.GESTURE_TYPING,
                    ),
                    PreferenceSpec(
                        R.string.show_suggestions,
                        R.string.show_suggestions_summary,
                        AppConfig.SHOW_SUGGESTIONS,
                    ),
                    PreferenceSpec(
                        R.string.auto_capitalise,
                        R.string.auto_capitalise_summary,
                        AppConfig.AUTO_CAPITALISE,
                    ),
                    PreferenceSpec(
                        R.string.double_space_period,
                        R.string.double_space_period_summary,
                        AppConfig.DOUBLE_SPACE_PERIOD,
                    ),
                    PreferenceSpec(
                        R.string.next_word_suggestions,
                        R.string.next_word_suggestions_summary,
                        AppConfig.NEXT_WORD_SUGGESTIONS,
                    ),
                    PreferenceSpec(
                        R.string.personal_bigram_learning,
                        R.string.personal_bigram_learning_summary,
                        AppConfig.PERSONAL_BIGRAM_LEARNING,
                    ),
                    PreferenceSpec(
                        R.string.auto_correct,
                        R.string.auto_correct_summary,
                        AppConfig.AUTO_CORRECT,
                    ),
                    PreferenceSpec(
                        R.string.emoji_suggestions,
                        R.string.emoji_suggestions_summary,
                        AppConfig.EMOJI_SUGGESTIONS,
                    ),
                    PreferenceSpec(
                        R.string.spell_check,
                        R.string.spell_check_summary,
                        AppConfig.SPELL_CHECK,
                    ),
                    PreferenceSpec(
                        R.string.block_offensive_words,
                        R.string.block_offensive_words_summary,
                        AppConfig.BLOCK_OFFENSIVE_WORDS,
                    ),
                ),
                onContent = { content -> addAutocorrectExceptionsRow(content) },
            )
        }
        findViewById<Button>(R.id.btnLanguageSettings).setOnClickListener {
            showPreferencePage(
                R.string.languages,
                listOf(
                    PreferenceSpec(
                        R.string.language_english,
                        R.string.language_english_summary,
                        AppConfig.LANGUAGE_ENGLISH,
                    ),
                    PreferenceSpec(
                        R.string.language_indonesian,
                        R.string.language_indonesian_summary,
                        AppConfig.LANGUAGE_INDONESIAN,
                    ),
                ),
                onContent = { content ->
                    content.addView(
                        TextView(this).apply {
                            text = getString(R.string.dictionary_credit)
                            textSize = 12f
                            setTextColor(getColor(R.color.kb_toolbar_icon))
                            setPadding(0, dp(16), 0, 0)
                        }
                    )
                },
            )
        }
        findViewById<Button>(R.id.btnPersonalDictionary).setOnClickListener {
            showPersonalDictionaryPage()
        }
        findViewById<Button>(R.id.btnSnippets).setOnClickListener { showSnippetsPage() }
        findViewById<Button>(R.id.btnBlockedWords).setOnClickListener { showBlockedWordsPage() }
        findViewById<Button>(R.id.btnPersonalBigrams).setOnClickListener {
            showPersonalBigramsPage()
        }
        findViewById<Button>(R.id.btnEmojiSettings).setOnClickListener {
            showPreferencePage(
                R.string.emoji,
                listOf(
                    PreferenceSpec(
                        R.string.dedicated_emoji_key,
                        R.string.dedicated_emoji_key_summary,
                        AppConfig.DEDICATED_EMOJI_KEY,
                    )
                ),
            )
        }
        findViewById<Button>(R.id.btnClipboardSettings).setOnClickListener {
            showPreferencePage(
                R.string.clipboard,
                listOf(
                    PreferenceSpec(
                        R.string.image_clipboard_history,
                        R.string.image_clipboard_history_summary,
                        AppConfig.IMAGE_CLIPBOARD_HISTORY,
                    ),
                    PreferenceSpec(
                        R.string.clipboard_suggestion,
                        R.string.clipboard_suggestion_summary,
                        AppConfig.CLIPBOARD_SUGGESTION,
                    ),
                ),
                onContent = { content ->
                    addChoiceRow(
                        content,
                        title = getString(R.string.clipboard_max_items),
                        summary = getString(R.string.clipboard_max_items_summary),
                        valueLabel = { idx ->
                            val n = CLIPBOARD_SIZE_CHOICES[idx]
                            getString(R.string.clipboard_max_items_value, n)
                        },
                        currentIndex = { KeyboardPreferences.getClipboardMaxItems(this) },
                        maxIndex = CLIPBOARD_SIZE_CHOICES.lastIndex,
                        onPick = { idx ->
                            KeyboardPreferences.setClipboardMaxItemsIndex(this, idx)
                        },
                    )
                    addChoiceRow(
                        content,
                        title = getString(R.string.clipboard_max_age),
                        summary = getString(R.string.clipboard_max_age_summary),
                        valueLabel = { idx ->
                            val days = CLIPBOARD_AGE_CHOICES[idx]
                            if (days == 0) getString(R.string.clipboard_max_age_forever)
                            else
                                resources.getQuantityString(
                                    R.plurals.clipboard_max_age_days,
                                    days,
                                    days,
                                )
                        },
                        currentIndex = { KeyboardPreferences.getClipboardMaxAgeDays(this) },
                        maxIndex = CLIPBOARD_AGE_CHOICES.lastIndex,
                        onPick = { idx ->
                            KeyboardPreferences.setClipboardMaxAgeIndex(this, idx)
                        },
                    )
                },
            )
        }
        findViewById<Button>(R.id.btnSoundSettings).setOnClickListener {
            showPreferencePage(
                R.string.sound_vibration,
                listOf(
                    PreferenceSpec(
                        R.string.keypress_sound,
                        R.string.keypress_sound_summary,
                        AppConfig.SOUND_ON_KEYPRESS,
                    ),
                    PreferenceSpec(
                        R.string.keypress_vibration,
                        R.string.keypress_vibration_summary,
                        AppConfig.VIBRATION_ON_KEYPRESS,
                    ),
                ),
            )
        }
        findViewById<Button>(R.id.btnIncognito).setOnClickListener {
            val enabled = !KeyboardPreferences.isIncognitoMode(this)
            KeyboardPreferences.setIncognitoMode(this, enabled)
            updateIncognitoButton()
            Toast.makeText(
                    this,
                    if (enabled) R.string.incognito_on else R.string.incognito_off,
                    Toast.LENGTH_SHORT,
                )
                .show()
        }
        findViewById<Button>(R.id.btnResetSettings).setOnClickListener {
            KeyboardPreferences.reset(this)
            updateIncognitoButton()
            Toast.makeText(this, R.string.settings_reset, Toast.LENGTH_SHORT).show()
        }
        updateIncognitoButton()

        setSettingsRowIcon(R.id.btnEnable, R.drawable.ic_keyboard)
        setSettingsRowIcon(R.id.btnSwitch, R.drawable.ic_keyboard)
        setSettingsRowIcon(R.id.btnLayoutSettings, R.drawable.ic_keyboard)
        setSettingsRowIcon(R.id.btnHotkeyOrder, R.drawable.ic_hotkeys)
        setSettingsRowIcon(R.id.btnTypingSettings, R.drawable.ic_typing)
        setSettingsRowIcon(R.id.btnLanguageSettings, R.drawable.ic_language)
        setSettingsRowIcon(R.id.btnPersonalDictionary, R.drawable.ic_personal_dictionary)
        setSettingsRowIcon(R.id.btnSnippets, R.drawable.ic_snippets)
        setSettingsRowIcon(R.id.btnBlockedWords, R.drawable.ic_blocked_words)
        setSettingsRowIcon(R.id.btnPersonalBigrams, R.drawable.ic_personal_bigrams)
        setSettingsRowIcon(R.id.btnEmojiSettings, R.drawable.ic_emoji)
        setSettingsRowIcon(R.id.btnClipboardSettings, R.drawable.ic_clipboard)
        setSettingsRowIcon(R.id.btnSoundSettings, R.drawable.ic_mic)
        setSettingsRowIcon(R.id.btnIncognito, R.drawable.ic_privacy)
        setSettingsRowIcon(R.id.btnExportLog, R.drawable.ic_info)
        setSettingsRowIcon(R.id.btnClearLog, R.drawable.ic_reset)
        setSettingsRowIcon(R.id.btnExportBackup, R.drawable.ic_backup_export)
        setSettingsRowIcon(R.id.btnImportBackup, R.drawable.ic_backup_import)
        setSettingsRowIcon(R.id.btnCheckForUpdates, R.drawable.ic_info)
        setSettingsRowIcon(R.id.btnThemeSettings, R.drawable.ic_theme)
        setSettingsRowIcon(R.id.btnResetSettings, R.drawable.ic_reset)
        setupSettingsSearch()
        setupSettingsSections()
    }

    /** One collapsible Settings-home section: header view plus the rows it folds away. */
    private data class HomeSection(val key: String, val headerId: Int, val rowIds: List<Int>)

    private val homeSections =
        listOf(
            HomeSection(
                SettingsSections.KEYBOARD,
                R.id.sectionKeyboard,
                listOf(
                    R.id.btnLayoutSettings,
                    R.id.btnHotkeyOrder,
                    R.id.btnTypingSettings,
                    R.id.btnLanguageSettings,
                    R.id.btnPersonalDictionary,
                    R.id.btnSnippets,
                    R.id.btnBlockedWords,
                    R.id.btnPersonalBigrams,
                    R.id.btnEmojiSettings,
                    R.id.btnClipboardSettings,
                    R.id.btnSoundSettings,
                    R.id.btnIncognito,
                ),
            ),
            HomeSection(
                SettingsSections.APP,
                R.id.sectionApp,
                listOf(
                    R.id.btnExportLog,
                    R.id.btnClearLog,
                    R.id.btnExportBackup,
                    R.id.btnImportBackup,
                    R.id.btnCheckForUpdates,
                    R.id.btnThemeSettings,
                    R.id.btnResetSettings,
                ),
            ),
        )

    private var collapsedSections: Set<String> = SettingsSections.defaultCollapsed()

    /**
     * Wires expand/collapse on the section headers. Sections start collapsed (the home
     * list had grown long; search reaches every destination regardless) and the user's
     * toggles persist across visits.
     */
    private fun setupSettingsSections() {
        collapsedSections =
            SettingsSections.effective(KeyboardPreferences.getCollapsedSections(this))
        for (section in homeSections) {
            findViewById<TextView>(section.headerId).setOnClickListener {
                collapsedSections = SettingsSections.toggled(collapsedSections, section.key)
                KeyboardPreferences.setCollapsedSections(this, collapsedSections)
                applyHomeVisibility(filtering = false)
            }
        }
        applyHomeVisibility(filtering = false)
    }

    /**
     * Single source of truth for home-list visibility: while searching, only the app
     * bar, search field, and results show; otherwise the setup rows and section
     * headers always show and each section's rows follow its collapsed state.
     */
    private fun applyHomeVisibility(filtering: Boolean) {
        val homeList = findViewById<LinearLayout>(R.id.settingsHomeList)
        for (i in 0 until homeList.childCount) {
            val child = homeList.getChildAt(i)
            child.visibility =
                when {
                    child.id == R.id.settingsAppBar || child.id == R.id.editSettingsSearch ->
                        View.VISIBLE
                    child.id == R.id.settingsSearchResults ->
                        if (filtering) View.VISIBLE else View.GONE
                    filtering -> View.GONE
                    else -> {
                        val section = homeSections.firstOrNull { child.id in it.rowIds }
                        if (section != null && section.key in collapsedSections) View.GONE
                        else View.VISIBLE
                    }
                }
        }
        for (section in homeSections) {
            val header = findViewById<TextView>(section.headerId)
            header.setCompoundDrawablesWithIntrinsicBounds(
                0,
                0,
                if (section.key in collapsedSections) R.drawable.ic_chevron_down
                else R.drawable.ic_chevron_up,
                0,
            )
            header.compoundDrawableTintList =
                ColorStateList.valueOf(getColor(R.color.kb_toolbar_icon))
        }
    }

    /**
     * Wires the home search field: while a query is present, the home rows are replaced
     * by the matching destinations; tapping one clears the search (restoring the home
     * list) and then clicks the real row, so navigation reuses the existing listeners.
     */
    private fun setupSettingsSearch() {
        val searchField = findViewById<EditText>(R.id.editSettingsSearch)
        val results = findViewById<LinearLayout>(R.id.settingsSearchResults)
        val destinations =
            listOf(
                settingsDestination(R.id.btnLayoutSettings, "keys size one-handed number row arrow popups lock"),
                settingsDestination(R.id.btnHotkeyOrder, "shortcuts order ctrl alt combos"),
                settingsDestination(R.id.btnTypingSettings, "autocorrect capitalisation suggestions emoji spell check double space gesture"),
                settingsDestination(R.id.btnLanguageSettings, "dictionary english indonesian bahasa packs"),
                settingsDestination(R.id.btnPersonalDictionary, "learned words vocabulary"),
                settingsDestination(R.id.btnSnippets, "text expansion abbreviations shortcuts"),
                settingsDestination(R.id.btnBlockedWords, "blocked blacklist offensive filter banned"),
                settingsDestination(R.id.btnPersonalBigrams, "word pairs learned prediction bigrams"),
                settingsDestination(R.id.btnEmojiSettings, "emoji"),
                settingsDestination(R.id.btnClipboardSettings, "history clips saved"),
                settingsDestination(R.id.btnSoundSettings, "voice microphone vibration audio"),
                settingsDestination(R.id.btnThemeSettings, "dark light appearance"),
                settingsDestination(R.id.btnExportBackup, "backup save export file"),
                settingsDestination(R.id.btnImportBackup, "backup restore import file"),
                settingsDestination(R.id.btnCheckForUpdates, "version release download"),
                settingsDestination(R.id.btnResetSettings, "defaults restore clear erase"),
            )
        searchField.addTextChangedListener(
            object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}

                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}

                override fun afterTextChanged(s: Editable?) {
                    updateSettingsSearch(s?.toString().orEmpty(), destinations, results, searchField)
                }
            }
        )
    }

    private fun settingsDestination(viewId: Int, keywords: String): SettingsDestination =
        SettingsDestination(viewId, findViewById<Button>(viewId).text.toString(), keywords)

    private fun updateSettingsSearch(
        query: String,
        destinations: List<SettingsDestination>,
        results: LinearLayout,
        searchField: EditText,
    ) {
        val filtering = query.isNotBlank()
        applyHomeVisibility(filtering)
        results.removeAllViews()
        if (filtering) {
            val matches = filterSettingsDestinations(query, destinations)
            if (matches.isEmpty()) {
                val empty = TextView(this)
                empty.text = getString(R.string.settings_search_no_results)
                empty.setPadding(dp(24), dp(16), dp(24), dp(16))
                results.addView(empty)
            }
            for (destination in matches) {
                val row = Button(this, null, 0, R.style.NovaBoardSettingsListRow)
                row.text = destination.title
                row.setOnClickListener {
                    searchField.text.clear()
                    findViewById<Button>(destination.viewId).performClick()
                }
                results.addView(row)
            }
        }
    }

    private fun setSettingsRowIcon(buttonId: Int, drawableRes: Int) {
        findViewById<Button>(buttonId).apply {
            setCompoundDrawablesWithIntrinsicBounds(drawableRes, 0, 0, 0)
            compoundDrawablePadding = dp(20)
            compoundDrawableTintList = ColorStateList.valueOf(getColor(R.color.kb_toolbar_icon))
        }
    }

    private fun showThemeDialog() {
        val labels =
            arrayOf(
                getString(R.string.theme_system),
                getString(R.string.theme_light),
                getString(R.string.theme_dark),
            )
        val selected =
            when (ThemeManager.get(this)) {
                ThemeMode.SYSTEM -> 0
                ThemeMode.LIGHT -> 1
                ThemeMode.DARK -> 2
            }
        showChoicePage(R.string.theme_label, labels, selected) { which ->
            ThemeManager.set(
                this,
                when (which) {
                    1 -> ThemeMode.LIGHT
                    2 -> ThemeMode.DARK
                    else -> ThemeMode.SYSTEM
                },
            )
            recreate()
        }
    }

    /**
     * Clears the app-owned diagnostic log so an exported report only contains fresh events.
     * Destructive, so it asks first; the result is reported in a toast either way.
     */
    private fun showClearLogDialog() {
        AlertDialog.Builder(this)
            .setTitle(R.string.clear_app_log_confirm_title)
            .setMessage(R.string.clear_app_log_confirm_message)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.clear_app_log_confirm_yes) { _, _ ->
                val cleared = runCatching { AppLog.clearLogs() }.getOrDefault(false)
                Toast.makeText(
                        this,
                        if (cleared) R.string.clear_app_log_done else R.string.clear_app_log_failed,
                        Toast.LENGTH_SHORT,
                    )
                    .show()
            }
            .show()
    }

    private fun showExportLogDialog() {
        val options =
            arrayOf(
                getString(R.string.app_log_copy_to_clipboard),
                getString(R.string.app_log_export_as_file),
            )
        AlertDialog.Builder(this)
            .setTitle(R.string.export_app_log)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> copyReportToClipboard()
                    else -> launchReportExport()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun copyReportToClipboard() {
        runCatching {
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                val report = AppLog.buildReport(this)
                clipboard.setPrimaryClip(
                    ClipData.newPlainText("NovaBoard diagnostic report", report)
                )
            }
            .onSuccess {
                Toast.makeText(this, R.string.app_log_copied, Toast.LENGTH_SHORT).show()
            }
            .onFailure {
                AppLog.e("MainActivity", "Failed to copy diagnostic report", it)
                Toast.makeText(this, R.string.app_log_copy_failed, Toast.LENGTH_LONG).show()
            }
    }

    /** Offers a plain or passphrase-encrypted backup, then opens the document picker. */
    private fun launchBackupExport() {
        val options =
            arrayOf(
                getString(R.string.backup_export_plain),
                getString(R.string.backup_export_encrypted),
            )
        AlertDialog.Builder(this)
            .setTitle(R.string.export_backup)
            .setItems(options) { _, which ->
                if (which == 1) showExportPassphraseDialog() else startBackupDocument()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    /** Collects and confirms the passphrase for an encrypted export. */
    private fun showExportPassphraseDialog() {
        val first = passphraseField(getString(R.string.backup_passphrase))
        val second = passphraseField(getString(R.string.backup_passphrase_confirm))
        val container =
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(20), dp(8), dp(20), 0)
                addView(first)
                addView(second)
            }
        AlertDialog.Builder(this)
            .setTitle(R.string.backup_encrypted_title)
            .setView(container)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.backup_encrypt_action) { _, _ ->
                val passphrase = first.text.toString()
                when {
                    passphrase.isEmpty() ->
                        Toast.makeText(this, R.string.backup_passphrase_empty, Toast.LENGTH_LONG)
                            .show()
                    passphrase != second.text.toString() ->
                        Toast.makeText(
                                this,
                                R.string.backup_passphrase_mismatch,
                                Toast.LENGTH_LONG,
                            )
                            .show()
                    else -> {
                        pendingExportPassphrase = passphrase
                        startBackupDocument()
                    }
                }
            }
            .show()
    }

    private fun startBackupDocument() {
        try {
            createBackup.launch("NovaBoard-backup.json")
        } catch (_: ActivityNotFoundException) {
            pendingExportPassphrase = null
            Toast.makeText(this, R.string.backup_export_failed, Toast.LENGTH_LONG).show()
        }
    }

    private fun launchBackupImport() {
        try {
            openBackup.launch(arrayOf("application/json", "text/plain"))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.backup_import_failed, Toast.LENGTH_LONG).show()
        }
    }

    private fun showImportBackupDialog(data: BackupData) {
        AlertDialog.Builder(this)
            .setTitle(R.string.backup_import_confirm_title)
            .setMessage(R.string.backup_import_confirm_message)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                runCatching { BackupManager.applyBackup(this, data) }
                    .onSuccess { applied ->
                        Toast.makeText(
                                this,
                                getString(
                                    R.string.backup_imported,
                                    applied.settings.size,
                                    applied.personalWords.size,
                                ),
                                Toast.LENGTH_LONG,
                            )
                            .show()
                    }
                    .onFailure {
                        AppLog.e("MainActivity", "Failed to apply backup", it)
                        Toast.makeText(this, R.string.backup_import_failed, Toast.LENGTH_LONG)
                            .show()
                    }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun launchReportExport() {
        try {
            createReport.launch("NovaBoard-diagnostic-report.txt")
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.app_log_export_failed, Toast.LENGTH_LONG).show()
        }
    }

    private fun updateIncognitoButton() {
        val button = findViewById<Button>(R.id.btnIncognito)
        button.text =
            getString(
                if (KeyboardPreferences.isIncognitoMode(this)) {
                    R.string.incognito_on
                } else {
                    R.string.incognito_mode
                }
            )
        button.contentDescription = getString(R.string.incognito_summary)
    }

    private fun showPreferencePage(
        titleRes: Int,
        specs: List<PreferenceSpec>,
        onContent: ((LinearLayout) -> Unit)? = null,
    ) {
        val content =
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(8), dp(16), dp(24))
            }
        specs.forEach { spec ->
            val row =
                LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = android.view.Gravity.CENTER_VERTICAL
                    setPadding(0, dp(8), 0, dp(8))
                }
            val labels =
                LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams =
                        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
            labels.addView(
                TextView(this).apply {
                    text = getString(spec.titleRes)
                    textSize = 16f
                    setTextColor(getColor(R.color.kb_key_text))
                }
            )
            labels.addView(
                TextView(this).apply {
                    text = getString(spec.summaryRes)
                    textSize = 12f
                    setTextColor(getColor(R.color.kb_toolbar_icon))
                }
            )
            row.addView(labels)
            row.addView(
                SettingsSwitch(this).apply {
                    checked = KeyboardPreferences.getBoolean(this@MainActivity, spec.key)
                    layoutParams = LinearLayout.LayoutParams(dp(56), dp(44))
                    onCheckedChange = { checked ->
                        KeyboardPreferences.setBoolean(this@MainActivity, spec.key, checked)
                    }
                }
            )
            content.addView(row)
        }
        if (titleRes == R.string.layout_keys) {
            val heightLabel =
                TextView(this).apply {
                    text =
                        getString(
                            R.string.keyboard_height_value,
                            KeyboardPreferences.getKeyboardHeightScale(this@MainActivity),
                        )
                    setPadding(0, 18, 0, 4)
                }
            content.addView(heightLabel)
            content.addView(
                SeekBar(this).apply {
                    max = 40
                    progress = KeyboardPreferences.getKeyboardHeightScale(this@MainActivity) - 80
                    contentDescription = getString(R.string.keyboard_height)
                    setOnSeekBarChangeListener(
                        object : SeekBar.OnSeekBarChangeListener {
                            override fun onProgressChanged(
                                seekBar: SeekBar?,
                                progress: Int,
                                fromUser: Boolean,
                            ) {
                                KeyboardPreferences.setKeyboardHeightScale(
                                    this@MainActivity,
                                    progress + 80,
                                )
                                heightLabel.text =
                                    getString(R.string.keyboard_height_value, progress + 80)
                            }

                            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit

                            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
                        }
                    )
                }
            )
            content.addView(
                Button(this).apply {
                    text = getString(R.string.delete_saved_image_clips)
                    contentDescription = getString(R.string.delete_saved_image_clips_summary)
                    setOnClickListener {
                        AlertDialog.Builder(this@MainActivity)
                            .setTitle(R.string.delete_saved_image_clips)
                            .setMessage(R.string.delete_saved_image_clips_confirmation)
                            .setNegativeButton(android.R.string.cancel, null)
                            .setPositiveButton(R.string.delete) { _, _ ->
                                val removed =
                                    ClipboardHistoryManager.clearStoredImageHistory(
                                        this@MainActivity
                                    )
                                Toast.makeText(
                                        this@MainActivity,
                                        getString(R.string.saved_image_clips_deleted, removed),
                                        Toast.LENGTH_SHORT,
                                    )
                                    .show()
                            }
                            .show()
                    }
                }
            )
        }
        if (titleRes == R.string.typing) {
            content.addView(
                Button(this).apply {
                    text = getString(R.string.clear_typing_data)
                    setOnClickListener {
                        getSharedPreferences("novaboard_prefs", MODE_PRIVATE)
                            .edit()
                            .putBoolean(AppConfig.CLEAR_TYPING_DATA, true)
                            .apply()
                        Toast.makeText(
                                this@MainActivity,
                                R.string.typing_data_cleared,
                                Toast.LENGTH_SHORT,
                            )
                            .show()
                    }
                }
            )
        }
        onContent?.invoke(content)
        showSettingsContentPage(titleRes, content, includePreview = true)
    }

    /**
     * A tappable setting row whose value is chosen from a fixed list via a dialog (row budget,
     * retention lifetime). Mirrors the switch-row layout: title + summary left, current value
     * right; tapping cycles nothing — it opens the picker.
     */
    private fun addChoiceRow(
        content: LinearLayout,
        title: String,
        summary: String,
        valueLabel: (Int) -> String,
        currentIndex: () -> Int,
        maxIndex: Int,
        onPick: (Int) -> Unit,
    ) {
        val valueView =
            TextView(this).apply {
                text = valueLabel(currentIndex())
                textSize = 14f
                setTextColor(getColor(R.color.kb_accent))
                setPadding(dp(12), 0, 0, 0)
            }
        val row =
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(0, dp(12), 0, dp(12))
                isClickable = true
                isFocusable = true
                val labels =
                    LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams =
                            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    }
                labels.addView(
                    TextView(this@MainActivity).apply {
                        text = title
                        textSize = 16f
                        setTextColor(getColor(R.color.kb_key_text))
                    }
                )
                labels.addView(
                    TextView(this@MainActivity).apply {
                        text = summary
                        textSize = 12f
                        setTextColor(getColor(R.color.kb_toolbar_icon))
                    }
                )
                addView(labels)
                addView(valueView)
                setOnClickListener {
                    val start = currentIndex()
                    val options = Array(maxIndex + 1) { valueLabel(it) }
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle(title)
                        .setSingleChoiceItems(options, start) { dialog, which ->
                            onPick(which)
                            valueView.text = valueLabel(which)
                            dialog.dismiss()
                        }
                        .setNegativeButton(android.R.string.cancel, null)
                        .show()
                }
            }
        content.addView(row)
    }

    /**
     * An "add a word" button for the curation pages: opens a one-field dialog,
     * validates via [WordSetStore.normalizeWord], and hands the normalised word to
     * [onAdd] (which persists and rebuilds its page).
     */
    private fun addWordButton(titleRes: Int, onAdd: (String) -> Unit): Button =
        Button(this).apply {
            text = getString(titleRes)
            setOnClickListener {
                val field =
                    EditText(this@MainActivity).apply {
                        hint = getString(R.string.word_hint)
                        setSingleLine(true)
                    }
                val container =
                    LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(20), dp(8), dp(20), 0)
                        addView(field)
                    }
                AlertDialog.Builder(this@MainActivity)
                    .setTitle(titleRes)
                    .setView(container)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(android.R.string.ok) { _, _ ->
                        val word = WordSetStore.normalizeWord(field.text.toString())
                        if (word == null) {
                            Toast.makeText(
                                    this@MainActivity,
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

    /**
     * The learned-words management page: every word in the personal dictionary, most-used
     * first, each with its own delete button, plus add and delete-all actions. Writes go
     * through [PersonalDictionaryStore]; the IME service watches the preference key and
     * reloads, so changes apply without restarting anything.
     */
    private fun showPersonalDictionaryPage() {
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
                    text = getString(R.string.personal_dictionary_word_count, words.size)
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
                        AlertDialog.Builder(this@MainActivity)
                            .setTitle(R.string.delete_all_words)
                            .setMessage(R.string.delete_all_words_confirmation)
                            .setNegativeButton(android.R.string.cancel, null)
                            .setPositiveButton(R.string.delete) { _, _ ->
                                PersonalDictionaryStore.clear(this@MainActivity)
                                Toast.makeText(
                                        this@MainActivity,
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
                                PersonalDictionaryStore.load(this@MainActivity).toMutableMap()
                            updated.remove(word)
                            PersonalDictionaryStore.save(this@MainActivity, updated)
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
    private fun addAutocorrectExceptionsRow(content: LinearLayout) {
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
    private fun showAutocorrectExceptionsPage() {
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
                        AlertDialog.Builder(this@MainActivity)
                            .setTitle(R.string.clear_autocorrect_exceptions)
                            .setMessage(R.string.clear_autocorrect_exceptions_confirmation)
                            .setNegativeButton(android.R.string.cancel, null)
                            .setPositiveButton(R.string.delete) { _, _ ->
                                WordSetStore.save(
                                    this@MainActivity,
                                    AppConfig.AUTOCORRECT_EXCEPTIONS,
                                    emptySet(),
                                )
                                Toast.makeText(
                                        this@MainActivity,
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
                                    this@MainActivity,
                                    AppConfig.AUTOCORRECT_EXCEPTIONS,
                                ) - word
                            WordSetStore.save(
                                this@MainActivity,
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
    private fun showBlockedWordsPage() {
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
                    text = getString(R.string.blocked_word_count, words.size)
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
                        AlertDialog.Builder(this@MainActivity)
                            .setTitle(R.string.unblock_all_words)
                            .setMessage(R.string.unblock_all_words_confirmation)
                            .setNegativeButton(android.R.string.cancel, null)
                            .setPositiveButton(R.string.delete) { _, _ ->
                                WordSetStore.save(
                                    this@MainActivity,
                                    AppConfig.BLOCKED_WORDS,
                                    emptySet(),
                                )
                                Toast.makeText(
                                        this@MainActivity,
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
                                WordSetStore.load(this@MainActivity, AppConfig.BLOCKED_WORDS) -
                                    word
                            WordSetStore.save(this@MainActivity, AppConfig.BLOCKED_WORDS, updated)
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
    private fun showPersonalBigramsPage() {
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
                    text = getString(R.string.personal_bigram_count, entries.size)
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
                        AlertDialog.Builder(this@MainActivity)
                            .setTitle(R.string.delete_all_pairs)
                            .setMessage(R.string.delete_all_pairs_confirmation)
                            .setNegativeButton(android.R.string.cancel, null)
                            .setPositiveButton(R.string.delete) { _, _ ->
                                PersonalDictionaryStore.saveBigrams(
                                    this@MainActivity,
                                    emptyMap(),
                                )
                                Toast.makeText(
                                        this@MainActivity,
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
                                PersonalDictionaryStore.loadBigrams(this@MainActivity)
                                    .mapValues { it.value.toMutableMap() }
                                    .toMutableMap()
                            updated[previous]?.remove(next)
                            if (updated[previous]?.isEmpty() == true) updated.remove(previous)
                            PersonalDictionaryStore.saveBigrams(this@MainActivity, updated)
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
    private fun showSnippetsPage() {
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
                    text = getString(R.string.text_expansion_count, snippets.size)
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
                                com.novaboard.ime.snippets.SnippetStore.load(this@MainActivity)
                                    .toMutableMap()
                            updated.remove(code)
                            com.novaboard.ime.snippets.SnippetStore.save(this@MainActivity, updated)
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
    private fun showAddSnippetDialog(onSaved: () -> Unit) {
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

    /**
     * Hide/show each standard hotkey, and reorder them by dragging. The draggable row at the top is
     * the live keyboard hotkey row rendered by the same [HotkeyController] the keyboard uses, so
     * the visuals, drag semantics, and persisted order are identical to long-pressing a key on the
     * keyboard itself. Checkboxes below only control visibility.
     */
    private fun showHotkeyOrderPage() {
        val scroll =
            ScrollView(this).apply {
                setPadding(dp(16), dp(8), dp(16), dp(24))
            }
        val content =
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
            }
        scroll.addView(content)
        content.addView(
            TextView(this).apply {
                text = getString(R.string.hotkey_visibility_hint)
                textSize = 13f
                setTextColor(getColor(R.color.kb_toolbar_icon))
                setPadding(0, 0, 0, dp(12))
            }
        )

        // Live, drag-reorderable copy of the keyboard's hotkey row. Display-only controller (no
        // input connection), so a stray tap in settings can never reach the editor.
        val row =
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(dp(4), 0, dp(4), 0)
            }
        val rowScroller =
            HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false
                addView(
                    row,
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.MATCH_PARENT,
                    ),
                )
            }
        val controller =
            HotkeyController(
                getInputConnection = { null },
                sendKeyViaIme = {},
                sendKeyWithMetaViaIme = { _, _ -> },
            )
        fun rebuildRow() {
            controller.build(
                this,
                row,
                order = HotkeyLayoutStore.getOrder(this),
                onAction = {},
                includeLock = KeyboardPreferences.getBoolean(this, AppConfig.HOTKEY_LOCK_ENABLED),
                draggable = true,
                onStandardOrderChanged = { newOrder ->
                    HotkeyLayoutStore.setOrder(this, newOrder)
                },
            )
        }
        rebuildRow()
        content.addView(
            rowScroller,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(52),
            ),
        )

        for (hk in StandardHotkey.DEFAULT_ORDER) {
            content.addView(
                CheckBox(this).apply {
                    isChecked = HotkeyLayoutStore.getOrder(this@MainActivity).contains(hk)
                    text = hk.label
                    setTextColor(getColor(R.color.kb_key_text))
                    setOnCheckedChangeListener { _, checked ->
                        val order = HotkeyLayoutStore.getOrder(this@MainActivity).toMutableList()
                        if (checked && !order.contains(hk)) {
                            order.add(hk)
                        } else if (!checked) {
                            order.remove(hk)
                        }
                        HotkeyLayoutStore.setOrder(this@MainActivity, order)
                        // Keep the draggable row in step with the visibility change.
                        rebuildRow()
                    }
                }
            )
        }
        showSettingsContentPage(R.string.hotkey_order, scroll, includePreview = false)
    }

    private fun showChoicePage(
        titleRes: Int,
        labels: Array<String>,
        selected: Int,
        onSelected: (Int) -> Unit,
    ) {
        val content =
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(8), dp(16), dp(24))
            }
        labels.forEachIndexed { index, label ->
            content.addView(
                RadioButton(this).apply {
                    text = label
                    isChecked = index == selected
                    setTextColor(getColor(R.color.kb_key_text))
                    buttonTintList = ColorStateList.valueOf(getColor(R.color.kb_accent))
                    minHeight = dp(56)
                    setPadding(0, 0, 0, 0)
                    setOnClickListener {
                        onSelected(index)
                        closeTopSettingsPage()
                    }
                }
            )
        }
        showSettingsContentPage(titleRes, content, includePreview = false)
    }

    private fun showSettingsContentPage(
        titleRes: Int,
        content: View,
        includePreview: Boolean,
        contentMatchParent: Boolean = false,
    ) {
        val page =
            FrameLayout(this).apply {
                setBackgroundColor(getColor(R.color.kb_background))
                isFocusableInTouchMode = true
            }
        val appBar =
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundColor(getColor(R.color.kb_surface))
                setPadding(dp(2), 0, dp(16), 0)
            }
        appBar.addView(
            ImageButton(this).apply {
                setImageResource(R.drawable.ic_arrow_back)
                contentDescription = getString(R.string.settings_back)
                setBackgroundColor(Color.TRANSPARENT)
                setColorFilter(getColor(R.color.kb_toolbar_icon))
                minimumWidth = dp(48)
                minimumHeight = dp(48)
                setPadding(dp(12), dp(12), dp(12), dp(12))
                setOnClickListener { closeTopSettingsPage() }
            },
            LinearLayout.LayoutParams(dp(52), dp(64)),
        )
        appBar.addView(
            TextView(this).apply {
                text = getString(titleRes)
                textSize = 20f
                setTextColor(getColor(R.color.kb_key_text))
                gravity = Gravity.CENTER_VERTICAL
            },
            LinearLayout.LayoutParams(0, dp(64), 1f),
        )
        page.addView(
            appBar,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                dp(64),
            ),
        )
        page.addView(
            ScrollView(this).apply {
                isFillViewport = true
                addView(
                    content,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        if (contentMatchParent) {
                            FrameLayout.LayoutParams.MATCH_PARENT
                        } else {
                            FrameLayout.LayoutParams.WRAP_CONTENT
                        },
                    ),
                )
            },
            FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                )
                .apply {
                    topMargin = dp(64)
                },
        )
        if (includePreview) {
            page.addView(
                ImageButton(this).apply {
                    setImageResource(R.drawable.ic_keyboard)
                    contentDescription = getString(R.string.layout_preview)
                    setBackgroundResource(R.drawable.bg_settings_primary)
                    setColorFilter(getColor(R.color.kb_on_accent))
                    minimumWidth = dp(56)
                    minimumHeight = dp(56)
                    setPadding(dp(12), dp(12), dp(12), dp(12))
                    setOnClickListener { showLayoutPreview() }
                },
                FrameLayout.LayoutParams(dp(56), dp(56), Gravity.BOTTOM or Gravity.END).apply {
                    setMargins(0, 0, dp(16), dp(16))
                },
            )
        }
        findViewById<FrameLayout>(android.R.id.content).addView(page)
        settingsPageStack.addLast(page)
        page.requestFocus()
    }

    private fun closeTopSettingsPage(): Boolean {
        val page = settingsPageStack.removeLastOrNull() ?: return false
        (page.parent as? ViewGroup)?.removeView(page)
        return true
    }

    /**
     * Display-only preview of the configured keyboard: renders the saved hotkey order, LOCK and
     * macro buttons, number/arrow rows, and height exactly as the live keyboard would appear. It is
     * deliberately non-interactive apart from the height slider, which resizes the preview live.
     */
    private fun showLayoutPreview() {
        val preview = LayoutInflater.from(this).inflate(R.layout.keyboard_container, null)
        val keyboard = preview.findViewById<KeyboardView>(R.id.keyboardView)
        keyboard.gestureTypingAllowed = false
        keyboard.applyPreferences()
        keyboard.setPage(
            if (KeyboardPreferences.getBoolean(this, AppConfig.SHOW_NUMBER_ROW)) {
                com.novaboard.ime.model.KeyboardLayouts.letters
            } else {
                com.novaboard.ime.model.KeyboardLayouts.lettersWithoutNumberRow
            }
        )
        preview.findViewById<View>(R.id.cursorRow).visibility =
            if (KeyboardPreferences.getBoolean(this, AppConfig.SHOW_ARROW_KEYS)) {
                View.VISIBLE
            } else {
                View.GONE
            }
        preview.findViewById<View>(R.id.toolsBar).visibility = View.VISIBLE

        // Render the configured hotkey row with a display-only controller so the preview shows the
        // exact buttons (order, hidden keys, LOCK, saved macros) the live keyboard will show.
        HotkeyController(
                getInputConnection = { null },
                sendKeyViaIme = {},
                sendKeyWithMetaViaIme = { _, _ -> },
            )
            .build(
                this,
                preview.findViewById(R.id.hotkeysRow),
                order = HotkeyLayoutStore.getOrder(this),
                onAction = {},
                includeLock = KeyboardPreferences.getBoolean(this, AppConfig.HOTKEY_LOCK_ENABLED),
                macros = HotkeyMacroStore.getMacros(this),
            )
        preview.findViewById<View>(R.id.hotkeysScroller).visibility = View.VISIBLE

        val content =
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(getColor(R.color.kb_background))
            }
        val resizeLabel =
            TextView(this).apply {
                text =
                    getString(
                        R.string.keyboard_height_value,
                        KeyboardPreferences.getKeyboardHeightScale(this@MainActivity),
                    )
                textSize = 13f
                setTextColor(getColor(R.color.kb_toolbar_icon))
                setPadding(dp(16), dp(12), dp(16), 0)
            }
        val resizeSeekBar =
            SeekBar(this).apply {
                max = 40
                progress = KeyboardPreferences.getKeyboardHeightScale(this@MainActivity) - 80
                contentDescription = getString(R.string.keyboard_height)
                setOnSeekBarChangeListener(
                    object : SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(
                            seekBar: SeekBar?,
                            progress: Int,
                            fromUser: Boolean,
                        ) {
                            val scale = progress + 80
                            KeyboardPreferences.setKeyboardHeightScale(this@MainActivity, scale)
                            resizeLabel.text = getString(R.string.keyboard_height_value, scale)
                            keyboard.applyPreferences()
                            keyboard.requestLayout()
                            preview.requestLayout()
                        }

                        override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit

                        override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
                    }
                )
            }
        content.addView(
            preview,
            LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    0,
                )
                .apply { weight = 1f },
        )
        content.addView(resizeLabel)
        content.addView(
            resizeSeekBar,
            LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(48),
                )
                .apply {
                    marginStart = dp(8)
                    marginEnd = dp(8)
                },
        )
        showSettingsContentPage(
            R.string.layout_preview,
            content,
            includePreview = false,
            contentMatchParent = true,
        )
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    companion object {
        const val EXTRA_REQUEST_MICROPHONE = "request_microphone"
    }

    private data class PreferenceSpec(
        val titleRes: Int,
        val summaryRes: Int,
        val key: String,
    )
}
