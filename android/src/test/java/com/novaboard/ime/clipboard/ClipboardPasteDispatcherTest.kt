package com.novaboard.ime.clipboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardPasteDispatcherTest {
    private class Rig(
        var snapshot: ClipboardPasteDispatcher.ClipSnapshot? = null,
        var editorAvailable: Boolean = true,
        var commitResult: Boolean = true,
    ) {
        val committedTexts = mutableListOf<String>()
        val committedImages = mutableListOf<String?>()
        val touchedIds = mutableListOf<Long>()
        val dispatcher =
            ClipboardPasteDispatcher(
                primaryClip = { snapshot },
                editorAvailable = { editorAvailable },
                commitText = { text ->
                    committedTexts += text
                    commitResult
                },
                commitImage = { uri -> committedImages += uri },
                touchItem = { id -> touchedIds += id },
            )
    }

    @Test
    fun pastePrimaryClipTextCommitsSnapshotText() {
        val rig = Rig(snapshot = ClipboardPasteDispatcher.ClipSnapshot("hello", hasUriFlavor = false))

        assertTrue(rig.dispatcher.pastePrimaryClipText())
        assertEquals(listOf("hello"), rig.committedTexts)
    }

    @Test
    fun pastePrimaryClipTextWithoutClipOrTextCommitsNothing() {
        val noClip = Rig(snapshot = null)
        assertFalse(noClip.dispatcher.pastePrimaryClipText())
        assertTrue(noClip.committedTexts.isEmpty())

        val emptyText = Rig(snapshot = ClipboardPasteDispatcher.ClipSnapshot("", hasUriFlavor = true))
        assertFalse(emptyText.dispatcher.pastePrimaryClipText())
        assertTrue(emptyText.committedTexts.isEmpty())

        val nullText = Rig(snapshot = ClipboardPasteDispatcher.ClipSnapshot(null, hasUriFlavor = true))
        assertFalse(nullText.dispatcher.pastePrimaryClipText())
        assertTrue(nullText.committedTexts.isEmpty())
    }

    @Test
    fun pastePrimaryClipTextPropagatesCommitFailure() {
        val rig =
            Rig(
                snapshot = ClipboardPasteDispatcher.ClipSnapshot("hello", hasUriFlavor = false),
                commitResult = false,
            )

        assertFalse(rig.dispatcher.pastePrimaryClipText())
    }

    @Test
    fun uriFlavorReflectsSnapshot() {
        val rich = Rig(snapshot = ClipboardPasteDispatcher.ClipSnapshot("x", hasUriFlavor = true))
        assertTrue(rich.dispatcher.primaryClipHasUriFlavor())

        val plain = Rig(snapshot = ClipboardPasteDispatcher.ClipSnapshot("x", hasUriFlavor = false))
        assertFalse(plain.dispatcher.primaryClipHasUriFlavor())

        val empty = Rig(snapshot = null)
        assertFalse(empty.dispatcher.primaryClipHasUriFlavor())
    }

    @Test
    fun pasteItemTextCommitsAndTouches() {
        val rig = Rig()
        val item = ClipboardItem(7L, ClipType.TEXT, text = "saved")

        rig.dispatcher.pasteItem(item)

        assertEquals(listOf("saved"), rig.committedTexts)
        assertTrue(rig.committedImages.isEmpty())
        assertEquals(listOf(7L), rig.touchedIds)
    }

    @Test
    fun pasteItemImageCommitsImageAndTouches() {
        val rig = Rig()
        val item = ClipboardItem(9L, ClipType.IMAGE, imageUri = "content://x/a.png")

        rig.dispatcher.pasteItem(item)

        assertEquals(listOf("content://x/a.png"), rig.committedImages)
        assertTrue(rig.committedTexts.isEmpty())
        assertEquals(listOf(9L), rig.touchedIds)
    }

    @Test
    fun pasteItemWithoutEditorDropsPasteAndTouch() {
        val rig = Rig(editorAvailable = false)

        rig.dispatcher.pasteItem(ClipboardItem(3L, ClipType.TEXT, text = "saved"))

        assertTrue(rig.committedTexts.isEmpty())
        assertTrue(rig.touchedIds.isEmpty())
    }
}
