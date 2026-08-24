package com.novaboard.ime.editing

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeletionControllerTest {
    private class FakeEditor(
        private val textBefore: String?,
    ) : DeletingEditor {
        val surroundingDeletes = mutableListOf<Pair<Int, Int>>()

        override fun textBeforeCursor(maxChars: Int): String? = textBefore

        override fun deleteSurroundingText(beforeChars: Int, afterChars: Int): Boolean {
            surroundingDeletes.add(beforeChars to afterChars)
            return true
        }
    }

    private class KeyEventRecorder {
        val codes = mutableListOf<Int>()

        fun send(count: Int) {
            repeat(count) { codes.add(KeyEvent.KEYCODE_DEL) }
        }
    }

    @Test
    fun typeNullBackspaceSendsOneKeyDeleteAndLeavesConnectionUntouched() {
        val editor = FakeEditor(textBefore = null)
        val keys = KeyEventRecorder()
        val controller = DeletionController(editor, typeNull = true, sendKeyDeletes = keys::send)

        val result = controller.backspace()

        assertEquals(BackspaceResult.KeyDeleted, result)
        assertEquals(listOf(KeyEvent.KEYCODE_DEL), keys.codes)
        assertTrue(editor.surroundingDeletes.isEmpty())
    }

    @Test
    fun normalBackspaceDeletesOneCodePointThroughTheConnection() {
        val editor = FakeEditor(textBefore = "a")
        val keys = KeyEventRecorder()
        val controller = DeletionController(editor, typeNull = false, sendKeyDeletes = keys::send)

        val result = controller.backspace()

        assertEquals(BackspaceResult.Deleted(1), result)
        assertEquals(listOf(1 to 0), editor.surroundingDeletes)
        assertTrue(keys.codes.isEmpty())
    }

    @Test
    fun normalBackspaceOnEmptyBufferIsIdle() {
        val editor = FakeEditor(textBefore = "")
        val keys = KeyEventRecorder()
        val controller = DeletionController(editor, typeNull = false, sendKeyDeletes = keys::send)

        val result = controller.backspace()

        assertEquals(BackspaceResult.Idle, result)
        assertTrue(editor.surroundingDeletes.isEmpty())
        assertTrue(keys.codes.isEmpty())
    }

    @Test
    fun normalQuickDeleteRemovesPreviousWordThroughTheConnection() {
        val editor = FakeEditor(textBefore = "hello world ")
        val keys = KeyEventRecorder()
        val controller = DeletionController(editor, typeNull = false, sendKeyDeletes = keys::send)

        val result = controller.quickDelete()

        assertEquals(QuickDeleteResult.Deleted(6), result)
        assertEquals(listOf(6 to 0), editor.surroundingDeletes)
        assertTrue(keys.codes.isEmpty())
    }

    @Test
    fun typeNullQuickDeleteWithUnobservableTextSendsBoundedBurst() {
        val editor = FakeEditor(textBefore = null)
        val keys = KeyEventRecorder()
        val controller = DeletionController(editor, typeNull = true, sendKeyDeletes = keys::send)

        val result = controller.quickDelete()

        assertEquals(QuickDeleteResult.KeyBurst(KEY_EVENT_QUICK_DELETE_BURST), result)
        assertEquals(KEY_EVENT_QUICK_DELETE_BURST, keys.codes.size)
        assertTrue(editor.surroundingDeletes.isEmpty())
    }

    @Test
    fun typeNullQuickDeleteUsesWordCountWhenTextIsObservable() {
        val editor = FakeEditor(textBefore = "rm -rf /tmp")
        val keys = KeyEventRecorder()
        val controller = DeletionController(editor, typeNull = true, sendKeyDeletes = keys::send)

        val result = controller.quickDelete()

        assertEquals(QuickDeleteResult.KeyBurst(4), result)
        assertEquals(4, keys.codes.size)
    }

    @Test
    fun typeNullQuickDeleteOnEmptyObservableTextSendsNoEvents() {
        val editor = FakeEditor(textBefore = "")
        val keys = KeyEventRecorder()
        val controller = DeletionController(editor, typeNull = true, sendKeyDeletes = keys::send)

        val result = controller.quickDelete()

        assertEquals(QuickDeleteResult.KeyBurst(0), result)
        assertTrue(keys.codes.isEmpty())
    }
}
