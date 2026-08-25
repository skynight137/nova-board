package com.novaboard.ime.editing

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeletionControllerTest {
    /**
     * Models the two host behaviors that matter for deletion: editors whose surrounding-text
     * deletes actually shrink the extracted buffer, and editors that ignore those deletes (or hide
     * key-event-inserted text such as shell history recall behind an unchanging extraction).
     */
    private class FakeEditor(
        initialTextBefore: String?,
        private val honorsSurroundingDeletes: Boolean = true,
    ) : DeletingEditor {
        var textBefore: String? = initialTextBefore
            private set

        val surroundingDeletes = mutableListOf<Pair<Int, Int>>()

        override fun textBeforeCursor(maxChars: Int): String? = textBefore

        override fun deleteSurroundingText(beforeChars: Int, afterChars: Int): Boolean {
            surroundingDeletes.add(beforeChars to afterChars)
            if (honorsSurroundingDeletes) {
                val current = textBefore.orEmpty()
                textBefore = current.dropLast(beforeChars.coerceAtMost(current.length))
            }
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
        val editor = FakeEditor(initialTextBefore = null)
        val keys = KeyEventRecorder()
        val controller = DeletionController(editor, typeNull = true, ownsText = false, sendKeyDeletes = keys::send)

        val result = controller.backspace()

        assertEquals(BackspaceResult.KeyDeleted, result)
        assertEquals(listOf(KeyEvent.KEYCODE_DEL), keys.codes)
        assertTrue(editor.surroundingDeletes.isEmpty())
    }

    @Test
    fun composingBackspaceDeletesOneCodePointThroughTheConnection() {
        val editor = FakeEditor(initialTextBefore = "abc")
        val keys = KeyEventRecorder()
        val controller = DeletionController(editor, typeNull = false, ownsText = true, sendKeyDeletes = keys::send)

        val result = controller.backspace()

        assertEquals(BackspaceResult.Deleted(1), result)
        assertEquals(listOf(1 to 0), editor.surroundingDeletes)
        assertEquals("ab", editor.textBefore)
        assertTrue(keys.codes.isEmpty())
    }

    @Test
    fun composingBackspaceRemovesWholeSupplementaryCharacterThroughTheConnection() {
        val editor = FakeEditor(initialTextBefore = "a😀")
        val keys = KeyEventRecorder()
        val controller = DeletionController(editor, typeNull = false, ownsText = true, sendKeyDeletes = keys::send)

        val result = controller.backspace()

        assertEquals(BackspaceResult.Deleted(2), result)
        assertEquals(listOf(2 to 0), editor.surroundingDeletes)
        assertEquals("a", editor.textBefore)
    }

    @Test
    fun composingBackspaceFallsBackToKeyEventWhenHostHidesBufferFromExtraction() {
        val editor = FakeEditor(initialTextBefore = "", honorsSurroundingDeletes = false)
        val keys = KeyEventRecorder()
        val controller = DeletionController(editor, typeNull = false, ownsText = true, sendKeyDeletes = keys::send)

        val result = controller.backspace()

        assertEquals(BackspaceResult.KeyDeleted, result)
        assertEquals(listOf(KeyEvent.KEYCODE_DEL), keys.codes)
        assertTrue(editor.surroundingDeletes.isEmpty())
    }

    @Test
    fun composingBackspaceFallsBackToKeyEventWhenHostIgnoresSurroundingDelete() {
        val editor = FakeEditor(initialTextBefore = "abc", honorsSurroundingDeletes = false)
        val keys = KeyEventRecorder()
        val controller = DeletionController(editor, typeNull = false, ownsText = true, sendKeyDeletes = keys::send)

        val result = controller.backspace()

        assertEquals(BackspaceResult.KeyDeleted, result)
        assertEquals(listOf(1 to 0), editor.surroundingDeletes)
        assertEquals(listOf(KeyEvent.KEYCODE_DEL), keys.codes)
        assertEquals("abc", editor.textBefore)
    }

    @Test
    fun committedBackspaceSendsKeyEventWithoutProbingTheConnection() {
        // Text the IME does not own (pasted, pre-filled, typed by another keyboard): the only
        // channel hosts honor is a DEL key event, so we must not gamble on deleteSurroundingText.
        val editor = FakeEditor(initialTextBefore = "abc")
        val keys = KeyEventRecorder()
        val controller = DeletionController(editor, typeNull = false, ownsText = false, sendKeyDeletes = keys::send)

        val result = controller.backspace()

        assertEquals(BackspaceResult.KeyDeleted, result)
        assertEquals(listOf(KeyEvent.KEYCODE_DEL), keys.codes)
        assertTrue(editor.surroundingDeletes.isEmpty())
        assertEquals("abc", editor.textBefore)
    }

    @Test
    fun normalQuickDeleteRemovesPreviousWordThroughTheConnection() {
        val editor = FakeEditor(initialTextBefore = "hello world ")
        val keys = KeyEventRecorder()
        val controller = DeletionController(editor, typeNull = false, ownsText = true, sendKeyDeletes = keys::send)

        val result = controller.quickDelete()

        assertEquals(QuickDeleteResult.Deleted(6), result)
        assertEquals(listOf(6 to 0), editor.surroundingDeletes)
        assertEquals("hello ", editor.textBefore)
        assertTrue(keys.codes.isEmpty())
    }

    @Test
    fun composingQuickDeleteFallsBackToKeyBurstWhenHostIgnoresSurroundingDelete() {
        val editor =
            FakeEditor(initialTextBefore = "hello world ", honorsSurroundingDeletes = false)
        val keys = KeyEventRecorder()
        val controller = DeletionController(editor, typeNull = false, ownsText = true, sendKeyDeletes = keys::send)

        val result = controller.quickDelete()

        assertEquals(QuickDeleteResult.KeyBurst(KEY_EVENT_QUICK_DELETE_BURST), result)
        assertEquals(KEY_EVENT_QUICK_DELETE_BURST, keys.codes.size)
        assertEquals(listOf(6 to 0), editor.surroundingDeletes)
    }

    @Test
    fun committedQuickDeleteDeletesThroughConnectionWhenHostHonorsSurroundingDeletes() {
        // A normal editable honors surrounding-text deletes even for text the IME never owned,
        // so Quick Delete erases a whole word atomically through the connection instead of
        // streaming character-by-character key events.
        val editor = FakeEditor(initialTextBefore = "hello world ")
        val keys = KeyEventRecorder()
        val controller = DeletionController(editor, typeNull = false, ownsText = false, sendKeyDeletes = keys::send)

        val result = controller.quickDelete()

        assertEquals(QuickDeleteResult.Deleted(6), result)
        assertEquals(listOf(6 to 0), editor.surroundingDeletes)
        assertEquals("hello ", editor.textBefore)
        assertTrue(keys.codes.isEmpty())
    }

    @Test
    fun committedQuickDeleteFallsBackToKeyBurstWhenHostIgnoresSurroundingDelete() {
        val editor = FakeEditor(initialTextBefore = "hello world ", honorsSurroundingDeletes = false)
        val keys = KeyEventRecorder()
        val controller = DeletionController(editor, typeNull = false, ownsText = false, sendKeyDeletes = keys::send)

        val result = controller.quickDelete()

        assertEquals(QuickDeleteResult.KeyBurst(KEY_EVENT_QUICK_DELETE_BURST), result)
        assertEquals(KEY_EVENT_QUICK_DELETE_BURST, keys.codes.size)
        assertEquals(listOf(6 to 0), editor.surroundingDeletes)
    }

    @Test
    fun typeNullQuickDeleteWithUnobservableTextSendsBoundedBurst() {
        val editor = FakeEditor(initialTextBefore = null)
        val keys = KeyEventRecorder()
        val controller = DeletionController(editor, typeNull = true, ownsText = false, sendKeyDeletes = keys::send)

        val result = controller.quickDelete()

        assertEquals(QuickDeleteResult.KeyBurst(KEY_EVENT_QUICK_DELETE_BURST), result)
        assertEquals(KEY_EVENT_QUICK_DELETE_BURST, keys.codes.size)
        assertTrue(editor.surroundingDeletes.isEmpty())
    }

    @Test
    fun typeNullQuickDeleteUsesWordCountWhenTextIsObservable() {
        val editor = FakeEditor(initialTextBefore = "rm -rf /tmp")
        val keys = KeyEventRecorder()
        val controller = DeletionController(editor, typeNull = true, ownsText = false, sendKeyDeletes = keys::send)

        val result = controller.quickDelete()

        assertEquals(QuickDeleteResult.KeyBurst(4), result)
        assertEquals(4, keys.codes.size)
    }

    @Test
    fun typeNullQuickDeleteOnEmptyObservableTextSendsNoEvents() {
        val editor = FakeEditor(initialTextBefore = "")
        val keys = KeyEventRecorder()
        val controller = DeletionController(editor, typeNull = true, ownsText = false, sendKeyDeletes = keys::send)

        val result = controller.quickDelete()

        assertEquals(QuickDeleteResult.KeyBurst(0), result)
        assertTrue(keys.codes.isEmpty())
    }
}
