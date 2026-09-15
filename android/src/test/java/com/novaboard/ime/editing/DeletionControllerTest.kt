package com.novaboard.ime.editing

import org.junit.Assert.assertEquals
import org.junit.Test

private class FakeEditor(var text: String) : DeletingEditor {
    override fun textBeforeCursor(maxChars: Int): String? = text.takeLast(maxChars)

    override fun deleteSurroundingText(beforeChars: Int, afterChars: Int): Boolean {
        if (beforeChars > text.length) return false
        text =
            text.substring(0, text.length - beforeChars) + text.substring(text.length - afterChars)
        return true
    }
}

class DeletionControllerTest {
    @Test
    fun normalEditorDeletesOneWordPerQuickDeleteCall() {
        val editor = FakeEditor("hello world")
        val controller =
            DeletionController(
                editor = editor,
                typeNull = false,
                ownsText = true,
                sendKeyDeletes = {
                    throw AssertionError("key events should not be used for normal editor")
                },
            )

        val first = controller.quickDelete()
        assertEquals("hello ", editor.text)
        assertEquals(QuickDeleteResult.Deleted::class, first::class)

        val second = controller.quickDelete()
        assertEquals("", editor.text)
        assertEquals(QuickDeleteResult.Deleted::class, second::class)
    }

    @Test
    fun normalEditorEmptyBufferNoOpsInsteadOfClosingTabs() {
        var chordSent = 0
        val editor = FakeEditor("hi")
        val controller =
            DeletionController(
                editor = editor,
                typeNull = false,
                ownsText = true,
                sendKeyDeletes = {},
                sendWordBackspace = { chordSent++ },
            )

        controller.quickDelete()
        assertEquals("", editor.text)
        // Buffer now genuinely empty and nothing observable: browsers bind Ctrl+W to close-tab,
        // so a normal editor must get a no-op — not the word-backspace chord and not a key
        // burst — while holding the delete key on an empty webview field.
        val result = controller.quickDelete()
        assertEquals(QuickDeleteResult.Idle, result)
        assertEquals(0, chordSent)
    }

    @Test
    fun typeNullEditorFallsBackToKeyEvents() {
        var sent = 0
        val editor = FakeEditor("hello world")
        val controller =
            DeletionController(
                editor = editor,
                typeNull = true,
                ownsText = false,
                sendKeyDeletes = { count -> sent += count },
            )

        val result = controller.quickDelete()
        assertEquals(QuickDeleteResult.KeyBurst::class, result::class)
        assertEquals(5, (result as QuickDeleteResult.KeyBurst).events)
        assertEquals(5, sent)
    }

    @Test
    fun editorHidingBufferNoOpsForNormalEditors() {
        var sent = 0
        var chordSent = 0
        val editor =
            object : DeletingEditor {
                override fun textBeforeCursor(maxChars: Int): String? = null

                override fun deleteSurroundingText(beforeChars: Int, afterChars: Int): Boolean =
                    false
            }
        val controller =
            DeletionController(
                editor = editor,
                typeNull = false,
                ownsText = false,
                sendKeyDeletes = { count -> sent += count },
                sendWordBackspace = { chordSent++ },
            )

        val result = controller.quickDelete()
        // Browsers bind Ctrl+W to close-tab, so a normal editor with a hidden buffer must
        // delete nothing rather than receive the word-backspace chord.
        assertEquals(QuickDeleteResult.Idle, result)
        assertEquals(0, chordSent)
        assertEquals(0, sent)
    }

    @Test
    fun editorIgnoringConnectionDeleteFallsBackToObservedWordLength() {
        var sent = 0
        // Exposes its buffer but ignores deleteSurroundingText (returns true, deletes nothing).
        val editor =
            object : DeletingEditor {
                override fun textBeforeCursor(maxChars: Int): String? = "hello world"

                override fun deleteSurroundingText(beforeChars: Int, afterChars: Int): Boolean =
                    true
            }
        val controller =
            DeletionController(
                editor = editor,
                typeNull = false,
                ownsText = false,
                sendKeyDeletes = { count -> sent += count },
            )

        val result = controller.quickDelete()
        assertEquals(QuickDeleteResult.KeyBurst::class, result::class)
        // "hello world" -> only "world" (5 units) is deleted via key events.
        assertEquals(5, (result as QuickDeleteResult.KeyBurst).events)
        assertEquals(5, sent)
    }

