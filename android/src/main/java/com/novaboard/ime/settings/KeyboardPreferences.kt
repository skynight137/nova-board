package com.novaboard.ime.settings

import android.content.Context
import com.novaboard.ime.AppConfig

object KeyboardPreferences {
    private const val PREFS = "novaboard_prefs"

    fun getBoolean(context: Context, key: String): Boolean =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(key, defaultBooleanPreference(key) ?: false)

    fun setBoolean(context: Context, key: String, value: Boolean) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(key, value)
            .apply()
    }

    fun getKeyboardHeightScale(context: Context): Int =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(AppConfig.KEYBOARD_HEIGHT_SCALE, AppConfig.DEFAULT_KEYBOARD_HEIGHT_SCALE)
            .coerceIn(80, 120)

    /** Saved left-to-right order of toolbar tools (clipboard/hotkeys/voice/gif/emoji). */
    fun getToolbarOrder(context: Context): List<String> {
        val raw =
            context
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(AppConfig.TOOLBAR_ORDER, null)
        return if (raw.isNullOrBlank()) {
            emptyList()
        } else {
            raw.split(",").filter { it.isNotEmpty() }
        }
    }

    fun setToolbarOrder(context: Context, order: List<String>) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(AppConfig.TOOLBAR_ORDER, order.joinToString(","))
            .apply()
    }

    fun setKeyboardHeightScale(context: Context, value: Int) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putInt(AppConfig.KEYBOARD_HEIGHT_SCALE, value.coerceIn(80, 120))
            .apply()
    }

    fun getEmojiFont(context: Context): String =
        normalizeEmojiFont(
            context
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(AppConfig.EMOJI_FONT, "system")
        )

    fun setEmojiFont(context: Context, value: String) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(AppConfig.EMOJI_FONT, normalizeEmojiFont(value))
            .apply()
    }

    fun isIncognitoMode(context: Context): Boolean =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(AppConfig.INCOGNITO_MODE, false)

    fun setIncognitoMode(context: Context, enabled: Boolean) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(AppConfig.INCOGNITO_MODE, enabled)
            .apply()
    }

    fun reset(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }

    /** Saved show/hide + left-to-right order of the standard hotkey buttons (excludes LOCK). */
    fun getHotkeyOrder(context: Context): String? =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(AppConfig.HOTKEY_ORDER, null)

    fun setHotkeyOrder(context: Context, value: String) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(AppConfig.HOTKEY_ORDER, value)
            .apply()
    }

    /**
     * Saved user macros as an encoded string (see [com.novaboard.ime.hotkeys.HotkeyMacroStore]).
     */
    fun getHotkeyMacros(context: Context): String? =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(AppConfig.HOTKEY_MACROS, null)

    fun setHotkeyMacros(context: Context, value: String) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(AppConfig.HOTKEY_MACROS, value)
            .apply()
    }
}
