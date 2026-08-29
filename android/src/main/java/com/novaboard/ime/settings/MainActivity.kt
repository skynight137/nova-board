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
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.GridLayout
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
import com.novaboard.ime.clipboard.ClipboardHistoryManager
import com.novaboard.ime.emoji.EmojiPanel
import com.novaboard.ime.hotkeys.HotkeyLayoutStore
import com.novaboard.ime.hotkeys.StandardHotkey
import com.novaboard.ime.model.Key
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

    override fun onCreate(savedInstanceState: Bundle?) {
        AppLog.init(this)
        AppLog.i("MainActivity", "Settings screen opened")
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
                ),
            )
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
                    )
                ),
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
        setSettingsRowIcon(R.id.btnTypingSettings, R.drawable.ic_typing)
        setSettingsRowIcon(R.id.btnEmojiSettings, R.drawable.ic_emoji)
        setSettingsRowIcon(R.id.btnClipboardSettings, R.drawable.ic_clipboard)
        setSettingsRowIcon(R.id.btnSoundSettings, R.drawable.ic_mic)
        setSettingsRowIcon(R.id.btnIncognito, R.drawable.ic_privacy)
        setSettingsRowIcon(R.id.btnExportLog, R.drawable.ic_info)
        setSettingsRowIcon(R.id.btnCheckForUpdates, R.drawable.ic_info)
        setSettingsRowIcon(R.id.btnThemeSettings, R.drawable.ic_theme)
        setSettingsRowIcon(R.id.btnResetSettings, R.drawable.ic_reset)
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

    private fun showPreferencePage(titleRes: Int, specs: List<PreferenceSpec>) {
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
        showSettingsContentPage(titleRes, content, includePreview = true)
    }

    /**
     * Lets the user hide/show each standard hotkey and reorder the shown ones. The list holds the
     * *shown* hotkeys in order; hidden ones are omitted but recoverable from
     * [StandardHotkey.DEFAULT_ORDER].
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
        val order = HotkeyLayoutStore.getOrder(this).toMutableList()
        fun refresh() {
            content.removeAllViews()
            for (hk in StandardHotkey.DEFAULT_ORDER) {
                val shown = order.contains(hk)
                val idx = order.indexOf(hk)
                val row =
                    LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(0, dp(6), 0, dp(6))
                    }
                val check =
                    CheckBox(this).apply {
                        isChecked = shown
                        text = hk.label
                        setTextColor(getColor(R.color.kb_key_text))
                        setOnCheckedChangeListener { _, checked ->
                            if (checked) {
                                if (!order.contains(hk)) order.add(hk)
                            } else {
                                order.remove(hk)
                            }
                            HotkeyLayoutStore.setOrder(this@MainActivity, order)
                            refresh()
                        }
                    }
                val up =
                    Button(this).apply {
                        text = "▲"
                        isEnabled = shown && idx > 0
                        setOnClickListener {
                            if (idx > 0) {
                                val tmp = order[idx - 1]
                                order[idx - 1] = hk
                                order[idx] = tmp
                                HotkeyLayoutStore.setOrder(this@MainActivity, order)
                                refresh()
                            }
                        }
                    }
                val down =
                    Button(this).apply {
                        text = "▼"
                        isEnabled = shown && idx < order.size - 1
                        setOnClickListener {
                            if (idx < order.size - 1) {
                                val tmp = order[idx + 1]
                                order[idx + 1] = hk
                                order[idx] = tmp
                                HotkeyLayoutStore.setOrder(this@MainActivity, order)
                                refresh()
                            }
                        }
                    }
                row.addView(check)
                row.addView(up)
                row.addView(down)
                content.addView(row)
            }
        }
        refresh()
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
        wirePreview(preview, keyboard)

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

    private fun wirePreview(root: View, keyboard: KeyboardView) {
        val toolsBar = root.findViewById<View>(R.id.toolsBar)
        val toggle = root.findViewById<ImageButton>(R.id.btnToggleStripFromSuggestions)
        toggle.setOnClickListener {
            val expanded = toolsBar.visibility != View.VISIBLE
            toolsBar.visibility = if (expanded) View.VISIBLE else View.GONE
            toggle.setImageResource(
                if (expanded) R.drawable.ic_chevron_down else R.drawable.ic_chevron_up
            )
            toggle.contentDescription =
                getString(if (expanded) R.string.cd_collapse_tools else R.string.cd_expand_tools)
        }
        root.findViewById<ImageButton>(R.id.btnMore).setOnClickListener {
            showPreviewTools(root)
        }
        root.findViewById<ImageButton>(R.id.btnClipboard).setOnClickListener {
            showPreviewPanel(root, R.string.preview_clipboard, "No clipboard items yet")
        }
        root.findViewById<ImageButton>(R.id.btnVoice).setOnClickListener {
            Toast.makeText(this, R.string.preview_voice_ready, Toast.LENGTH_SHORT).show()
        }
        root.findViewById<ImageButton>(R.id.btnHotkeys).setOnClickListener {
            root.findViewById<View>(R.id.hotkeysScroller).visibility = View.VISIBLE
            root.findViewById<View>(R.id.cursorRow).visibility = View.GONE
        }
        keyboard.listener =
            object : KeyboardView.OnKeyListener {
                override fun onKey(key: Key, outputChar: String) = Unit

                override fun onBackspace() = Unit

                override fun onEnter() = Unit

                override fun onShiftToggled(shiftOn: Boolean, capsLock: Boolean) = Unit

                override fun onSwitchToSymbols() = Unit

                override fun onSwitchToLetters() = Unit

                override fun onCursorMove(direction: Int) = Unit

                override fun onQuickDelete(): Int = 0

                override fun onEmoji() {
                    val container = root.findViewById<FrameLayout>(R.id.emojiPanelContainer)
                    val previewContext = this@MainActivity
                    val field =
                        android.widget.EditText(previewContext).apply {
                            isFocusable = false
                            visibility = View.GONE
                        }
                    val close =
                        android.widget.ImageButton(previewContext).apply { visibility = View.GONE }
                    val controller = com.novaboard.ime.panel.PanelSearchController(field, close)
                    EmojiPanel(
                            previewContext,
                            controller,
                            0,
                            onPick = {},
                            onClose = {},
                        )
                        .show(container)
                }
            }
    }

    private fun showPreviewTools(root: View) {
        val overlay = root.findViewById<FrameLayout>(R.id.overlayPanelContainer)
        overlay.removeAllViews()
        val panel =
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(getColor(R.color.kb_background))
                setPadding(dp(12), dp(8), dp(12), dp(12))
            }
        val header =
            LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
            }
        header.addView(
            TextView(this).apply {
                text = getString(R.string.preview_tools)
                textSize = 18f
                setTextColor(getColor(R.color.kb_key_text))
                layoutParams = LinearLayout.LayoutParams(0, dp(56), 1f)
            }
        )
        header.addView(
            ImageButton(this).apply {
                setImageResource(R.drawable.ic_arrow_back)
                contentDescription = getString(R.string.preview_close_panel)
                setBackgroundColor(Color.TRANSPARENT)
                setColorFilter(getColor(R.color.kb_toolbar_icon))
                minimumWidth = dp(48)
                minimumHeight = dp(48)
                setOnClickListener { overlay.visibility = View.GONE }
            },
            LinearLayout.LayoutParams(dp(48), dp(56)),
        )
        panel.addView(header)
        val grid = GridLayout(this).apply { columnCount = 3 }
        listOf(
                R.string.cd_clipboard to R.drawable.ic_clipboard,
                R.string.cd_hotkeys to R.drawable.ic_hotkeys,
                R.string.cd_voice to R.drawable.ic_mic,
                R.string.cd_emoji to R.drawable.ic_keyboard,
                R.string.tool_resize to R.drawable.ic_more,
            )
            .forEach { (labelRes, iconRes) ->
                val cell =
                    ImageButton(this).apply {
                        setImageResource(iconRes)
                        contentDescription = getString(labelRes)
                        setBackgroundColor(Color.TRANSPARENT)
                        setColorFilter(getColor(R.color.kb_toolbar_icon))
                        setOnClickListener {
                            overlay.visibility = View.GONE
                            when (labelRes) {
                                R.string.cd_emoji ->
                                    root
                                        .findViewById<KeyboardView>(R.id.keyboardView)
                                        .listener
                                        ?.onEmoji()
                                R.string.cd_clipboard ->
                                    showPreviewPanel(
                                        root,
                                        R.string.preview_clipboard,
                                        "No clipboard items yet",
                                    )
                            }
                        }
                    }
                grid.addView(
                    cell,
                    GridLayout.LayoutParams().apply {
                        width = 0
                        height = dp(64)
                        columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                    },
                )
            }
        panel.addView(grid)
        overlay.addView(panel)
        overlay.visibility = View.VISIBLE
    }

    private fun showPreviewPanel(root: View, titleRes: Int, message: String) {
        val overlay = root.findViewById<FrameLayout>(R.id.overlayPanelContainer)
        overlay.removeAllViews()
        val panel =
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(getColor(R.color.kb_background))
                setPadding(dp(16), dp(8), dp(16), dp(16))
            }
        panel.addView(
            TextView(this).apply {
                text = getString(titleRes)
                textSize = 18f
                setTextColor(getColor(R.color.kb_key_text))
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, 0, 0, dp(12))
            }
        )
        panel.addView(
            TextView(this).apply {
                text = message
                textSize = 16f
                setTextColor(getColor(R.color.kb_toolbar_icon))
                setPadding(0, dp(16), 0, dp(16))
            }
        )
        panel.addView(
            Button(this).apply {
                text = getString(R.string.preview_close_panel)
                setOnClickListener { overlay.visibility = View.GONE }
            }
        )
        overlay.addView(panel)
        overlay.visibility = View.VISIBLE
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
