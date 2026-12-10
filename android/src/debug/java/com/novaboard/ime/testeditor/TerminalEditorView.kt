package com.novaboard.ime.testeditor

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.text.InputType
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager

/**
 * A minimal terminal-style editor for the smoke harness: a custom View whose [EditorInfo.inputType]
 * is [InputType.TYPE_NULL] — the exact trait NovaBoard uses to recognize terminal editors (see
 * isTypeNullEditorInputType) — backed by a [BaseInputConnection] that records everything the IME
 * does into a [TerminalTextBuffer].
 *
 * Terminals like Termux expose no readable UI state to uiautomator, which is why the smoke suite's
 * terminal checkpoints used to end at "verify the pasted text in the screenshot". This editor
 * instead reports its buffer through [onChanged], and the activity persists it to a run-as-readable
 * state file: paste and key chords become exact, assertable data.
 */
class TerminalEditorView(context: Context, private val onChanged: () -> Unit) : View(context) {

    constructor(context: Context) : this(context, {})

    val buffer = TerminalTextBuffer()

    private val paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(0xC0, 0xDE, 0xC0)
            textSize = 14f * resources.displayMetrics.scaledDensity
        }

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        setBackgroundColor(Color.rgb(0x10, 0x10, 0x10))
    }

    override fun onCheckIsTextEditor(): Boolean = true

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection {
        outAttrs.inputType = InputType.TYPE_NULL
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
        return object : BaseInputConnection(this, true) {
            override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
                if (text != null) buffer.commit(text)
                notifyChanged()
                return true
            }

            override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean {
                if (text != null) buffer.commit(text)
                notifyChanged()
                return true
            }

            override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
                buffer.deleteBefore(beforeLength)
                notifyChanged()
                return true
            }

            override fun sendKeyEvent(event: KeyEvent): Boolean {
                if (event.action == KeyEvent.ACTION_DOWN) {
                    buffer.recordKeyEvent(describe(event))
                    if (event.keyCode == KeyEvent.KEYCODE_DEL) buffer.deleteBefore(1)
                    notifyChanged()
                }
                return true
            }

            override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence {
                val text = buffer.text()
                return text.substring(maxOf(0, text.length - n))
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_UP) {
            requestFocus()
            val imm = context.getSystemService(InputMethodManager::class.java)
            imm?.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT)
        }
        performClick()
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val margin = 16f * resources.displayMetrics.density
        canvas.drawText("$ " + buffer.text() + "█", margin, margin + paint.textSize, paint)
    }

    private fun notifyChanged() {
        invalidate()
        onChanged()
    }

    private fun describe(event: KeyEvent): String {
        val name = KeyEvent.keyCodeToString(event.keyCode).removePrefix("KEYCODE_")
        return if (event.metaState and KeyEvent.META_CTRL_ON != 0) "$name+CTRL" else name
    }
}
