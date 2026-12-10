package com.novaboard.ime.settings

import com.novaboard.ime.AppConfig
import org.junit.Assert.assertEquals
import org.junit.Test

class PreferenceContractsTest {
    @Test
    fun retainedBooleanPreferencesHaveExplicitDefaults() {
        assertEquals(true, defaultBooleanPreference(AppConfig.SHOW_NUMBER_ROW))
        assertEquals(false, defaultBooleanPreference(AppConfig.KEY_POPUPS))
        assertEquals(true, defaultBooleanPreference(AppConfig.QUICK_DELETE))
        assertEquals(true, defaultBooleanPreference(AppConfig.GESTURE_TYPING))
        assertEquals(true, defaultBooleanPreference(AppConfig.SHOW_SUGGESTIONS))
        assertEquals(false, defaultBooleanPreference(AppConfig.LANGUAGE_ENGLISH))
        assertEquals(false, defaultBooleanPreference(AppConfig.LANGUAGE_INDONESIAN))
        assertEquals(true, defaultBooleanPreference(AppConfig.AUTO_CAPITALISE))
        assertEquals(true, defaultBooleanPreference(AppConfig.DOUBLE_SPACE_PERIOD))
        assertEquals(true, defaultBooleanPreference(AppConfig.NEXT_WORD_SUGGESTIONS))
        assertEquals(false, defaultBooleanPreference(AppConfig.AUTO_CORRECT))
        assertEquals(true, defaultBooleanPreference(AppConfig.EMOJI_SUGGESTIONS))
        assertEquals(false, defaultBooleanPreference(AppConfig.SPELL_CHECK))
        assertEquals(false, defaultBooleanPreference(AppConfig.BLOCK_OFFENSIVE_WORDS))
        assertEquals(false, defaultBooleanPreference(AppConfig.CLIPBOARD_SUGGESTION))
        assertEquals(true, defaultBooleanPreference(AppConfig.PERSONAL_BIGRAM_LEARNING))
        assertEquals(false, defaultBooleanPreference(AppConfig.IMAGE_CLIPBOARD_HISTORY))
        assertEquals(null, defaultBooleanPreference(AppConfig.CLEAR_TYPING_DATA))
    }

    @Test
    fun oneHandedModeNormalizesToTheThreeDockingValues() {
        assertEquals(0, normalizeOneHandedMode(0))
        assertEquals(1, normalizeOneHandedMode(1))
        assertEquals(2, normalizeOneHandedMode(2))
        assertEquals(0, normalizeOneHandedMode(3))
        assertEquals(0, normalizeOneHandedMode(-1))
    }

    @Test
    fun emojiFontNormalizationFailsClosedToSystem() {
        assertEquals("system", normalizeEmojiFont(null))
        assertEquals("system", normalizeEmojiFont("unsupported"))
        assertEquals("system", normalizeEmojiFont("system"))
        assertEquals("google", normalizeEmojiFont("google"))
    }
}
