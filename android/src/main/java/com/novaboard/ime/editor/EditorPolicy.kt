package com.novaboard.ime.editor

import android.text.InputType
import android.view.inputmethod.EditorInfo

/**
 * Editor variations that should receive conversation-style behavior such as emoji-on-enter. This is
 * an explicit allowlist so new or sensitive variations are excluded by default rather than relying
 * on a growing list of things to reject.
 */
private val SUPPORTED_CONVERSATION_VARIATIONS =
    setOf(
        InputType.TYPE_TEXT_VARIATION_NORMAL,
        InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE,
        InputType.TYPE_TEXT_VARIATION_LONG_MESSAGE,
        InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT,
    )

fun isConversationEditorInputType(inputType: Int): Boolean {
    val editorClass = inputType and InputType.TYPE_MASK_CLASS
    val variation = inputType and InputType.TYPE_MASK_VARIATION
    return editorClass == InputType.TYPE_CLASS_TEXT &&
        variation in SUPPORTED_CONVERSATION_VARIATIONS
}

/**
 * Password editors (text/web/visible password and numeric PIN variations). Keyboards must treat
 * these as sensitive: no suggestion strip, no learning, no gesture typing — a learned password
 * would otherwise resurface as a suggestion in ordinary text fields.
 */
fun isPasswordEditorInputType(inputType: Int): Boolean {
    val editorClass = inputType and InputType.TYPE_MASK_CLASS
    val variation = inputType and InputType.TYPE_MASK_VARIATION
    return when (editorClass) {
        InputType.TYPE_CLASS_TEXT ->
            variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        InputType.TYPE_CLASS_NUMBER ->
            variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
        else -> false
    }
}

/**
 * Type-Null Editors (inputType == TYPE_NULL, e.g. terminal emulators like Termux) ignore
 * InputConnection text-mutation calls, so deletion must travel as key events. TYPE_NULL equals
 * zero, so this is an equality check rather than a flag test.
 */
fun isTypeNullEditorInputType(inputType: Int): Boolean = inputType == EditorInfo.TYPE_NULL

/**
 * Resolves the Enter key behavior for an editor's [EditorInfo.imeOptions]. Returns the editor
 * action id to perform, or null when Enter should insert a newline.
 *
 * Multi-line chat inputs (e.g. WhatsApp's message box) pair an action label with
 * [EditorInfo.IME_FLAG_NO_ENTER_ACTION] to request newline-on-Enter; standard keyboards honor the
 * flag. Performing the action anyway sends or dismisses the editor instead of breaking the line.
 */
fun enterEditorAction(imeOptions: Int): Int? {
    if (imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) return null
    val action = imeOptions and EditorInfo.IME_MASK_ACTION
    return when (action) {
        EditorInfo.IME_ACTION_NONE,
        EditorInfo.IME_ACTION_UNSPECIFIED -> null
        else -> action
    }
}

/**
 * Whether the cursor sits at the start of a sentence: nothing (or only whitespace) before it,
 * a newline, or sentence-ending punctuation — allowing trailing spaces and closing quotes or
 * brackets after the punctuation ("Hello."␣, "Really?!"␣). Drives auto-capitalisation.
 */
fun isSentenceStart(textBeforeCursor: String): Boolean {
    val noTrailingSpaces = textBeforeCursor.trimEnd(' ')
    if (noTrailingSpaces.isEmpty()) return true
    if (noTrailingSpaces.last() == '\n') return true
    val core = noTrailingSpaces.trimEnd('"', '\'', '”', '’', ')', ']', '}')
    return core.isNotEmpty() && core.last() in ".!?"
}

/**
 * Whether a fresh space keypress should become ". " instead: the text ends with a single
 * space preceded by a letter or digit ("word␣" + space). Drives double-space-to-period.
 */
fun shouldConvertDoubleSpace(textBeforeCursor: String): Boolean {
    if (textBeforeCursor.length < 2) return false
    val last = textBeforeCursor.last()
    val prev = textBeforeCursor[textBeforeCursor.length - 2]
    return last == ' ' && prev.isLetterOrDigit()
}
