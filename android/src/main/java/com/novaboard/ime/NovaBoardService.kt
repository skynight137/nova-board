package com.novaboard.ime

import android.app.AlertDialog
import android.content.ClipDescription
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.inputmethodservice.InputMethodService
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.SpannableString
import android.text.Spanned
import android.text.style.SuggestionSpan
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputContentInfo
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.core.view.contains
import androidx.core.view.isVisible
import com.novaboard.ime.backup.PersonalDictionaryStore
import com.novaboard.ime.backup.WordSetStore
import com.novaboard.ime.clipboard.ClipType
import com.novaboard.ime.clipboard.ClipboardChipPolicy
import com.novaboard.ime.clipboard.ClipboardHistoryManager
import com.novaboard.ime.clipboard.ClipboardItem
import com.novaboard.ime.clipboard.ClipboardPanel
import com.novaboard.ime.editing.DeletingEditor
import com.novaboard.ime.editing.DeletionController
import com.novaboard.ime.editing.InputSessionState
import com.novaboard.ime.editing.QuickDeleteResult
import com.novaboard.ime.editing.RepeatController
import com.novaboard.ime.editing.RepeatToken
import com.novaboard.ime.editing.acceptsInputSessionResult
import com.novaboard.ime.editing.quickDeleteUnits
import com.novaboard.ime.editing.shouldResetTrackedTyping
import com.novaboard.ime.editor.enterEditorAction
import com.novaboard.ime.editor.isConversationEditorInputType
import com.novaboard.ime.editor.isPasswordEditorInputType
import com.novaboard.ime.editor.isSentenceStart
import com.novaboard.ime.editor.isTypeNullEditorInputType
import com.novaboard.ime.editor.shouldConvertDoubleSpace
import com.novaboard.ime.emoji.EmojiPanel
import com.novaboard.ime.gesture.GestureMatcher
import com.novaboard.ime.gif.GifItem
import com.novaboard.ime.gif.GifPanel
import com.novaboard.ime.gif.GifInsertionController
import com.novaboard.ime.gif.supportsGifContent
import com.novaboard.ime.hotkeys.HotkeyController
import com.novaboard.ime.hotkeys.HotkeyLayoutStore
import com.novaboard.ime.hotkeys.HotkeyMacro
import com.novaboard.ime.hotkeys.HotkeyMacroStore
import com.novaboard.ime.hotkeys.MacroStep
import com.novaboard.ime.model.Key
import com.novaboard.ime.model.KeyType
import com.novaboard.ime.model.KeyboardLayouts
import com.novaboard.ime.panel.PanelManager
import com.novaboard.ime.panel.PanelSearchController
import com.novaboard.ime.panel.PromptComposerPanel
import com.novaboard.ime.settings.KeyboardPreferences
import com.novaboard.ime.settings.MainActivity
import com.novaboard.ime.emoji.EmojiSupport
import com.novaboard.ime.suggestion.BigramParser
import com.novaboard.ime.suggestion.DictionaryParser
import com.novaboard.ime.suggestion.EmojiSuggestions
import com.novaboard.ime.suggestion.LanguagePack
import com.novaboard.ime.suggestion.preferredVoiceLanguageTag
import com.novaboard.ime.suggestion.SuggestionController
import com.novaboard.ime.suggestion.WordListParser
import com.novaboard.ime.theme.ThemeManager
import com.novaboard.ime.typing.TypingController
import com.novaboard.ime.voice.VoiceTypingController
import com.novaboard.ime.util.AppLog
import com.novaboard.ime.view.KeyboardView
import java.util.concurrent.Executors

class NovaBoardService : InputMethodService(), KeyboardView.OnKeyListener {

    private lateinit var keyboardView: KeyboardView
    private lateinit var toolsBar: LinearLayout
    private lateinit var suggestionBar: LinearLayout
    private lateinit var toolsToggleFromSuggestions: ImageButton
    private lateinit var suggestion1: TextView
    private lateinit var suggestion2: TextView
    private lateinit var suggestion3: TextView
    private lateinit var hotkeysScroller: HorizontalScrollView

    /** Set when the user toggles the hotkey row manually; their choice then wins over the
     * terminal default (see HotkeyVisibilityPolicy) until the input view closes. */
    private var hotkeysUserToggled = false
    private lateinit var hotkeysRow: LinearLayout
    private lateinit var cursorRow: LinearLayout
    private lateinit var emojiPanelContainer: android.widget.FrameLayout
    private lateinit var overlayPanelContainer: android.widget.FrameLayout
    private var keyboardRootView: android.view.View? = null

    /** The inflated container root (parent of [keyboardRootView]) and the one-handed
     * side-control column docked beside the keyboard while one-handed mode is on. */
    private var containerRootView: android.widget.FrameLayout? = null
    private var oneHandedControls: android.view.View? = null
    private lateinit var keyboardSurface: android.view.View
    private lateinit var panelSearchField: android.widget.EditText
    private lateinit var panelCloseButton: android.widget.ImageButton
    private var panelSearchController: PanelSearchController? = null
    private lateinit var incognitoBanner: TextView
    private var keyboardContext: Context? = null

    private lateinit var clipboardHistory: ClipboardHistoryManager

    /** Paste decisions live in the dispatcher; this service only wires its platform effects. */
    private val pasteDispatcher =
        com.novaboard.ime.clipboard.ClipboardPasteDispatcher(
            primaryClip = { primaryClipSnapshot() },
            editorAvailable = { currentInputConnection != null },
            commitText = { text ->
                val ic = currentInputConnection ?: return@ClipboardPasteDispatcher false
                ic.commitText(text, 1)
                resetTypingState()
                refreshSuggestionsIfReady()
                true
            },
            commitImage = { rawUri ->
                currentInputConnection?.let { pasteClipboardImage(it, rawUri) }
            },
            touchItem = { id -> if (::clipboardHistory.isInitialized) clipboardHistory.touch(id) },
        )
    private val hotkeyController =
        HotkeyController(
            getInputConnection = { currentInputConnection },
            sendKeyViaIme = { sendDownUpKeyEvents(it) },
            sendKeyWithMetaViaIme = { keyCode, metaState ->
                sendDownUpKeyEvents(keyCode, metaState)
            },
            isTerminalEditor = { typeNullEditorActive() },
            pasteClipboardText = { pasteDispatcher.pastePrimaryClipText() },
            primaryClipHasUriFlavor = { pasteDispatcher.primaryClipHasUriFlavor() },
        )
    /** Panel references and their lifecycle; this service constructs panels and routes input. */
    private val panels = PanelManager<ClipboardPanel, EmojiPanel, GifPanel, PromptComposerPanel>()

