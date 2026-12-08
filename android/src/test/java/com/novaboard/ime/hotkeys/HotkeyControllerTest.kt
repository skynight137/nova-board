package com.novaboard.ime.hotkeys

import android.view.KeyEvent
import android.view.inputmethod.InputConnection
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private fun defaultReturn(type: Class<*>): Any? =
    when (type) {
        Boolean::class.javaPrimitiveType -> false
        Int::class.javaPrimitiveType -> 0
        Long::class.javaPrimitiveType -> 0L
        else -> null
    }

class HotkeyControllerTest {

    private class FakeEditor(val handledActions: Set<Int> = emptySet()) {
        val contextActions = mutableListOf<Int>()
        val committed = mutableListOf<String>()

        val connection: InputConnection =
            Proxy.newProxyInstance(
                InputConnection::class.java.classLoader,
                arrayOf(InputConnection::class.java),
            ) { _, method, args ->
                when (method.name) {
                    "performContextMenuAction" -> {
                        val id = args[0] as Int
                        contextActions.add(id)
                        id in handledActions
                    }
                    "commitText" -> {
                        committed.add(args[0].toString())
                        true
                    }
                    else -> defaultReturn(method.returnType)
                }
            } as InputConnection
    }

    private fun controller(
        editor: FakeEditor,
        sentKeys: MutableList<Pair<Int, Int>>,
        resolve: (Char) -> Int = { KeyEvent.KEYCODE_V },
        isTerminal: Boolean = false,
        pasteClipboardText: () -> Boolean = { false },
        primaryClipHasUriFlavor: () -> Boolean = { false },
    ) =
        HotkeyController(
            getInputConnection = { editor.connection },
            sendKeyViaIme = { sentKeys.add(it to 0) },
            sendKeyWithMetaViaIme = { keyCode, metaState -> sentKeys.add(keyCode to metaState) },
            resolveKeyCode = resolve,
            isTerminalEditor = { isTerminal },
            pasteClipboardText = pasteClipboardText,
            primaryClipHasUriFlavor = primaryClipHasUriFlavor,
        )

    @Test
    fun ctrlChordDispatchesThroughFlaggedImeChannel() {
        // Termux ignores unflagged IME-sent keys, so chords must use the IME-flagged channel;
        // the terminal then receives a real ^V control character.
        val editor = FakeEditor()
        val sent = mutableListOf<Pair<Int, Int>>()
        val controller = controller(editor, sent)
        controller.setCtrlArmed(true)

        controller.sendCharWithModifiers('v')

        assertEquals(listOf(android.R.id.paste), editor.contextActions)
        assertEquals(listOf(KeyEvent.KEYCODE_V to KeyEvent.META_CTRL_ON), sent)
        assertTrue(editor.committed.isEmpty())
        assertFalse(controller.isCtrlArmed())
    }

    @Test
    fun ctrlChordUsesEditorContextMenuWhenHandled() {
        // Browsers/editors handle paste through performContextMenuAction; no key event follows.
        val editor = FakeEditor(handledActions = setOf(android.R.id.paste))
        val sent = mutableListOf<Pair<Int, Int>>()
        val controller = controller(editor, sent)
        controller.setCtrlArmed(true)

        controller.sendCharWithModifiers('v')

        assertEquals(listOf(android.R.id.paste), editor.contextActions)
        assertTrue(sent.isEmpty())
        assertTrue(editor.committed.isEmpty())
        assertFalse(controller.isCtrlArmed())
    }

