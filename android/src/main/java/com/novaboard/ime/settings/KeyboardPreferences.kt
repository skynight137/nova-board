package com.novaboard.ime.settings

import android.content.Context
import androidx.core.content.edit
import com.novaboard.ime.AppConfig

/** User-selectable row budgets (index = stored value). Default index 2 = 40 (historical cap). */
val CLIPBOARD_SIZE_CHOICES = listOf(10, 20, 40, 60, 80, 100)

/** User-selectable lifetimes in days; 0 = keep forever. Index = stored value. */
val CLIPBOARD_AGE_CHOICES = listOf(0, 1, 3, 7, 30, 90)

object KeyboardPreferences {
    private const val PREFS = "novaboard_prefs"

    fun getBoolean(context: Context, key: String): Boolean =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(key, defaultBooleanPreference(key) ?: false)

    /**
     * Unpinned clipboard row budget; stored as index into the ladder in [CLIPBOARD_SIZE_CHOICES].
     */
    fun getClipboardMaxItems(context: Context): Int =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(AppConfig.CLIPBOARD_MAX_ITEMS, AppConfig.DEFAULT_CLIPBOARD_MAX_ITEMS_INDEX)
            .coerceIn(0, CLIPBOARD_SIZE_CHOICES.lastIndex)

    fun setClipboardMaxItemsIndex(context: Context, index: Int) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit {
                putInt(
            AppConfig.CLIPBOARD_MAX_ITEMS,
            index.coerceIn(0, CLIPBOARD_SIZE_CHOICES.lastIndex),
        )
            }
    }

    /** One-handed docking: [AppConfig.ONE_HANDED_OFF] / LEFT / RIGHT. */
    fun getOneHandedMode(context: Context): Int =
        normalizeOneHandedMode(
            context
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getInt(AppConfig.ONE_HANDED_MODE, AppConfig.ONE_HANDED_OFF)
        )

    /** Learned-word cap chosen by the user; 0 means unlimited. */
    fun getPersonalDictionaryLimit(context: Context): Int =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(
                AppConfig.PERSONAL_DICTIONARY_LIMIT,
                AppConfig.DEFAULT_PERSONAL_DICTIONARY_LIMIT,
            )

    fun setPersonalDictionaryLimit(context: Context, limit: Int) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            putInt(AppConfig.PERSONAL_DICTIONARY_LIMIT, limit.coerceAtLeast(0))
        }
    }

    fun setOneHandedMode(context: Context, mode: Int) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit {
                putInt(AppConfig.ONE_HANDED_MODE, normalizeOneHandedMode(mode))
            }
    }

    /** Collapsed Settings-home section keys; null when the user never toggled a section. */
    fun getCollapsedSections(context: Context): Set<String>? =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getStringSet(AppConfig.SETTINGS_COLLAPSED_SECTIONS, null)

    fun setCollapsedSections(context: Context, collapsed: Set<String>) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit {
                putStringSet(AppConfig.SETTINGS_COLLAPSED_SECTIONS, collapsed)
            }
    }

    /** Days an unpinned clip survives untouched; stored as index into [CLIPBOARD_AGE_CHOICES]. */
    fun getClipboardMaxAgeDays(context: Context): Int =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getInt(AppConfig.CLIPBOARD_MAX_AGE_DAYS, AppConfig.DEFAULT_CLIPBOARD_MAX_AGE_INDEX)
            .coerceIn(0, CLIPBOARD_AGE_CHOICES.lastIndex)

    fun setClipboardMaxAgeIndex(context: Context, index: Int) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit {
                putInt(
            AppConfig.CLIPBOARD_MAX_AGE_DAYS,
            index.coerceIn(0, CLIPBOARD_AGE_CHOICES.lastIndex),
        )
            }
    }

    fun setBoolean(context: Context, key: String, value: Boolean) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit {
                putBoolean(key, value)
            }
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
            .edit {
                putString(AppConfig.TOOLBAR_ORDER, order.joinToString(","))
            }
    }

    fun setKeyboardHeightScale(context: Context, value: Int) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit {
                putInt(AppConfig.KEYBOARD_HEIGHT_SCALE, value.coerceIn(80, 120))
            }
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
            .edit {
                putString(AppConfig.EMOJI_FONT, normalizeEmojiFont(value))
            }
    }

    fun isIncognitoMode(context: Context): Boolean =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(AppConfig.INCOGNITO_MODE, false)

    fun setIncognitoMode(context: Context, enabled: Boolean) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit {
                putBoolean(AppConfig.INCOGNITO_MODE, enabled)
            }
    }

    fun reset(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { clear() }
    }

    /** Every stored entry, for backup export (callers filter out transient keys). */
    fun snapshotSettings(context: Context): Map<String, Any?> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).all.toMap()

    /**
     * Writes [values] over the current settings (backup import). Values are coerced to the type of
     * the entry already stored under the same key when there is one — SharedPreferences reads are
     * strictly typed, so writing a Long where an Int was read back would crash the reader. Unknown
     * value types are skipped.
     */
    fun applySettings(context: Context, values: Map<String, Any?>) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val existing = prefs.all
        prefs.edit {
            for ((key, value) in values) {
                when (value) {
                    is Boolean -> putBoolean(key, value)
                    is String -> putString(key, value)
                    is Int -> putInt(key, value)
                    is Long ->
                        if (existing[key] is Int) putInt(key, value.toInt())
                        else putLong(key, value)
                    is Float -> putFloat(key, value)
                    is Double ->
                        if (existing[key] is Float) putFloat(key, value.toFloat())
                        else if (existing[key] is Int) putInt(key, value.toInt())
                        else if (existing[key] is Long) putLong(key, value.toLong())
                        else putFloat(key, value.toFloat())
                    else -> Unit
                }
            }
        }
    }

    /** Saved show/hide + left-to-right order of the standard hotkey buttons (excludes LOCK). */
    fun getHotkeyOrder(context: Context): String? =
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(AppConfig.HOTKEY_ORDER, null)

    fun setHotkeyOrder(context: Context, value: String) {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit {
                putString(AppConfig.HOTKEY_ORDER, value)
            }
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
            .edit {
                putString(AppConfig.HOTKEY_MACROS, value)
            }
    }
}
