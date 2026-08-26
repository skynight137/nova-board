package com.novaboard.ime

import android.content.ClipDescription
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Color
import android.inputmethodservice.InputMethodService
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.Gravity
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputContentInfo
import android.widget.EditText
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.novaboard.ime.clipboard.ClipType
import com.novaboard.ime.clipboard.ClipboardHistoryManager
import com.novaboard.ime.clipboard.ClipboardItem
import com.novaboard.ime.clipboard.ClipboardPanel
import com.novaboard.ime.editing.DeletingEditor
import com.novaboard.ime.editing.DeletionController
import com.novaboard.ime.editing.RepeatController
import com.novaboard.ime.editing.RepeatToken
import com.novaboard.ime.editing.acceptsInputSessionResult
import com.novaboard.ime.editing.quickDeleteUnits
import com.novaboard.ime.editing.shouldResetTrackedTyping
import com.novaboard.ime.editor.enterEditorAction
import com.novaboard.ime.editor.isConversationEditorInputType
import com.novaboard.ime.editor.isTypeNullEditorInputType
import com.novaboard.ime.emoji.EmojiPanel
import com.novaboard.ime.gif.GifItem
import com.novaboard.ime.gif.GifPanel
import com.novaboard.ime.gif.supportsGifContent
import com.novaboard.ime.hotkeys.HotkeyController
import com.novaboard.ime.model.Key
import com.novaboard.ime.model.KeyType
import com.novaboard.ime.model.KeyboardLayouts
import com.novaboard.ime.panel.PanelSearchController
import com.novaboard.ime.settings.KeyboardPreferences
import com.novaboard.ime.settings.MainActivity
import com.novaboard.ime.suggestion.SuggestionEngine
import com.novaboard.ime.suggestion.shouldLearnWord
import com.novaboard.ime.theme.ThemeManager
import com.novaboard.ime.tools.ToolMenuItem
import com.novaboard.ime.tools.visibleToolMenuItems
import com.novaboard.ime.typing.TypingController
import com.novaboard.ime.util.AppLog
import com.novaboard.ime.view.KeyboardView
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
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
    private lateinit var hotkeysRow: LinearLayout
    private lateinit var cursorRow: LinearLayout
    private lateinit var emojiPanelContainer: android.widget.FrameLayout
    private lateinit var overlayPanelContainer: android.widget.FrameLayout
    private var keyboardRootView: android.view.View? = null
    private lateinit var keyboardSurface: android.view.View
    private lateinit var panelSearchField: android.widget.EditText
    private lateinit var panelCloseButton: android.widget.ImageButton
    private var panelSearchController: PanelSearchController? = null
    private lateinit var incognitoBanner: TextView
    private var keyboardContext: Context? = null

    private lateinit var clipboardHistory: ClipboardHistoryManager
    private val suggestionEngine = SuggestionEngine()
    private val hotkeyController =
        HotkeyController(
            getInputConnection = { currentInputConnection },
            sendKeyViaIme = { sendDownUpKeyEvents(it) },
            sendKeyWithMetaViaIme = { keyCode, metaState ->
                sendDownUpKeyEvents(keyCode, metaState)
            },
        )
    private var clipboardPanel: ClipboardPanel? = null
    private var emojiPanel: EmojiPanel? = null
    private var gifPanel: GifPanel? = null
    private var toolsMenuView: View? = null
    private var speechRecognizer: SpeechRecognizer? = null
    private var listening = false
    private var inputSession = 0L
    private var voiceRecognizerGeneration = 0L
    private var selectionStart = -1
    private var selectionEnd = -1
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
    private val preferenceListener =
        SharedPreferences.OnSharedPreferenceChangeListener { preferences, key ->
            if (key == AppConfig.CLEAR_TYPING_DATA) {
                suggestionEngine.clearLearnedData()
                preferences.edit().remove(AppConfig.CLEAR_TYPING_DATA).apply()
                typing.reset()
                refreshSuggestionsIfReady()
                return@OnSharedPreferenceChangeListener
            }
            if (key == AppConfig.INCOGNITO_MODE && ::clipboardHistory.isInitialized) {
                clipboardHistory.setCaptureEnabled(!KeyboardPreferences.isIncognitoMode(this))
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
        clipboardHistory.start()
        val preferences = getSharedPreferences("novaboard_prefs", MODE_PRIVATE)
        if (preferences.getBoolean(AppConfig.CLEAR_TYPING_DATA, false)) {
            suggestionEngine.clearLearnedData()
            preferences.edit().remove(AppConfig.CLEAR_TYPING_DATA).apply()
        }
        preferences.registerOnSharedPreferenceChangeListener(preferenceListener)
    }

    override fun onDestroy() {
        deleteKeyHandler.removeCallbacksAndMessages(null)
        resetInputSession()
        emojiPanel?.dismiss()
        gifPanel?.dismiss()
        clipboardHistory.stop()
        speechRecognizer?.destroy()
        gifShareExecutor.shutdownNow()
        getSharedPreferences("novaboard_prefs", MODE_PRIVATE)
            .unregisterOnSharedPreferenceChangeListener(preferenceListener)
        AppLog.i("NovaBoardService", "Input method service destroyed")
        super.onDestroy()
    }

    override fun onCreateInputView(): View {
        val themedContext = ThemeManager.keyboardContext(this)
        keyboardContext = themedContext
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
        keyboardSurface = root.findViewById(R.id.keyboardSurface)
        incognitoBanner = root.findViewById(R.id.incognitoBanner)
        incognitoBanner.setOnClickListener {
            KeyboardPreferences.setIncognitoMode(this, false)
            updateIncognitoBanner()
        }

        keyboardView.listener = this
        applyKeyboardPreferences()

        hotkeyController.build(this, hotkeysRow) {
            /* modifier armed/disarmed, nothing extra to redraw */
        }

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
        keyboardView.setShiftState(false)
        scheduleSuggestionsRefresh()
    }

    override fun onFinishInput() {
        deleteKeyHandler.removeCallbacksAndMessages(null)
        resetInputSession()
        super.onFinishInput()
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
        selectionStart = newSelStart
        selectionEnd = newSelEnd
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
            )
        ) {
            resetTypingState()
            refreshSuggestionsIfReady()
        }
    }

    private fun resetTypingState() {
        typing.reset()
    }

    private fun resetInputSession() {
        stopCursorRepeat()
        inputSession++
        if (::keyboardView.isInitialized) keyboardView.cancelInteractions()
        stopVoiceInput()
        clipboardPanel?.dismiss()
        clipboardPanel = null
        emojiPanel?.dismiss()
        emojiPanel = null
        gifPanel?.dismiss()
        gifPanel = null
        dismissToolsMenu()
        if (::overlayPanelContainer.isInitialized) {
            overlayPanelContainer.removeAllViews()
            overlayPanelContainer.visibility = View.GONE
        }
        selectionStart = -1
        selectionEnd = -1
        resetTypingState()
        hotkeyController.disarm()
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
        incognitoBanner.visibility = if (enabled) View.VISIBLE else View.GONE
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
            if (toolsBar.visibility == View.VISIBLE) {
                showSuggestionStrip()
            } else {
                showToolsStrip()
            }
        }
    }

    private fun showSuggestionStrip() {
        toolsBar.visibility = View.GONE
        suggestionBar.visibility = View.VISIBLE
        toolsToggleFromSuggestions.visibility = View.VISIBLE
        toolsToggleFromSuggestions.setImageResource(R.drawable.ic_chevron_up)
        toolsToggleFromSuggestions.contentDescription = getString(R.string.cd_expand_tools)
    }

    private fun showToolsStrip() {
        toolsBar.visibility = View.VISIBLE
        suggestionBar.visibility = View.VISIBLE
        toolsToggleFromSuggestions.visibility = View.VISIBLE
        toolsToggleFromSuggestions.setImageResource(R.drawable.ic_chevron_down)
        toolsToggleFromSuggestions.contentDescription = getString(R.string.cd_collapse_tools)
    }

    // ---- tools row ----

    private fun wireToolsBar(root: View) {
        root.findViewById<ImageButton>(R.id.btnClipboard).setOnClickListener { openClipboard(root) }
        root.findViewById<ImageButton>(R.id.btnHotkeys).setOnClickListener { toggleHotkeys() }
        root.findViewById<ImageButton>(R.id.btnVoice).setOnClickListener { toggleVoiceInput() }
        root.findViewById<TextView>(R.id.btnGif).setOnClickListener { openGif() }
        root.findViewById<ImageButton>(R.id.btnMore).setOnClickListener {
            showToolsMenu(it)
        }
    }

    private fun showToolsMenu(anchor: View) {
        dismissToolsMenu()
        val themedContext = keyboardContext ?: this
        val menu =
            LinearLayout(themedContext).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(themedContext.getColor(R.color.kb_key_bg_special))
                setPadding(8, 6, 8, 8)
            }
        val anchorLocation = IntArray(2)
        val overlayLocation = IntArray(2)
        anchor.getLocationInWindow(anchorLocation)
        overlayPanelContainer.getLocationInWindow(overlayLocation)
        val headerTop =
            (anchorLocation[1] -
                    overlayLocation[1] -
                    (6 * resources.displayMetrics.density).toInt())
                .coerceAtLeast(0)
        menu.addView(
            View(themedContext),
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                headerTop,
            ),
        )
        val header =
            LinearLayout(themedContext).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = (56 * resources.displayMetrics.density).toInt()
            }
        header.addView(
            TextView(themedContext).apply {
                text = getString(R.string.tool_menu_title)
                textSize = 16f
                setTextColor(themedContext.getColor(R.color.kb_key_text))
                gravity = Gravity.CENTER
            },
            LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.MATCH_PARENT,
                1f,
            ),
        )
        header.addView(
            ImageButton(themedContext).apply {
                setImageResource(R.drawable.ic_close)
                setColorFilter(themedContext.getColor(R.color.kb_toolbar_icon))
                background = null
                contentDescription = getString(R.string.cd_close_tools)
                setPadding(8, 8, 8, 8)
                setOnClickListener { dismissToolsMenu() }
            },
            LinearLayout.LayoutParams(
                (52 * resources.displayMetrics.density).toInt(),
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        menu.addView(
            header,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        val grid =
            GridLayout(themedContext).apply {
                columnCount = 4
                alignmentMode = GridLayout.ALIGN_BOUNDS
                useDefaultMargins = false
            }
        val items =
            visibleToolMenuItems(
                listOf(
                    ToolMenuItem("clipboard", getString(R.string.cd_clipboard)),
                    ToolMenuItem("hotkeys", getString(R.string.cd_hotkeys)),
                    ToolMenuItem("voice", getString(R.string.cd_voice)),
                    ToolMenuItem("emoji", getString(R.string.cd_emoji)),
                    ToolMenuItem("gif", getString(R.string.cd_gif)),
                    ToolMenuItem("settings", getString(R.string.tool_settings)),
                    ToolMenuItem("incognito", getString(R.string.tool_incognito)),
                )
            )
        items.forEach { item ->
            val cell =
                LinearLayout(themedContext).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    isFocusable = true
                    isClickable = true
                    contentDescription = item.label
                    minimumHeight = (72 * resources.displayMetrics.density).toInt()
                    setPadding(4, 10, 4, 10)
                }
            cell.addView(
                TextView(themedContext).apply {
                    text = toolGlyph(item.id)
                    textSize = 25f
                    setTextColor(themedContext.getColor(R.color.kb_key_text))
                    gravity = Gravity.CENTER
                },
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    (36 * resources.displayMetrics.density).toInt(),
                ),
            )
            cell.addView(
                TextView(themedContext).apply {
                    text = item.label
                    textSize = 13f
                    setTextColor(themedContext.getColor(R.color.kb_key_text))
                    gravity = Gravity.CENTER
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                },
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
            cell.setOnClickListener {
                dismissToolsMenu()
                when (item.id) {
                    "clipboard" -> openClipboard(anchor)
                    "hotkeys" -> toggleHotkeys()
                    "voice" -> toggleVoiceInput()
                    "emoji" -> onEmoji()
                    "gif" -> openGif()
                    "settings" ->
                        startActivity(
                            Intent(this@NovaBoardService, MainActivity::class.java)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    "incognito" -> {
                        KeyboardPreferences.setIncognitoMode(
                            this,
                            !KeyboardPreferences.isIncognitoMode(this),
                        )
                        updateIncognitoBanner()
                        clipboardHistory.setCaptureEnabled(
                            !KeyboardPreferences.isIncognitoMode(this)
                        )
                    }
                }
            }
            grid.addView(
                cell,
                GridLayout.LayoutParams().apply {
                    width = 0
                    height = ViewGroup.LayoutParams.WRAP_CONTENT
                    columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f)
                },
            )
        }
        menu.addView(
            grid,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        overlayPanelContainer.removeAllViews()
        overlayPanelContainer.addView(
            menu,
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        )
        overlayPanelContainer.visibility = View.VISIBLE
        toolsMenuView = menu
        menu.alpha = 0f
        menu.translationY = (6 * resources.displayMetrics.density)
        menu.animate().alpha(1f).translationY(0f).setDuration(160L).start()
    }

    private fun dismissToolsMenu() {
        if (!::overlayPanelContainer.isInitialized) return
        toolsMenuView?.let(overlayPanelContainer::removeView)
        toolsMenuView = null
        if (overlayPanelContainer.childCount == 0) {
            overlayPanelContainer.visibility = View.GONE
        }
    }

    private fun toolGlyph(id: String): String =
        when (id) {
            "clipboard" -> "▣"
            "hotkeys" -> "⌨"
            "voice" -> "♩"
            "emoji",
            "stickers",
            "gif" -> "☺"
            "settings" -> "⚙"
            "languages" -> "◎"
            "layouts" -> "▦"
            "themes" -> "◉"
            "modes" -> "◆"
            "resize" -> "↗"
            "incognito" -> "⌒"
            "tips" -> "ⓘ"
            else -> "•"
        }

    private fun computePanelHeight(): Int =
        keyboardSurface.height.takeIf { it > 0 }
            ?: run {
                    val kb = keyboardView?.height?.takeIf { it > 0 } ?: return@run 0
                    kb + if (cursorRow.visibility == View.VISIBLE) cursorRow.height else 0
                }
                .takeIf { it > 0 }
            ?: (resources.displayMetrics.heightPixels * 2 / 3)

    private fun openClipboard(root: View) {
        clipboardPanel?.dismiss()
        dismissToolsMenu()
        val panelHeight = computePanelHeight()
        enterPanelMode(getString(R.string.clipboard_search_hint))
        clipboardPanel =
            ClipboardPanel(
                ThemeManager.keyboardContext(this),
                clipboardHistory,
                panelHeight,
                panelSearchController
                    ?: throw IllegalStateException("panel search chrome not initialized"),
                onPick = { item -> pasteClipboardItem(item) },
                onTogglePin = { item -> clipboardHistory.togglePin(item.id) },
                onDelete = { item -> clipboardHistory.delete(item.id) },
                onSearchWeb = { item -> searchWeb(item) },
                onClose = {
                    clipboardPanel?.dismiss()
                    clipboardPanel = null
                    exitPanelMode()
                },
            )
        clipboardPanel?.show(overlayPanelContainer)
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
        dismissToolsMenu()
        clipboardPanel?.dismiss()
        emojiPanel?.dismiss()
        gifPanel?.dismiss()
        val session = inputSession
        val panelHeight = computePanelHeight()
        enterPanelMode(getString(R.string.gif_search_hint))
        gifPanel =
            GifPanel(
                this,
                panelSearchController
                    ?: throw IllegalStateException("panel search chrome not initialized"),
                onPick = { item ->
                    if (session == inputSession) insertGif(item)
                    exitPanelMode()
                },
                onClose = {
                    gifPanel?.dismiss()
                    gifPanel = null
                    exitPanelMode()
                },
                panelHeight = panelHeight,
            )
        gifPanel?.show(overlayPanelContainer)
    }

    private fun insertGif(item: GifItem) {
        gifPanel?.dismiss()
        gifPanel = null
        val inputConnection = currentInputConnection
        if (inputConnection == null) return
        val editorInfo = currentInputEditorInfo
        if (
            isFullscreenMode() ||
                (!isConversationEditor(editorInfo) &&
                    !supportsGifContent(editorInfo?.contentMimeTypes))
        ) {
            if (isFullscreenMode()) {
                AppLog.i("NovaBoardService", "GIF falls back to link in fullscreen editor")
            }
            sendGifLinkFallback(item, inputConnection)
            return
        }
        Toast.makeText(this, getString(R.string.gif_preparing), Toast.LENGTH_SHORT).show()
        runCatching {
                val session = inputSession
                gifShareExecutor.execute {
                    runCatching { downloadGif(item) }
                        .onSuccess { file ->
                            mainHandler.post {
                                runCatching {
                                        if (session == inputSession) {
                                            commitGifFile(item, file)
                                        } else {
                                            file.delete()
                                        }
                                    }
                                    .onFailure { error ->
                                        AppLog.w("NovaBoardService", "GIF commit failed", error)
                                        runCatching { sendGifLinkFallback(item, inputConnection) }
                                        file.delete()
                                    }
                            }
                        }
                        .onFailure { error ->
                            AppLog.w("NovaBoardService", "GIF download failed", error)
                            mainHandler.post {
                                if (session == inputSession) {
                                    Toast.makeText(
                                            this,
                                            getString(R.string.gif_download_failed),
                                            Toast.LENGTH_SHORT,
                                        )
                                        .show()
                                }
                            }
                        }
                }
            }
            .onFailure { error ->
                AppLog.w("NovaBoardService", "GIF insertion was cancelled", error)
            }
    }

    private fun downloadGif(item: GifItem): File {
        val root = File(cacheDir, AppConfig.GIF_CACHE_DIRECTORY).apply { mkdirs() }
        val expirationTime = System.currentTimeMillis() - AppConfig.GIF_RETENTION_MS
        root
            .listFiles()
            ?.filter { it.isFile && it.lastModified() < expirationTime }
            ?.forEach(File::delete)
        val destination = File(root, "${UUID.randomUUID()}.gif")
        val connection =
            (URL(item.contentUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 20_000
                requestMethod = "GET"
                setRequestProperty("Accept", "image/gif")
            }
        try {
            check(connection.responseCode in 200..299) {
                "GIF download returned HTTP ${connection.responseCode}"
            }
            check(
                connection.contentLengthLong <= AppConfig.MAX_GIF_BYTES ||
                    connection.contentLengthLong < 0
            ) {
                "GIF exceeds the temporary share size limit"
            }
            FileOutputStream(destination).use { output ->
                connection.inputStream.use { input ->
                    val buffer = ByteArray(AppConfig.DOWNLOAD_BUFFER_SIZE)
                    var total = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        check(total <= AppConfig.MAX_GIF_BYTES) {
                            "GIF exceeds the temporary share size limit"
                        }
                        output.write(buffer, 0, count)
                    }
                }
            }
            return destination
        } catch (error: Exception) {
            destination.delete()
            throw error
        } finally {
            connection.disconnect()
        }
    }

    private fun commitGifFile(item: GifItem, file: File) {
        runCatching {
                val gifUri = Uri.parse("content://${AppConfig.GIF_SHARE_AUTHORITY}/${file.name}")
                val inputConnection = currentInputConnection
                if (inputConnection == null) {
                    file.delete()
                    return@runCatching
                }
                val inserted =
                    runCatching {
                            val contentInfo =
                                InputContentInfo(
                                    gifUri,
                                    ClipDescription(item.title, arrayOf("image/gif")),
                                    null,
                                )
                            contentInfo.requestPermission()
                            inputConnection.commitContent(
                                contentInfo,
                                InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION,
                                null,
                            )
                        }
                        .getOrDefault(false)
                if (inserted) {
                    mainHandler.postDelayed({ file.delete() }, AppConfig.GIF_RETENTION_MS)
                } else {
                    file.delete()
                    sendGifLinkFallback(item, inputConnection)
                }
            }
            .onFailure { error ->
                AppLog.w("NovaBoardService", "GIF commit crashed; falling back to link", error)
                runCatching { sendGifLinkFallback(item, currentInputConnection) }
                file.delete()
            }
    }

    private fun sendGifLinkFallback(item: GifItem, inputConnection: InputConnection) {
        val fallbackSent =
            runCatching { inputConnection.commitText(item.contentUrl, 1) }.getOrDefault(false)
        Toast.makeText(
                this,
                getString(
                    if (fallbackSent) R.string.gif_link_fallback
                    else R.string.gif_editor_unsupported
                ),
                Toast.LENGTH_SHORT,
            )
            .show()
    }

    private fun pasteClipboardItem(item: ClipboardItem) {
        val ic = currentInputConnection ?: return
        when (item.type) {
            ClipType.TEXT -> {
                ic.commitText(item.text ?: "", 1)
                resetTypingState()
                refreshSuggestionsIfReady()
            }
            ClipType.IMAGE -> pasteClipboardImage(ic, item.imageUri)
        }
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
                Uri.parse("https://www.google.com/search?q=${Uri.encode(query)}"),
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
        hotkeysScroller.visibility =
            if (hotkeysScroller.visibility == View.VISIBLE) View.GONE else View.VISIBLE
    }

    // ---- cursor row ----

    private fun wireCursorRow(root: View) {
        wireCursorButton(root.findViewById(R.id.btnCursorLeft), KeyEvent.KEYCODE_DPAD_LEFT)
        wireCursorButton(root.findViewById(R.id.btnCursorRight), KeyEvent.KEYCODE_DPAD_RIGHT)
        wireCursorButton(root.findViewById(R.id.btnCursorUp), KeyEvent.KEYCODE_DPAD_UP)
        wireCursorButton(root.findViewById(R.id.btnCursorDown), KeyEvent.KEYCODE_DPAD_DOWN)
    }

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
        val session = inputSession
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
                    val next = cursorRepeatController.next(scheduledToken, inputSession)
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
        // IME-sent keys, matching the Backspace and DEL key handling.
        sendDownUpKeyEvents(code)
    }

    private fun typeNullEditorActive(): Boolean =
        currentInputEditorInfo?.let { isTypeNullEditorInputType(it.inputType) } == true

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
        val session = inputSession
        repeat(count) { i ->
            deleteKeyHandler.postDelayed(
                { if (session == inputSession) sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL) },
                i * AppConfig.QUICK_DELETE_KEY_SPACING_MS,
            )
        }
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
                    // getSurroundingText exposes the editable context even when getTextBeforeCursor
                    // is withheld (common in webviews), so quick-delete can still find word
                    // boundaries.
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
            typeNullEditorActive(),
            typing.currentWord.isNotEmpty(),
            ::sendKeyDeletes,
        )
    }

    // ---- suggestions ----

    private fun wireSuggestions() {
        val views = listOf(suggestion1, suggestion2, suggestion3)
        views.forEach { tv ->
            tv.setOnClickListener { pickSuggestion(tv.text.toString()) }
        }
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
                visibility = View.GONE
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
                visibility = View.GONE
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
        panelSearchController?.detach()
        panelSearchField.hint = hint
        listOf(suggestion1, suggestion2, suggestion3, toolsToggleFromSuggestions).forEach {
            it.visibility = View.GONE
        }
        panelSearchField.visibility = View.VISIBLE
        panelCloseButton.visibility = View.VISIBLE
    }

    private fun exitPanelMode() {
        panelSearchController?.detach()
        panelSearchField.visibility = View.GONE
        panelCloseButton.visibility = View.GONE
        listOf(suggestion1, suggestion2, suggestion3, toolsToggleFromSuggestions).forEach {
            it.visibility = View.VISIBLE
        }
    }

    private fun refreshSuggestions() {
        val typed = typing.currentWord.toString()
        val list = suggestionEngine.suggest(typed, typing.previousWord)
        val views = listOf(suggestion1, suggestion2, suggestion3)
        views.forEachIndexed { i, tv -> tv.text = list.getOrNull(i) ?: "" }
    }

    private fun scheduleSuggestionsRefresh() {
        suggestionRefreshHandler.removeCallbacks(suggestionRefreshRunnable)
        suggestionRefreshHandler.postDelayed(
            suggestionRefreshRunnable,
            AppConfig.SUGGESTION_REFRESH_DELAY_MS,
        )
    }

    private fun pickSuggestion(word: String) {
        if (word.isEmpty()) return
        val ic = currentInputConnection ?: return
        val deleteCount = typing.currentWord.length
        typing.advanceTo(word)
        if (deleteCount > 0) {
            ic.deleteSurroundingText(deleteCount, 0)
        }
        ic.commitText("$word ", 1)
        learnWordIfAllowed(word)
        refreshSuggestions()
    }

    // ---- KeyboardView.OnKeyListener ----

    override fun onKey(key: Key, outputChar: String) {
        if (clipboardPanel?.handleKey(key, outputChar) == true) return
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
                ic.commitText(outputChar, 1)
                typing.append(outputChar)
            }
            KeyType.SPACE -> {
                ic.commitText(" ", 1)
                if (typing.currentWord.isNotEmpty()) {
                    learnWordIfAllowed(typing.currentWord.toString())
                }
                typing.consumeCurrentWord()
                scheduleSuggestionsRefresh()
            }
            KeyType.COMMA,
            KeyType.PERIOD -> {
                val suffix = outputChar
                ic.commitText(suffix, 1)
                if (typing.currentWord.isNotEmpty()) {
                    learnWordIfAllowed(typing.currentWord.toString())
                }
                typing.consumeCurrentWord()
            }
            else -> Unit
        }
        scheduleSuggestionsRefresh()
    }

    private fun refreshSuggestionsIfReady() {
        if (::suggestion1.isInitialized) refreshSuggestions()
    }

    private fun learnWordIfAllowed(word: String) {
        if (shouldLearnWord(KeyboardPreferences.isIncognitoMode(this), word)) {
            suggestionEngine.learn(word)
        }
    }

    override fun onBackspace() {
        if (clipboardPanel?.handleBackspace() == true) return
        val controller = deletionController() ?: return
        if (selectionStart >= 0 && selectionEnd > selectionStart) {
            if (typeNullEditorActive()) {
                sendKeyDeletes(1)
            } else {
                currentInputConnection?.commitText("", 1)
            }
            selectionStart = selectionEnd
            resetTypingState()
            scheduleSuggestionsRefresh()
            return
        }
        val result = controller.backspace()
        typing.applyBackspace(result)
        scheduleSuggestionsRefresh()
    }

    override fun onEnter() {
        if (clipboardPanel?.handleEnter() == true) return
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
        }
    }

    override fun onShiftToggled(shiftOn: Boolean, capsLock: Boolean) {
        // KeyboardView redraws itself; no service-side work required for shift state.
    }

    override fun onSwitchToSymbols() = Unit

    override fun onSwitchToLetters() = Unit

    override fun onEmoji() {
        if (emojiPanelContainer.visibility == View.VISIBLE) {
            emojiPanel?.dismiss()
            emojiPanel = null
            exitPanelMode()
            return
        }
        try {
            enterPanelMode(getString(R.string.emoji_search_hint))
            emojiPanel =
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
                        emojiPanel = null
                        exitPanelMode()
                    },
                )
            AppLog.i("NovaBoardService", "Emoji panel opened")
            emojiPanel?.show(emojiPanelContainer)
        } catch (t: Throwable) {
            AppLog.e("NovaBoardService", "Emoji panel open failed", t)
            runCatching { emojiPanel?.dismiss() }
            emojiPanel = null
            exitPanelMode()
        }
    }

    override fun onCursorMove(direction: Int) {
        sendDpad(if (direction > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT)
    }

    override fun onQuickDelete(): Int {
        val controller = deletionController() ?: return 0
        val removedUnits = quickDeleteUnits(controller.quickDelete())
        if (removedUnits > 0) {
            typing.currentWord.clear()
            scheduleSuggestionsRefresh()
        }
        return removedUnits
    }

    // ---- voice typing ----

    private fun toggleVoiceInput() {
        if (listening) stopVoiceInput() else startVoiceInput()
    }

    private fun startVoiceInput() {
        if (
            android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M &&
                checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) !=
                    PackageManager.PERMISSION_GRANTED
        ) {
            Toast.makeText(
                    this,
                    "Grant microphone access in NovaBoard settings first",
                    Toast.LENGTH_LONG,
                )
                .show()
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra(MainActivity.EXTRA_REQUEST_MICROPHONE, true)
            )
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            Toast.makeText(
                    this,
                    "Speech recognition isn't available on this device",
                    Toast.LENGTH_SHORT,
                )
                .show()
            return
        }
        stopVoiceInput()
        val session = inputSession
        val recognizerGeneration = ++voiceRecognizerGeneration
        val recognizer = SpeechRecognizer.createSpeechRecognizer(this)
        speechRecognizer = recognizer
        recognizer.setRecognitionListener(
            object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}

                override fun onBeginningOfSpeech() {}

                override fun onRmsChanged(rmsdB: Float) {}

                override fun onBufferReceived(buffer: ByteArray?) {}

                override fun onEndOfSpeech() {}

                override fun onError(error: Int) {
                    if (
                        !acceptsInputSessionResult(
                            resultSession = session,
                            activeSession = inputSession,
                            resultRecognizer = recognizerGeneration,
                            activeRecognizer = voiceRecognizerGeneration,
                        ) || recognizer !== speechRecognizer
                    ) {
                        recognizer.destroy()
                        return
                    }
                    listening = false
                    speechRecognizer = null
                    recognizer.destroy()
                    val message =
                        if (
                            error == SpeechRecognizer.ERROR_NO_MATCH ||
                                error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                        ) {
                            "No speech detected — tap the microphone and speak"
                        } else {
                            "Voice typing stopped (${voiceErrorMessage(error)})"
                        }
                    Toast.makeText(this@NovaBoardService, message, Toast.LENGTH_SHORT).show()
                }

                override fun onResults(results: Bundle?) {
                    if (
                        !acceptsInputSessionResult(
                            resultSession = session,
                            activeSession = inputSession,
                            resultRecognizer = recognizerGeneration,
                            activeRecognizer = voiceRecognizerGeneration,
                        ) || recognizer !== speechRecognizer
                    ) {
                        recognizer.destroy()
                        return
                    }
                    val text =
                        results
                            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                            ?.firstOrNull()
                    if (!text.isNullOrBlank()) currentInputConnection?.commitText("$text ", 1)
                    listening = false
                    recognizer.destroy()
                    speechRecognizer = null
                }

                override fun onPartialResults(partialResults: Bundle?) {}

                override fun onEvent(eventType: Int, params: Bundle?) {}
            }
        )
        val intent =
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM,
                )
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            }
        runCatching { recognizer.startListening(intent) }
            .onSuccess { listening = true }
            .onFailure {
                AppLog.w("NovaBoardService", "Voice recognition could not start", it)
                stopVoiceInput()
                Toast.makeText(this, "Voice typing could not start", Toast.LENGTH_SHORT).show()
            }
    }

    private fun stopVoiceInput() {
        voiceRecognizerGeneration++
        speechRecognizer?.stopListening()
        speechRecognizer?.destroy()
        speechRecognizer = null
        listening = false
    }

    private fun voiceErrorMessage(error: Int): String =
        when (error) {
            SpeechRecognizer.ERROR_AUDIO -> "audio error"
            SpeechRecognizer.ERROR_CLIENT -> "client error"
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "microphone permission required"
            SpeechRecognizer.ERROR_NETWORK,
            SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "network unavailable"
            SpeechRecognizer.ERROR_NO_MATCH -> "no speech detected"
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "recognizer busy"
            SpeechRecognizer.ERROR_SERVER -> "recognition server error"
            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "speech timeout"
            else -> "error $error"
        }

    private fun isConversationEditor(info: EditorInfo?): Boolean {
        return info?.inputType?.let(::isConversationEditorInputType) == true
    }
}