    @Test
    fun terminalSkipsClipboardShortcutAndSendsControlCharacter() {
        // Terminals (auto-detected type-null editors) must receive real control characters:
        // Ctrl+C is the interrupt (^C), not a copy shortcut, so no context-menu action may be
        // attempted even when the editor would otherwise claim to handle copy.
        val editor = FakeEditor(handledActions = setOf(android.R.id.copy))
        val sent = mutableListOf<Pair<Int, Int>>()
        val controller =
            controller(
                editor,
                sent,
                resolve = { KeyEvent.KEYCODE_C },
                isTerminal = true,
            )
        controller.setCtrlArmed(true)

        controller.sendCharWithModifiers('c')

        assertTrue(editor.contextActions.isEmpty())
        assertEquals(listOf(KeyEvent.KEYCODE_C to KeyEvent.META_CTRL_ON), sent)
        assertFalse(controller.isCtrlArmed())
    }

    @Test
    fun oneTapControlKeySendsRawChordEvenWhenEditorHandlesCopy() {
        // The whole point of the ^C button: one tap, no CTRL arming, and a real control character
        // even in an editor that would happily claim Ctrl+C as "copy" (a browser, a web terminal
        // that reports a normal input type). If this ever routes through performContextMenuAction,
        // ^C stops interrupting.
        val editor = FakeEditor(handledActions = setOf(android.R.id.copy))
        val sent = mutableListOf<Pair<Int, Int>>()
        val controller =
            controller(editor, sent, resolve = { KeyEvent.KEYCODE_C }, isTerminal = false)

        controller.dispatch(HotkeyAction.CTRL_C)

        assertTrue(editor.contextActions.isEmpty())
        assertEquals(listOf(KeyEvent.KEYCODE_C to KeyEvent.META_CTRL_ON), sent)
    }

    @Test
    fun terminalCtrlVPastesClipboardTextInsteadOfVerbatimChord() {
        // In a terminal a raw ^V is readline's verbatim-quote prefix, not paste: the user sees
        // "^V" written and nothing pasted. Ctrl+V must commit the clipboard text instead.
        val editor = FakeEditor()
        val sent = mutableListOf<Pair<Int, Int>>()
        var pastes = 0
        val controller =
            controller(
                editor,
                sent,
                isTerminal = true,
                pasteClipboardText = {
                    pastes++
                    true
                },
            )
        controller.setCtrlArmed(true)

        controller.sendCharWithModifiers('v')

        assertEquals(1, pastes)
        assertTrue(sent.isEmpty())
        assertTrue(editor.contextActions.isEmpty())
        assertFalse(controller.isCtrlArmed())
    }

    @Test
    fun terminalCtrlVFallsBackToChordWhenClipboardHasNoText() {
        val editor = FakeEditor()
        val sent = mutableListOf<Pair<Int, Int>>()
        val controller =
            controller(editor, sent, isTerminal = true, pasteClipboardText = { false })
        controller.setCtrlArmed(true)

        controller.sendCharWithModifiers('v')

        assertEquals(listOf(KeyEvent.KEYCODE_V to KeyEvent.META_CTRL_ON), sent)
        assertFalse(controller.isCtrlArmed())
    }

    @Test
    fun oneTapCtrlVInTerminalPastesClipboardText() {
        val editor = FakeEditor()
        val sent = mutableListOf<Pair<Int, Int>>()
        var pastes = 0
        val controller =
            controller(
                editor,
                sent,
                isTerminal = true,
                pasteClipboardText = {
                    pastes++
                    true
                },
            )

        controller.dispatch(HotkeyAction.CTRL_V)

        assertEquals(1, pastes)
        assertTrue(sent.isEmpty())
    }

    @Test
    fun oneTapCtrlVOutsideTerminalKeepsRawChord() {
        // Outside terminals the ^V key stays a literal control key: GUI editors already treat
        // the Ctrl+V key event as their paste shortcut.
        val editor = FakeEditor()
        val sent = mutableListOf<Pair<Int, Int>>()
        var pastes = 0
        val controller =
            controller(
                editor,
                sent,
                isTerminal = false,
                pasteClipboardText = {
                    pastes++
                    true
                },
            )

        controller.dispatch(HotkeyAction.CTRL_V)

        assertEquals(0, pastes)
        assertEquals(listOf(KeyEvent.KEYCODE_V to KeyEvent.META_CTRL_ON), sent)
    }

