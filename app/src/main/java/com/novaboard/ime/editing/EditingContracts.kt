package com.novaboard.ime.editing

/** A word boundary for deletion: whitespace or a URL-style path separator (`/`). */
private fun isWordSeparator(c: Char): Boolean = c.isWhitespace() || c == '/'

/**
 * Returns the number of UTF-16 code units needed to remove the previous word and any whitespace
 * immediately before the cursor.
 */
fun previousWordDeletionCount(textBeforeCursor: String): Int {
    if (textBeforeCursor.isEmpty()) return 0

    var wordEnd = textBeforeCursor.length
    while (wordEnd > 0 && isWordSeparator(textBeforeCursor[wordEnd - 1])) {
        wordEnd--
    }

    var wordStart = wordEnd
    while (wordStart > 0 && !isWordSeparator(textBeforeCursor[wordStart - 1])) {
        wordStart--
    }
    return textBeforeCursor.length - wordStart
}

/**
 * Like [previousWordDeletionCount], but when the cursor sits right after a separator it also counts
 * the separator run and the word before it. Used for quick-delete, where deleting a trailing
 * separator without the preceding word would otherwise stall at every word boundary.
 *
 * Words are split on whitespace and on `/`, so a URL such as `https://some.com/path/path` is removed
 * segment by segment (`path`, `path/`, `some.com`, `https://`) rather than all at once.
 */
fun quickDeleteCount(textBeforeCursor: String): Int {
    if (textBeforeCursor.isEmpty()) return 0

    var wordEnd = textBeforeCursor.length
    while (wordEnd > 0 && isWordSeparator(textBeforeCursor[wordEnd - 1])) {
        wordEnd--
    }
    if (wordEnd == 0) return textBeforeCursor.length

    var wordStart = wordEnd
    while (wordStart > 0 && !isWordSeparator(textBeforeCursor[wordStart - 1])) {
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

/**
 * Units a quick delete reports back to the view for repeat-cadence sizing. A connection-level
 * delete is atomic (the whole word vanishes in one call), so it counts as a single instant event
 * and keeps the steady ~90ms cadence; a key-event burst reports its own event count.
 */
fun quickDeleteUnits(result: QuickDeleteResult): Int =
    when (result) {
        is QuickDeleteResult.Deleted -> 1
        is QuickDeleteResult.KeyBurst -> result.events
    }