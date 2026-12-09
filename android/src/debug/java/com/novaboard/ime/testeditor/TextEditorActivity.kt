package com.novaboard.ime.testeditor

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.widget.EditText

/**
 * Debug-build-only text editor for the IME smoke suite: a plain single-line [EditText]
 * whose content is mirrored to the [TestEditorState] file on every change. The suite's
 * quick-delete checkpoint types the test phrase, holds backspace on the main keyboard
 * (DeletionController.quickDelete through the real InputConnection), and asserts on the
 * exact surviving text — an empty file means the wipe bug, the full phrase means the
 * hold did nothing, a word-boundary prefix is a pass.
 *
 * A dedicated activity per editor mode (rather than one activity switched by intent
 * extra) because `am start` delivers a new intent to the already-running instance
 * instead of recreating it, which made mode switches unreliable on device.
 */
class TextEditorActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val editor =
            EditText(this).apply {
                inputType = InputType.TYPE_CLASS_TEXT
                isSingleLine = true
                setTextColor(Color.BLACK)
                setBackgroundColor(Color.WHITE)
                addTextChangedListener(
                    object : TextWatcher {
                        override fun afterTextChanged(s: Editable?) {
                            TestEditorState.textMode(filesDir, s?.toString().orEmpty())
                        }

                        override fun beforeTextChanged(
                            s: CharSequence?,
                            start: Int,
                            count: Int,
                            after: Int,
                        ) = Unit

                        override fun onTextChanged(
                            s: CharSequence?,
                            start: Int,
                            before: Int,
                            count: Int,
                        ) = Unit
                    }
                )
            }
        setContentView(editor)
        TestEditorState.textMode(filesDir, "")
        editor.requestFocus()
    }
}
