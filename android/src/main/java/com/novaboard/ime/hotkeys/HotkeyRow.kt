package com.novaboard.ime.hotkeys

import android.content.ClipData
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.DragEvent
import android.view.KeyEvent
import android.view.View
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
 * CTRL/ALT/SHIFT are one-shot modifier toggles: a single tap arms the modifier and it is applied as
 * metaState to the *next* key press (e.g. CTRL then C sends Ctrl+C), then it clears — mirroring
 * hardware-keyboard chording. SHIFT is always sticky (it never auto-clears) so it extends
 * selections across many keys.
 *
 * The dedicated [LOCK] button records a key combination: tap LOCK (it flips to UNLOCK) to start
 * recording, then every key you press — letters, arrows, DEL, HOME, etc. — is captured and
 * highlighted on the keyboard instead of being sent immediately. Tap UNLOCK to replay the whole
 * combination in order; each step carries the modifiers that were armed when it was recorded, then
 * everything resets. This builds multi-key chords like Ctrl+X then Ctrl+Down.
 */
class HotkeyController(
    private val getInputConnection: () -> InputConnection?,
    private val sendKeyViaIme: (Int) -> Unit,
    private val sendKeyWithMetaViaIme: (keyCode: Int, metaState: Int) -> Unit,
    private val resolveKeyCode: (Char) -> Int = {
        KeyEvent.keyCodeFromString("KEYCODE_${it.uppercaseChar()}")
    },
    private val isTerminalEditor: () -> Boolean = { false },
) {

    private var ctrlArmed = false
    private var altArmed = false
    private var shiftArmed = false
    private var recording = false
    private val recordedSteps = mutableListOf<RecordedStep>()
    private val recordedMacroSteps = mutableListOf<MacroStep>()

    private data class RecordedStep(val meta: Int, val action: () -> Unit)

    private var ctrlView: TextView? = null
    private var altView: TextView? = null
    private var shiftView: TextView? = null
    private var lockView: TextView? = null

    fun isCtrlArmed() = ctrlArmed

    fun isAltArmed() = altArmed

    fun isShiftArmed() = shiftArmed

    fun isRecording() = recording

    /**
     * Notified whenever recording (LOCK) turns on or off, so surfaces outside the hotkey row (e.g.
     * the main keyboard) can reflect the combo state.
     */
    private var onRecordingChanged: ((Boolean) -> Unit)? = null

    fun setOnRecordingChangedListener(listener: (Boolean) -> Unit) {
        onRecordingChanged = listener
    }

    /** Notified when the user long-presses LOCK mid-recording to save the combo as a macro. */
    private var onSaveMacroRequested: ((List<MacroStep>) -> Unit)? = null

    fun setOnSaveMacroListener(listener: (List<MacroStep>) -> Unit) {
        onSaveMacroRequested = listener
    }

    private fun notifyRecording() {
        onRecordingChanged?.invoke(recording)
    }

    fun setCtrlArmed(armed: Boolean) {
        ctrlArmed = armed
    }

    fun setAltArmed(armed: Boolean) {
        altArmed = armed
    }

    fun setShiftArmed(armed: Boolean) {
        shiftArmed = armed
    }

    /** Captures the modifier metaState currently armed, for replaying a recorded step later. */
    private fun currentMeta(): Int {
        var meta = 0
        if (ctrlArmed) meta = meta or KeyEvent.META_CTRL_ON
        if (altArmed) meta = meta or KeyEvent.META_ALT_ON
        if (shiftArmed) meta = meta or KeyEvent.META_SHIFT_ON
        return meta
    }

    /** Restores armed modifiers from a recorded metaState immediately before replaying a step. */
    private fun applyMeta(meta: Int) {
        ctrlArmed = meta and (KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON) != 0
        altArmed = meta and (KeyEvent.META_ALT_ON or KeyEvent.META_ALT_LEFT_ON) != 0
        shiftArmed = meta and (KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON) != 0
    }

    /**
     * Captures a key press as a combo step without dispatching it yet. The [action] re-runs the
     * original key behavior at replay time (UNLOCK), with the modifier state that was armed when
     * the key was recorded.
     */
    fun recordStep(action: () -> Unit) {
        if (recording) {
            recordedSteps.add(RecordedStep(currentMeta(), action))
            updateModifierViews()
        }
    }

    /**
     * Captures a hotkey press as a combo step without dispatching it yet, and (when recording) also
     * appends it to the macro capture so the combo can be saved as a macro later. This is the
     * recording path for on-screen hotkey buttons.
     */
    fun recordHotkeyStep(action: HotkeyAction) {
        if (!recording) return
        recordedMacroSteps.add(MacroStep(currentMeta(), action))
        recordStep { dispatch(action) }
    }

    /** Starts recording a key combination (LOCK pressed). */
    fun beginRecording() {
        recording = true
        recordedSteps.clear()
        recordedMacroSteps.clear()
        updateModifierViews()
        notifyRecording()
    }

    /** Stops recording (UNLOCK pressed) and replays the captured combination in order. */
    fun endRecording() {
        val steps = recordedSteps.toList()
        recordedSteps.clear()
        recording = false
        try {
            for (step in steps) {
                applyMeta(step.meta)
                step.action()
            }
        } finally {
            ctrlArmed = false
            altArmed = false
            shiftArmed = false
            updateModifierViews()
            notifyRecording()
        }
        recordedMacroSteps.clear()
    }

    private fun toggleLock() {
        if (recording) endRecording() else beginRecording()
    }

    fun disarm() {
        recording = false
        recordedSteps.clear()
        recordedMacroSteps.clear()
        ctrlArmed = false
        altArmed = false
        shiftArmed = false
        updateModifierViews()
        notifyRecording()
    }

    private fun updateModifierViews() {
        lockView?.let {
            it.text = if (recording) "UNLOCK (${recordedSteps.size})" else "LOCK"
            updateToggleAppearance(it, recording, recording)
        }
        ctrlView?.let { updateToggleAppearance(it, ctrlArmed, recording) }
        altView?.let { updateToggleAppearance(it, altArmed, recording) }
        shiftView?.let { updateToggleAppearance(it, shiftArmed, recording) }
    }

    fun build(
        context: Context,
        row: LinearLayout,
        order: List<StandardHotkey>,
        onAction: (HotkeyAction) -> Unit,
        includeLock: Boolean = true,
        macros: List<HotkeyMacro> = emptyList(),
        onMacro: (String) -> Unit = {},
        onMacroDelete: (String) -> Unit = {},
        draggable: Boolean = false,
        onStandardOrderChanged: (List<StandardHotkey>) -> Unit = {},
    ) {
        row.removeAllViews()
        builtOrder = order
        for (hk in order) {
            when (hk) {
                StandardHotkey.ESC ->
                    addDraggableKey(
                        row,
                        hotkeyButton(context, "ESC") { onAction(HotkeyAction.ESC) },
                        hk,
                        draggable,
                    )
                StandardHotkey.TAB ->
                    addDraggableKey(
                        row,
                        hotkeyButton(context, "TAB") { onAction(HotkeyAction.TAB) },
                        hk,
                        draggable,
                    )
                StandardHotkey.CTRL -> {
                    val ctrl =
                        toggleButton(context, "CTRL", { ctrlArmed }, { recording }) {
                            setCtrlArmed(!ctrlArmed)
                        }
                    ctrlView = ctrl
                    addDraggableKey(row, ctrl, hk, draggable)
                }
                StandardHotkey.ALT -> {
                    val alt =
                        toggleButton(context, "ALT", { altArmed }, { recording }) {
                            setAltArmed(!altArmed)
                        }
                    altView = alt
                    addDraggableKey(row, alt, hk, draggable)
                }
                StandardHotkey.SHIFT -> {
                    val shift =
                        toggleButton(context, "SHIFT", { shiftArmed }, { recording }) {
                            setShiftArmed(!shiftArmed)
                        }
                    shiftView = shift
                    addDraggableKey(row, shift, hk, draggable)
                }
                StandardHotkey.DEL ->
                    addDraggableKey(
                        row,
                        hotkeyButton(context, "DEL") { onAction(HotkeyAction.DEL) },
                        hk,
                        draggable,
                    )
                StandardHotkey.HOME ->
                    addDraggableKey(
                        row,
                        hotkeyButton(context, "HOME") { onAction(HotkeyAction.HOME) },
                        hk,
                        draggable,
                    )
                StandardHotkey.END ->
                    addDraggableKey(
                        row,
                        hotkeyButton(context, "END") { onAction(HotkeyAction.END) },
                        hk,
                        draggable,
                    )
                StandardHotkey.F5 ->
                    addDraggableKey(
                        row,
                        hotkeyButton(context, "F5") { onAction(HotkeyAction.F5) },
                        hk,
                        draggable,
                    )
                StandardHotkey.PGUP ->
                    addDraggableKey(
                        row,
                        hotkeyButton(context, "PGUP") { onAction(HotkeyAction.PGUP) },
                        hk,
                        draggable,
                    )
                StandardHotkey.PGDN ->
                    addDraggableKey(
                        row,
                        hotkeyButton(context, "PGDN") { onAction(HotkeyAction.PGDN) },
                        hk,
                        draggable,
                    )
            }
        }
        if (includeLock) {
            lockView =
                toggleButton(context, "LOCK", { recording }, { recording }) {
                        toggleLock()
                    }
                    .also { lv ->
                        lv.setOnLongClickListener {
                            if (recording) {
                                onSaveMacroRequested?.invoke(takeRecordedMacro())
                                true
                            } else {
                                false
                            }
                        }
                    }
            row.addView(lockView)
        }
        for (macro in macros) {
            val macroId = macro.id
            row.addView(
                hotkeyButton(context, macro.label.take(10)) {
                        onMacro(macroId)
                    }
                    .also { mv ->
                        mv.setOnLongClickListener {
                            onMacroDelete(macroId)
                            true
                        }
                    }
            )
        }
        if (draggable) {
            row.setOnDragListener { dragRow, event ->
                handleStandardDrag(dragRow as LinearLayout, event, onStandardOrderChanged)
            }
        }
    }

    /**
     * Adds a standard hotkey button tagged for drag-and-drop reordering. When [draggable] is on
     * (main keyboard), long-press starts a drag; the row's drag listener ([handleStandardDrag])
     * moves the view live and reports the final order when the drag ends. Tap behaviour is
     * untouched; read-only rows (panel search, preview) get no drag.
     */
    private fun addDraggableKey(
        row: LinearLayout,
        view: TextView,
        hk: StandardHotkey,
        draggable: Boolean,
    ) {
        view.tag = hk
        if (draggable) {
            view.setOnLongClickListener { v ->
                v.startDragAndDrop(
                    ClipData.newPlainText("hotkey", hk.token),
                    View.DragShadowBuilder(v),
                    v,
                    0,
                )
                true
            }
        }
        row.addView(view)
    }

    /** Last order the row was built with, so a drag that changes nothing rewrites nothing. */
    private var builtOrder: List<StandardHotkey> = emptyList()

    /**
     * Live-reorders the dragged standard hotkey within the row as the finger moves, then reports
     * the final order once the drag ends. Only children tagged with a [StandardHotkey] participate;
     * LOCK and macro buttons keep their positions.
     */
    private fun handleStandardDrag(
        row: LinearLayout,
        event: DragEvent,
        onStandardOrderChanged: (List<StandardHotkey>) -> Unit,
    ): Boolean {
        val dragged = event.localState as? View ?: return false
        if (dragged.tag !is StandardHotkey) return false
        when (event.action) {
            DragEvent.ACTION_DRAG_STARTED -> {
                dragged.alpha = 0.35f
                return true
            }
            DragEvent.ACTION_DRAG_LOCATION -> {
                // Insert before the first key whose midpoint the finger crossed, or at the end
                // when dragging past the last key — so a key can be dropped into last place.
                val standards = standardChildren(row)
                val others = standards.filter { it !== dragged }
                val insertAmongStandards =
                    others
                        .indexOfFirst { event.x < it.left + (it.width / 2) }
                        .let { if (it == -1) others.size else it }
                val anchor = others.getOrNull(insertAmongStandards)
                if (anchor != null) {
                    if (row.indexOfChild(dragged) != row.indexOfChild(anchor)) {
                        row.removeView(dragged)
                        row.addView(
                            dragged,
                            row.indexOfChild(anchor).coerceIn(0, row.childCount),
                        )
                    }
                } else if (others.isNotEmpty()) {
                    // Dropped past every other key: move to the end of the standard keys.
                    val last = others.last()
                    if (row.indexOfChild(dragged) != row.indexOfChild(last) + 1) {
                        row.removeView(dragged)
                        row.addView(
                            dragged,
                            row.indexOfChild(last) + 1,
                        )
                    }
                }
                return true
            }
            DragEvent.ACTION_DRAG_ENDED -> {
                dragged.alpha = 1f
                val current = standardChildren(row).mapNotNull { it.tag as? StandardHotkey }
                if (current != builtOrder) {
                    builtOrder = current
                    onStandardOrderChanged(current)
                }
                return true
            }
            else -> return true
        }
    }

    private fun standardChildren(row: LinearLayout): List<View> =
        (0 until row.childCount).map(row::getChildAt).filter { it.tag is StandardHotkey }

    /** Routes a hotkey action to the real input connection (used by the main keyboard). */
    /** Returns a snapshot of the hotkey steps recorded so far (for saving as a macro). */
    fun takeRecordedMacro(): List<MacroStep> = recordedMacroSteps.toList()

    /**
     * Replays a saved macro: each step re-arms its recorded modifier metaState and fires the
     * action, then everything resets. Only hotkey actions are stored in macros, so this mirrors the
     * on-screen hotkey buttons rather than free-form typing.
     */
    fun playMacro(macro: HotkeyMacro) {
        try {
            for (step in macro.steps) {
                applyMeta(step.meta)
                dispatch(step.action)
            }
        } finally {
            ctrlArmed = false
            altArmed = false
            shiftArmed = false
            updateModifierViews()
        }
    }

    fun dispatch(action: HotkeyAction) {
        when (action) {
            HotkeyAction.ESC -> sendKeyWithMeta(KeyEvent.KEYCODE_ESCAPE)
            HotkeyAction.TAB -> sendTab()
            HotkeyAction.DEL -> sendKeyWithMeta(KeyEvent.KEYCODE_FORWARD_DEL)
            HotkeyAction.HOME -> sendNavKey(KeyEvent.KEYCODE_MOVE_HOME)
            HotkeyAction.END -> sendNavKey(KeyEvent.KEYCODE_MOVE_END)
            HotkeyAction.F5 -> sendKeyWithMeta(KeyEvent.KEYCODE_F5)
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
        if (ctrlArmed && ic != null && !isTerminalEditor()) {
            // Context-menu actions (cut/copy/select-all/paste) are Ctrl-only; an armed SHIFT is
            // intentionally not forwarded to performContextMenuAction and simply stays armed
            // (SHIFT is sticky) for the next key. Terminals (auto-detected type-null editors or
            // forced Terminal mode) skip these shortcuts so Ctrl+C/V/A/X stay real control
            // characters (^C interrupts, ^A is beginning-of-line, etc.) instead of being
            // swallowed as clipboard actions.
            val handled =
                when (normalized) {
                    'a' -> ic.performContextMenuAction(android.R.id.selectAll)
                    'c' -> ic.performContextMenuAction(android.R.id.copy)
                    'x' -> ic.performContextMenuAction(android.R.id.cut)
                    'v' -> ic.performContextMenuAction(android.R.id.paste)
                    else -> false
                }
            if (handled) {
                consumeModifiers()
                return
            }
        }
        var meta = 0
        if (ctrlArmed) meta = meta or KeyEvent.META_CTRL_ON
        if (altArmed) meta = meta or KeyEvent.META_ALT_ON
        if (shiftArmed) meta = meta or KeyEvent.META_SHIFT_ON
        val keyCode = resolveKeyCode(char)
        if (meta != 0 && keyCode != KeyEvent.KEYCODE_UNKNOWN) {
            // Chords travel through the IME-flagged channel, same as DEL/ESC/ENTER: terminal
            // emulators (Termux) ignore unflagged IME-sent keys, so a raw ic.sendKeyEvent chord
            // never arrives. Flagged Ctrl+V reaches Termux as a real ^V control character.
            sendKeyWithMetaViaIme(keyCode, meta)
        } else {
            ic?.commitText(char.toString(), 1)
        }
        consumeModifiers()
    }

    /**
     * Clears one-shot modifiers (CTRL/ALT) after a key fires. SHIFT is always sticky and is never
     * cleared here (only via [disarm] or tapping SHIFT again).
     */
    private fun consumeModifiers() {
        if (ctrlArmed) {
            ctrlArmed = false
            ctrlView?.let { updateToggleAppearance(it, false) }
        }
        if (altArmed) {
            altArmed = false
            altView?.let { updateToggleAppearance(it, false) }
        }
    }

    private fun sendKey(code: Int) {
        // Route through the IME-flagged channel (sendDownUpKeyEvents) rather than raw
        // ic.sendKeyEvent, so editors that ignore unflagged IME-sent keys — notably terminal
        // emulators and foreign/foreign-origin text — honor DEL/ESC/HOME/END/F5 just like the
        // Backspace key.
        sendKeyViaIme(code)
    }

    /**
     * Sends a non-character key (ESC/DEL/F5) with armed CTRL/ALT applied as metaState, so chords
     * like Ctrl+Del reach editors and terminal TUIs. Armed SHIFT is intentionally ignored for these
     * keys (it is meaningless for ESC/DEL/F5 and stays sticky for the next key); navigation keys
     * honor SHIFT via [sendNavKey]. CTRL/ALT are consumed one-shot.
     */
    private fun sendKeyWithMeta(code: Int) {
        var meta = 0
        if (ctrlArmed) meta = meta or KeyEvent.META_CTRL_ON
        if (altArmed) meta = meta or KeyEvent.META_ALT_ON
        if (meta != 0) {
            sendKeyWithMetaViaIme(code, meta)
        } else {
            sendKeyViaIme(code)
        }
        consumeModifiers()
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
        consumeModifiers()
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
        isLocked: () -> Boolean = { false },
        onTap: () -> Unit,
    ) =
        TextView(context)
            .apply {
                text = label
                setOnClickListener {
                    onTap()
                    updateToggleAppearance(this, isOn(), isLocked())
                }
            }
            .also {
                applyHotkeyStyle(it)
                updateToggleAppearance(it, isOn(), isLocked())
            }

    private fun updateToggleAppearance(view: TextView, armed: Boolean, locked: Boolean = false) {
        val density = view.resources.displayMetrics.density
        view.background =
            GradientDrawable().apply {
                setColor(
                    view.resources.getColor(
                        when {
                            !armed -> R.color.kb_key_bg_special
                            locked -> R.color.kb_accent_pressed
                            else -> R.color.kb_accent
                        },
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
        view.contentDescription =
            when {
                locked -> "${view.text} is locked (stays on)"
                armed -> "${view.text} is armed (next key)"
                else -> "${view.text} is unarmed"
            }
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
