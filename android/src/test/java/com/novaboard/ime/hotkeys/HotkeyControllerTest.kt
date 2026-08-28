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
}
