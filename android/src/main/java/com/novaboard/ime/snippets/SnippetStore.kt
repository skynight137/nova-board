package com.novaboard.ime.snippets

import android.content.Context
import com.novaboard.ime.AppConfig
import com.novaboard.ime.settings.KeyboardPreferences
import org.json.JSONObject

/**
 * User-defined text-expansion snippets: a short code typed as a word expands to a longer
 * text when the word is finished (see SuggestionController.finishWord). Stored as one JSON
 * object (code -> expansion) in the app preferences; the Settings page edits it through
 * this store.
 */
object SnippetStore {

    /** How many snippets are kept; decode keeps the first [MAX_SNIPPETS] valid entries. */
    const val MAX_SNIPPETS = 200

    fun load(context: Context): Map<String, String> =
        decode(KeyboardPreferences.snapshotSettings(context)[AppConfig.SNIPPETS] as? String)

    fun save(context: Context, snippets: Map<String, String>) {
        KeyboardPreferences.applySettings(context, mapOf(AppConfig.SNIPPETS to encode(snippets)))
    }

    /** Serialises snippets as {"code":"expansion",...}. */
    fun encode(snippets: Map<String, String>): String {
        val json = JSONObject()
        for ((code, expansion) in snippets) json.put(code, expansion)
        return json.toString()
    }

    /** Parses stored snippets; entries the typing tracker could never produce are dropped. */
    fun decode(raw: String?): Map<String, String> {
        if (raw == null) return emptyMap()
        return runCatching {
                val json = JSONObject(raw)
                buildMap {
                    val keys = json.keys()
                    while (keys.hasNext() && size < MAX_SNIPPETS) {
                        val code = keys.next()
                        val expansion = json.optString(code, "")
                        if (isValidCode(code) && expansion.isNotBlank()) put(code, expansion)
                    }
                }
            }
            .getOrDefault(emptyMap())
    }

    /**
     * A code must be a single tracked "word": at least two characters, no whitespace, and
     * none of the characters that finish a word (space, comma, and the word-boundary set),
     * otherwise the expansion could never trigger.
     */
    fun isValidCode(code: String): Boolean =
        code.length >= 2 &&
            code.none { it.isWhitespace() || it == ',' || it in AppConfig.WORD_BOUNDARY_CHARS }

    /** Display order for the management screen: alphabetical by code. */
    fun sortedEntries(snippets: Map<String, String>): List<Pair<String, String>> =
        snippets.entries.sortedBy { it.key }.map { it.key to it.value }
}
