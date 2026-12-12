package com.novaboard.ime.model

/** What a key does when pressed. */
enum class KeyType {
    CHAR,
    SHIFT,
    BACKSPACE,
    ENTER,
    SPACE,
    SYMBOLS,
    SYMBOLS_SECONDARY,
    SYMBOLS_TERTIARY,
    LETTERS,
    SWITCH_NUMBER_ROW,
    EMOJI,
    PERIOD,
    COMMA,
}

/**
 * A single key on the keyboard.
 *
 * [label] is what's drawn on the key. [flexWeight] lets keys size proportionally within a row (e.g.
 * space bar is much wider).
 */
data class Key(
    val type: KeyType,
    val label: String = "",
    val code: Int = 0,
    val flexWeight: Float = 1f,
)

/** A keyboard layout is just rows of keys. */
data class KeyRow(val keys: List<Key>)

data class KeyboardPage(val rows: List<KeyRow>)

object KeyboardLayouts {

    private val numberRow = KeyRow("1234567890".map { Key(KeyType.CHAR, it.toString(), it.code) })

    private fun letterKey(c: Char) = Key(KeyType.CHAR, c.toString(), c.code)

    private val qwertyRow1 = KeyRow("qwertyuiop".map(::letterKey))
    private val qwertyRow2 = KeyRow("asdfghjkl".map(::letterKey))
    private val qwertyRow3 =
        KeyRow(
            listOf(Key(KeyType.SHIFT, "\u21e7", flexWeight = 1.5f)) +
                "zxcvbnm".map(::letterKey) +
                listOf(Key(KeyType.BACKSPACE, "\u232b", flexWeight = 1.5f))
        )
    private val lettersBottomRow =
        KeyRow(
            listOf(
                Key(KeyType.SYMBOLS, "123", flexWeight = 1.3f),
                Key(
                    KeyType.COMMA,
                    ",",
                    ','.code,
                    flexWeight = 1f,
                ),
                Key(KeyType.SPACE, "", ' '.code, flexWeight = 5f),
                Key(
                    KeyType.PERIOD,
                    ".",
                    '.'.code,
                    flexWeight = 1f,
                ),
                Key(KeyType.ENTER, "\u23ce", flexWeight = 1.5f),
            )
        )

    /** Letters page: number row + qwerty + bottom row. */
    val letters =
        KeyboardPage(listOf(numberRow, qwertyRow1, qwertyRow2, qwertyRow3, lettersBottomRow))

    /** Letters page variant used when the user hides the dedicated number row. */
    val lettersWithoutNumberRow =
        KeyboardPage(listOf(qwertyRow1, qwertyRow2, qwertyRow3, lettersBottomRow))

    private val primarySymbolsRow1 =
        KeyRow("@#£&_-()=%".map { Key(KeyType.CHAR, it.toString(), it.code) })
    private val primarySymbolsRow2 =
        KeyRow(
            listOf(Key(KeyType.LETTERS, "ABC", flexWeight = 1.3f)) +
                "\"*':/!?+".map { Key(KeyType.CHAR, it.toString(), it.code) } +
                listOf(Key(KeyType.BACKSPACE, "\u232b", flexWeight = 1.5f))
        )

    private val primarySymbolsBottomRow =
        KeyRow(
            listOf(
                Key(KeyType.SYMBOLS_SECONDARY, "{&=", flexWeight = 1.3f),
                Key(KeyType.COMMA, ",", ','.code, flexWeight = 1f),
                Key(KeyType.SPACE, "", ' '.code, flexWeight = 4f),
                Key(KeyType.PERIOD, ".", '.'.code, flexWeight = 1f),
                Key(KeyType.ENTER, "\u23ce", flexWeight = 1.5f),
            )
        )

