package com.novaboard.ime.emoji

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class EmojiSupportTest {

    private fun item(emoji: String, category: EmojiCategory) =
        EmojiItem(emoji, "name-$emoji", category, false)

    @Test
    fun selectSupportedKeepsOnlyGlyphPassingEmoji() {
        val emojis = listOf("😀", "🫥", "🚩")

        val supported = EmojiSupport.selectSupported(emojis) { it != "🫥" }

        assertEquals(setOf("😀", "🚩"), supported)
    }

    @Test
    fun groupByCategoryOmitsEmptyCategoriesAndPreservesOrder() {
        val items =
            listOf(
                item("😀", EmojiCategory.SMILEYS),
                item("🍔", EmojiCategory.FOOD),
                item("😂", EmojiCategory.SMILEYS),
            )

        val grouped = EmojiSupport.groupByCategory(items)

        assertEquals(listOf(EmojiCategory.SMILEYS, EmojiCategory.FOOD), grouped.keys.toList())
        assertEquals(listOf("😀", "😂"), grouped[EmojiCategory.SMILEYS]!!.map { it.emoji })
        assertFalse(grouped.containsKey(EmojiCategory.FLAGS))
    }

    @Test
    fun groupingTheFullDatasetCoversEveryCategory() {
        // Pins that the pure pipeline over the real dataset is total: every
        // category survives grouping when nothing is filtered out. (The
        // device-backed glyph test itself needs an Android font and is
        // verified on the emulator instead.)
        val grouped = EmojiSupport.groupByCategory(EMOJI_ITEMS)

        assertEquals(EmojiCategory.DISPLAY_ORDER.toSet(), grouped.keys)
        assertEquals(EMOJI_ITEMS.size, grouped.values.sumOf { it.size })
    }
}