    @Test
    fun oneTapCtrlVOutsideTerminalWithRichClipCommitsText() {
        // Same rule as the armed path: a one-tap ^V on a rich clip must not hand the full
        // ClipData to the editor as a chord — WhatsApp answers a copied Sheets range with
        // "Something wrong with this file" instead of pasting its text.
        val editor = FakeEditor()
        val sent = mutableListOf<Pair<Int, Int>>()
        var pastes = 0
        val controller =
            controller(
                editor,
                sent,
                isTerminal = false,
                pasteClipboardText = {
                    pastes++
                    true
                },
                primaryClipHasUriFlavor = { true },
            )

        controller.dispatch(HotkeyAction.CTRL_V)

        assertEquals(1, pastes)
        assertTrue(sent.isEmpty())
    }

    @Test
    fun oneTapCtrlVOutsideTerminalWithRichClipButNoTextKeepsChord() {
        // A rich clip with no usable text flavor (e.g. an image) keeps the chord, so the
        // editor can still do its own media paste.
        val editor = FakeEditor()
        val sent = mutableListOf<Pair<Int, Int>>()
        var pastes = 0
        val controller =
            controller(
                editor,
                sent,
                isTerminal = false,
                pasteClipboardText = {
                    pastes++
                    false
                },
                primaryClipHasUriFlavor = { true },
            )

        controller.dispatch(HotkeyAction.CTRL_V)

        assertEquals(1, pastes)
        assertEquals(listOf(KeyEvent.KEYCODE_V to KeyEvent.META_CTRL_ON), sent)
    }

    @Test
    fun richClipCtrlVCommitsTextInsteadOfEditorPaste() {
        // A clip with a file/URI flavor next to its text (e.g. a copied spreadsheet range)
        // makes some editors chase the file on ACTION_PASTE and fail with a wrong-file error.
        // Ctrl+V must commit the text flavor directly, like the clipboard panel does.
        val editor = FakeEditor(handledActions = setOf(android.R.id.paste))
        val sent = mutableListOf<Pair<Int, Int>>()
        var pastes = 0
        val controller =
            controller(
                editor,
                sent,
                pasteClipboardText = {
                    pastes++
                    true
                },
                primaryClipHasUriFlavor = { true },
            )
        controller.setCtrlArmed(true)

        controller.sendCharWithModifiers('v')

        assertEquals(1, pastes)
        assertTrue(editor.contextActions.isEmpty())
        assertTrue(sent.isEmpty())
        assertFalse(controller.isCtrlArmed())
    }

    @Test
    fun plainTextClipCtrlVKeepsEditorPasteAction() {
        val editor = FakeEditor(handledActions = setOf(android.R.id.paste))
        val sent = mutableListOf<Pair<Int, Int>>()
        var pastes = 0
        val controller =
            controller(
                editor,
                sent,
                pasteClipboardText = {
                    pastes++
                    true
                },
                primaryClipHasUriFlavor = { false },
            )
        controller.setCtrlArmed(true)

        controller.sendCharWithModifiers('v')

        assertEquals(0, pastes)
        assertEquals(listOf(android.R.id.paste), editor.contextActions)
        assertTrue(sent.isEmpty())
    }

    @Test
    fun oneTapControlKeyDoesNotDisturbArmedModifiers() {
        // Tapping ^C is self-contained: it must not silently consume an armed CTRL the user set up
        // for a different chord.
        val editor = FakeEditor()
        val sent = mutableListOf<Pair<Int, Int>>()
        val controller = controller(editor, sent, resolve = { KeyEvent.KEYCODE_C })
        controller.setCtrlArmed(true)

        controller.dispatch(HotkeyAction.CTRL_C)

        assertEquals(listOf(KeyEvent.KEYCODE_C to KeyEvent.META_CTRL_ON), sent)
        assertTrue(controller.isCtrlArmed())
    }