    private val secondarySymbolsRow1 =
        KeyRow(
            "$€¥".map { Key(KeyType.CHAR, it.toString(), it.code) } +
                listOf(Key(KeyType.CHAR, "Rp")) +
                "©®™~¿".map { Key(KeyType.CHAR, it.toString(), it.code) }
        )
    private val secondarySymbolsRow2 =
        KeyRow(
            listOf(Key(KeyType.LETTERS, "abc", flexWeight = 1.3f)) +
                "[]{}<>^¡".map { Key(KeyType.CHAR, it.toString(), it.code) } +
                listOf(Key(KeyType.BACKSPACE, "\u232b", flexWeight = 1.5f))
        )
    private val secondarySymbolsRow3 =
        KeyRow("`;÷\\|¦¬×§¶°".map { Key(KeyType.CHAR, it.toString(), it.code) })

    private val secondarySymbolsBottomRow =
        KeyRow(
            listOf(
                Key(KeyType.SYMBOLS_TERTIARY, "π∞√", flexWeight = 1.3f),
                Key(KeyType.COMMA, ",", ','.code, flexWeight = 1f),
                Key(KeyType.SPACE, "", ' '.code, flexWeight = 4f),
                Key(KeyType.PERIOD, ".", '.'.code, flexWeight = 1f),
                Key(KeyType.ENTER, "\u23ce", flexWeight = 1.5f),
            )
        )

    /**
     * Primary symbols page shown when the "123" key is tapped. The number row is always present
     * here — the Number Row setting only toggles the dedicated row on the letters page.
     */
    fun symbols() =
        KeyboardPage(
            listOf(
                numberRow,
                primarySymbolsRow1,
                primarySymbolsRow2,
                primarySymbolsBottomRow,
            )
        )

    val symbols = symbols()

    /**
     * Secondary symbols page shown from the primary symbols page's "{&=" key. The number row is
     * intentionally omitted here — it lives only on the primary symbols (123) page.
     */
    fun symbolsSecondary() =
        KeyboardPage(
            listOf(
                secondarySymbolsRow1,
                secondarySymbolsRow3,
                secondarySymbolsRow2,
                secondarySymbolsBottomRow,
            )
        )

    val symbolsSecondary = symbolsSecondary()

    private val tertiarySymbolsRow1 =
        KeyRow("π√∞≤≥≠±≈ΔΩ".map { Key(KeyType.CHAR, it.toString(), it.code) })
    private val tertiarySymbolsRow2 =
        KeyRow("←→↑↓↔⇒•✓✗★".map { Key(KeyType.CHAR, it.toString(), it.code) })
    private val tertiarySymbolsRow3 =
        KeyRow(
            listOf(Key(KeyType.LETTERS, "abc", flexWeight = 1.3f)) +
                "♥♪☀☁☂⚠♻".map { Key(KeyType.CHAR, it.toString(), it.code) } +
                listOf(Key(KeyType.BACKSPACE, "\u232b", flexWeight = 1.5f))
        )

    private val tertiarySymbolsBottomRow =
        KeyRow(
            listOf(
                Key(KeyType.SYMBOLS, "123", flexWeight = 1.3f),
                Key(KeyType.COMMA, ",", ','.code, flexWeight = 1f),
                Key(KeyType.SPACE, "", ' '.code, flexWeight = 4f),
                Key(KeyType.PERIOD, ".", '.'.code, flexWeight = 1f),
                Key(KeyType.ENTER, "\u23ce", flexWeight = 1.5f),
            )
        )

    /**
     * Tertiary symbols page (maths, arrows, common signs) reached by cycling the bottom-left
     * page key: 123 -> {&= (secondary) -> π∞√ (tertiary) -> 123 (primary).
     */
    fun symbolsTertiary() =
        KeyboardPage(
            listOf(
                tertiarySymbolsRow1,
                tertiarySymbolsRow2,
                tertiarySymbolsRow3,
                tertiarySymbolsBottomRow,
            )
        )

    val symbolsTertiary = symbolsTertiary()
}
