package com.novaboard.ime.testeditor

import java.io.File

/**
 * The smoke suite's readback channel: a small state file in the app's files dir, read by
 * scripts/ime-smoke.sh via `run-as` — the same channel the clipboard-history checkpoint
 * uses. Both test-editor activities rewrite it on every change, so the suite asserts on
 * exact text instead of judging screenshots.
 */
object TestEditorState {
    const val FILE_NAME = "test-editor-state.txt"
    const val CLIP_PHRASE = "hello brave new world"

    fun write(filesDir: File, body: String) {
        runCatching { File(filesDir, FILE_NAME).writeText(body) }
    }

    fun textMode(filesDir: File, text: String) {
        write(filesDir, "MODE=text\nTEXT=$text\n")
    }

    fun terminalMode(filesDir: File, buffer: TerminalTextBuffer) {
        write(
            filesDir,
            buildString {
                append("MODE=terminal\n")
                append("RECEIVED=").append(buffer.text()).append('\n')
                append("KEYS=").append(buffer.keyEvents().joinToString(",")).append('\n')
            },
        )
    }
}
