package com.novaboard.ime.settings

private val booleanPreferenceDefaults =
    mapOf(
        "show_number_row" to true,
        "show_arrow_keys" to true,
        "key_popups" to false,
        "cursor_control" to true,
        "quick_delete" to true,
        "gesture_typing" to true,
        "show_suggestions" to true,
        "language_english" to false,
        "language_indonesian" to false,
        "auto_capitalise" to true,
        "double_space_period" to true,
        "next_word_suggestions" to true,
        "personal_bigram_learning" to true,
        "auto_correct" to false,
        "emoji_suggestions" to true,
        "spell_check" to false,
        "block_offensive_words" to false,
        "dedicated_emoji_key" to true,
        "sound_on_keypress" to false,
        "vibration_on_keypress" to false,
        "image_clipboard_history" to false,
        "clipboard_suggestion" to false,
        "hotkey_lock_enabled" to true,
    )

/** Pure default lookup used by Android storage and JVM preference-contract tests. */
fun defaultBooleanPreference(key: String): Boolean? = booleanPreferenceDefaults[key]

/** Stored emoji font values are intentionally limited to the two renderers the app supports. */
fun normalizeEmojiFont(value: String?): String = if (value == "google") "google" else "system"

/** One-handed mode values: 0 = off, 1 = docked left, 2 = docked right; anything else is off. */
fun normalizeOneHandedMode(value: Int): Int = if (value in 0..2) value else 0
