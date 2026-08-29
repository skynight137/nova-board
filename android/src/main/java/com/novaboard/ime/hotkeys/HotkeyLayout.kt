package com.novaboard.ime.hotkeys

import android.content.Context
import com.novaboard.ime.AppConfig
import com.novaboard.ime.settings.KeyboardPreferences

/**
 * The standard, non-macro hotkey buttons that can be shown, hidden, and reordered on the hotkey
 * row. LOCK is intentionally excluded here — its visibility is controlled by the dedicated
 * lock-combo setting ([AppConfig.HOTKEY_LOCK_ENABLED]) rather than the reorder list.
 */
enum class StandardHotkey(
    val token: String,
    val label: String,
    val isModifier: Boolean,
) {
    ESC("esc", "ESC", false),
    TAB("tab", "TAB", false),
    CTRL("ctrl", "CTRL", true),
    ALT("alt", "ALT", true),
    SHIFT("shift", "SHIFT", true),
    DEL("del", "DEL", false),
    HOME("home", "HOME", false),
    END("end", "END", false),
    F5("f5", "F5", false),
    PGUP("pgup", "PGUP", false),
    PGDN("pgdn", "PGDN", false);

    companion object {
        /** Master list and the default display order. */
        val DEFAULT_ORDER: List<StandardHotkey> = entries.toList()

        fun fromToken(token: String): StandardHotkey? = entries.firstOrNull { it.token == token }
    }
}

/** Persisted show/hide + order of the standard hotkey buttons. */
object HotkeyLayoutStore {
    /**
     * Returns the shown hotkeys in display order. [raw] is a comma-separated token list of the
     * *shown* hotkeys; hidden ones are simply absent. An empty/corrupt value returns every standard
     * hotkey (all shown), mirroring a fresh install.
     */
    fun parseOrder(raw: String?): List<StandardHotkey> {
        if (raw.isNullOrBlank()) return StandardHotkey.DEFAULT_ORDER
        val tokens = raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        return tokens.mapNotNull { StandardHotkey.fromToken(it) }
    }

    fun serializeOrder(order: List<StandardHotkey>): String = order.joinToString(",") { it.token }

    fun getOrder(context: Context): List<StandardHotkey> =
        parseOrder(KeyboardPreferences.getHotkeyOrder(context))

    fun setOrder(context: Context, order: List<StandardHotkey>) {
        KeyboardPreferences.setHotkeyOrder(context, serializeOrder(order))
    }
}