    @Test
    fun unmappableControlKeySendsNothing() {
        // A device whose key-character map has no letter must not emit a bogus KEYCODE_UNKNOWN
        // chord.
        val editor = FakeEditor()
        val sent = mutableListOf<Pair<Int, Int>>()
        val controller = controller(editor, sent, resolve = { KeyEvent.KEYCODE_UNKNOWN })

        controller.dispatch(HotkeyAction.CTRL_Z)

        assertTrue(sent.isEmpty())
        assertTrue(editor.committed.isEmpty())
    }

    @Test
    fun altChordCarriesAltMeta() {
        val editor = FakeEditor()
        val sent = mutableListOf<Pair<Int, Int>>()
        val controller = controller(editor, sent)
        controller.setAltArmed(true)

        controller.sendCharWithModifiers('v')

        assertEquals(listOf(KeyEvent.KEYCODE_V to KeyEvent.META_ALT_ON), sent)
        assertFalse(controller.isAltArmed())
    }

    @Test
    fun ctrlAndAltCombineIntoOneChord() {
        val editor = FakeEditor()
        val sent = mutableListOf<Pair<Int, Int>>()
        val controller = controller(editor, sent)
        controller.setCtrlArmed(true)
        controller.setAltArmed(true)

        controller.sendCharWithModifiers('v')

        assertEquals(
            listOf(KeyEvent.KEYCODE_V to (KeyEvent.META_CTRL_ON or KeyEvent.META_ALT_ON)),
            sent,
        )
        assertFalse(controller.isCtrlArmed())
        assertFalse(controller.isAltArmed())
    }

    @Test
    fun unmappableChordCharacterFallsBackToCommit() {
        val editor = FakeEditor()
        val sent = mutableListOf<Pair<Int, Int>>()
        val controller = controller(editor, sent, resolve = { KeyEvent.KEYCODE_UNKNOWN })
        controller.setCtrlArmed(true)

        controller.sendCharWithModifiers('z')

        assertTrue(sent.isEmpty())
        assertEquals(listOf("z"), editor.committed)
        assertFalse(controller.isCtrlArmed())
    }

    @Test
    fun shiftArmedHomeSendsShiftMetaForSelection() {
        val editor = FakeEditor()
        val sent = mutableListOf<Pair<Int, Int>>()
        val controller = controller(editor, sent)
        controller.setShiftArmed(true)

        controller.dispatch(HotkeyAction.HOME)

        assertEquals(listOf(KeyEvent.KEYCODE_MOVE_HOME to KeyEvent.META_SHIFT_ON), sent)
        assertTrue(controller.isShiftArmed())
    }

    @Test
    fun shiftStaysArmedAcrossNavigationKeysSoSelectionExtends() {
        val editor = FakeEditor()
        val sent = mutableListOf<Pair<Int, Int>>()
        val controller = controller(editor, sent)
        controller.setShiftArmed(true)

        controller.dispatch(HotkeyAction.HOME)
        controller.dispatch(HotkeyAction.END)
        controller.dispatch(HotkeyAction.PGUP)
        controller.dispatch(HotkeyAction.PGDN)

        assertEquals(
            listOf(
                KeyEvent.KEYCODE_MOVE_HOME to KeyEvent.META_SHIFT_ON,
                KeyEvent.KEYCODE_MOVE_END to KeyEvent.META_SHIFT_ON,
                KeyEvent.KEYCODE_PAGE_UP to KeyEvent.META_SHIFT_ON,
                KeyEvent.KEYCODE_PAGE_DOWN to KeyEvent.META_SHIFT_ON,
            ),
            sent,
        )
        assertTrue(controller.isShiftArmed())
    }

    @Test
    fun navigationKeysSendNoMetaWhenShiftIsNotArmed() {
        val editor = FakeEditor()
        val sent = mutableListOf<Pair<Int, Int>>()
        val controller = controller(editor, sent)

        controller.dispatch(HotkeyAction.END)

        assertEquals(listOf(KeyEvent.KEYCODE_MOVE_END to 0), sent)
    }

