package com.novaboard.ime.testeditor

/**
 * The text state of the terminal test editor: everything the IME committed, minus what it
 * deleted, plus a log of the raw key events it sent. Pure Kotlin (no Android types) so the
 * buffer semantics are unit-testable on the JVM; the Android-side
 * [android.view.inputmethod.BaseInputConnection] in TerminalEditorView adapts to it.
 *
 * The cursor is always at the end — a terminal's prompt line is append-only for the purposes
 * of this harness — so "delete before cursor" trims the tail.
 */
class TerminalTextBuffer {
    private val text = StringBuilder()
    private val keyEvents = mutableListOf<String>()

    fun commit(text: CharSequence) {
        this.text.append(text)
    }

    /** Removes up to [count] UTF-16 units immediately before the cursor (the tail). */
    fun deleteBefore(count: Int) {
        if (count <= 0) return
        val removed = minOf(count, text.length)
        text.delete(text.length - removed, text.length)
    }

    fun recordKeyEvent(description: String) {
        keyEvents.add(description)
    }

    fun text(): String = text.toString()

    fun keyEvents(): List<String> = keyEvents.toList()
}