    /** Voice-typing state machine; the service supplies editor/strip effects as lambdas. */
    private val voiceTyping: VoiceTypingController by
        lazy(LazyThreadSafetyMode.NONE) {
            VoiceTypingController(
                context = this,
                activeSessionToken = { inputSession.token },
                commitText = { text -> currentInputConnection?.commitText(text, 1) },
                showPartial = { text -> showVoicePartial(text) },
                onStopped = { refreshSuggestionsIfReady() },
                languageTag = {
                    preferredVoiceLanguageTag(
                        LanguagePack.entries.filter {
                            KeyboardPreferences.getBoolean(this, it.preferenceKey)
                        }
                    )
                },
                requestMicrophoneAccess = {
                    startActivity(
                        Intent(this, MainActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            .putExtra(MainActivity.EXTRA_REQUEST_MICROPHONE, true)
                    )
                },
            )
        }

    /** GIF insertion pipeline (download, commitContent, link fallback). */
    private val gifInsertion: GifInsertionController by
        lazy(LazyThreadSafetyMode.NONE) {
            GifInsertionController(
                context = this,
                executor = gifShareExecutor,
                mainHandler = mainHandler,
                inputConnection = { currentInputConnection },
                editorInfo = { currentInputEditorInfo },
                isFullscreenMode = { isFullscreenMode() },
                sessionToken = { inputSession.token },
                isSessionCurrent = { inputSession.isCurrent(it) },
                dismissPanel = { panels.dismissGif() },
            )
        }

    /** Session token + selection; async callbacks capture the token and check isCurrent. */
    private val inputSession = InputSessionState()
    private val cursorRepeatHandler = Handler(Looper.getMainLooper())
    private val suggestionRefreshHandler = Handler(Looper.getMainLooper())
    private val mainHandler = Handler(Looper.getMainLooper())
    private val gifShareExecutor = Executors.newSingleThreadExecutor()
    private val suggestionRefreshRunnable = Runnable { refreshSuggestions() }
    private var cursorRepeatRunnable: Runnable? = null
    private val cursorRepeatController =
        RepeatController(
            initialDelayMs = AppConfig.CURSOR_REPEAT_INITIAL_DELAY_MS,
            intervalMs = AppConfig.CURSOR_REPEAT_INTERVAL_MS,
        )

    private val typing = TypingController()

    /** Suggestion decisions live in the controller; this service only wires its effects. */
    private val suggestionController =
        SuggestionController(
            typing = typing,
            editorAvailable = { currentInputConnection != null },
            deleteSurroundingText = { count ->
                currentInputConnection?.deleteSurroundingText(count, 0)
            },
            commitText = { text -> currentInputConnection?.commitText(text, 1) },
            // Password fields count as incognito for learning: never learn a password.
            incognito = { KeyboardPreferences.isIncognitoMode(this) || passwordEditorActive() },
            loadLanguagePacks = { loadEnabledLanguagePacks() },
            loadLanguageBigrams = { loadEnabledLanguageBigrams() },
            nextWordEnabled = {
                KeyboardPreferences.getBoolean(this, AppConfig.NEXT_WORD_SUGGESTIONS)
            },
            // Terminals ignore committed text and run commands verbatim: never correct there.
            autoCorrectEnabled = {
                KeyboardPreferences.getBoolean(this, AppConfig.AUTO_CORRECT) &&
                    !typeNullEditorActive()
            },
            emojiSuggestionsEnabled = {
                KeyboardPreferences.getBoolean(this, AppConfig.EMOJI_SUGGESTIONS)
            },
            emojiForWord = { word ->
                EmojiSuggestions.forWord(word)?.takeIf { EmojiSupport.isSupported(it) }
            },
            // Terminals get no underline: the span round-trip assumes a rich editor.
            spellCheckEnabled = {
                KeyboardPreferences.getBoolean(this, AppConfig.SPELL_CHECK) &&
                    !typeNullEditorActive() &&
                    !passwordEditorActive()
            },
            markMisspelled = { word, separator -> applyMisspellingSpan(word, separator) },
            loadPersonalWords = { PersonalDictionaryStore.load(this) },
            savePersonalWords = { words -> PersonalDictionaryStore.save(this, words) },
            loadPersonalBigrams = { PersonalDictionaryStore.loadBigrams(this) },
            savePersonalBigrams = { bigrams -> PersonalDictionaryStore.saveBigrams(this, bigrams) },
            personalBigramLearningEnabled = {
                KeyboardPreferences.getBoolean(this, AppConfig.PERSONAL_BIGRAM_LEARNING)
            },
            snippetFor = { code ->
                com.novaboard.ime.snippets.SnippetStore.load(this)[code]
            },
            loadUserBlockedWords = { WordSetStore.load(this, AppConfig.BLOCKED_WORDS) },
            saveUserBlockedWords = { words ->
                WordSetStore.save(this, AppConfig.BLOCKED_WORDS, words)
            },
            loadOffensiveWords = { loadOffensiveWords() },
            offensiveBlockingEnabled = {
                KeyboardPreferences.getBoolean(this, AppConfig.BLOCK_OFFENSIVE_WORDS)
            },
            loadAutocorrectExceptions = {
                WordSetStore.load(this, AppConfig.AUTOCORRECT_EXCEPTIONS)
            },
            saveAutocorrectExceptions = { words ->
                WordSetStore.save(this, AppConfig.AUTOCORRECT_EXCEPTIONS, words)
            },
            render = { list -> renderSuggestions(list) },
        )
    private val preferenceListener =
        SharedPreferences.OnSharedPreferenceChangeListener { preferences, key ->
            if (key == AppConfig.CLEAR_TYPING_DATA) {
                suggestionController.clearLearnedData()
                preferences.edit { remove(AppConfig.CLEAR_TYPING_DATA) }
                typing.reset()
                refreshSuggestionsIfReady()
                return@OnSharedPreferenceChangeListener
            }
            if (key == AppConfig.ONE_HANDED_MODE) {
                applyOneHandedLayout()
            }
            if (key == AppConfig.PERSONAL_DICTIONARY || key == AppConfig.PERSONAL_BIGRAMS) {
                // The stored words changed (a backup import, or the dictionary
                // management page); pick them up live and re-render the strip.
                suggestionController.reloadPersonalWords()
                refreshSuggestionsIfReady()
            }
            if (key == AppConfig.SHOW_SUGGESTIONS) {
                applySuggestionBarVisibility()
            }
            if (key == AppConfig.CLIPBOARD_SUGGESTION) {
                updateClipboardChip()
                refreshSuggestionsIfReady()
            }
            if (
                key == AppConfig.BLOCKED_WORDS ||
                    key == AppConfig.BLOCK_OFFENSIVE_WORDS ||
                    key == AppConfig.AUTOCORRECT_EXCEPTIONS
            ) {
                // A word list or its toggle changed in Settings; apply live.
                suggestionController.reloadWordLists()
                refreshSuggestionsIfReady()
            }
            if (key == AppConfig.LANGUAGE_ENGLISH || key == AppConfig.LANGUAGE_INDONESIAN) {
                suggestionController.reloadDictionaries()
            }
            if (key == AppConfig.INCOGNITO_MODE && ::clipboardHistory.isInitialized) {
                clipboardHistory.setCaptureEnabled(!KeyboardPreferences.isIncognitoMode(this))
            }
            if (
                (key == AppConfig.CLIPBOARD_MAX_ITEMS || key == AppConfig.CLIPBOARD_MAX_AGE_DAYS) &&
                    ::clipboardHistory.isInitialized
            ) {
                // Retention budgets are read fresh on every capture/load; retrim now so a shrink
                // in Settings takes effect without waiting for the next copy.
                clipboardHistory.retrim()
            }
            if (
                (key == AppConfig.CLIPBOARD_MAX_ITEMS || key == AppConfig.CLIPBOARD_MAX_AGE_DAYS) &&
                    ::clipboardHistory.isInitialized
            ) {
                // Retention budgets are read fresh on every capture/load; retrim now so a shrink
                // in Settings takes effect without waiting for the next copy.
                clipboardHistory.retrim()
            }
            if (
                (key == AppConfig.HOTKEY_ORDER || key == AppConfig.HOTKEY_LOCK_ENABLED) &&
                    ::hotkeysRow.isInitialized
            ) {
                keyboardView.post { rebuildHotkeyRow() }
            }
            if (key == AppConfig.KEY_THEME && ::keyboardView.isInitialized) {
                keyboardView.post {
                    keyboardContext = ThemeManager.keyboardContext(this)
                    setInputView(onCreateInputView())
                }
                return@OnSharedPreferenceChangeListener
            }
            if (::keyboardView.isInitialized) {
                keyboardView.post { applyKeyboardPreferences() }
            }
        }

    override fun onCreate() {
        super.onCreate()
        AppLog.init(this)
        AppLog.i("NovaBoardService", "Input method service created")
        ThemeManager.applyStored(this)
        clipboardHistory = ClipboardHistoryManager(this)
        clipboardHistory.addOnChangedListener {
            updateClipboardChip()
            refreshSuggestionsIfReady()
        }
        clipboardHistory.start()
        val preferences = getSharedPreferences("novaboard_prefs", MODE_PRIVATE)
        if (preferences.getBoolean(AppConfig.CLEAR_TYPING_DATA, false)) {
            suggestionController.clearLearnedData()
            preferences.edit { remove(AppConfig.CLEAR_TYPING_DATA) }
        }
        preferences.registerOnSharedPreferenceChangeListener(preferenceListener)
    }

    override fun onDestroy() {
        deleteKeyHandler.removeCallbacksAndMessages(null)
        resetInputSession()
        panels.dismissEmoji()
        panels.dismissGif()
        clipboardHistory.stop()
        gifShareExecutor.shutdownNow()
        getSharedPreferences("novaboard_prefs", MODE_PRIVATE)
            .unregisterOnSharedPreferenceChangeListener(preferenceListener)
        AppLog.i("NovaBoardService", "Input method service destroyed")
        super.onDestroy()
    }

    @android.annotation.SuppressLint("InflateParams")
    override fun onCreateInputView(): View {
        val themedContext = ThemeManager.keyboardContext(this)
        keyboardContext = themedContext
        // The IME root view has no parent to inflate against.
        val root = LayoutInflater.from(themedContext).inflate(R.layout.keyboard_container, null)

        keyboardView = root.findViewById(R.id.keyboardView)
        toolsBar = root.findViewById(R.id.toolsBar)
        suggestionBar = root.findViewById(R.id.suggestionBar)
        suggestion1 = root.findViewById(R.id.suggestion1)
        suggestion2 = root.findViewById(R.id.suggestion2)
        suggestion3 = root.findViewById(R.id.suggestion3)
        hotkeysScroller = root.findViewById(R.id.hotkeysScroller)
        hotkeysRow = root.findViewById(R.id.hotkeysRow)
        cursorRow = root.findViewById(R.id.cursorRow)
        emojiPanelContainer = root.findViewById(R.id.emojiPanelContainer)
        overlayPanelContainer = root.findViewById(R.id.overlayPanelContainer)
        keyboardRootView = root.findViewById(R.id.keyboardRoot)
        containerRootView = root as? android.widget.FrameLayout
        oneHandedControls = null
        applyOneHandedLayout()
        keyboardSurface = root.findViewById(R.id.keyboardSurface)
        incognitoBanner = root.findViewById(R.id.incognitoBanner)
        incognitoBanner.setOnClickListener {
            KeyboardPreferences.setIncognitoMode(this, false)
            updateIncognitoBanner()
        }

        keyboardView.listener = this
        hotkeyController.setOnRecordingChangedListener { recording ->
            if (!recording) keyboardView.clearComboHighlights()
        }
        hotkeyController.setOnSaveMacroListener { steps -> saveMacroFromSteps(steps) }
        applyKeyboardPreferences()

        rebuildHotkeyRow()

        wireToggleChevrons(root)
        wireToolsBar(root)
        wireCursorRow(root)
        wireSuggestions()
        createPanelSearchChrome(themedContext)

        return root
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        resetInputSession()
        applyKeyboardPreferences()
        applySuggestionBarVisibility()
        // Terminal sessions start with the hotkey row shown — ^C/^V and friends are the
        // point of the row there — unless the user has already toggled it in this view
        // session; their choice wins (HotkeyVisibilityPolicy).
        com.novaboard.ime.hotkeys.HotkeyVisibilityPolicy
            .autoVisible(isTerminalEditor = typeNullEditorActive(), userToggled = hotkeysUserToggled)
            ?.let { show -> hotkeysScroller.isVisible = show }
        keyboardView.setShiftState(false)
        updateAutoCapitalisation()
        updateClipboardChip()
        scheduleSuggestionsRefresh()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        // Drop every transient panel/search state when the keyboard is hidden so a later session
        // never reopens with a panel still "open" (which also broke BACK navigation).
        hotkeysUserToggled = false
        resetPanelsOnClose()
        super.onFinishInputView(finishingInput)
    }

    override fun onFinishInput() {
        deleteKeyHandler.removeCallbacksAndMessages(null)
        resetInputSession()
        super.onFinishInput()
    }

    /** Tear down all panels and the shared search field. */
    private fun resetPanelsOnClose() {
        panels.dismissAll()
        exitPanelMode()
        resetPanelSearchField()
        overlayPanelContainer.isVisible = false
        emojiPanelContainer.isVisible = false
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK && event?.action == KeyEvent.ACTION_DOWN) {
            if (panels.anyOpen) {
                resetPanelsOnClose()
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return super.onStartCommand(intent, flags, startId)
    }

    override fun onUpdateSelection(
        oldSelStart: Int,
        oldSelEnd: Int,
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int,
    ) {
        super.onUpdateSelection(
            oldSelStart,
            oldSelEnd,
            newSelStart,
            newSelEnd,
            candidatesStart,
            candidatesEnd,
        )
        inputSession.updateSelection(newSelStart, newSelEnd)
        val textBeforeCursor =
            currentInputConnection?.getTextBeforeCursor(128, 0)?.toString().orEmpty()
        if (
            shouldResetTrackedTyping(
                oldSelectionStart = oldSelStart,
                oldSelectionEnd = oldSelEnd,
                newSelectionStart = newSelStart,
                newSelectionEnd = newSelEnd,
                trackedWord = typing.currentWord.toString(),
                textBeforeCursor = textBeforeCursor,
                previousWord = typing.previousWord,
            )
        ) {
            resetTypingState()
            refreshSuggestionsIfReady()
        }
    }

    private fun resetTypingState() {
        typing.reset()
        suggestionController.invalidateCorrection()
    }

    private fun resetInputSession() {
        stopCursorRepeat()
        inputSession.advance()
        if (::keyboardView.isInitialized) keyboardView.cancelInteractions()
        voiceTyping.stop()
        panels.dismissClipboard()
        panels.dismissEmoji()
        panels.dismissGif()
        if (::overlayPanelContainer.isInitialized) {
            overlayPanelContainer.removeAllViews()
            overlayPanelContainer.isVisible = false
        }
        resetTypingState()
        hotkeyController.disarm()
    }

    /**
     * Rebuilds the hotkey row from the stored order + LOCK setting, reflecting any live changes.
     */
    private fun rebuildHotkeyRow() {
        if (!::hotkeysRow.isInitialized) return
        hotkeyController.build(
            this,
            hotkeysRow,
            order = HotkeyLayoutStore.getOrder(this),
            onAction = {
                if (hotkeyController.isRecording()) {
                    hotkeyController.recordHotkeyStep(it)
                } else {
                    hotkeyController.dispatch(it)
                }
            },
            includeLock = KeyboardPreferences.getBoolean(this, AppConfig.HOTKEY_LOCK_ENABLED),
            macros = HotkeyMacroStore.getMacros(this),
            onMacro = { id -> playMacro(id) },
            onMacroDelete = { id -> deleteMacroFromRow(id) },
            draggable = true,
            onStandardOrderChanged = { newOrder ->
                // Persist the dragged order; panel search keyboards rebuild from storage when
                // their panels next open, so no live mirror is needed.
                HotkeyLayoutStore.setOrder(this, newOrder)
            },
        )
    }

    private fun playMacro(id: String) {
        val macro = HotkeyMacroStore.getMacros(this).firstOrNull { it.id == id } ?: return
        hotkeyController.playMacro(macro)
    }

    private fun saveMacroFromSteps(steps: List<MacroStep>) {
        if (steps.isEmpty()) return
        val label = steps.joinToString(" ") { describeMacroStep(it) }.take(18)
        val id = "macro_${System.currentTimeMillis()}"
        HotkeyMacroStore.saveMacro(this, HotkeyMacro(id, label, steps))
        rebuildHotkeyRow()
        Toast.makeText(this, R.string.macro_saved, Toast.LENGTH_SHORT).show()
    }

    private fun describeMacroStep(step: MacroStep): String {
        // A one-tap control key is inherently Ctrl, and its meta is irrelevant to replay, so show
        // it
        // as the single "^c" glyph rather than "Ctrl+Ctr_c".
        step.action.controlChar?.let {
            return "^${it.uppercaseChar()}"
        }
        val prefix = buildString {
            if (step.meta and KeyEvent.META_CTRL_ON != 0) append("Ctrl+")
            if (step.meta and KeyEvent.META_ALT_ON != 0) append("Alt+")
            if (step.meta and KeyEvent.META_SHIFT_ON != 0) append("Shift+")
        }
        return prefix + step.action.name.lowercase().replaceFirstChar { it.uppercase() }
    }

    private fun deleteMacroFromRow(id: String) {
        HotkeyMacroStore.deleteMacro(this, id)
        rebuildHotkeyRow()
        Toast.makeText(this, R.string.macro_deleted, Toast.LENGTH_SHORT).show()
    }

    private fun applyKeyboardPreferences() {
        keyboardView.applyPreferences()
        keyboardView.setPage(
            if (KeyboardPreferences.getBoolean(this, AppConfig.SHOW_NUMBER_ROW)) {
                KeyboardLayouts.letters
            } else {
                KeyboardLayouts.lettersWithoutNumberRow
            }
        )
        cursorRow.visibility =
            if (KeyboardPreferences.getBoolean(this, AppConfig.SHOW_ARROW_KEYS)) {
                View.VISIBLE
            } else {
                View.GONE
            }
        updateIncognitoBanner()
    }

    private fun updateIncognitoBanner() {
        if (!::incognitoBanner.isInitialized) return
        val enabled = KeyboardPreferences.isIncognitoMode(this)
        incognitoBanner.isVisible = enabled
        if (enabled) {
            incognitoBanner.text = getString(R.string.incognito_on)
            incognitoBanner.contentDescription = getString(R.string.incognito_exit)
        }
    }

    // ---- expandable tools row above the always-visible prediction strip ----

    private fun wireToggleChevrons(root: View) {
        val fromChevron = root.findViewById<ImageButton>(R.id.btnToggleStripFromSuggestions)
        toolsToggleFromSuggestions = fromChevron
        fromChevron.contentDescription = getString(R.string.cd_expand_tools)
        fromChevron.setOnClickListener {
            if (toolsBar.isVisible) {
                showSuggestionStrip()
            } else {
                showToolsStrip()
            }
        }
    }

    /** True while the panel search chrome occupies the suggestion strip. */
    private var panelModeActive = false

    /**
     * The suggestion strip is shown when the user wants suggestions and the editor is not a
     * password field; panel mode always wins because the strip hosts the panel search chrome. When
     * the strip hides, the tools row takes its place so clipboard paste and the other tools stay
     * reachable (e.g. pasting a password into a password field).
     */
    private fun applySuggestionBarVisibility() {
        if (!::suggestionBar.isInitialized) return
        val show =
            panelModeActive ||
                (KeyboardPreferences.getBoolean(this, AppConfig.SHOW_SUGGESTIONS) &&
                    !passwordEditorActive())
        suggestionBar.isVisible = show
        if (!show && ::toolsBar.isInitialized) toolsBar.isVisible = true
    }

    private fun showSuggestionStrip() {
        toolsBar.isVisible = false
        suggestionBar.isVisible = true
        toolsToggleFromSuggestions.isVisible = true
        toolsToggleFromSuggestions.setImageResource(R.drawable.ic_chevron_up)
        toolsToggleFromSuggestions.contentDescription = getString(R.string.cd_expand_tools)
    }

    private fun showToolsStrip() {
        toolsBar.isVisible = true
        suggestionBar.isVisible = true
        toolsToggleFromSuggestions.isVisible = true
        toolsToggleFromSuggestions.setImageResource(R.drawable.ic_chevron_down)
        toolsToggleFromSuggestions.contentDescription = getString(R.string.cd_collapse_tools)
    }

    // ---- tools row ----

    private fun wireToolsBar(root: View) {
        root.findViewById<ImageButton>(R.id.btnDraft).setOnClickListener { toggleDraft() }
        root.findViewById<ImageButton>(R.id.btnClipboard).setOnClickListener {
            if (panels.clipboard != null) return@setOnClickListener
            openClipboard(root)
        }
        root.findViewById<ImageButton>(R.id.btnHotkeys).setOnClickListener { toggleHotkeys() }
        root.findViewById<ImageButton>(R.id.btnVoice).setOnClickListener { toggleVoiceInput() }
        root.findViewById<TextView>(R.id.btnGif).setOnClickListener {
            if (panels.gif != null) return@setOnClickListener
            openGif()
        }
        root.findViewById<ImageButton>(R.id.btnEmoji).apply {
            setOnClickListener { onEmoji() }
            visibility =
                if (
                    KeyboardPreferences.getBoolean(
                        this@NovaBoardService,
                        AppConfig.DEDICATED_EMOJI_KEY,
                    )
                ) {
                    View.VISIBLE
                } else {
                    View.GONE
                }
        }
        applySavedToolbarOrder()
        enableToolbarReorder()
    }

    /** Stable tool keys in display order; the saved preference reorders these on the bar. */
    private val TOOLBAR_ITEM_IDS =
        mapOf(
            "draft" to R.id.btnDraft,
            "clipboard" to R.id.btnClipboard,
            "hotkeys" to R.id.btnHotkeys,
            "voice" to R.id.btnVoice,
            "gif" to R.id.btnGif,
            "emoji" to R.id.btnEmoji,
        )

    private fun toolbarItemKey(id: Int): String? =
        TOOLBAR_ITEM_IDS.entries.firstOrNull { it.value == id }?.key

    /** Reorder the toolbar children to match the persisted order (no-op on first run). */
    private fun applySavedToolbarOrder() {
        val order = KeyboardPreferences.getToolbarOrder(this)
        if (order.isEmpty()) return
        val views =
            order
                .mapNotNull { key ->
                    TOOLBAR_ITEM_IDS[key]?.let { toolsBar.findViewById<View>(it) }
                }
                .filter { it in toolsBar }
                .toMutableList()
        for (i in 0 until toolsBar.childCount) {
            val child = toolsBar.getChildAt(i)
            if (child !in views) views.add(child)
        }
        views.forEach {
            toolsBar.removeView(it)
            toolsBar.addView(it)
        }
    }

    /** Persist the current left-to-right toolbar order. */
    private fun persistToolbarOrder() {
        val order = mutableListOf<String>()
        for (i in 0 until toolsBar.childCount) {
            toolbarItemKey(toolsBar.getChildAt(i).id)?.let { order.add(it) }
        }
        KeyboardPreferences.setToolbarOrder(this, order)
    }

    /**
     * Long-press a toolbar tool and drag to reorder it. A short tap still fires the tool's normal
     * click; only a confirmed long-press (and subsequent drag) is consumed here.
     */
    // Short taps are not consumed, so the tools' normal click (and accessibility
    // performClick) path stays intact; only a confirmed long-press drag is handled here.
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun enableToolbarReorder() {
        val parent = toolsBar
        val density = resources.displayMetrics.density
        val longPressTimeout = ViewConfiguration.getLongPressTimeout().toLong()
        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop
        for (i in 0 until parent.childCount) {
            val view = parent.getChildAt(i)
            var dragging = false
            var startRawX = 0f
            var longPressRunnable: Runnable? = null
            val clearLongPress = {
                longPressRunnable?.let { view.removeCallbacks(it) }
                longPressRunnable = null
            }
            view.setOnTouchListener { _, event ->
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        startRawX = event.rawX
                        dragging = false
                        longPressRunnable = Runnable {
                            dragging = true
                            view.elevation = 16f * density
                            view.isPressed = false
                        }
                        view.postDelayed(longPressRunnable, longPressTimeout)
                        // Don't consume: let the view handle a normal short tap (onClick).
                        false
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (!dragging) {
                            // Moved before the long-press fired — not a drag, allow the tap.
                            if (kotlin.math.abs(event.rawX - startRawX) > touchSlop) {
                                clearLongPress()
                            }
                            return@setOnTouchListener false
                        }
                        clearLongPress()
                        val dx = event.rawX - startRawX
                        view.translationX = dx
                        val cur = parent.indexOfChild(view)
                        val center = view.left + view.translationX + view.width / 2f
                        val target =
                            computeReorderIndex(
                                cur,
                                parent.childCount,
                                center,
                                { i -> parent.getChildAt(i).left.toFloat() },
                                { i -> parent.getChildAt(i).width },
                                { i -> parent.getChildAt(i).isVisible },
                            )
                        if (target != cur) {
                            val otherWidth = parent.getChildAt(target).width
                            parent.removeView(view)
                            parent.addView(view, target)
                            view.translationX =
                                if (target > cur) dx - otherWidth else dx + otherWidth
                            startRawX = event.rawX - view.translationX
                            return@setOnTouchListener true
                        }
                        true
                    }
                    MotionEvent.ACTION_UP,
                    MotionEvent.ACTION_CANCEL -> {
                        clearLongPress()
                        if (dragging) {
                            view.translationX = 0f
                            view.elevation = 0f
                            dragging = false
                            persistToolbarOrder()
                            true
                        } else {
                            false
                        }
                    }
                    else -> false
                }
            }
        }
    }