    @Test
    fun functionRowMapsToSequentialKeyCodes() {
        // The F1..F12 enum entries must land on KeyEvent.KEYCODE_F1..KEYCODE_F12 in order — the
        // dispatch computes the code by ordinal offset from KEYCODE_F1, so one wrong declaration
        // order silently shifts the whole row.
        val editor = FakeEditor()
        val sent = mutableListOf<Pair<Int, Int>>()
        val controller = controller(editor, sent)

        controller.dispatch(HotkeyAction.F1)
        controller.dispatch(HotkeyAction.F12)
        controller.dispatch(HotkeyAction.INSERT)

        assertEquals(
            listOf(
                KeyEvent.KEYCODE_F1 to 0,
                KeyEvent.KEYCODE_F12 to 0,
                KeyEvent.KEYCODE_INSERT to 0,
            ),
            sent,
        )
    }

    @Test
    fun armedCtrlAppliesToFunctionKeys() {
        // Ctrl+F5 must reach the editor as a real chord (browsers: hard reload).
        val editor = FakeEditor()
        val sent = mutableListOf<Pair<Int, Int>>()
        val controller = controller(editor, sent)
        controller.setCtrlArmed(true)

        controller.dispatch(HotkeyAction.F5)

        assertEquals(listOf(KeyEvent.KEYCODE_F5 to KeyEvent.META_CTRL_ON), sent)
        assertFalse(controller.isCtrlArmed())
    }

    @Test
    fun nonNavigationHotkeysIgnoreArmedShift() {
        val editor = FakeEditor()
        val sent = mutableListOf<Pair<Int, Int>>()
        val controller = controller(editor, sent)
        controller.setShiftArmed(true)

        controller.dispatch(HotkeyAction.ESC)
        controller.dispatch(HotkeyAction.DEL)

        assertEquals(
            listOf(KeyEvent.KEYCODE_ESCAPE to 0, KeyEvent.KEYCODE_FORWARD_DEL to 0),
            sent,
        )
        assertTrue(controller.isShiftArmed())
    }

    @Test
    fun disarmClearsShift() {
        val editor = FakeEditor()
        val controller = controller(editor, mutableListOf())
        controller.setShiftArmed(true)

        controller.disarm()

        assertFalse(controller.isShiftArmed())
    }

    @Test
    fun ctrlArmedArrowSendsCtrlMetaAndConsumesModifier() {
        val editor = FakeEditor()
        val sent = mutableListOf<Pair<Int, Int>>()
        val controller = controller(editor, sent)
        controller.setCtrlArmed(true)

        controller.sendNavKey(KeyEvent.KEYCODE_DPAD_DOWN)

        assertEquals(listOf(KeyEvent.KEYCODE_DPAD_DOWN to KeyEvent.META_CTRL_ON), sent)
        assertFalse(controller.isCtrlArmed())
    }

    @Test
    fun altArmedArrowSendsAltMetaAndConsumesModifier() {
        val editor = FakeEditor()
        val sent = mutableListOf<Pair<Int, Int>>()
        val controller = controller(editor, sent)
        controller.setAltArmed(true)

        controller.sendNavKey(KeyEvent.KEYCODE_DPAD_RIGHT)

        assertEquals(listOf(KeyEvent.KEYCODE_DPAD_RIGHT to KeyEvent.META_ALT_ON), sent)
        assertFalse(controller.isAltArmed())
    }

