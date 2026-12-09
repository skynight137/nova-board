package com.novaboard.ime.panel

import android.view.ViewGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PanelManagerTest {

    private open class FakePanel : KeyboardPanel {
        var dismissals = 0
        var hotkeyCalls = mutableListOf<Boolean>()

        override fun show(target: ViewGroup) = Unit

        override fun dismiss() {
            dismissals++
        }

        override fun setHotkeysVisible(visible: Boolean) {
            hotkeyCalls.add(visible)
        }
    }

    private class FakeDraft(var text: String = "") : FakePanel(), DraftPanel {
        var appended = mutableListOf<String>()

        override fun currentText(): String = text

        override fun appendDraft(text: String) {
            appended.add(text)
            this.text += text
        }
    }

    private fun manager() = PanelManager<FakePanel, FakePanel, FakePanel, FakeDraft>()

    @Test
    fun dismissAllStashesDraftDismissesEverythingAndClearsRefs() {
        val m = manager()
        val clip = FakePanel()
        val emoji = FakePanel()
        val gif = FakePanel()
        val draft = FakeDraft("half-written prompt")
        m.attachClipboard(clip)
        m.attachEmoji(emoji)
        m.attachGif(gif)
        m.attachDraft(draft)
        assertTrue(m.anyOpen)

        m.dismissAll()

        assertEquals("half-written prompt", m.draftBuffer)
        assertEquals(1, clip.dismissals)
        assertEquals(1, emoji.dismissals)
        assertEquals(1, gif.dismissals)
        assertEquals(1, draft.dismissals)
        assertNull(m.clipboard)
        assertNull(m.emoji)
        assertNull(m.gif)
        assertNull(m.draft)
        assertFalse(m.anyOpen)
    }

    @Test
    fun individualDismissLeavesOtherPanelsAlone() {
        val m = manager()
        val clip = FakePanel()
        val gif = FakePanel()
        m.attachClipboard(clip)
        m.attachGif(gif)

        m.dismissClipboard()

        assertEquals(1, clip.dismissals)
        assertEquals(0, gif.dismissals)
        assertNull(m.clipboard)
        assertTrue(m.anyOpen)
    }

    @Test
    fun sessionResetCompositionSparesTheDraft() {
        // resetInputSession drops clipboard/emoji/GIF but not the composer.
        val m = manager()
        val draft = FakeDraft("keep me")
        m.attachClipboard(FakePanel())
        m.attachEmoji(FakePanel())
        m.attachGif(FakePanel())
        m.attachDraft(draft)

        m.dismissClipboard()
        m.dismissEmoji()
        m.dismissGif()

        assertEquals(0, draft.dismissals)
        assertTrue(m.anyOpen)
        assertEquals("", m.draftBuffer)
    }

    @Test
    fun consumeDraftClearsBufferAndDismissesComposer() {
        val m = manager()
        val draft = FakeDraft("prompt")
        m.attachDraft(draft)
        m.dismissAll()
        assertEquals("prompt", m.draftBuffer)

        val reopened = FakeDraft(m.draftBuffer)
        m.attachDraft(reopened)
        m.consumeDraft()

        assertEquals("", m.draftBuffer)
        assertEquals(1, reopened.dismissals)
        assertNull(m.draft)
    }

    @Test
    fun stashWithoutDraftIsNoOp() {
        val m = manager()

        m.stashDraft()
        m.dismissAll()

        assertEquals("", m.draftBuffer)
        assertFalse(m.anyOpen)
    }

    @Test
    fun hotkeysFanOutOnlyToAttachedPanels() {
        val m = manager()
        val clip = FakePanel()
        val draft = FakeDraft()
        m.attachClipboard(clip)
        m.attachDraft(draft)

        m.setHotkeysVisible(true)

        assertEquals(listOf(true), clip.hotkeyCalls)
        assertEquals(listOf(true), draft.hotkeyCalls)
    }
}
