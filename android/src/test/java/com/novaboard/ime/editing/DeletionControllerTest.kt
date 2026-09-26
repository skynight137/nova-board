package com.novaboard.ime.editing

import com.novaboard.ime.AppConfig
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

    /**
     * Device-proven defect (2026-09-23): tap BS on Chrome web field with "ex" before cursor.
     * deleteSurroundingText(1) removed "x", but Chrome's immediate re-read served the STALE
     * pre-delete "ex" — verification "failed" and the DEL fallback removed "e" too: two characters
     * for one tap. With committed text we now TRUST our own single-code-point delete: a stale
     * re-read must never trigger a second removal.
     */
    @Test
    fun ownedTextDeleteIsTrustedEvenWhenHostServesStaleReRead() {
        var sent = 0
        val stale =
            object : DeletingEditor {
                override fun textBeforeCursor(maxChars: Int): String? = "ex"

                override fun deleteSurroundingText(beforeChars: Int, afterChars: Int): Boolean {
                    assertEquals(1, beforeChars)
                    return true
                }
            }
        val controller =
            DeletionController(
                editor = stale,
                ownsText = true,
                sendKeyDeletes = { count -> sent += count },
            )

        val result = controller.backspace()
        assertEquals(BackspaceResult.Deleted(1), result)
        assertEquals("stale re-read must not trigger a DEL fallback", 0, sent)
    }

    /** Termux shape is untouched: no readable text -> deletionCount 0 -> single DEL. */
    @Test
    fun ownedTextHiddenBufferStillFallsBackToSingleDel() {
        var sent = 0
        val hidden =
            object : DeletingEditor {
                override fun textBeforeCursor(maxChars: Int): String? = null

                override fun deleteSurroundingText(beforeChars: Int, afterChars: Int): Boolean =
                    false
            }
        val controller =
            DeletionController(
                editor = hidden,
                ownsText = true,
                sendKeyDeletes = { count -> sent += count },
            )

        assertEquals(BackspaceResult.KeyDeleted, controller.backspace())
        assertEquals(1, sent)
    }

    /**
     * The 19-word cliff: with >BEFORE_CURSOR_LIMIT (125) chars of text before the cursor, the read
     * window is full. A successful word delete SHIFTS the window — the re-read is the same length
     * (only the content moved left), so the old shorter-than check misread it as "host ignored the
     * delete" and dropped long buffers to one-DEL-per-tick char deletion while short buffers stayed
     * atomic word-by-word. A full-window re-read with ANY content change now verifies the delete.
     */
    @Test
    fun truncatedWindowWordDeleteVerifiesByContentShift() {
        // 150 chars before the cursor ("word " tail = hello+space, 6 units). The 125-char read
        // window is FULL, so a successful delete leaves the re-read AT THE SAME LENGTH (125):
        // only the content shifted left by 6. The old shorter-than check misread that as
        // "host ignored the delete" and dropped long buffers to one-DEL-per-tick char deletion
        // while short buffers stayed atomic word-by-word — the 19+ word cliff.
        // tail-125 = 119 spaces + "hello "; the measured word is exactly " " + "hello" = 6 units.
        val buffer = " ".repeat(144) + "hello "
        var dropped = 0
        var sent = 0
        val editor =
            object : DeletingEditor {
                override fun textBeforeCursor(maxChars: Int): String =
                    buffer.dropLast(dropped).takeLast(maxChars)

                override fun deleteSurroundingText(beforeChars: Int, afterChars: Int): Boolean {
                    dropped += beforeChars
                    return true
                }
            }
        val controller =
            DeletionController(
                editor = editor,
                ownsText = false,
                sendKeyDeletes = { count -> sent += count },
            )

        val result = controller.quickDelete()
        assertEquals(QuickDeleteResult.Deleted::class, result::class)
        assertEquals(6, (result as QuickDeleteResult.Deleted).utf16Units)
        assertEquals(0, sent)
    }

    /** A host that truly ignores deletes must NOT be fooled by the full-window rule. */
    @Test
    fun truncatedWindowByteIdenticalReReadStillFallsBackToOneDel() {
        val filler = "x".repeat(AppConfig.BEFORE_CURSOR_LIMIT)
        var sent = 0
        val editor =
            object : DeletingEditor {
                override fun textBeforeCursor(maxChars: Int): String =
                    (filler + "hello ").takeLast(maxChars)

                override fun deleteSurroundingText(beforeChars: Int, afterChars: Int): Boolean =
                    true
            }
        val controller =
            DeletionController(
                editor = editor,
                ownsText = false,
                sendKeyDeletes = { count -> sent += count },
            )

        val result = controller.quickDelete()
        assertEquals(QuickDeleteResult.KeyBurst(1), result)
        assertEquals(0, sent)
    }

    @Test
    fun normalEditorEmptyBufferNoOpsInsteadOfClosingTabs() {
        val editor = FakeEditor("hi")
        val controller =
            DeletionController(
                editor = editor,
                ownsText = true,
                sendKeyDeletes = {},
            )

        controller.quickDelete()
        assertEquals("", editor.text)
        // Direct channel now answers "" while the surrounding channel stays silent: an empty
        // string is indistinguishable from Chrome's stale post-delete empty read, so the
        // controller probes once with a single DEL key event instead of freezing the hold.
        // (A DEL on a genuinely empty field removes nothing, so the probe is harmless.)
        val result = controller.quickDelete()
        assertEquals(QuickDeleteResult.KeyBurst(1), result)
    }

    /**
     * The unified path replacing the old type-null branch: a terminal-like editor whose buffer IS
     * observable and whose connection delete is honored now gets an atomic word delete (previously
     * a blind DEL burst). Hosts that ignore the connection call still fall back to the burst in
     * quickDelete's verification step, so Termux behavior can only improve.
     */
    @Test
    fun editorWithVisibleBufferDeletesWordAtomically() {
        var sent = 0
        val editor = FakeEditor("hello world")
        val controller =
            DeletionController(
                editor = editor,
                ownsText = false,
                sendKeyDeletes = { count -> sent += count },
            )

        val result = controller.quickDelete()
        assertEquals(QuickDeleteResult.Deleted::class, result::class)
        assertEquals(5, (result as QuickDeleteResult.Deleted).utf16Units)
        assertEquals("hello ", editor.text)
        assertEquals(0, sent)
    }

    @Test
    fun editorHidingBufferNoOpsForNormalEditors() {
        var sent = 0
        val editor =
            object : DeletingEditor {
                override fun textBeforeCursor(maxChars: Int): String? = null

                override fun deleteSurroundingText(beforeChars: Int, afterChars: Int): Boolean =
                    false
            }
        val controller =
            DeletionController(
                editor = editor,
                ownsText = false,
                sendKeyDeletes = { count -> sent += count },
            )

        val result = controller.quickDelete()
        // Both channels silent (null): nothing is measurable and the empty-vs-hidden distinction
        // is impossible, so demand the single DEL-key-event probe every host honors instead of
        // spinning on no-ops. The service delivers it; the controller sends nothing itself.
        assertEquals(QuickDeleteResult.KeyBurst(1), result)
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
                ownsText = false,
                sendKeyDeletes = { count -> sent += count },
            )

        val result = controller.quickDelete()
        assertEquals(QuickDeleteResult.KeyBurst::class, result::class)
        // No bursts: one DEL demanded for this tick; the next tick re-measures the buffer, so
        // the effective delete rate is discovered from the host, never assumed from a word length.
        assertEquals(1, (result as QuickDeleteResult.KeyBurst).events)
        assertEquals(0, sent)
    }

    @Test
    fun editorWithEmptyBufferFallsBackToCharDelete() {
        var sent = 0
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
                ownsText = false,
                sendKeyDeletes = { count -> sent += count },
            )

        val result = controller.quickDelete()
        // Buffer unobservable: no measurable word and no Ctrl+W (IME ctrl-chords don't reach
        // terminals; browsers close tabs), so demand a single DEL key event (delivered by the
        // service on this same tick).
        assertEquals(1, (result as QuickDeleteResult.KeyBurst).events)
        assertEquals(0, sent)
    }

    @Test
    fun editorWithNullBufferFallsBackToCharDelete() {
        var sent = 0
        val editor =
            object : DeletingEditor {
                override fun textBeforeCursor(maxChars: Int): String? = null

                override fun deleteSurroundingText(beforeChars: Int, afterChars: Int): Boolean =
                    false
            }
        val controller =
            DeletionController(
                editor = editor,
                ownsText = false,
                sendKeyDeletes = { count -> sent += count },
            )

        val result = controller.quickDelete()
        assertEquals(1, (result as QuickDeleteResult.KeyBurst).events)
        assertEquals(0, sent)
    }

    @Test
    fun EditorHidingDirectBufferFallsBackToSurroundingText() {
        var sent = 0
        // getTextBeforeCursor is withheld (webview), but getSurroundingText still exposes the
        // text: a precise DEL burst beats a blind burst when the word is measurable.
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
                ownsText = false,
                sendKeyDeletes = { count -> sent += count },
            )

        val result = controller.quickDelete()
        // "hello world" -> one DEL demanded this tick; re-measured next tick (no burst math).
        assertEquals(1, (result as QuickDeleteResult.KeyBurst).events)
        assertEquals(0, sent)
    }

    @Test
    fun typeNullLikeEditorHidingDirectBufferFallsBackToSurroundingText() {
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
                ownsText = false,
                sendKeyDeletes = { count -> sent += count },
            )

        val result = controller.quickDelete()
        // Last path segment demanded as ONE DEL this tick; re-measured next tick (no burst math).
        assertEquals(1, (result as QuickDeleteResult.KeyBurst).events)
        assertEquals(0, sent)
    }

    @Test
    fun editorWithBothBuffersHiddenNoOpsForNormalEditors() {
        var sent = 0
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
                ownsText = false,
                sendKeyDeletes = { count -> sent += count },
            )

        val result = controller.quickDelete()
        // direct="" + surrounding=null: same shape as Chrome's stale post-delete read, so demand
        // a one-DEL probe instead of freezing. Idle is reserved for hosts that affirm emptiness
        // through the surrounding channel (see webview test below).
        assertEquals(QuickDeleteResult.KeyBurst(1), result)
        assertEquals(0, sent)
    }
}