    private fun computePanelHeight(): Int =
        keyboardSurface.height.takeIf { it > 0 }
            ?: run {
                    val kb = keyboardView?.height?.takeIf { it > 0 } ?: return@run 0
                    kb + if (cursorRow.isVisible) cursorRow.height else 0
                }
                .takeIf { it > 0 }
            ?: (resources.displayMetrics.heightPixels * 2 / 3)

    /**
     * Measured height of the main on-screen keyboard (keys only). Panel search keyboards are sized
     * from this so they match the main keyboard exactly and never leave a gap above the keys.
     */
    private fun mainKeyboardHeightPx(): Int {
        val measured = keyboardView.height.takeIf { it > 0 }
        if (measured != null) return measured
        val scale = KeyboardPreferences.getKeyboardHeightScale(this) / 100f
        val rows = if (KeyboardPreferences.getBoolean(this, AppConfig.SHOW_NUMBER_ROW)) 5 else 4
        return (rows * AppConfig.KEY_ROW_HEIGHT_DP * scale * resources.displayMetrics.density)
            .toInt()
    }

    private fun toggleDraft() {
        if (panels.draft != null) {
            closeDraft()
            return
        }
        openDraft()
    }

    private fun openDraft() {
        panels.dismissAll()
        resetPanelSearchField()
        val panel =
            PromptComposerPanel(
                ThemeManager.keyboardContext(this),
                computePanelHeight(),
                mainKeyboardHeightPx(),
                hotkeysVisible = hotkeysScroller.isVisible,
                onInsert = { text -> insertDraftText(text) },
                onClose = { closeDraft() },
            )
        panels.attachDraft(panel)
        panel.show(overlayPanelContainer)
        if (panels.draftBuffer.isNotEmpty()) panel.appendDraft(panels.draftBuffer)
    }

