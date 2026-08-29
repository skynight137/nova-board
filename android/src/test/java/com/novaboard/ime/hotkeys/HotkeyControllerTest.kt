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
    ) =
        HotkeyController(
            getInputConnection = { editor.connection },
            sendKeyViaIme = { sentKeys.add(it to 0) },
            sendKeyWithMetaViaIme = { keyCode, metaState -> sentKeys.add(keyCode to metaState) },
            resolveKeyCode = resolve,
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
}
