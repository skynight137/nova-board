package com.novaboard.ime.hotkeys

import android.content.Context
import com.novaboard.ime.AppConfig
import com.novaboard.ime.settings.KeyboardPreferences

/** A single recorded hotkey step: the modifier metaState captured with the action. */
data class MacroStep(val meta: Int, val action: HotkeyAction)

/** A saved, replayable key combination. */
data class HotkeyMacro(val id: String, val label: String, val steps: List<MacroStep>)

/**
 * Persists user macros as an encoded string in [AppConfig.HOTKEY_MACROS]. The format is
 * deliberately dependency-free (no JSON parser) so it stays trivially testable on the JVM:
 * `id|label|m1:a1,m2:a2;id2|label2|...` where `m` is the metaState int and `a` is the
 * [HotkeyAction] name. Labels are sanitized so they cannot contain the delimiters.
 */
object HotkeyMacroStore {
    private fun encode(macros: List<HotkeyMacro>): String =
        macros.joinToString(";") { m ->
            val label = m.label.replace(Regex("[|;,]"), "_")
            val steps = m.steps.joinToString(",") { "${it.meta}:${it.action.name}" }
            "${m.id}|${label}|${steps}"
        }

    private fun decode(raw: String?): List<HotkeyMacro> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(";").mapNotNull { part ->
            val segs = part.split("|")
            if (segs.size < 3) return@mapNotNull null
            val id = segs[0]
            val label = segs[1]
            val steps =
                segs[2].split(",").mapNotNull { st ->
                    val kv = st.split(":")
                    if (kv.size != 2) return@mapNotNull null
                    val meta = kv[0].toIntOrNull() ?: return@mapNotNull null
                    val action =
                        HotkeyAction.entries.firstOrNull { it.name == kv[1] }
                            ?: return@mapNotNull null
                    MacroStep(meta, action)
                }
            HotkeyMacro(id, label, steps)
        }
    }

    fun getMacros(context: Context): List<HotkeyMacro> =
        decode(KeyboardPreferences.getHotkeyMacros(context))

    fun saveMacro(context: Context, macro: HotkeyMacro) {
        val existing = getMacros(context).toMutableList()
        existing.removeIf { it.id == macro.id }
        existing.add(macro)
        KeyboardPreferences.setHotkeyMacros(context, encode(existing))
    }

    fun deleteMacro(context: Context, id: String) {
        KeyboardPreferences.setHotkeyMacros(
            context,
            encode(getMacros(context).filter { it.id != id }),
        )
    }
}