    private fun closeDraft() {
        panels.stashDraft()
        panels.dismissDraft()
    }

    /**
     * Insert the draft into whatever field the IME is attached to (same path as a paste), then
     * consume the buffer and close the composer — an inserted prompt should not linger.
     */
    private fun insertDraftText(text: String) {
        val ic = currentInputConnection ?: return
        ic.commitText(text, 1)
        resetTypingState()
        refreshSuggestionsIfReady()
        panels.consumeDraft()
    }

    /**
     * Clear the shared panel search field so a newly opened panel doesn't inherit another tool's
     * query text or focus state.
     */
    private fun resetPanelSearchField() {
        panelSearchController?.clearText()
        panelSearchController?.getField()?.clearFocus()
    }

    private fun openClipboard(root: View) {
        panels.dismissAll()
        resetPanelSearchField()
        val panelHeight = computePanelHeight()
        enterPanelMode(getString(R.string.clipboard_search_hint))
        val panel =
            ClipboardPanel(
                ThemeManager.keyboardContext(this),
                clipboardHistory,
                panelHeight,
                panelSearchController
                    ?: throw IllegalStateException("panel search chrome not initialized"),
                onPick = { item -> pasteDispatcher.pasteItem(item) },
                onTogglePin = { item -> clipboardHistory.togglePin(item.id) },
                onDelete = { item -> clipboardHistory.delete(item.id) },
                onSearchWeb = { item -> searchWeb(item) },
                onClose = {
                    panels.dismissClipboard()
                    exitPanelMode()
                },
            )
        panels.attachClipboard(panel)
        panel.searchKeyboardHeightOverride = mainKeyboardHeightPx()
        panel.show(overlayPanelContainer)
        panel.setHotkeysVisible(hotkeysScroller.isVisible)
        // Pick up items stored by other components (e.g. the share target) while the IME was
        // alive. Enqueued after show() so the panel's change listener is already registered
        // and refreshes the list once the reload completes.
        clipboardHistory.reloadFromStorage()
    }

