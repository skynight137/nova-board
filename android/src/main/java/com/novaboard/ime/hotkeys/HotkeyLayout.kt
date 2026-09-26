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
    /** One-tap control-character action, or null for keys whose behaviour is fixed by the row. */
    val action: HotkeyAction? = null,
) {
    ESC("esc", "ESC", false, HotkeyAction.ESC),
    TAB("tab", "TAB", false, HotkeyAction.TAB),
    CTRL("ctrl", "CTRL", true),
    ALT("alt", "ALT", true),
    SHIFT("shift", "SHIFT", true),
    DEL("del", "DEL", false, HotkeyAction.DEL),
    HOME("home", "HOME", false, HotkeyAction.HOME),
    END("end", "END", false, HotkeyAction.END),
    F1("f1", "F1", false, HotkeyAction.F1),
    F2("f2", "F2", false, HotkeyAction.F2),
    F3("f3", "F3", false, HotkeyAction.F3),
    F4("f4", "F4", false, HotkeyAction.F4),
    F5("f5", "F5", false, HotkeyAction.F5),
    F6("f6", "F6", false, HotkeyAction.F6),
    F7("f7", "F7", false, HotkeyAction.F7),
    F8("f8", "F8", false, HotkeyAction.F8),
    F9("f9", "F9", false, HotkeyAction.F9),
    F10("f10", "F10", false, HotkeyAction.F10),
    F11("f11", "F11", false, HotkeyAction.F11),
    F12("f12", "F12", false, HotkeyAction.F12),
    INS("ins", "INS", false, HotkeyAction.INSERT),
    PGUP("pgup", "PGUP", false, HotkeyAction.PGUP),
    PGDN("pgdn", "PGDN", false, HotkeyAction.PGDN),
    CTRL_C("ctrl_c", "^C", false, HotkeyAction.CTRL_C),
    CTRL_Z("ctrl_z", "^Z", false, HotkeyAction.CTRL_Z),
    CTRL_A("ctrl_a", "^A", false, HotkeyAction.CTRL_A),
    CTRL_X("ctrl_x", "^X", false, HotkeyAction.CTRL_X),
    CTRL_V("ctrl_v", "^V", false, HotkeyAction.CTRL_V);

    companion object {
        /**
         * Master list and the default display order. The ^C/^Z/^A/^X/^V keys are deliberately last:
         * they matter to terminal users, everyone else reaches them without scrolling past the
         * familiar keys, and any user can drag them forward in the Hotkey Order page.
         */
        val DEFAULT_ORDER: List<StandardHotkey> = entries.toList()

        /**
         * The fresh-install row shows every standard hotkey, including the one-tap control keys:
         * they are the replacement for the removed Terminal-mode setting, so a user who needs ^C in
         * a web terminal must not have to discover a preference before it works. The row scrolls
         * horizontally, so the extra keys cost no layout height.
         *
         * The added function keys (F1-F4, F6-F12) and INS are the exception: a full function row is
         * only useful to specific power users (IDEs, browsers with F-key shortcuts), so they ship
         * hidden and are ticked on in the Hotkey Order page. Same for upgraders: a stored order is
         * returned verbatim, so newly added keys appear only once chosen.
         */
        private val NEW_KEY_DEFAULTS: Set<StandardHotkey> =
            setOf(
                StandardHotkey.F1,
                StandardHotkey.F2,
                StandardHotkey.F3,
                StandardHotkey.F4,
                StandardHotkey.F6,
                StandardHotkey.F7,
                StandardHotkey.F8,
                StandardHotkey.F9,
                StandardHotkey.F10,
                StandardHotkey.F11,
                StandardHotkey.F12,
                StandardHotkey.INS,
            )

        val DEFAULT_SHOWN: List<StandardHotkey> = DEFAULT_ORDER.filterNot { it in NEW_KEY_DEFAULTS }

        fun fromToken(token: String): StandardHotkey? = entries.firstOrNull { it.token == token }
    }
}

/** Persisted show/hide + order of the standard hotkey buttons. */
object HotkeyLayoutStore {
    /**
     * Returns the shown hotkeys in display order. [raw] is a comma-separated token list of the
     * *shown* hotkeys; hidden ones are simply absent. An empty/corrupt value returns the
     * fresh-install set ([StandardHotkey.DEFAULT_SHOWN]), which includes the one-tap control keys.
     * A stored value is returned verbatim, so hotkeys added by a later version stay hidden until
     * the user ticks them on the Hotkey order page.
     */
    fun parseOrder(raw: String?): List<StandardHotkey> {
        if (raw.isNullOrBlank()) return StandardHotkey.DEFAULT_SHOWN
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