    @Test
    fun typeNullEditorWithEmptyBufferFallsBackToWordBackspace() {
        var sent = 0
        var chordSent = 0
        // Terminals/webviews withhold their buffer: getTextBeforeCursor succeeds but returns "".
        val editor =
            object : DeletingEditor {
                override fun textBeforeCursor(maxChars: Int): String? = ""

                override fun deleteSurroundingText(beforeChars: Int, afterChars: Int): Boolean =
                    false
            }
        val controller =
            DeletionController(
                editor = editor,
                typeNull = true,
                ownsText = false,
                sendKeyDeletes = { count -> sent += count },
                sendWordBackspace = { chordSent++ },
            )

        val result = controller.quickDelete()
        // The buffer is unobservable: the standard word-backspace chord (Ctrl+W) deletes exactly
        // one word in terminals — controllable, unlike a blind DEL burst.
        assertEquals(QuickDeleteResult.WordBackspace, result)
        assertEquals(1, chordSent)
        assertEquals(0, sent)
    }

    @Test
    fun typeNullEditorWithNullBufferFallsBackToWordBackspace() {
        var sent = 0
        var chordSent = 0
        val editor =
            object : DeletingEditor {
                override fun textBeforeCursor(maxChars: Int): String? = null

                override fun deleteSurroundingText(beforeChars: Int, afterChars: Int): Boolean =
                    false
            }
        val controller =
            DeletionController(
                editor = editor,
                typeNull = true,
                ownsText = false,
                sendKeyDeletes = { count -> sent += count },
                sendWordBackspace = { chordSent++ },
            )

        val result = controller.quickDelete()
        assertEquals(QuickDeleteResult.WordBackspace, result)
        assertEquals(1, chordSent)
        assertEquals(0, sent)
    }

    @Test
    fun nonTypeNullEditorHidingDirectBufferFallsBackToSurroundingText() {
        var sent = 0
        // getTextBeforeCursor is withheld (webview), but getSurroundingText still exposes the
        // text: a precise DEL burst beats the word-backspace chord when the word is measurable.
        val editor =
            object : DeletingEditor {
                override fun textBeforeCursor(maxChars: Int): String? = ""

                override fun deleteSurroundingText(beforeChars: Int, afterChars: Int): Boolean =
                    false

                override fun surroundingTextBeforeCursor(): String? = "hello world"
            }
        val controller =
            DeletionController(
                editor = editor,
                typeNull = false,
                ownsText = false,
                sendKeyDeletes = { count -> sent += count },
            )

        val result = controller.quickDelete()
        // "hello world" -> "world" (5 units) deleted via key events, not a blind burst.
        assertEquals(5, (result as QuickDeleteResult.KeyBurst).events)
        assertEquals(5, sent)
    }

    @Test
    fun typeNullEditorHidingDirectBufferFallsBackToSurroundingText() {
        var sent = 0
        val editor =
            object : DeletingEditor {
                override fun textBeforeCursor(maxChars: Int): String? = null

                override fun deleteSurroundingText(beforeChars: Int, afterChars: Int): Boolean =
                    false

                override fun surroundingTextBeforeCursor(): String? = "https://some.com/path/path"
            }
        val controller =
            DeletionController(
                editor = editor,
                typeNull = true,
                ownsText = false,
                sendKeyDeletes = { count -> sent += count },
            )

        val result = controller.quickDelete()
        // Last path segment "path" (4 units) deleted via key events, not a blind burst.
        assertEquals(4, (result as QuickDeleteResult.KeyBurst).events)
        assertEquals(4, sent)
    }

    @Test
    fun editorWithBothBuffersHiddenNoOpsForNormalEditors() {
        var sent = 0
        var chordSent = 0
        val editor =
            object : DeletingEditor {
                override fun textBeforeCursor(maxChars: Int): String? = ""

                override fun deleteSurroundingText(beforeChars: Int, afterChars: Int): Boolean =
                    false

                override fun surroundingTextBeforeCursor(): String? = null
            }
        val controller =
            DeletionController(
                editor = editor,
                typeNull = false,
                ownsText = false,
                sendKeyDeletes = { count -> sent += count },
                sendWordBackspace = { chordSent++ },
            )

        val result = controller.quickDelete()
        assertEquals(QuickDeleteResult.Idle, result)
        assertEquals(0, chordSent)
        assertEquals(0, sent)
    }
}
