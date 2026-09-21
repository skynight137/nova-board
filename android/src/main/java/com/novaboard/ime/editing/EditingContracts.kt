package com.novaboard.ime.editing

/**
 * A word boundary for deletion: any non-alphanumeric character (whitespace or symbol), with one
 * exception — the apostrophe stays inside the word, so `don't` and `it's` delete as a single word
 * like a standard editor does.
 */
private fun isWordSeparator(c: Char): Boolean = c != '\'' && !c.isLetterOrDigit()

/**
 * Removes the word before the cursor; when the cursor sits right after a separator it also counts
 * the separator run and the word before it. Used for quick-delete, where deleting a trailing
 * separator without the preceding word would otherwise stall at every word boundary.
 *
 * Words are split on every non-alphanumeric character (whitespace and all symbols, e.g. `.`, `:`,
 * `/`, `,`) except the apostrophe, which stays word-internal (`don't` is one word), so
 * `https://some.com/path` is removed segment by segment (`path`, `com`, `https:`) and `foo,bar` is
 * removed as `bar` then `foo,`.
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
        Character.charCount(Character.codePointBefore(textBeforeCursor, textBeforeCursor.length))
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
        QuickDeleteResult.WordBackspace -> 1
        // A no-op delete (nothing observable in a normal editor) removes nothing and counts as
        // zero events so the hold-repeat stays quiescent instead of ticking forever.
        QuickDeleteResult.Idle -> 0
    }
