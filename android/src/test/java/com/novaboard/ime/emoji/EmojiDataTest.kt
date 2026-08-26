package com.novaboard.ime.emoji

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EmojiDataTest {
    @Test
    fun datasetIsPopulated() {
        assertTrue(EMOJI_ITEMS.isNotEmpty())
        assertEquals(EmojiCategory.DISPLAY_ORDER.toSet(), EMOJI_BY_CATEGORY.keys)
    }

    @Test
    fun skinToneFlagReflectsPeopleCategory() {
        val wave = EMOJI_ITEMS.first { it.emoji == "\ud83d\udc4b" }
        assertTrue(wave.supportsTone)
        val smile = EMOJI_ITEMS.first { it.emoji == "\ud83d\ude00" }
        assertFalse(smile.supportsTone)
    }

    @Test
    fun withSkinToneComposesModifierAfterBase() {
        assertEquals("\ud83d\udc4b\ud83c\udffb", withSkinTone("\ud83d\udc4b", 0))
        assertEquals("\ud83d\udc4b\ud83c\udfff", withSkinTone("\ud83d\udc4b", 4))
        assertEquals("\ud83d\udc4b", withSkinTone("\ud83d\udc4b", 99))
    }
}