    private fun openGif() {
        val editorInfo = currentInputEditorInfo
        val sendsAsLink =
            isFullscreenMode() ||
                (!isConversationEditor(editorInfo) &&
                    !supportsGifContent(editorInfo?.contentMimeTypes))
        if (sendsAsLink) {
            Toast.makeText(this, getString(R.string.gif_link_only), Toast.LENGTH_SHORT).show()
        }
        panels.dismissAll()
        resetPanelSearchField()
        val session = inputSession.token
        val panelHeight = computePanelHeight()
        enterPanelMode(getString(R.string.gif_search_hint))
        val panel =
            GifPanel(
                this,
                panelSearchController
                    ?: throw IllegalStateException("panel search chrome not initialized"),
                onPick = { item ->
                    if (inputSession.isCurrent(session)) gifInsertion.insert(item)
                    exitPanelMode()
                },
                onClose = {
                    panels.dismissGif()
                    exitPanelMode()
                },
                panelHeight = panelHeight,
            )
        panels.attachGif(panel)
        panel.searchKeyboardHeightOverride = mainKeyboardHeightPx()
        panel.show(overlayPanelContainer)
        panel.setHotkeysVisible(hotkeysScroller.isVisible)
    }

    private fun primaryClipSnapshot():
        com.novaboard.ime.clipboard.ClipboardPasteDispatcher.ClipSnapshot? {
        val clipboard =
            getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                ?: return null
        val clip = clipboard.primaryClip ?: return null
        if (clip.itemCount == 0) return null
        val item = clip.getItemAt(0)
        return com.novaboard.ime.clipboard.ClipboardPasteDispatcher.ClipSnapshot(
            text = item.text?.toString() ?: item.coerceToText(this)?.toString(),
            hasUriFlavor = item.uri != null,
        )
    }

    private fun searchWeb(item: ClipboardItem) {
        val query = item.text
        if (item.type != ClipType.TEXT || query.isNullOrBlank()) {
            Toast.makeText(
                    this,
                    getString(R.string.clipboard_search_web_unavailable),
                    Toast.LENGTH_SHORT,
                )
                .show()
            return
        }
        val intent =
            Intent(
                Intent.ACTION_VIEW,
                "https://www.google.com/search?q=${Uri.encode(query)}".toUri(),
            )
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { startActivity(intent) }
            .onFailure {
                AppLog.w("NovaBoardService", "Web search launch failed", it)
                Toast.makeText(
                        this,
                        getString(R.string.clipboard_search_web_unavailable),
                        Toast.LENGTH_SHORT,
                    )
                    .show()
            }
    }

    private fun pasteClipboardImage(ic: InputConnection, rawUri: String?) {
        val uri = rawUri?.let(Uri::parse)
        if (uri == null) {
            Toast.makeText(this, "The image clipboard item is unavailable", Toast.LENGTH_SHORT)
                .show()
            return
        }
        val mimeType = contentResolver.getType(uri) ?: "image/*"
        runCatching {
                val contentInfo =
                    InputContentInfo(
                        uri,
                        ClipDescription("NovaBoard image", arrayOf(mimeType)),
                        null,
                    )
                contentInfo.requestPermission()
                check(
                    ic.commitContent(
                        contentInfo,
                        InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION,
                        null,
                    )
                ) {
                    "The current editor rejected image content"
                }
            }
            .onFailure {
                AppLog.w("NovaBoardService", "Image clipboard paste was rejected", it)
                Toast.makeText(this, "This app does not support image paste", Toast.LENGTH_SHORT)
                    .show()
            }
    }

    private fun toggleHotkeys() {
        hotkeysUserToggled = true
        val visible = !hotkeysScroller.isVisible
        hotkeysScroller.isVisible = visible
        panels.setHotkeysVisible(visible)
    }

    // ---- cursor row ----

    private fun wireCursorRow(root: View) {
        wireCursorButton(root.findViewById(R.id.btnCursorLeft), KeyEvent.KEYCODE_DPAD_LEFT)
        wireCursorButton(root.findViewById(R.id.btnCursorRight), KeyEvent.KEYCODE_DPAD_RIGHT)
        wireCursorButton(root.findViewById(R.id.btnCursorUp), KeyEvent.KEYCODE_DPAD_UP)
        wireCursorButton(root.findViewById(R.id.btnCursorDown), KeyEvent.KEYCODE_DPAD_DOWN)
    }