    @Test
    fun combinedCtrlShiftChordSendsBothMetaAndOnlyConsumesCtrl() {
        val editor = FakeEditor()
        val sent = mutableListOf<Pair<Int, Int>>()
        val controller = controller(editor, sent)
        controller.setCtrlArmed(true)
        controller.setShiftArmed(true)

        controller.sendNavKey(KeyEvent.KEYCODE_DPAD_LEFT)

        assertEquals(
            listOf(KeyEvent.KEYCODE_DPAD_LEFT to (KeyEvent.META_CTRL_ON or KeyEvent.META_SHIFT_ON)),
            sent,
        )
        assertFalse(controller.isCtrlArmed())
        assertTrue(controller.isShiftArmed())
    }

    @Test
    fun ctrlHomeThenPlainArrowSendsHomeWithMetaThenBareArrow() {
        val editor = FakeEditor()
        val sent = mutableListOf<Pair<Int, Int>>()
        val controller = controller(editor, sent)
        controller.setCtrlArmed(true)

        controller.dispatch(HotkeyAction.HOME)
        controller.sendNavKey(KeyEvent.KEYCODE_DPAD_DOWN)

        assertEquals(
            listOf(
                KeyEvent.KEYCODE_MOVE_HOME to KeyEvent.META_CTRL_ON,
                KeyEvent.KEYCODE_DPAD_DOWN to 0,
            ),
            sent,
        )
    }

    @Test
    fun recordingCapturesKeysWithoutDispatchingUntilUnlock() {
        // In LOCK (recording) mode each key press is captured, not sent; nothing reaches the editor
        // until UNLOCK replays the combination.
        val editor = FakeEditor()
        val sent = mutableListOf<Pair<Int, Int>>()
        val controller = controller(editor, sent)
        controller.setCtrlArmed(true)
        controller.beginRecording()

        controller.recordStep { controller.sendNavKey(KeyEvent.KEYCODE_DPAD_DOWN) }

        assertTrue(sent.isEmpty())
        assertTrue(controller.isRecording())

        controller.endRecording()

        assertEquals(listOf(KeyEvent.KEYCODE_DPAD_DOWN to KeyEvent.META_CTRL_ON), sent)
        assertFalse(controller.isRecording())
    }

    @Test
    fun unlockReplaysRecordedComboWithOriginalModifiers() {
        // The requested flow: Ctrl+X (cut) then Ctrl+ArrowDown, both recorded and fired together on
        // UNLOCK, each step keeping the modifiers armed when it was recorded.
        val editor = FakeEditor(handledActions = setOf(android.R.id.cut))
        val sent = mutableListOf<Pair<Int, Int>>()
        val controller = controller(editor, sent)
        controller.setCtrlArmed(true)
        controller.beginRecording()

        controller.recordStep { controller.sendCharWithModifiers('x') }
        controller.recordStep { controller.sendNavKey(KeyEvent.KEYCODE_DPAD_DOWN) }

        controller.endRecording()

        assertEquals(listOf(android.R.id.cut), editor.contextActions)
        assertEquals(listOf(KeyEvent.KEYCODE_DPAD_DOWN to KeyEvent.META_CTRL_ON), sent)
        assertFalse(controller.isCtrlArmed())
        assertFalse(controller.isRecording())
    }

    @Test
    fun unlockReleasesModifiersAfterReplay() {
        val controller = controller(FakeEditor(), mutableListOf())
        controller.setCtrlArmed(true)
        controller.beginRecording()
        controller.recordStep { controller.sendNavKey(KeyEvent.KEYCODE_DPAD_DOWN) }

        controller.endRecording()

        assertFalse(controller.isCtrlArmed())
        assertFalse(controller.isRecording())
    }

    @Test
    fun shiftStaysArmedAfterChord() {
        // SHIFT is sticky by design: a Ctrl chord clears Ctrl/Alt but leaves SHIFT armed so a
        // selection keeps extending across following keys.
        val editor = FakeEditor()
        val controller = controller(editor, mutableListOf())
        controller.setShiftArmed(true)
        controller.setCtrlArmed(true)

        controller.sendCharWithModifiers('c')

        assertFalse(controller.isCtrlArmed())
        assertTrue(controller.isShiftArmed())
    }
}
