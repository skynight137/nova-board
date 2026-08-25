package com.novaboard.ime.editing

/**
 * Returns the number of UTF-16 code units needed to remove the previous word and any whitespace
 * immediately before the cursor.
 */
fun previousWordDeletionCount(textBeforeCursor: String): Int {
    if (textBeforeCursor.isEmpty()) return 0

    var wordEnd = textBeforeCursor.length
    while (wordEnd > 0 && textBeforeCursor[wordEnd - 1].isWhitespace()) {
        wordEnd--
    }

    var wordStart = wordEnd
    while (wordStart > 0 && !textBeforeCursor[wordStart - 1].isWhitespace()) {
        wordStart--
    }
    return textBeforeCursor.length - wordStart
}

/**
 * Like [previousWordDeletionCount], but when the cursor sits right after whitespace it also counts
 * the whitespace run and the word before it. Used for quick-delete, where deleting a trailing space
 * without the preceding word would otherwise stall at every word boundary.
 */
fun quickDeleteCount(textBeforeCursor: String): Int {
    if (textBeforeCursor.isEmpty()) return 0

    var wordEnd = textBeforeCursor.length
    while (wordEnd > 0 && textBeforeCursor[wordEnd - 1].isWhitespace()) {
        wordEnd--
    }
    if (wordEnd == 0) return textBeforeCursor.length

    var wordStart = wordEnd
    while (wordStart > 0 && !textBeforeCursor[wordStart - 1].isWhitespace()) {
        wordStart--
    }
    return textBeforeCursor.length - wordStart
}

/** Returns the UTF-16 code-unit count for the single Unicode code point before the cursor. */
fun previousCodePointDeletionCount(textBeforeCursor: String): Int =
    if (textBeforeCursor.isEmpty()) {
        0
    } else {
        Character.charCount(
            Character.codePointBefore(textBeforeCursor, textBeforeCursor.length),
        )
    }