    // Hold-to-repeat lives in the touch listener; the click listener remains the
    // accessibility performClick path.
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun wireCursorButton(button: ImageButton, code: Int) {
        var suppressClick = false
        button.setOnClickListener {
            if (!suppressClick) sendDpad(code)
        }
        button.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    suppressClick = true
                    startCursorRepeat(code)
                    true
                }
                android.view.MotionEvent.ACTION_UP,
                android.view.MotionEvent.ACTION_CANCEL -> {
                    stopCursorRepeat()
                    suppressClick = false
                    true
                }
                else -> true
            }
        }
    }

    private fun startCursorRepeat(code: Int) {
        stopCursorRepeat()
        val session = inputSession.token
        val token = cursorRepeatController.start(session, code)
        sendDpad(code)
        val runnable =
            object : Runnable {
                private var scheduledToken: RepeatToken = token

                override fun run() {
                    if (currentInputConnection == null) {
                        cursorRepeatController.stop()
                        cursorRepeatRunnable = null
                        return
                    }
                    val next = cursorRepeatController.next(scheduledToken, inputSession.token)
                    if (next == null) {
                        cursorRepeatRunnable = null
                        return
                    }
                    scheduledToken = next
                    sendDpad(next.action)
                    cursorRepeatHandler.postDelayed(this, next.delayMs)
                }
            }
        cursorRepeatRunnable = runnable
        cursorRepeatHandler.postDelayed(runnable, token.delayMs)
    }

    private fun stopCursorRepeat() {
        cursorRepeatRunnable?.let(cursorRepeatHandler::removeCallbacks)
        cursorRepeatRunnable = null
        cursorRepeatController.stop()
    }

    private fun sendDpad(code: Int) {
        // Chevron cursor keys send IME-flagged DPAD key events. This is the standard
        // IME arrow-key contract: terminals and editors move the text caret on these events (Termux
        // and most code editors do), exactly like a hardware keyboard's arrow keys. Page scrolling
        // is
        // delegated to the dedicated PGUP/PGDN hotkeys, so the chevrons stay cursor-only by design.
        // Raw ic.sendKeyEvent is NOT used here: foreign editors / terminal emulators ignore
        // unflagged
        // IME-sent keys, matching the Backspace and DEL key handling. Armed modifiers (CTRL/ALT
        // one-shot, SHIFT sticky) are applied by the hotkey controller, so Ctrl+arrow chords
        // reach editors and terminal TUIs the same way Ctrl+letter chords do.
        hotkeyController.sendNavKey(code)
    }

    private fun typeNullEditorActive(): Boolean =
        currentInputEditorInfo?.let { isTypeNullEditorInputType(it.inputType) } == true

    private fun passwordEditorActive(): Boolean =
        currentInputEditorInfo?.let { isPasswordEditorInputType(it.inputType) } == true

    /** Up to [n] characters immediately before the cursor (empty when unavailable). */
    private fun textBeforeCursor(n: Int): String =
        currentInputConnection?.getTextBeforeCursor(n, 0)?.toString().orEmpty()

    /**
     * Engages one-shot shift when the cursor is at a sentence start and auto-capitalise is
     * enabled. Never disengages shift (the view drops one-shot shift itself after a letter,
     * and a manual caps lock is the user's business), and never applies to password or
     * terminal editors.
     */
    private fun updateAutoCapitalisation() {
        if (!::keyboardView.isInitialized) return
        if (!KeyboardPreferences.getBoolean(this, AppConfig.AUTO_CAPITALISE)) return
        if (passwordEditorActive() || typeNullEditorActive()) return
        if (isSentenceStart(textBeforeCursor(48))) {
            keyboardView.setShiftState(true)
        }
    }

    /** Loads the bundled offensive-word blocklist asset (enforced only when toggled on). */
    private fun loadOffensiveWords(): Set<String> =
        try {
            assets.open("dict/offensive.txt").bufferedReader().use {
                WordListParser.parse(it.readText())
            }
        } catch (e: Exception) {
            AppLog.i("NovaBoardService", "offensive list failed to load: $e")
            emptySet()
        }

    /** Loads the dictionary asset of every language the user enabled on the Languages page. */
    private fun loadEnabledLanguagePacks(): List<Map<String, Int>> =
        LanguagePack.entries
            .filter { KeyboardPreferences.getBoolean(this, it.preferenceKey) }
            .map { pack ->
                try {
                    assets.open(pack.assetPath).bufferedReader().use {
                        DictionaryParser.parse(it.readText())
                    }
                } catch (e: Exception) {
                    AppLog.i("NovaBoardService", "dictionary ${pack.code} failed to load: $e")
                    emptyMap()
                }
            }

    /**
     * The merged bigram table of the enabled languages: previous word -> next words. When
     * several enabled packs list the same previous word, their candidates are concatenated
     * in pack order and de-duplicated (capped at five), so both languages keep a voice.
     */
    private fun loadEnabledLanguageBigrams(): Map<String, List<String>> {
        val merged = mutableMapOf<String, MutableList<String>>()
        LanguagePack.entries
            .filter { KeyboardPreferences.getBoolean(this, it.preferenceKey) }
            .forEach { pack ->
                val table =
                    try {
                        assets.open(pack.bigramAssetPath).bufferedReader().use {
                            BigramParser.parse(it.readText())
                        }
                    } catch (e: Exception) {
                        AppLog.i("NovaBoardService", "bigrams ${pack.code} failed to load: $e")
                        emptyMap()
                    }
                for ((prev, nexts) in table) {
                    val list = merged.getOrPut(prev) { mutableListOf() }
                    for (next in nexts) {
                        if (next !in list && list.size < 5) list.add(next)
                    }
                }
            }
        return merged
    }

    /**
     * Underlines the just-committed word as misspelled: the word plus its trailing
     * separator are deleted and re-committed in one batch, the word carrying a
     * FLAG_MISSPELLED [SuggestionSpan]. Only relative InputConnection operations are
     * used — absolute cursor positions can be stale at this point in the key dispatch.
     * Whether anything is actually drawn is the editor's business: native text fields
     * render the red underline and offer tap corrections, other editors may ignore
     * the span entirely.
     */
    private fun applyMisspellingSpan(word: String, separator: String) {
        val ic = currentInputConnection ?: return
        val spanned = SpannableString(word + separator)
        spanned.setSpan(
            SuggestionSpan(this, arrayOf<String>(), SuggestionSpan.FLAG_MISSPELLED),
            0,
            word.length,
            Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
        )
        try {
            ic.beginBatchEdit()
            ic.deleteSurroundingText(word.length + separator.length, 0)
            ic.commitText(spanned, 1)
            ic.endBatchEdit()
        } catch (e: Exception) {
            AppLog.i("NovaBoardService", "misspelling span failed: $e")
        }
    }

    /**
     * [sendDownUpKeyEvents] variant carrying a modifier metaState for Ctrl/Alt chords. Uses the
     * same IME-flagged event construction as the platform helper: terminal emulators (Termux)
     * ignore unflagged IME-sent keys, so chords must travel through the flagged channel too.
     */
    private fun sendDownUpKeyEvents(keyCode: Int, metaState: Int) {
        val ic = currentInputConnection ?: return
        val eventTime = SystemClock.uptimeMillis()
        val flags = KeyEvent.FLAG_SOFT_KEYBOARD or KeyEvent.FLAG_KEEP_TOUCH_MODE
        ic.sendKeyEvent(
            KeyEvent(
                eventTime,
                eventTime,
                KeyEvent.ACTION_DOWN,
                keyCode,
                0,
                metaState,
                KeyCharacterMap.VIRTUAL_KEYBOARD,
                0,
                flags,
            )
        )
        ic.sendKeyEvent(
            KeyEvent(
                SystemClock.uptimeMillis(),
                eventTime,
                KeyEvent.ACTION_UP,
                keyCode,
                0,
                metaState,
                KeyCharacterMap.VIRTUAL_KEYBOARD,
                0,
                flags,
            )
        )
    }

    private val deleteKeyHandler = Handler(Looper.getMainLooper())

    private fun sendKeyDeletes(count: Int) {
        // Deliver DEL key events spaced at a reliable cadence rather than in a tight loop.
        // sendDownUpKeyEvents stamps every event with the same uptimeMillis when called
        // back-to-back, and terminal emulators / foreign editors coalesce those
        // duplicate-timestamp events (so a burst deleted only one character — or nothing).
        // The session guard drops any event whose delivery straddles an input-switch.
        val session = inputSession.token
        repeat(count) { i ->
            deleteKeyHandler.postDelayed(
                { if (inputSession.isCurrent(session)) sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL) },
                i * AppConfig.QUICK_DELETE_KEY_SPACING_MS,
            )
        }
    }

    /**
     * Drop every DEL key event still queued by [sendKeyDeletes] without delivering it.
     *
     * A burst is posted one event per character at [AppConfig.QUICK_DELETE_KEY_SPACING_MS], so a
     * long word (or a run of whitespace, up to [AppConfig.BEFORE_CURSOR_LIMIT]) keeps deleting for
     * over a second after the user lifts their finger. The view cannot cancel these itself — its
     * long-press repeat lives on a different handler — so it calls in on release.
     */
    override fun onDeleteGestureEnded() {
        deleteKeyHandler.removeCallbacksAndMessages(null)
    }

    private fun deletionController(): DeletionController? {
        val ic = currentInputConnection ?: return null
        val editor =
            object : DeletingEditor {
                override fun textBeforeCursor(maxChars: Int): String? =
                    ic.getTextBeforeCursor(maxChars, 0)?.toString()

                override fun deleteSurroundingText(beforeChars: Int, afterChars: Int): Boolean =
                    ic.deleteSurroundingText(beforeChars, afterChars)

                override fun surroundingTextBeforeCursor(): String? {
                    // getSurroundingText (API 31+) exposes the editable context even when
                    // getTextBeforeCursor is withheld (common in webviews), so quick-delete
                    // can still find word boundaries. Older devices fall back to null.
                    if (android.os.Build.VERSION.SDK_INT < 31) return null
                    //
                    // Diagnostic: Chrome's web editors were caught serving a stale EMPTY
                    // getTextBeforeCursor right after a successful deleteSurroundingText (device
                    // log 2026-09-22 20:36: held quick-delete froze on Idle units=0 forever).
                    // Log both channels so a future "empty vs hidden" confusion is visible.
                    val directProbe = runCatching { ic.getTextBeforeCursor(40, 0) }.getOrNull()
                    AppLog.i(
                        "NovaBoardDel",
                        "surroundingProbe direct=" +
                            (directProbe?.length?.toString() ?: "null") +
                            " content=" +
                            directProbe?.take(24),
                    )
                    val st =
                        ic.getSurroundingText(AppConfig.SURROUNDING_TEXT_LIMIT, 0, 0) ?: return null
                    val text = st.text ?: return null
                    val sel = st.selectionStart
                    if (sel < 0 || sel > text.length) return text.toString()
                    return text.subSequence(0, sel).toString()
                }
            }
        return DeletionController(
            editor,
            typing.currentWord.isNotEmpty(),
            ::sendKeyDeletes,
        )
    }

    // ---- suggestions ----

    // ---- clipboard suggestion chip ----

    /** The fresh clip currently offered in the strip's centre slot, if any. */
    private var clipboardChip: ClipboardItem? = null

    /** Identity of the last pasted/dismissed chip, so it is not offered again. */
    private var dismissedChipId = -1L
    private var dismissedChipCreatedAtMs = -1L

    /** Whether the centre slot currently shows the chip instead of a suggestion. */
    private var clipboardChipShowing = false

    /**
     * Recomputes the offered clip. Gated by the Settings toggle (default off),
     * incognito, and password editors — copied text must never surface there.
     */
    private fun updateClipboardChip() {
        clipboardChip =
            if (
                !::clipboardHistory.isInitialized ||
                    !KeyboardPreferences.getBoolean(this, AppConfig.CLIPBOARD_SUGGESTION) ||
                    KeyboardPreferences.isIncognitoMode(this) ||
                    passwordEditorActive()
            ) {
                null
            } else {
                ClipboardChipPolicy.chipItem(
                    clipboardHistory.getItems(),
                    System.currentTimeMillis(),
                    dismissedChipId,
                    dismissedChipCreatedAtMs,
                )
            }
    }

    private fun dismissClipboardChip() {
        clipboardChip?.let {
            dismissedChipId = it.id
            dismissedChipCreatedAtMs = it.createdAtMs
        }
        clipboardChip = null
        clipboardChipShowing = false
    }

    /** Renders the strip, substituting the clipboard chip while no word is in flight. */
    private fun renderSuggestions(list: List<String>) {
        val chip = clipboardChip
        if (chip != null && typing.currentWord.isEmpty() && !passwordEditorActive()) {
            clipboardChipShowing = true
            suggestion1.text = ""
            suggestion2.text = ClipboardChipPolicy.preview(chip.text.orEmpty())
            suggestion3.text = ""
            return
        }
        if (chip != null && typing.currentWord.isNotEmpty()) {
            // Typing past the chip dismisses it, like Gboard.
            dismissClipboardChip()
        }
        clipboardChipShowing = false
        val views = listOf(suggestion1, suggestion2, suggestion3)
        views.forEachIndexed { i, tv -> tv.text = list.getOrNull(i) ?: "" }
    }

    private fun pasteClipboardChip() {
        val chip = clipboardChip ?: return
        val text = chip.text ?: return
        currentInputConnection?.commitText(text, 1)
        if (::clipboardHistory.isInitialized) clipboardHistory.touch(chip.id)
        dismissClipboardChip()
        refreshSuggestionsIfReady()
    }

    private fun wireSuggestions() {
        val views = listOf(suggestion1, suggestion2, suggestion3)
        views.forEach { tv ->
            tv.setOnClickListener {
                if (clipboardChipShowing && tv === suggestion2) pasteClipboardChip()
                else pickSuggestion(tv.text.toString())
            }
            tv.setOnLongClickListener {
                if (clipboardChipShowing && tv === suggestion2) {
                    dismissClipboardChip()
                    refreshSuggestionsIfReady()
                } else {
                    confirmSuggestionLongPress(tv.text.toString())
                }
                true
            }
        }
    }

    /**
     * Long-pressing a strip suggestion curates it: a learned word is forgotten, any
     * other word joins the user's blocklist. Confirmed first — the strip is easy to
     * touch by accident while typing.
     */
    private fun confirmSuggestionLongPress(word: String) {
        val action = suggestionController.longPressActionFor(word) ?: return
        val (titleRes, messageRes, positiveRes) =
            when (action) {
                SuggestionController.LongPressAction.DELETE_LEARNED ->
                    Triple(
                        R.string.remove_learned_word_title,
                        R.string.remove_learned_word_message,
                        R.string.delete,
                    )
                SuggestionController.LongPressAction.BLOCK ->
                    Triple(
                        R.string.block_word_title,
                        R.string.block_word_message,
                        R.string.block,
                    )
            }
        val dialog =
            AlertDialog.Builder(this)
                .setTitle(getString(titleRes, word))
                .setMessage(getString(messageRes, word))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(positiveRes) { _, _ ->
                    val done = suggestionController.performLongPressAction(word)
                    val toastRes =
                        when (done) {
                            SuggestionController.LongPressAction.DELETE_LEARNED ->
                                R.string.learned_word_removed
                            SuggestionController.LongPressAction.BLOCK -> R.string.word_blocked
                            null -> null
                        }
                    if (toastRes != null) {
                        Toast.makeText(this, getString(toastRes, word), Toast.LENGTH_SHORT)
                            .show()
                    }
                }
                .create()
        // An IME has no activity window: attach the dialog to the input window.
        dialog.window?.setType(WindowManager.LayoutParams.TYPE_APPLICATION_ATTACHED_DIALOG)
        dialog.window?.attributes?.token = window.window?.decorView?.windowToken
        dialog.show()
    }

    // ---- panel search chrome hosted in the prediction strip ----

    private fun createPanelSearchChrome(ctx: Context) {
        val density = ctx.resources.displayMetrics.density
        panelSearchField =
            android.widget.EditText(ctx).apply {
                hint = getString(R.string.clipboard_search_hint)
                setSingleLine(true)
                showSoftInputOnFocus = false
                isFocusable = true
                isFocusableInTouchMode = true
                setPadding((16 * density).toInt(), 0, (16 * density).toInt(), 0)
                textSize = 16f
                background = null
                setTextColor(ctx.getColor(R.color.kb_key_text))
                setHintTextColor(dimColor(ctx, R.color.kb_key_text))
                isVisible = false
            }
        panelCloseButton =
            android.widget.ImageButton(ctx).apply {
                setImageResource(R.drawable.ic_arrow_back)
                contentDescription = getString(R.string.cd_close_tools)
                setBackgroundColor(Color.TRANSPARENT)
                setColorFilter(ctx.getColor(R.color.kb_toolbar_icon))
                scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
                minimumWidth = (56 * density).toInt()
                minimumHeight = (56 * density).toInt()
                isVisible = false
            }
        suggestionBar.addView(
            panelCloseButton,
            LinearLayout.LayoutParams((56 * density).toInt(), (56 * density).toInt()),
        )
        suggestionBar.addView(
            panelSearchField,
            LinearLayout.LayoutParams(0, (56 * density).toInt(), 1f),
        )
        panelSearchController = PanelSearchController(panelSearchField, panelCloseButton)
    }

    private fun dimColor(ctx: Context, colorRes: Int): Int {
        val c = ctx.getColor(colorRes)
        return Color.argb(140, Color.red(c), Color.green(c), Color.blue(c))
    }

    private fun enterPanelMode(hint: String) {
        panelModeActive = true
        applySuggestionBarVisibility()
        panelSearchController?.detach()
        panelSearchField.hint = hint
        listOf(suggestion1, suggestion2, suggestion3, toolsToggleFromSuggestions).forEach {
            it.isVisible = false
        }
        panelSearchField.isVisible = true
        panelCloseButton.isVisible = true
    }

    private fun exitPanelMode() {
        panelModeActive = false
        applySuggestionBarVisibility()
        panelSearchController?.detach()
        panelSearchField.isVisible = false
        panelCloseButton.isVisible = false
        listOf(suggestion1, suggestion2, suggestion3, toolsToggleFromSuggestions).forEach {
            it.isVisible = true
        }
    }

    private fun refreshSuggestions() {
        suggestionController.refresh()
    }

    private fun scheduleSuggestionsRefresh() {
        suggestionRefreshHandler.removeCallbacks(suggestionRefreshRunnable)
        suggestionRefreshHandler.postDelayed(
            suggestionRefreshRunnable,
            AppConfig.SUGGESTION_REFRESH_DELAY_MS,
        )
    }

    private fun pickSuggestion(word: String) {
        suggestionController.pick(word)
    }

    // ---- KeyboardView.OnKeyListener ----

    override fun onKey(key: Key, outputChar: String) {
        if (panels.clipboard?.handleKey(key, outputChar) == true) return

        if (hotkeyController.isRecording()) {
            keyboardView.addComboHighlight(key)
            hotkeyController.recordStep { dispatchKey(key, outputChar) }
            return
        }

        dispatchKey(key, outputChar)
    }

    private fun dispatchKey(key: Key, outputChar: String) {
        val ic = currentInputConnection ?: return

        if (
            (hotkeyController.isCtrlArmed() || hotkeyController.isAltArmed()) &&
                outputChar.length == 1 &&
                outputChar[0].isLetter()
        ) {
            hotkeyController.sendCharWithModifiers(outputChar[0])
            return
        }

        when (key.type) {
            KeyType.CHAR -> {
                val isBoundary = outputChar.singleOrNull() in AppConfig.WORD_BOUNDARY_CHARS
                if (isBoundary) {
                    // A boundary char is a separator, not the start of the next word: it
                    // finishes the tracked word exactly like the PERIOD key path does.
                    suggestionController.finishWord {
                        ic.commitText(outputChar, 1)
                        outputChar
                    }
                } else {
                    ic.commitText(outputChar, 1)
                    typing.append(outputChar)
                }
            }
            KeyType.SPACE -> {
                suggestionController.finishWord {
                    if (
                        KeyboardPreferences.getBoolean(this, AppConfig.DOUBLE_SPACE_PERIOD) &&
                            shouldConvertDoubleSpace(textBeforeCursor(2))
                    ) {
                        ic.deleteSurroundingText(1, 0)
                        ic.commitText(". ", 1)
                        ". "
                    } else {
                        ic.commitText(" ", 1)
                        " "
                    }
                }
                updateAutoCapitalisation()
            }
            KeyType.COMMA,
            KeyType.PERIOD -> {
                suggestionController.finishWord {
                    ic.commitText(outputChar, 1)
                    outputChar
                }
            }
            else -> Unit
        }
        scheduleSuggestionsRefresh()
    }

    /**
     * Docks the keyboard to one side at reduced width (one-handed mode). The whole keyboard
     * column (strip, keys, panels) lives inside [keyboardRootView], so narrowing that one
     * view shrinks everything consistently; a control column with exit/switch buttons fills
     * the freed space on the opposite side.
     */
    private fun applyOneHandedLayout() {
        val container = containerRootView ?: return
        val column = keyboardRootView ?: return
        val params = column.layoutParams as? android.widget.FrameLayout.LayoutParams ?: return
        oneHandedControls?.let { container.removeView(it) }
        oneHandedControls = null
        val mode = KeyboardPreferences.getOneHandedMode(this)
        if (mode == AppConfig.ONE_HANDED_OFF) {
            params.width = android.view.ViewGroup.LayoutParams.MATCH_PARENT
            params.gravity = android.view.Gravity.NO_GRAVITY
            column.layoutParams = params
            return
        }
        val screenWidth = resources.displayMetrics.widthPixels
        val keyboardWidth = screenWidth * AppConfig.ONE_HANDED_WIDTH_PERCENT / 100
        params.width = keyboardWidth
        params.gravity =
            if (mode == AppConfig.ONE_HANDED_LEFT) android.view.Gravity.START
            else android.view.Gravity.END
        column.layoutParams = params
        val controls = buildOneHandedControls(mode, screenWidth - keyboardWidth)
        container.addView(controls)
        oneHandedControls = controls
    }

    /** The exit/switch button column shown in the space freed by one-handed docking. */
    private fun buildOneHandedControls(mode: Int, widthPx: Int): View {
        val themed = keyboardContext ?: this
        val column =
            LinearLayout(themed).apply {
                orientation = LinearLayout.VERTICAL
                gravity = android.view.Gravity.CENTER_HORIZONTAL
                layoutParams =
                    android.widget.FrameLayout.LayoutParams(
                            widthPx,
                            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        .apply {
                            gravity =
                                if (mode == AppConfig.ONE_HANDED_LEFT) android.view.Gravity.END
                                else android.view.Gravity.START
                        }
            }
        fun controlButton(iconRes: Int, descriptionRes: Int, action: () -> Unit) =
            ImageButton(themed).apply {
                setImageResource(iconRes)
                contentDescription = getString(descriptionRes)
                background = null
                setColorFilter(getColor(R.color.kb_toolbar_icon))
                val size = (48 * resources.displayMetrics.density).toInt()
                layoutParams = LinearLayout.LayoutParams(size, size).apply { topMargin = size / 3 }
                setOnClickListener { action() }
            }
        column.addView(
            controlButton(R.drawable.ic_fullscreen, R.string.cd_one_handed_expand) {
                KeyboardPreferences.setOneHandedMode(this, AppConfig.ONE_HANDED_OFF)
            }
        )
        column.addView(
            controlButton(
                if (mode == AppConfig.ONE_HANDED_LEFT) R.drawable.ic_arrow_right
                else R.drawable.ic_arrow_left,
                R.string.cd_one_handed_switch,
            ) {
                KeyboardPreferences.setOneHandedMode(
                    this,
                    if (mode == AppConfig.ONE_HANDED_LEFT) AppConfig.ONE_HANDED_RIGHT
                    else AppConfig.ONE_HANDED_LEFT,
                )
            }
        )
        return column
    }

    private fun refreshSuggestionsIfReady() {
        if (::suggestion1.isInitialized) refreshSuggestions()
    }

    private fun learnWordIfAllowed(word: String) {
        suggestionController.learnIfAllowed(word)
    }

    override fun onBackspace() {
        AppLog.i(
            "NovaBoardDel",
            "onBackspace tap owns=${typing.currentWord} sel=${inputSession.selectionStart},${inputSession.selectionEnd}",
        )
        if (panels.clipboard?.handleBackspace() == true) return
        if (hotkeyController.isRecording()) {
            hotkeyController.recordStep { onBackspace() }
            return
        }
        // A backspace immediately after an auto-correction restores the original word.
        if (suggestionController.undoLastCorrection()) {
            scheduleSuggestionsRefresh()
            return
        }
        val controller = deletionController() ?: return
        if (inputSession.hasSelection) {
            if (typeNullEditorActive()) {
                sendKeyDeletes(1)
            } else {
                currentInputConnection?.commitText("", 1)
            }
            inputSession.collapseSelectionToEnd()
            resetTypingState()
            scheduleSuggestionsRefresh()
            return
        }
        val result = controller.backspace()
        typing.applyBackspace(result)
        scheduleSuggestionsRefresh()
    }

    override fun onEnter() {
        if (panels.clipboard?.handleEnter() == true) return
        if (hotkeyController.isRecording()) {
            hotkeyController.recordStep { onEnter() }
            return
        }
        suggestionController.invalidateCorrection()
        val ic = currentInputConnection ?: return
        if (typeNullEditorActive()) {
            // Terminals (Termux, etc.) honor IME-flagged ENTER key events, not committed text:
            // commitText("\n") is ignored there, so the prompt's "press Enter" never fires.
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
            return
        }
        val action = currentInputEditorInfo?.imeOptions?.let { enterEditorAction(it) }
        if (action != null) {
            ic.performEditorAction(action)
        } else {
            ic.commitText("\n", 1)
            updateAutoCapitalisation()
        }
    }

    override fun onShiftToggled(shiftOn: Boolean, capsLock: Boolean) {
        // KeyboardView redraws itself; no service-side work required for shift state.
    }

    override fun onSwitchToSymbols() = Unit

    override fun onSwitchToLetters() = Unit

    override fun onEmoji() {
        if (emojiPanelContainer.isVisible) {
            panels.dismissEmoji()
            exitPanelMode()
            return
        }
        try {
            panels.dismissAll()
            resetPanelSearchField()
            enterPanelMode(getString(R.string.emoji_search_hint))
            val panel =
                EmojiPanel(
                    this,
                    panelSearchController
                        ?: throw IllegalStateException("panel search chrome not initialized"),
                    computePanelHeight(),
                    onPick = { emoji ->
                        currentInputConnection?.commitText(emoji, 1)
                        resetTypingState()
                        refreshSuggestionsIfReady()
                    },
                    onClose = {
                        panels.dismissEmoji()
                        exitPanelMode()
                    },
                )
            panels.attachEmoji(panel)
            AppLog.i("NovaBoardService", "Emoji panel opened")
            panel.searchKeyboardHeightOverride = mainKeyboardHeightPx()
            panel.show(emojiPanelContainer)
            panel.setHotkeysVisible(hotkeysScroller.isVisible)
        } catch (t: Throwable) {
            AppLog.e("NovaBoardService", "Emoji panel open failed", t)
            runCatching { panels.dismissEmoji() }
            exitPanelMode()
        }
    }

    override fun onCursorMove(direction: Int) {
        if (hotkeyController.isRecording()) {
            hotkeyController.recordStep { onCursorMove(direction) }
            return
        }
        sendDpad(if (direction > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT)
    }

    override fun onQuickDelete(): Int {
        val controller = deletionController() ?: return 0
        val result = controller.quickDelete()
        if (quickDeleteUnits(result) > 0) {
            typing.currentWord.clear()
            scheduleSuggestionsRefresh()
        }
        // The view paces its hold-repeat from this value: 1 means "an atomic WORD just vanished"
        // and gets the slow, perceptible word cadence; 0 keeps the char-by-char fallback at the
        // same ~90ms cadence as holding backspace with Quick Delete off. The controller demands
        // AT MOST ONE DEL key event per call (no pre-computed bursts): deliver it here, re-read
        // the buffer next tick. Nothing is queued ahead, so lifting the finger stops instantly.
        return when (result) {
            is QuickDeleteResult.Deleted -> 1
            is QuickDeleteResult.KeyBurst -> {
                if (result.events > 0) sendKeyDeletes(result.events)
                0
            }
            QuickDeleteResult.Idle -> 0
        }
    }

    override fun onGesture(trail: String, capitalize: Boolean): Boolean {
        // The emoji panel container does not block touches, so the main keyboard can still
        // receive slides while a panel is open; ignore them instead of typing behind the panel.
        if (panels.anyOpen) {
            return false
        }
        if (hotkeyController.isCtrlArmed() || hotkeyController.isAltArmed()) return false
        if (passwordEditorActive()) return false
        val ic = currentInputConnection ?: return false
        val matcher =
            GestureMatcher(
                suggestionController.dictionarySnapshot(),
                suggestionController.gestureContextBoosts(),
            )
        val matched = matcher.match(trail).firstOrNull()?.word
        val word = matched ?: matcher.literalFallback(trail)
        if (word.isEmpty()) return false
        val output =
            if (capitalize) {
                word.replaceFirstChar { it.uppercaseChar() }
            } else {
                word
            }
        val deleteCount = typing.currentWord.length
        if (deleteCount > 0) {
            ic.deleteSurroundingText(deleteCount, 0)
        }
        ic.commitText("$output ", 1)
        typing.advanceTo(word)
        if (matched != null) {
            learnWordIfAllowed(word)
        }
        scheduleSuggestionsRefresh()
        return true
    }

    // ---- voice typing ----

    private fun toggleVoiceInput() {
        voiceTyping.toggle()
    }

    private fun showVoicePartial(text: String) {
        if (!::suggestion2.isInitialized) return
        suggestion1.text = ""
        suggestion2.text = text
        suggestion3.text = ""
    }

    private fun isConversationEditor(info: EditorInfo?): Boolean {
        return info?.inputType?.let(::isConversationEditorInputType) == true
    }
}

/**
 * Pure decision for toolbar drag-to-reorder: given the dragged view's current index, the total
 * child count, the dragged view's current center X, and accessors for each sibling's left/width/
 * visibility, returns the index the view should be moved to (or [currentIndex] when no swap is
 * due). Extracted from [NovaBoardService.enableToolbarReorder] so the reorder rule is unit-tested
 * without a view tree.
 */
internal fun computeReorderIndex(
    currentIndex: Int,
    childCount: Int,
    centerX: Float,
    childLeft: (Int) -> Float,
    childWidth: (Int) -> Int,
    childVisible: (Int) -> Boolean,
): Int {
    if (currentIndex < childCount - 1) {
        val right = currentIndex + 1
        if (childVisible(right) && centerX > childLeft(right) + childWidth(right) / 2f) {
            return currentIndex + 1
        }
    }
    if (currentIndex > 0) {
        val left = currentIndex - 1
        if (childVisible(left) && centerX < childLeft(left) + childWidth(left) / 2f) {
            return currentIndex - 1
        }
    }
    return currentIndex
}
