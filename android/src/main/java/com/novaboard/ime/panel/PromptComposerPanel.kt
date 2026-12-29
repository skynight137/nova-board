package com.novaboard.ime.panel

import android.content.Context
import android.graphics.Typeface
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.isEmpty
import androidx.core.view.isVisible
import com.novaboard.ime.AppConfig
import com.novaboard.ime.R
import com.novaboard.ime.model.Key
import com.novaboard.ime.model.KeyType
import com.novaboard.ime.model.KeyboardLayouts
import com.novaboard.ime.view.KeyboardView

/**
 * The Draft pad: a multi-line text area opened over the keyboard area for composing text that the
 * focused app field cannot accept directly — most importantly prompts in terminal/TUI input boxes
 * that treat Enter as "send" and therefore cannot contain newlines.
 *
 * Flow: tap the pencil tool -> type here with the full NovaBoard keyboard (Enter inserts a REAL
 * newline into this area, never sent to the app) -> tap Send -> the finished multi-line text is
 * committed into the app field as plain text via commitText, newlines and all.
 *
 * The area fills every pixel above the keyboard and scrolls internally; the keyboard never resizes
 * (an IME window that grows with content gets its own measure pass killed, see ClipboardPanel's
 * UNSPECIFIED-height clamp for the same lesson).
 */
