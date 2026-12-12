package com.novaboard.ime.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardModelTest {

    @Test
    fun lettersPageKeepsTheMigratedFiveRowShape() {
        assertEquals(5, KeyboardLayouts.letters.rows.size)
        assertEquals(10, KeyboardLayouts.letters.rows.first().keys.size)
        assertEquals(KeyType.SHIFT, KeyboardLayouts.letters.rows[3].keys.first().type)
        assertEquals(KeyType.BACKSPACE, KeyboardLayouts.letters.rows[3].keys.last().type)
    }

    @Test
    fun symbolsReturnToLetters() {
        val eKey = KeyboardLayouts.letters.rows[2].keys[1]

        assertEquals("s", eKey.label)
        // Both symbol pages expose the return-to-letters key on the second row, left edge.
        assertEquals(KeyType.LETTERS, KeyboardLayouts.symbols.rows[2].keys.first().type)
        assertEquals(
            KeyType.LETTERS,
            KeyboardLayouts.symbolsSecondary.rows[2].keys.first().type,
        )
    }

    @Test
    fun spaceBarHasTheLargestBottomRowWeight() {
        val bottomRow = KeyboardLayouts.letters.rows.last().keys
        val space = bottomRow.first { it.type == KeyType.SPACE }

        assertEquals(5f, space.flexWeight)
        assertTrue(space.flexWeight > bottomRow.maxOf { it.flexWeight } - 0.01f)
    }

    @Test
    fun symbolPageToggleStaysAtBottomLeftAcrossAllPages() {
        // The 123 / {&=} page-switch key must occupy the same (bottom-left) cell on every
        // page so it never appears to "move" when the user toggles between symbol pages.
        val lettersToggle = KeyboardLayouts.letters.rows.last().keys.first()
        val primaryToggle = KeyboardLayouts.symbols.rows.last().keys.first()
        val secondaryToggle = KeyboardLayouts.symbolsSecondary.rows.last().keys.first()

        assertEquals(KeyType.SYMBOLS, lettersToggle.type)
        assertEquals("123", lettersToggle.label)

        assertEquals(KeyType.SYMBOLS_SECONDARY, primaryToggle.type)
        assertEquals("{&=", primaryToggle.label)

        assertEquals(KeyType.SYMBOLS_TERTIARY, secondaryToggle.type)
        assertEquals("{&=", secondaryToggle.label)

        val tertiaryToggle = KeyboardLayouts.symbolsTertiary.rows.last().keys.first()
        assertEquals(KeyType.SYMBOLS, tertiaryToggle.type)
        assertEquals("123", tertiaryToggle.label)
    }

    @Test
    fun tertiarySymbolsPageCarriesMathsArrowsAndCommonSigns() {
        val labels =
            KeyboardLayouts.symbolsTertiary.rows.flatMap { row -> row.keys.map { it.label } }
        assertTrue(
            labels.containsAll(
                listOf("π", "√", "∞", "≤", "≥", "≠", "±", "≈", "←", "→", "↑", "↓", "•", "✓", "★")
            )
        )
        assertEquals(4, KeyboardLayouts.symbolsTertiary.rows.size)
        assertEquals(KeyType.LETTERS, KeyboardLayouts.symbolsTertiary.rows[2].keys.first().type)
        assertEquals(KeyType.BACKSPACE, KeyboardLayouts.symbolsTertiary.rows[2].keys.last().type)
    }

    @Test
    fun secondarySymbolsPageHasRupiahKey() {
        val labels =
            KeyboardLayouts.symbolsSecondary.rows.flatMap { row -> row.keys.map { it.label } }
        assertTrue(labels.contains("Rp"))
        assertTrue(!labels.contains("¢"))
    }

    @Test
    fun backspaceStaysAtConsistentRowAndEdgeAcrossPages() {
        // Backspace sits one row above the bottom row, at the right edge, on every page.
        val lettersBackspace = KeyboardLayouts.letters.rows[3].keys.last()
        val primaryBackspace = KeyboardLayouts.symbols.rows[2].keys.last()
        val secondaryBackspace = KeyboardLayouts.symbolsSecondary.rows[2].keys.last()

        assertEquals(KeyType.BACKSPACE, lettersBackspace.type)
        assertEquals(KeyType.BACKSPACE, primaryBackspace.type)
        assertEquals(KeyType.BACKSPACE, secondaryBackspace.type)
    }

    @Test
    fun symbolsPagesMatchSwiftKeySymbolNavigation() {
        val symbolLabels = KeyboardLayouts.symbols.rows.flatMap { row -> row.keys.map { it.label } }
        val secondaryLabels =
            KeyboardLayouts.symbolsSecondary.rows.flatMap { row -> row.keys.map { it.label } }

        assertEquals(10, KeyboardLayouts.symbols.rows[1].keys.size)
        assertTrue(symbolLabels.containsAll(listOf("@", "#", "£", "&", "_", "=", "%", "{&=")))
        assertEquals(
            KeyType.SYMBOLS_SECONDARY,
            KeyboardLayouts.symbols.rows.last().keys.first().type,
        )
        assertTrue(
            secondaryLabels.containsAll(
                listOf("$", "€", "¥", "©", "™", "~", "¿", "×", "§", "¶", "°")
            )
        )
        assertEquals(4, KeyboardLayouts.symbolsSecondary.rows.size)
        assertEquals(
            KeyType.SYMBOLS_TERTIARY,
            KeyboardLayouts.symbolsSecondary.rows.last().keys.first().type,
        )
    }

    @Test
    fun numberRowPreferenceOnlyAffectsLettersPage() {
        // The Number Row setting toggles the dedicated row on the letters page only;
        // the symbols pages always carry the number row (primary) and omit it (secondary).
        assertEquals(5, KeyboardLayouts.letters.rows.size)
        assertEquals(4, KeyboardLayouts.lettersWithoutNumberRow.rows.size)
        assertEquals(4, KeyboardLayouts.symbols().rows.size)
        assertEquals(
            KeyType.CHAR,
            KeyboardLayouts.symbols().rows.first().keys.first().type,
        )
        assertEquals(4, KeyboardLayouts.symbolsSecondary().rows.size)
        assertEquals(
            KeyType.CHAR,
            KeyboardLayouts.symbolsSecondary().rows.first().keys.first().type,
        )
    }

    @Test
    fun symbolSwitcherRowsStayAlignedAcrossPrimaryAndSecondaryPages() {
        val primary = KeyboardLayouts.symbols()
        val secondary = KeyboardLayouts.symbolsSecondary()

        // Page-switch key anchored to the bottom row on both symbol pages.
        assertEquals(
            primary.rows.lastIndex,
            primary.rows.indexOfFirst { row -> row.keys.first().type == KeyType.SYMBOLS_SECONDARY },
        )
        assertEquals(
            secondary.rows.lastIndex,
            secondary.rows.indexOfFirst {
                row -> row.keys.first().type == KeyType.SYMBOLS_TERTIARY
            },
        )

        // Return-to-letters key anchored to the second row on both symbol pages.
        assertEquals(
            2,
            primary.rows.indexOfFirst { row -> row.keys.first().type == KeyType.LETTERS },
        )
        assertEquals(
            2,
            secondary.rows.indexOfFirst { row -> row.keys.first().type == KeyType.LETTERS },
        )
    }

    @Test
    fun secondarySymbolsPageHasNoNumberRowButKeepsConsistentToggle() {
        val secondary = KeyboardLayouts.symbolsSecondary()
        assertEquals(4, secondary.rows.size)
        assertEquals(KeyType.CHAR, secondary.rows[1].keys.first().type)
        assertEquals(KeyType.LETTERS, secondary.rows[2].keys.first().type)
        assertEquals(KeyType.SYMBOLS_TERTIARY, secondary.rows.last().keys.first().type)
    }

    @Test
    fun numberAlternatesAreSuperscriptThenProperFractions() {
        assertEquals(
            listOf("²", "²⁄₃", "²⁄₄", "²⁄₅", "²⁄₆", "²⁄₇", "²⁄₈", "²⁄₉"),
            NumberAlternates.forDigit(2),
        )
        assertEquals(listOf("⁹"), NumberAlternates.forDigit(9))
        assertEquals(listOf("⁰"), NumberAlternates.forDigit(0))
        assertEquals(9, NumberAlternates.forDigit(1).size)
        assertTrue(NumberAlternates.forLabel("a").isEmpty())
        assertTrue(NumberAlternates.forLabel("Rp").isEmpty())
    }
}
