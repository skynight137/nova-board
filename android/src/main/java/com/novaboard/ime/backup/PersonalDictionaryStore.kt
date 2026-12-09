package com.novaboard.ime.backup

import android.content.Context
import com.novaboard.ime.AppConfig
import com.novaboard.ime.settings.KeyboardPreferences
import org.json.JSONObject

/**
 * Persists the suggestion engine's learned words in the shared preferences, as a JSON object of
 * word -> count under [AppConfig.PERSONAL_DICTIONARY]. Both the IME service (which learns) and the
 * settings screen (which backs up / restores) go through here, so the two never disagree about the
 * format; the service also watches the key and reloads when an import replaces it.
 */
object PersonalDictionaryStore {

    fun load(context: Context): Map<String, Int> {
        val raw =
            KeyboardPreferences.snapshotSettings(context)[AppConfig.PERSONAL_DICTIONARY] as? String
                ?: return emptyMap()
        return runCatching {
                val json = JSONObject(raw)
                buildMap {
                    val keys = json.keys()
                    while (keys.hasNext()) {
                        val word = keys.next()
                        val count = json.optInt(word, 0)
                        if (word.length >= 2 && count > 0) put(word, count)
                    }
                }
            }
            .getOrDefault(emptyMap())
    }

    fun save(context: Context, words: Map<String, Int>) {
        val json = JSONObject()
        for ((word, count) in words) json.put(word, count)
        KeyboardPreferences.applySettings(
            context,
            mapOf(AppConfig.PERSONAL_DICTIONARY to json.toString()),
        )
    }

    fun clear(context: Context) {
        save(context, emptyMap())
    }
}
