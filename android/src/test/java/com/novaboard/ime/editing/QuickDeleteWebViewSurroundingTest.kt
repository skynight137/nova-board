package com.novaboard.ime.editing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Reproduces the Chrome/WebView quick-delete "char by char" path from the 2026-09-22 device log.
 *
 * Chrome (com.chrome.dev, inputType=704673) withholds the buffer from getTextBeforeCursor but
 * exposes it through getSurroundingText. DeletionController.quickDelete() therefore takes the
 * `viaSurrounding` branch, which — because a connection delete cannot be verified through the
 * withheld direct channel — unconditionally sends one DEL key event per character. The user sees
 * `sendKeyDeletes count=N` + `quickDelete -> KeyBurst units=N` instead of the word-by-word
 * `quickDelete -> Deleted units=1`.
 *
 * The buffer IS readable through getSurroundingText, so the connection delete can be verified on
 * that channel: one deleteSurroundingText call removes the whole word atomically and the
 * surrounding-text re-read confirms it. The burst should only remain for hosts that genuinely
 * ignore the delete — and it is a DEMAND (KeyBurst(n)) the service drains one DEL per hold tick,
 * never a queue of pre-posted events.
 */
class QuickDeleteWebViewSurroundingTest {

    /** Chrome-like editor: direct buffer withheld, surrounding text readable, deletes honored. */
    private class WebViewEditor(private var text: String) : DeletingEditor {
        var connectionDeletes = 0

        override fun textBeforeCursor(maxChars: Int): String? = null

        override fun deleteSurroundingText(beforeChars: Int, afterChars: Int): Boolean {
            connectionDeletes++
            text = text.dropLast(beforeChars)
            return true
        }

        override fun surroundingTextBeforeCursor(): String? = text

        fun buffer(): String = text
    }

    /** Chrome-like editor that also ignores connection deletes (burst fallback must survive). */
    private class WebViewIgnoringDeletes(private val text: String) : DeletingEditor {
        override fun textBeforeCursor(maxChars: Int): String? = null

        override fun deleteSurroundingText(beforeChars: Int, afterChars: Int): Boolean = false

        override fun surroundingTextBeforeCursor(): String? = text
    }

    private fun controller(editor: DeletingEditor, sent: MutableList<Int>): DeletionController =
        DeletionController(
            editor = editor,
            ownsText = true,
            sendKeyDeletes = { n -> sent.add(n) },
        )

    /** The defect: a readable-but-withheld buffer deletes char by char instead of word by word. */
    @Test
    fun `webview with withheld direct buffer deletes the whole word atomically`() {
        val editor = WebViewEditor("hello ")
        val sent = mutableListOf<Int>()

        val result = controller(editor, sent).quickDelete()

        assertEquals(QuickDeleteResult.Deleted(6), result)
        assertEquals("", editor.buffer())
        assertTrue("expected no per-character DEL burst, got $sent", sent.isEmpty())
    }

    /** Legitimate fallback: the host ignores the connection delete, so a burst is still correct. */
    @Test
    fun `host ignoring the connection delete still falls back to a burst`() {
        val editor = WebViewIgnoringDeletes("hello ")
        val sent = mutableListOf<Int>()

        val result = controller(editor, sent).quickDelete()

        // No bursts: one DEL demanded for this tick (the controller itself sends nothing); the
        // next hold tick re-measures, so a host that deletes one char — or a whole word — per DEL
        // is discovered instead of assumed, and release stops deletion instantly.
        assertEquals(QuickDeleteResult.KeyBurst(1), result)
        assertEquals(emptyList<Int>(), sent)
    }

    /**
     * Both channels silent (null): unmeasurable and indistinguishable from a stale empty read, so
     * the controller probes once with the single DEL key event every host honors.
     */
    @Test
    fun `unobservable buffer probes with a single DEL`() {
        val sent = mutableListOf<Int>()
        val silent =
            object : DeletingEditor {
                override fun textBeforeCursor(maxChars: Int): String? = null

                override fun deleteSurroundingText(beforeChars: Int, afterChars: Int) = false
            }

        val result = controller(silent, sent).quickDelete()

        assertEquals(QuickDeleteResult.KeyBurst(1), result)
        assertEquals(emptyList<Int>(), sent)
    }

    /**
     * A host that answers "" on BOTH channels still gets a single DEL probe, not Idle: Chrome's
     * stale post-delete cache (device log 2026-09-22 22:49 — surroundingProbe direct=0) looks
     * IDENTICAL to a genuinely empty field, and a DEL on a truly empty field is a harmless no-op,
     * so probing is the only choice that never freezes the hold.
     */
    @Test
    fun `affirmatively empty surrounding buffer still probes with a single DEL`() {
        val sent = mutableListOf<Int>()
        val affirming =
            object : DeletingEditor {
                override fun textBeforeCursor(maxChars: Int): String? = ""

                override fun deleteSurroundingText(beforeChars: Int, afterChars: Int) = false

                override fun surroundingTextBeforeCursor(): String? = ""
            }

        val result = controller(affirming, sent).quickDelete()

        assertEquals(QuickDeleteResult.KeyBurst(1), result)
        assertEquals(emptyList<Int>(), sent)
    }
}