class PromptComposerPanel(
    private val context: Context,
    private val panelHeightPx: Int,
    private val keyboardHeightPx: Int,
    private val hotkeysVisible: Boolean,
    private val onInsert: (String) -> Unit,
    private val onClose: () -> Unit,
) : DraftPanel {
    private var panel: View? = null
    private var parentTarget: ViewGroup? = null
    private lateinit var editor: EditText
    private lateinit var scroller: ScrollView
    private lateinit var searchKeyboardHost: PanelSearchKeyboard
    private val searchKeyboard: KeyboardView
        get() = searchKeyboardHost.keyboardView

    override fun show(target: ViewGroup) {
        dismiss()
        // Hard, CONTENT-INDEPENDENT height budget: the crash the search bar had was the IME
        // window growing with content past the screen. The composer deliberately takes MORE
        // room than the plain keyboard (so what you type is visible), but only up to a fixed
        // 60% of the screen — the editor then scrolls internally and the key area is clamped
        // into the remainder, so the window size never depends on the text length.
        val headerH = context.resources.getDimensionPixelSize(R.dimen.nb_toolbar_height)
        val density = context.resources.displayMetrics.density
        val hotkeyExtra = if (hotkeysVisible) (AppConfig.HOTKEYS_HEIGHT_DP * density).toInt() else 0
        val arrowExtra =
            if (
                com.novaboard.ime.settings.KeyboardPreferences.getBoolean(
                    context,
                    AppConfig.SHOW_ARROW_KEYS,
                )
            ) {
                context.resources.getDimensionPixelSize(R.dimen.nb_cursor_row_height)
            } else {
                0
            }
        val screenH = context.resources.displayMetrics.heightPixels
        // Grow the composer beyond the plain keyboard height (so several typed lines are
        // visible) up to a fixed 60% of the screen. Never content-driven, so the window can
        // still not grow past the screen: extra text scrolls inside the editor instead.
        val budget =
            maxOf(panelHeightPx, (screenH * 0.55f).toInt()).coerceAtMost((screenH * 0.6f).toInt())
        val keysHeight =
            minOf(
                keyboardHeightPx,
                (budget - headerH - hotkeyExtra - arrowExtra - dp(56)).coerceAtLeast(dp(96)),
            )
        val root = FrameLayout(context)
        val column =
            LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams =
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        budget,
                    )
            }
        column.addView(buildTopBar())

        editor =
            EditText(context).apply {
                inputType =
                    InputType.TYPE_CLASS_TEXT or
                        InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                        InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                setTextColor(context.getColor(R.color.kb_key_text))
                setBackgroundColor(context.getColor(R.color.kb_surface))
                textSize = 16f
                gravity = Gravity.TOP or Gravity.START
                setPadding(dp(12), dp(10), dp(12), dp(10))
                // No minimumHeight: the editor must be free to shrink to 0 inside the fixed
                // budget — a floor here would push the window past the screen and crash the IME.
                minimumHeight = 0
                // NovaBoard's own keyboard drives this field; the hardware/system IME must not be
                // requested when it gains focus (same flag the strip search field uses).
                showSoftInputOnFocus = false
            }
        scroller =
            ScrollView(context).apply {
                layoutParams =
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
                isVerticalScrollBarEnabled = true
                addView(
                    editor,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                    ),
                )
            }
        column.addView(scroller)

        searchKeyboardHost =
            PanelSearchKeyboard(
                context,
                editor,
                keysHeight,
                com.novaboard.ime.settings.KeyboardPreferences.getBoolean(
                    context,
                    AppConfig.SHOW_ARROW_KEYS,
                ),
            )
        searchKeyboardHost.keyboardView.listener = composerKeyListener()
        searchKeyboardHost.setHotkeysVisible(hotkeysVisible)
        column.addView(
            searchKeyboardHost,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ),
        )

        root.addView(column)
        panel = root
        // The overlay container is GONE by default (like ClipboardPanel, each panel owns its
        // visibility while open).
        target.isVisible = true
        parentTarget = target
        target.addView(panel)
        editor.requestFocus()
    }

    override fun dismiss() {
        panel?.let { view ->
            (view.parent as? ViewGroup)?.removeView(view)
        }
        panel = null
        (parentTarget?.takeIf { it.isEmpty() })?.isVisible = false
        parentTarget = null
    }

    override fun currentText(): String =
        if (::editor.isInitialized) editor.text?.toString().orEmpty() else ""

    /**
     * Queue a clipboard item's text for composing (pasted draft-style, not straight to the app).
     */
    override fun appendDraft(text: String) {
        if (!::editor.isInitialized) return
        val existing = editor.text?.toString().orEmpty()
        editor.setText(if (existing.isEmpty()) text else "$existing\n$text")
        editor.setSelection(editor.text?.length ?: 0)
    }

    /** Mirror the main keyboard's hotkeys visibility onto the composer keyboard. */
    override fun setHotkeysVisible(visible: Boolean) {
        if (!::searchKeyboardHost.isInitialized) return
        searchKeyboardHost.setHotkeysVisible(visible)
    }

    /**
     * Header row: title, a hint, and the two actions. Send is the only path that reaches the app
     * field; X closes and keeps the draft for the next open (the service stashes it).
     */
    private fun buildTopBar(): View =
        LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams =
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    context.resources.getDimensionPixelSize(R.dimen.nb_toolbar_height),
                )
            setPadding(dp(12), 0, dp(6), 0)
            addView(
                TextView(context).apply {
                    text = context.getString(R.string.draft_title)
                    textSize = 15f
                    setTypeface(this.typeface, Typeface.BOLD)
                    setTextColor(context.getColor(R.color.kb_key_text))
                }
            )
            addView(
                TextView(context).apply {
                    text = context.getString(R.string.draft_hint)
                    textSize = 11f
                    setTextColor(context.getColor(R.color.kb_toolbar_icon))
                    setPadding(dp(8), 0, dp(8), 0)
                    layoutParams =
                        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
            )
            addView(
                TextView(context).apply {
                    text = context.getString(R.string.draft_send)
                    textSize = 14f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(context.getColor(R.color.kb_on_accent))
                    background = accentPill()
                    setPadding(dp(16), dp(6), dp(16), dp(6))
                    setOnClickListener { send() }
                }
            )
            addView(
                TextView(context).apply {
                    text = "✕"
                    contentDescription = context.getString(R.string.action_close)
                    textSize = 16f
                    setTextColor(context.getColor(R.color.kb_toolbar_icon))
                    setPadding(dp(12), dp(6), dp(12), dp(6))
                    setOnClickListener { onClose() }
                }
            )
        }

    private fun send() {
        val text = currentText()
        if (text.isNotEmpty()) onInsert(text)
    }

    private fun accentPill(): android.graphics.drawable.GradientDrawable =
        android.graphics.drawable.GradientDrawable().apply {
            setColor(context.getColor(R.color.kb_accent))
            cornerRadius = dp(16).toFloat()
        }

    private fun composerKeyListener(): KeyboardView.OnKeyListener =
        object : KeyboardView.OnKeyListener {
            override fun onKey(key: Key, outputChar: String) {
                when (key.type) {
                    KeyType.CHAR,
                    KeyType.COMMA,
                    KeyType.PERIOD,
                    KeyType.SPACE -> {
                        val ch = outputChar.firstOrNull() ?: return
                        if (searchKeyboardHost.handleModifiedChar(ch)) return
                        // EditText.append ALWAYS goes to the end of the text — a caret moved
                        // into the draft was ignored (issue #34). Insert at the selection
                        // instead, replacing any selection first.
                        insertAtCursor(outputChar)
                        scrollToCaret()
                    }
                    // Enter on the composer keyboard is a NEWLINE, never a send.
                    KeyType.ENTER -> {
                        newline()
                        scrollToCaret()
                    }
                    else -> Unit
                }
            }

            override fun onBackspace() {
                val start = editor.selectionStart
                val end = editor.selectionEnd
                if (start != end) {
                    editor.text?.delete(minOf(start, end), maxOf(start, end))
                } else if (start > 0) {
                    editor.text?.delete(start - 1, start)
                }
                scrollToCaret()
            }

            // The whole point of the draft pad: Enter is a NEWLINE here, never a send.
            override fun onEnter() {
                newline()
                scrollToCaret()
            }

            override fun onShiftToggled(shiftOn: Boolean, capsLock: Boolean) {
                searchKeyboard.setShiftState(shiftOn, capsLock)
            }

            override fun onSwitchToSymbols() {
                // KeyboardView already set the requested symbols page (1/2/3);
                // forcing page 1 here made pages 2 and 3 unreachable in panels.
            }

            override fun onSwitchToLetters() {
                searchKeyboard.setPage(
                    if (
                        com.novaboard.ime.settings.KeyboardPreferences.getBoolean(
                            context,
                            AppConfig.SHOW_NUMBER_ROW,
                        )
                    ) {
                        KeyboardLayouts.letters
                    } else {
                        KeyboardLayouts.lettersWithoutNumberRow
                    }
                )
            }

            override fun onEmoji() = Unit

            override fun onCursorMove(direction: Int) = Unit

            override fun onQuickDelete(): Int {
                // The draft is ordinary text: quick delete removes ONE word before the caret,
                // exactly like the main keyboard (same quickDeleteCount word boundary) — it must
                // never wipe the whole draft. Returning 1 gives the hold-repeat the atomic-word
                // cadence, matching NovaBoardService.onQuickDelete.
                val editable = editor.text ?: return 0
                val start = editor.selectionStart.coerceIn(0, editable.length)
                val end = editor.selectionEnd.coerceIn(0, editable.length)
                if (start != end) {
                    editable.delete(minOf(start, end), maxOf(start, end))
                    scrollToCaret()
                    return 1
                }
                if (start <= 0) return 0
                val count =
                    com.novaboard.ime.editing.quickDeleteCount(
                        editable.subSequence(0, start).toString()
                    )
                if (count <= 0) return 0
                editable.delete(start - count, start)
                scrollToCaret()
                return 1
            }
        }

    /** Replaces the current selection (if any) with [text] and leaves the caret after it. */
    private fun insertAtCursor(text: String) {
        val start = editor.selectionStart.coerceAtLeast(0)
        val end = editor.selectionEnd.coerceAtLeast(0)
        val editable = editor.text ?: return
        if (start != end) {
            editable.delete(minOf(start, end), maxOf(start, end))
        }
        val at = editor.selectionStart.coerceIn(0, editable.length)
        editable.insert(at, text)
    }

    private fun newline() {
        val start = editor.selectionStart
        val end = editor.selectionEnd
        if (start != end) {
            editor.text?.delete(minOf(start, end), maxOf(start, end))
        }
        val at = maxOf(start, end).coerceAtMost(editor.text?.length ?: 0)
        editor.text?.insert(at, "\n")
    }

    private fun scrollToCaret() {
        scroller.post {
            val layout = editor.layout ?: return@post
            val line = layout.getLineForOffset(editor.selectionStart)
            val y = (layout.getLineTop(line) - scroller.height / 2).coerceAtLeast(0)
            scroller.scrollTo(0, y)
        }
    }

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).toInt()
}
