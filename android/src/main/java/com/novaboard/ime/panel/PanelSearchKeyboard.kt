package com.novaboard.ime.panel

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.core.view.isVisible
import com.novaboard.ime.AppConfig
import com.novaboard.ime.R
import com.novaboard.ime.hotkeys.HotkeyAction
import com.novaboard.ime.hotkeys.HotkeyController
import com.novaboard.ime.hotkeys.HotkeyLayoutStore
import com.novaboard.ime.model.KeyboardLayouts
import com.novaboard.ime.settings.KeyboardPreferences
import com.novaboard.ime.view.KeyboardView

/**
 * Keyboard shown inside a panel while its shared search field is focused. Mirrors the main IME
 * keyboard so the panel search UI stays visually consistent: it honours
 * [AppConfig.SHOW_NUMBER_ROW], shows the same hotkeys bar ([HotkeyAction] ESC/TAB/CTRL/ALT/nav)
 * above the keys when the main keyboard's hotkeys are visible, and, when
 * [AppConfig.SHOW_ARROW_KEYS] is enabled, shows the same cursor/arrow row below the keys so the
 * caret can be moved within the search field exactly as on the main keyboard.
 */
class PanelSearchKeyboard(
    context: Context,
    private val searchField: EditText,
    private val keyboardHeightPx: Int,
    showArrowKeys: Boolean = KeyboardPreferences.getBoolean(context, AppConfig.SHOW_ARROW_KEYS),
) : LinearLayout(context) {

    /** Tools/preview constructor; the live keyboard is always built with a search field. */
    constructor(context: Context) : this(context, EditText(context), 0)

    val keyboardView: KeyboardView
    private val hotkeysScroller: HorizontalScrollView
    private val searchHotkeyController: HotkeyController
    private val hasArrowRow: Boolean = showArrowKeys

    init {
        orientation = VERTICAL
        hotkeysScroller =
            HorizontalScrollView(context).apply {
                layoutParams =
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        (AppConfig.HOTKEYS_HEIGHT_DP * resources.displayMetrics.density).toInt(),
                    )
                isHorizontalScrollBarEnabled = false
                isVisible = false
            }
        val hotkeysRow =
            LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                val pad = (4 * resources.displayMetrics.density).toInt()
                setPadding(pad, 0, pad, 0)
            }
        hotkeysScroller.addView(hotkeysRow)
        searchHotkeyController =
            HotkeyController(
                getInputConnection = { null },
                sendKeyViaIme = {},
                sendKeyWithMetaViaIme = { _, _ -> },
            )
        searchHotkeyController.build(
            context,
            hotkeysRow,
            order = HotkeyLayoutStore.getOrder(context),
            onAction = { onSearchHotkey(it) },
            includeLock = KeyboardPreferences.getBoolean(context, AppConfig.HOTKEY_LOCK_ENABLED),
        )

        keyboardView =
            KeyboardView(context).apply {
                gestureTypingAllowed = false
                applyPreferences()
                setPage(
                    if (KeyboardPreferences.getBoolean(context, AppConfig.SHOW_NUMBER_ROW)) {
                        KeyboardLayouts.letters
                    } else {
                        KeyboardLayouts.lettersWithoutNumberRow
                    }
                )
            }
        addView(hotkeysScroller)
        addView(
            keyboardView,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                keyboardHeightPx,
            ),
        )
        if (showArrowKeys) {
            addView(buildArrowRow(context))
        }
    }

    /** Show/hide the hotkeys bar, mirroring the main keyboard's hotkeys visibility. */
    fun setHotkeysVisible(visible: Boolean) {
        hotkeysScroller.isVisible = visible
    }

    fun isHotkeysVisible() = hotkeysScroller.isVisible

    /** Override the key area height (e.g. to mirror the measured main keyboard exactly). */
    fun setKeyboardHeight(px: Int) {
        if (px <= 0) return
        keyboardView.layoutParams =
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, px)
    }

    fun hotkeysRowExtraHeight(): Int =
        if (hotkeysScroller.isVisible) {
            (AppConfig.HOTKEYS_HEIGHT_DP * resources.displayMetrics.density).toInt()
        } else {
            0
        }

    /**
     * If a modifier (CTRL/ALT) is armed, applies it to the typed character as a search-field
     * shortcut (e.g. Ctrl+A selects all) and returns true so the caller skips the plain append.
     * Mirrors the main keyboard's "armed modifier consumes the next key" behaviour.
     */
    fun handleModifiedChar(ch: Char): Boolean {
        if (searchHotkeyController.isCtrlArmed()) {
            val id = resolveCtrlShortcut(ch)
            if (id != null) {
                searchField.onTextContextMenuItem(id)
                searchHotkeyController.disarm()
                return true
            }
            searchHotkeyController.disarm()
        } else if (searchHotkeyController.isAltArmed()) {
            searchHotkeyController.disarm()
        }
        return false
    }

    private fun onSearchHotkey(action: HotkeyAction) {
        when (action) {
            HotkeyAction.ESC -> {
                searchField.setText("")
                searchField.requestFocus()
            }
            // insertAtCursor, not append: append ignores a caret placed mid-text.
            HotkeyAction.TAB -> searchHotkeyInsertText(action)?.let { insertAtCursor(it) }
            HotkeyAction.DEL -> deleteAroundCaret()
            HotkeyAction.HOME -> {
                if (searchHotkeyController.isShiftArmed()) {
                    searchField.setSelection(searchField.selectionStart.coerceAtLeast(0), 0)
                } else {
                    searchField.setSelection(0)
                }
            }
            HotkeyAction.END -> {
                val len = searchField.text?.length ?: 0
                if (searchHotkeyController.isShiftArmed()) {
                    searchField.setSelection(searchField.selectionStart.coerceAtLeast(0), len)
                } else {
                    searchField.setSelection(len)
                }
            }
            HotkeyAction.F5 -> {
                /* no-op in a search field */
            }
            HotkeyAction.PGUP -> searchField.setSelection(0)
            HotkeyAction.PGDN -> searchField.setSelection(searchField.text?.length ?: 0)
            else -> {
                // One-tap control key inside a panel search field: there is no terminal here, so
                // the
                // Ctrl chord means the field's own clipboard action (^C copy, ^A select all, ...).
                // Unmapped ones (^Z suspend, ^V paste-as-control) have no field equivalent.
                action.controlChar
                    ?.let { resolveCtrlShortcut(it) }
                    ?.let {
                        searchField.onTextContextMenuItem(it)
                    }
            }
        }
    }

    /** Replaces the selection with [text] and puts the caret after it (append would go to END). */
    private fun insertAtCursor(text: String) {
        val editable = searchField.text ?: return
        val start = searchField.selectionStart.coerceAtLeast(0)
        val end = searchField.selectionEnd.coerceAtLeast(0)
        if (start != end) {
            editable.delete(minOf(start, end), maxOf(start, end))
        }
        val at = searchField.selectionStart.coerceIn(0, editable.length)
        editable.insert(at, text)
    }

    private fun deleteAroundCaret() {
        val start = searchField.selectionStart
        val end = searchField.selectionEnd
        val text = searchField.text ?: return
        if (start != end) {
            text.delete(minOf(start, end), maxOf(start, end))
        } else if (start > 0) {
            text.delete(start - 1, start)
        }
    }

    /** Height of the optional arrow row, for panels that size list bottom margins. */
    fun arrowRowExtraHeight(): Int =
        if (hasArrowRow) {
            resources.getDimensionPixelSize(R.dimen.nb_cursor_row_height)
        } else {
            0
        }

    private fun buildArrowRow(ctx: Context): LinearLayout =
        LinearLayout(ctx).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams =
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    ctx.resources.getDimensionPixelSize(R.dimen.nb_cursor_row_height),
                )
            addArrow(ctx, R.drawable.ic_arrow_up, R.string.cd_cursor_up) {
                moveCaret(Move.TO_START)
            }
            addArrow(ctx, R.drawable.ic_arrow_down, R.string.cd_cursor_down) {
                moveCaret(Move.TO_END)
            }
            addArrow(ctx, R.drawable.ic_arrow_left, R.string.cd_cursor_left) {
                moveCaret(Move.LEFT)
            }
            addArrow(ctx, R.drawable.ic_arrow_right, R.string.cd_cursor_right) {
                moveCaret(Move.RIGHT)
            }
        }

    private fun LinearLayout.addArrow(
        ctx: Context,
        icon: Int,
        cd: Int,
        action: () -> Unit,
    ) {
        addView(
            ImageButton(ctx).apply {
                setImageResource(icon)
                contentDescription = ctx.getString(cd)
                setBackgroundColor(Color.TRANSPARENT)
                setColorFilter(ctx.getColor(R.color.kb_toolbar_icon))
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                setOnClickListener { action() }
                layoutParams =
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            }
        )
    }

    private enum class Move {
        LEFT,
        RIGHT,
        TO_START,
        TO_END,
    }

    private fun moveCaret(move: Move) {
        val len = searchField.text?.length ?: 0
        if (searchHotkeyController.isShiftArmed()) {
            extendSelection(move, len)
            return
        }
        val pos = searchField.selectionStart.coerceAtLeast(0)
        val next =
            when (move) {
                Move.LEFT -> (pos - 1).coerceAtLeast(0)
                Move.RIGHT -> (pos + 1).coerceAtMost(len)
                Move.TO_START -> 0
                Move.TO_END -> len
            }
        searchField.setSelection(next)
    }

    /** SHIFT armed: arrows extend the selection from its anchor instead of moving the caret. */
    private fun extendSelection(move: Move, len: Int) {
        val anchor = searchField.selectionStart.coerceAtLeast(0)
        val cursor = searchField.selectionEnd.coerceAtLeast(0)
        val next =
            when (move) {
                Move.LEFT -> (cursor - 1).coerceAtLeast(0)
                Move.RIGHT -> (cursor + 1).coerceAtMost(len)
                Move.TO_START -> 0
                Move.TO_END -> len
            }
        searchField.setSelection(anchor, next)
    }

    internal companion object {
        /**
         * Maps a Ctrl+character typed on the panel search keyboard to the [android.R.id] text
         * context-menu action it triggers (select-all / copy / cut / paste), or null when the
         * character is not a recognised shortcut. Pure (no Android view state) so it is unit-tested
         * directly in [resolveCtrlShortcut].
         */
        internal fun resolveCtrlShortcut(ch: Char): Int? =
            when (ch.lowercaseChar()) {
                'a' -> android.R.id.selectAll
                'c' -> android.R.id.copy
                'x' -> android.R.id.cut
                'v' -> android.R.id.paste
                else -> null
            }

        /**
         * Returns the literal text a search hotkey inserts into the field, or null when the hotkey
         * only moves/clears the caret (and so has no inline text). Pure, so unit-tested directly.
         */
        internal fun searchHotkeyInsertText(action: HotkeyAction): String? =
            if (action == HotkeyAction.TAB) " " else null
    }
}
