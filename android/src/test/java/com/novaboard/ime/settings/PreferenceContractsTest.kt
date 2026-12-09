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
        assertEquals(false, defaultBooleanPreference(AppConfig.IMAGE_CLIPBOARD_HISTORY))
        assertEquals(null, defaultBooleanPreference(AppConfig.CLEAR_TYPING_DATA))
    }

    @Test
    fun emojiFontNormalizationFailsClosedToSystem() {
        assertEquals("system", normalizeEmojiFont(null))
        assertEquals("system", normalizeEmojiFont("unsupported"))
        assertEquals("system", normalizeEmojiFont("system"))
        assertEquals("google", normalizeEmojiFont("google"))
    }
}
