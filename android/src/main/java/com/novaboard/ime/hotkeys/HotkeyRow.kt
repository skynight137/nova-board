package com.novaboard.ime.hotkeys

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.KeyEvent
import android.view.inputmethod.InputConnection
import android.widget.LinearLayout
import android.widget.TextView
import com.novaboard.ime.R

/**
 * A hotkey row action dispatched to whatever surface owns the row. The main keyboard sends these
 * through the input connection; panel search keyboards apply them to the local search field.
 */
enum class HotkeyAction {
    ESC,
    TAB,
    DEL,
    HOME,
    END,
    F5,
    PGUP,
    PGDN,
}

/**
 * CTRL/ALT/SHIFT are modifier toggles: tapping one arms it, and it's applied as metaState to the
 * *next* key press (e.g. CTRL then C sends Ctrl+C) then automatically clears, mirroring how
 * hardware-keyboard modifier chording feels on a software keyboard.
 */
class HotkeyController(
    private val getInputConnection: () -> InputConnection?,
    private val sendKeyViaIme: (Int) -> Unit,
    private val sendKeyWithMetaViaIme: (keyCode: Int, metaState: Int) -> Unit,
    private val resolveKeyCode: (Char) -> Int = {
        KeyEvent.keyCodeFromString("KEYCODE_${it.uppercaseChar()}")
    },
) {

    private var ctrlArmed = false
    private var altArmed = false
    private var shiftArmed = false
    private var ctrlView: TextView? = null
    private var altView: TextView? = null
    private var shiftView: TextView? = null

    fun isCtrlArmed() = ctrlArmed

    fun isAltArmed() = altArmed

    fun isShiftArmed() = shiftArmed

    fun setCtrlArmed(armed: Boolean) {
        ctrlArmed = armed
    }

    fun setAltArmed(armed: Boolean) {
        altArmed = armed
    }

    fun setShiftArmed(armed: Boolean) {
        shiftArmed = armed
    }

    fun disarm() {
        ctrlArmed = false
        altArmed = false
        shiftArmed = false
        ctrlView?.let { updateToggleAppearance(it, false) }
        altView?.let { updateToggleAppearance(it, false) }
        shiftView?.let { updateToggleAppearance(it, false) }
    }

    fun build(context: Context, row: LinearLayout, onAction: (HotkeyAction) -> Unit) {
        row.removeAllViews()
        row.addView(hotkeyButton(context, "ESC") { onAction(HotkeyAction.ESC) })
        row.addView(hotkeyButton(context, "TAB") { onAction(HotkeyAction.TAB) })
        ctrlView =
            toggleButton(context, "CTRL", { ctrlArmed }) {
                setCtrlArmed(it)
            }
        row.addView(ctrlView)
        altView =
            toggleButton(context, "ALT", { altArmed }) {
                setAltArmed(it)
            }
        row.addView(altView)
        shiftView =
            toggleButton(context, "SHIFT", { shiftArmed }) {
                setShiftArmed(it)
            }
        row.addView(shiftView)
        row.addView(hotkeyButton(context, "DEL") { onAction(HotkeyAction.DEL) })
        row.addView(hotkeyButton(context, "HOME") { onAction(HotkeyAction.HOME) })
        row.addView(hotkeyButton(context, "END") { onAction(HotkeyAction.END) })
        row.addView(hotkeyButton(context, "F5") { onAction(HotkeyAction.F5) })
        row.addView(hotkeyButton(context, "PGUP") { onAction(HotkeyAction.PGUP) })
        row.addView(hotkeyButton(context, "PGDN") { onAction(HotkeyAction.PGDN) })
    }

    /** Routes a hotkey action to the real input connection (used by the main keyboard). */
    fun dispatch(action: HotkeyAction) {
        when (action) {
            HotkeyAction.ESC -> sendKey(KeyEvent.KEYCODE_ESCAPE)
            HotkeyAction.TAB -> sendTab()
            HotkeyAction.DEL -> sendKey(KeyEvent.KEYCODE_FORWARD_DEL)
            HotkeyAction.HOME -> sendNavKey(KeyEvent.KEYCODE_MOVE_HOME)
            HotkeyAction.END -> sendNavKey(KeyEvent.KEYCODE_MOVE_END)
            HotkeyAction.F5 -> sendKey(KeyEvent.KEYCODE_F5)
            HotkeyAction.PGUP -> sendNavKey(KeyEvent.KEYCODE_PAGE_UP)
            HotkeyAction.PGDN -> sendNavKey(KeyEvent.KEYCODE_PAGE_DOWN)
        }
    }

    /**
     * Sends a plain character through as a key event with any armed modifiers applied, then clears
     * them.
     */
    fun sendCharWithModifiers(char: Char) {
        val normalized = char.lowercaseChar()
        val ic = getInputConnection()
        if (ctrlArmed && ic != null) {
            val handled =
                when (normalized) {
                    'a' -> ic.performContextMenuAction(android.R.id.selectAll)
                    'c' -> ic.performContextMenuAction(android.R.id.copy)
                    'x' -> ic.performContextMenuAction(android.R.id.cut)
                    'v' -> ic.performContextMenuAction(android.R.id.paste)
                    else -> false
                }
            if (handled) {
                disarm()
                return
            }
        }
        var meta = 0
        if (ctrlArmed) meta = meta or KeyEvent.META_CTRL_ON
        if (altArmed) meta = meta or KeyEvent.META_ALT_ON
        val keyCode = resolveKeyCode(char)
        if (meta != 0 && keyCode != KeyEvent.KEYCODE_UNKNOWN) {
            // Chords travel through the IME-flagged channel, same as DEL/ESC/ENTER: terminal
            // emulators (Termux) ignore unflagged IME-sent keys, so a raw ic.sendKeyEvent chord
            // never arrives. Flagged Ctrl+V reaches Termux as a real ^V control character.
            sendKeyWithMetaViaIme(keyCode, meta)
        } else {
            ic?.commitText(char.toString(), 1)
        }
        disarm()
    }

    private fun sendKey(code: Int) {
        // Route through the IME-flagged channel (sendDownUpKeyEvents) rather than raw
        // ic.sendKeyEvent, so editors that ignore unflagged IME-sent keys — notably terminal
        // emulators and foreign/foreign-origin text — honor DEL/ESC/HOME/END/F5 just like the
        // Backspace key.
        sendKeyViaIme(code)
    }

    /**
     * Navigation key (arrows/HOME/END/PGUP/PGDN) carrying every armed modifier as metaState, so
     * chords like Ctrl+Down reach editors and terminal TUIs. CTRL/ALT are consumed one-shot like
     * character chords; SHIFT stays armed so repeated presses keep extending a selection.
     */
    fun sendNavKey(code: Int) {
        var meta = 0
        if (ctrlArmed) meta = meta or KeyEvent.META_CTRL_ON
        if (altArmed) meta = meta or KeyEvent.META_ALT_ON
        if (shiftArmed) meta = meta or KeyEvent.META_SHIFT_ON
        if (meta != 0) {
            sendKeyWithMetaViaIme(code, meta)
        } else {
            sendKeyViaIme(code)
        }
        if (ctrlArmed || altArmed) {
            ctrlArmed = false
            altArmed = false
            ctrlView?.let { updateToggleAppearance(it, false) }
            altView?.let { updateToggleAppearance(it, false) }
        }
    }

    private fun sendTab() {
        getInputConnection()?.commitText("\t", 1)
    }

    private fun hotkeyButton(context: Context, label: String, onClick: () -> Unit) =
        TextView(context)
            .apply {
                text = label
                setOnClickListener { onClick() }
            }
            .also { applyHotkeyStyle(it) }

    private fun toggleButton(
        context: Context,
        label: String,
        isOn: () -> Boolean,
        onToggle: (Boolean) -> Unit,
    ) =
        TextView(context)
            .apply {
                text = label
                setOnClickListener {
                    onToggle(!isOn())
                    updateToggleAppearance(this, isOn())
                }
            }
            .also {
                applyHotkeyStyle(it)
                updateToggleAppearance(it, isOn())
            }

    private fun updateToggleAppearance(view: TextView, armed: Boolean) {
        val density = view.resources.displayMetrics.density
        view.background =
            GradientDrawable().apply {
                setColor(
                    view.resources.getColor(
                        if (armed) R.color.kb_accent else R.color.kb_key_bg_special,
                        view.context.theme,
                    )
                )
                cornerRadius = 6 * density
            }
        view.setTextColor(
            view.resources.getColor(
                if (armed) android.R.color.white else R.color.kb_key_text,
                view.context.theme,
            )
        )
        view.alpha = 1f
        view.contentDescription = if (armed) "${view.text} is armed" else "${view.text} is unarmed"
    }

    private fun applyHotkeyStyle(view: TextView) {
        view.setBackgroundResource(R.drawable.bg_key_special)
        view.setTextColor(view.resources.getColor(R.color.kb_key_text, view.context.theme))
        val density = view.resources.displayMetrics.density
        view.setPadding((10 * density).toInt(), 0, (10 * density).toInt(), 0)
        val lp =
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                (48 * density).toInt(),
            )
        lp.setMargins(
            (3 * density).toInt(),
            (4 * density).toInt(),
            (3 * density).toInt(),
            (4 * density).toInt(),
        )
        view.layoutParams = lp
        view.gravity = android.view.Gravity.CENTER
        view.textSize = 12f
        view.minHeight = (48 * density).toInt()
    }
}
