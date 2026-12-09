package com.novaboard.ime.testeditor

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Bundle

/**
 * Debug-build-only terminal editor for the IME smoke suite: a [TerminalEditorView] (TYPE_NULL, the
 * trait NovaBoard detects as a terminal) that records what the IME commits and which raw key events
 * it sends into the [TestEditorState] file. On focus the activity seeds the primary clip with the
 * test phrase — the app is the default IME, so the write is permitted — and the suite's terminal
 * checkpoints then assert exactly: hotkey row auto-shown on a fresh session, and Ctrl+V committing
 * the phrase (a bare ^V key event with no commit is a fail; no key event at all means the injected
 * chord never executed on that image, which the suite reports separately).
 *
 * A dedicated activity per editor mode: `am start` delivers a new intent to the already-running
 * instance instead of recreating it, which made mode switches via intent extra unreliable on
 * device.
 */
class TerminalEditorActivity : Activity() {
    private var terminalView: TerminalEditorView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val view = TerminalEditorView(this) { writeState() }
        terminalView = view
        setContentView(view)
        writeState()
        view.requestFocus()
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        // Clipboard writes are restricted to the focused app (or the default IME —
        // this app is both here), so seed the clip only once focus is certain.
        if (hasWindowFocus && terminalView != null) {
            val clipboard = getSystemService(ClipboardManager::class.java)
            clipboard?.setPrimaryClip(
                ClipData.newPlainText("nova-smoke", TestEditorState.CLIP_PHRASE)
            )
        }
    }

    private fun writeState() {
        val view = terminalView ?: return
        TestEditorState.terminalMode(filesDir, view.buffer)
    }
}
