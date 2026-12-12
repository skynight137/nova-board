package com.novaboard.ime.hotkeys

import android.content.ClipData
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.DragEvent
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.InputConnection
import android.widget.LinearLayout
import android.widget.TextView
import com.novaboard.ime.AppConfig
import com.novaboard.ime.R

/**
 * A hotkey row action dispatched to whatever surface owns the row. The main keyboard sends these
 * through the input connection; panel search keyboards apply them to the local search field.
 *
 * [controlChar] is set for the one-tap control-character keys (^C/^Z/^A/^X/^V): they always send a
 * raw Ctrl chord, unconditionally, with no modifier arming required.
 */
enum class HotkeyAction(val controlChar: Char? = null) {
    ESC,
    TAB,
    DEL,
    HOME,
    END,
    INSERT,
    // Must stay declared F1..F12 consecutively: dispatch maps them by enum range onto the
    // equally-consecutive KEYCODE_F1..KEYCODE_F12 codes.
    F1,
    F2,
    F3,
    F4,
    F5,
    F6,
    F7,
    F8,
    F9,
    F10,
    F11,
    F12,
    PGUP,
    PGDN,
    CTRL_C('c'),
    CTRL_Z('z'),
    CTRL_A('a'),
    CTRL_X('x'),
    CTRL_V('v'),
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
/**
 * Hotkey actions whose effect makes sense to REPEAT while the key is held, matching what a hardware
 * keyboard does for them: DEL eats the next character per event, PGUP/PGDN page, TAB indents again.
 * Everything else (ESC, F5, HOME, END, the ^X chords) is a one-shot command whose repeat is at best
 * useless (HOME again = HOME) and at worst dangerous (held ^C spam, held F5 reload storm), so
 * holding it behaves exactly like tapping it.
 */
private val REPEATABLE_HOTKEYS: Set<HotkeyAction> =
    setOf(HotkeyAction.DEL, HotkeyAction.TAB, HotkeyAction.PGUP, HotkeyAction.PGDN)

class HotkeyController(
    private val getInputConnection: () -> InputConnection?,
    private val sendKeyViaIme: (Int) -> Unit,
    private val sendKeyWithMetaViaIme: (keyCode: Int, metaState: Int) -> Unit,
    private val resolveKeyCode: (Char) -> Int = {
        KeyEvent.keyCodeFromString("KEYCODE_${it.uppercaseChar()}")
    },
    private val isTerminalEditor: () -> Boolean = { false },
    /**
     * Commits the current clipboard text into the editor, returning false when the clipboard
     * holds no text. Wired by the service; panel keyboards leave the default (their Ctrl+V keeps
     * the plain chord/context-menu behavior against the local field).
     */
    private val pasteClipboardText: () -> Boolean = { false },
    /** True when the current clip carries a content-URI (file/image) flavor next to its text. */
    private val primaryClipHasUriFlavor: () -> Boolean = { false },
) {

    private var ctrlArmed = false
    private var altArmed = false
    private var shiftArmed = false
    private var recording = false

    // Hold-repeat for the repeatable hotkeys (see REPEATABLE_HOTKEYS). The cursor-chevron row
    // already repeats via NovaBoardService's touch listener; the hotkey buttons were plain
    // click-listeners, so holding [DEL] fired once — terminal users (the ^C/^Z audience) kept
    // asking why the delete key does not scrub like the backspace key.
    private val repeatHandler = Handler(Looper.getMainLooper())
    private var repeatRunnable: Runnable? = null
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
        stopHoldRepeat()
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
            val action = hk.action
            when {
                hk == StandardHotkey.CTRL -> {
                    val ctrl =
                        toggleButton(context, "CTRL", { ctrlArmed }, { recording }) {
                            setCtrlArmed(!ctrlArmed)
                        }
                    ctrlView = ctrl
                    addDraggableKey(row, ctrl, hk, draggable)
                }
                hk == StandardHotkey.ALT -> {
                    val alt =
                        toggleButton(context, "ALT", { altArmed }, { recording }) {
                            setAltArmed(!altArmed)
                        }
                    altView = alt
                    addDraggableKey(row, alt, hk, draggable)
                }
                hk == StandardHotkey.SHIFT -> {
                    val shift =
                        toggleButton(context, "SHIFT", { shiftArmed }, { recording }) {
                            setShiftArmed(!shiftArmed)
                        }
                    shiftView = shift
                    addDraggableKey(row, shift, hk, draggable)
                }
                action != null ->
                    addDraggableKey(
                        row,
                        holdRepeatButton(
                            context,
                            hk.label,
                            action,
                            onAction,
                            dragToken = if (draggable) hk.token else null,
                        ),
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
        // Repeatable keys handle their own drag start from the touch listener (slide before the
        // hold timeout); installing the long-click here too would race hold-repeat. Non-repeatable
        // keys keep the classic long-press-drag.
        if (draggable && hk.action !in REPEATABLE_HOTKEYS) {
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
        val control = action.controlChar
        if (control != null) {
            // ^V in a terminal is the one control key whose literal meaning is not what the
            // user wants from a keyboard: a raw ^V is readline's verbatim-quote prefix, so the
            // "paste" key visibly just writes ^V. Ctrl+V must paste — commit the clipboard
            // text (the channel every terminal honors, same as typing) and fall back to the
            // raw chord only when the clipboard holds no text.
            if (control == 'v' && isTerminalEditor() && pasteClipboardText()) {
                return
            }
            // The same text-commit rule as the armed Ctrl+V path, for a rich clip in a
            // normal editor: a chord here would let the editor read the full ClipData
            // itself, and editors like WhatsApp chase a copied range's file flavor and
            // fail ("Something wrong with this file") instead of pasting its text. Pure
            // text clips keep the chord, so editors keep their native paste behavior.
            if (control == 'v' && !isTerminalEditor() && primaryClipHasUriFlavor() && pasteClipboardText()) {
                return
            }
            // One-tap control key (^C/^Z/^A/^X/^V). Sends a raw Ctrl chord unconditionally — this
            // is what makes them work in every terminal: no reliance on type-null auto-detection
            // and no modifier arming. Goes through the IME-flagged channel because terminal
            // emulators (Termux) ignore unflagged IME-sent keys.
            sendControlChord(control)
            return
        }
        when (action) {
            HotkeyAction.ESC -> sendKeyWithMeta(KeyEvent.KEYCODE_ESCAPE)
            HotkeyAction.TAB -> sendTab()
            HotkeyAction.DEL -> sendKeyWithMeta(KeyEvent.KEYCODE_FORWARD_DEL)
            HotkeyAction.HOME -> sendNavKey(KeyEvent.KEYCODE_MOVE_HOME)
            HotkeyAction.END -> sendNavKey(KeyEvent.KEYCODE_MOVE_END)
            HotkeyAction.INSERT -> sendKeyWithMeta(KeyEvent.KEYCODE_INSERT)
            // F1..F12: both this enum's F-range and Android's KEYCODE_F1..F12 are declared
            // consecutively (131..142), so the whole row is one offset from F5's old literal.
            // Function keys honor armed CTRL/ALT like ESC/DEL — no shift semantics.
            in HotkeyAction.F1..HotkeyAction.F12 ->
                sendKeyWithMeta(KeyEvent.KEYCODE_F1 + (action.ordinal - HotkeyAction.F1.ordinal))
            HotkeyAction.PGUP -> sendNavKey(KeyEvent.KEYCODE_PAGE_UP)
            HotkeyAction.PGDN -> sendNavKey(KeyEvent.KEYCODE_PAGE_DOWN)
            else -> Unit
        }
    }

    /**
     * Sends [char] as a Ctrl chord without consulting editor capabilities — the caller has asked
     * for a literal control character (^C is SIGINT, ^Z suspends, ^A is line-start, ^X/^V are the
     * shell's readline cut/paste) rather than the clipboard action a Ctrl+letter normally means.
     */
    fun sendControlChord(char: Char) {
        val keyCode = resolveKeyCode(char)
        if (keyCode == KeyEvent.KEYCODE_UNKNOWN) return
        sendKeyWithMetaViaIme(keyCode, KeyEvent.META_CTRL_ON)
    }

    /**
     * Sends a plain character through as a key event with any armed modifiers applied, then clears
     * them.
     */
    fun sendCharWithModifiers(char: Char) {
        val normalized = char.lowercaseChar()
        val ic = getInputConnection()
        if (ctrlArmed && ic != null && isTerminalEditor()) {
            // Terminals skip the context-menu shortcuts below so Ctrl+C/A/X stay real control
            // characters (^C interrupts, ^A is beginning-of-line, etc.). Ctrl+V is the
            // exception: a literal ^V is readline's verbatim-quote, not paste, so commit the
            // clipboard text instead — typing is the channel every terminal honors. When the
            // clipboard holds no text, fall through to the ^V chord as before.
            if (normalized == 'v' && pasteClipboardText()) {
                consumeModifiers()
                return
            }
        } else if (ctrlArmed && ic != null) {
            // Context-menu actions (cut/copy/select-all/paste) are Ctrl-only; an armed SHIFT is
            // intentionally not forwarded to performContextMenuAction and simply stays armed
            // (SHIFT is sticky) for the next key. Auto-detected terminal editors skip these
            // shortcuts so Ctrl+C/A/X stay real control characters instead of being swallowed
            // as clipboard actions. A web terminal that hides its nature is covered by the
            // one-tap ^C/^A/^X keys instead.
            val handled =
                when (normalized) {
                    'a' -> ic.performContextMenuAction(android.R.id.selectAll)
                    'c' -> ic.performContextMenuAction(android.R.id.copy)
                    'x' -> ic.performContextMenuAction(android.R.id.cut)
                    'v' -> pasteIntoEditor(ic)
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
     * Paste for Ctrl+V in a normal editor. When the current clip carries a file/image flavor
     * alongside its text — a copied spreadsheet range is the reported case — some editors read
     * the whole clip themselves on ACTION_PASTE, chase the file flavor, and fail with a
     * wrong-file error (WhatsApp: "Something wrong with this file"). Committing the clip's text
     * flavor directly pastes the text, the same result as tapping the item in the clipboard
     * panel. Pure-text clips and image-only clips keep the editor-driven ACTION_PASTE path, so
     * rich paste and media paste keep working where editors support them.
     */
    private fun pasteIntoEditor(ic: InputConnection): Boolean {
        if (primaryClipHasUriFlavor() && pasteClipboardText()) return true
        return ic.performContextMenuAction(android.R.id.paste)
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

    /**
     * A standard hotkey button. Non-repeatable actions keep the plain click behavior. Repeatable
     * ones (see [REPEATABLE_HOTKEYS]) fire on ACTION_DOWN like the keyboard's own keys, then repeat
     * at the cursor-repeat cadence while held: holding [DEL] in Termux scrubbs forward just like
     * holding backspace scrubs backward.
     *
     * Both gestures coexist with drag-reorder via launcher-style disambiguation: slide off the key
     * BEFORE the hold fires = start reorder drag (same as before); sit still through the hold
     * timeout = repeat takes over. The touch listener consumes the gesture, so no synthesized click
     * double-fires.
     */
    // The action fires on ACTION_DOWN for key feel and the touch listener consumes
    // the gesture; the click listener below is the accessibility performClick path.
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun holdRepeatButton(
        context: Context,
        label: String,
        action: HotkeyAction,
        onAction: (HotkeyAction) -> Unit,
        dragToken: String?,
    ): TextView {
        if (action !in REPEATABLE_HOTKEYS) {
            return hotkeyButton(context, label) { onAction(action) }
        }
        return TextView(context)
            .apply { text = label }
            .also { view ->
                view.setOnClickListener { onAction(action) }
                val touchSlop = android.view.ViewConfiguration.get(context).scaledTouchSlop
                var downX = 0f
                var downY = 0f
                var pending: Runnable? = null
                var repeating = false
                var dragging = false
                view.setOnTouchListener { touched, event ->
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            touched.isPressed = true
                            touched.performHapticFeedback(
                                android.view.HapticFeedbackConstants.KEYBOARD_TAP,
                                android.view.HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING,
                            )
                            downX = event.x
                            downY = event.y
                            dragging = false
                            repeating = false
                            onAction(action)
                            // A hold during LOCK recording must not spam N identical steps.
                            if (!recording) {
                                val start = Runnable {
                                    pending = null
                                    repeating = true
                                    stopHoldRepeat()
                                    val tick =
                                        object : Runnable {
                                            override fun run() {
                                                onAction(action)
                                                repeatHandler.postDelayed(
                                                    this,
                                                    AppConfig.CURSOR_REPEAT_INTERVAL_MS,
                                                )
                                            }
                                        }
                                    repeatRunnable = tick
                                    tick.run()
                                }
                                pending = start
                                repeatHandler.postDelayed(
                                    start,
                                    AppConfig.CURSOR_REPEAT_INITIAL_DELAY_MS,
                                )
                            }
                            true
                        }
                        MotionEvent.ACTION_MOVE -> {
                            if (
                                !repeating &&
                                    !dragging &&
                                    dragToken != null &&
                                    kotlin.math.hypot(
                                        (event.x - downX).toDouble(),
                                        (event.y - downY).toDouble(),
                                    ) > touchSlop
                            ) {
                                dragging = true
                                pending?.let(repeatHandler::removeCallbacks)
                                pending = null
                                touched.isPressed = false
                                touched.startDragAndDrop(
                                    ClipData.newPlainText("hotkey", dragToken),
                                    View.DragShadowBuilder(touched),
                                    touched,
                                    0,
                                )
                            }
                            true
                        }
                        MotionEvent.ACTION_UP,
                        MotionEvent.ACTION_CANCEL -> {
                            touched.isPressed = false
                            pending?.let(repeatHandler::removeCallbacks)
                            pending = null
                            stopHoldRepeat()
                            repeating = false
                            true
                        }
                        else -> true
                    }
                }
            }
            .also { applyHotkeyStyle(it) }
    }

    /** Cancels any in-flight hold-repeat. Safe to call from onDestroy/session resets. */
    fun stopHoldRepeat() {
        repeatRunnable?.let(repeatHandler::removeCallbacks)
        repeatRunnable = null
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
                locked -> view.context.getString(R.string.cd_hotkey_locked, view.text)
                armed -> view.context.getString(R.string.cd_hotkey_armed, view.text)
                else -> view.context.getString(R.string.cd_hotkey_unarmed, view.text)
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
