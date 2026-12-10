package com.novaboard.ime.backup

import android.content.Context
import com.novaboard.ime.settings.KeyboardPreferences
import org.json.JSONArray

/**
 * Persists a set of lowercase words (the user blocklist, the autocorrect exception
 * list) as a JSON array under a preference key, following [PersonalDictionaryStore]'s
 * pattern: the IME service and the settings screens share the format, and the service
 * watches the key to reload live. Stored as a plain settings value, so the sets travel
 * in backups automatically.
 */
object WordSetStore {

    fun load(context: Context, key: String): Set<String> =
        decode(KeyboardPreferences.snapshotSettings(context)[key] as? String)

    fun save(context: Context, key: String, words: Set<String>) {
        KeyboardPreferences.applySettings(context, mapOf(key to encode(words)))
    }

    /**
     * Normalises a word typed into an Add dialog on a curation page, or null when it
     * cannot be a suggestion word: at least two characters, no whitespace, and at
     * least one letter. Stored lowercase, like every learned/blocked word.
     */
    fun normalizeWord(raw: String): String? {
        val word = raw.trim().lowercase()
        return word.takeIf {
            it.length >= 2 && it.none { c -> c.isWhitespace() } && it.any { c -> c.isLetter() }
        }
    }

    /** Serialises [words] as the JSON array stored under the preference key. */
    fun encode(words: Set<String>): String {
        val json = JSONArray()
        for (word in words.sorted()) json.put(word)
        return json.toString()
    }

    /** Parses the stored JSON array; anything unusable is dropped, never fatal. */
    fun decode(raw: String?): Set<String> {
        if (raw.isNullOrBlank()) return emptySet()
        return runCatching {
                val json = JSONArray(raw)
                buildSet {
                    for (i in 0 until json.length()) {
                        val entry = json.opt(i) as? String ?: continue
                        val word = entry.trim().lowercase()
                        if (word.length >= 2 && word.any { it.isLetter() }) add(word)
                    }
                }
            }
            .getOrDefault(emptySet())
    }
}
