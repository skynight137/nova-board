package com.novaboard.ime.backup

import org.json.JSONObject

/** Thrown when a backup file is not a NovaBoard backup or is malformed. */
class BackupFormatException(message: String) : Exception(message)

/** The contents of a NovaBoard backup: preference values plus the learned personal words. */
data class BackupData(
    val settings: Map<String, Any?>,
    val personalWords: Map<String, Int>,
)

/**
 * Serializes [BackupData] to and from the backup JSON document:
 *
 *     {"format":"novaboard-backup","version":1,"createdAt":<millis>,
 *      "settings":{...},"personalWords":{"word":count,...}}
 *
 * Settings values keep their JSON-native types (Boolean / Number / String); numeric coercion back
 * to each preference's stored type happens when the values are applied (see
 * KeyboardPreferences.applySettings).
 */
object BackupCodec {

    const val FORMAT_TAG = "novaboard-backup"
    const val FORMAT_VERSION = 1
    private const val MAX_PERSONAL_WORDS = 5000

    fun encode(data: BackupData, createdAtMillis: Long): String {
        val settings = JSONObject()
        for ((key, value) in data.settings) {
            when (value) {
                is Boolean -> settings.put(key, value)
                is Int -> settings.put(key, value)
                is Long -> settings.put(key, value)
                is Float -> settings.put(key, value.toDouble())
                is Double -> settings.put(key, value)
                is String -> settings.put(key, value)
                else -> Unit
            }
        }
        val words = JSONObject()
        for ((word, count) in data.personalWords) words.put(word, count)
        val root = JSONObject()
        root.put("format", FORMAT_TAG)
        root.put("version", FORMAT_VERSION)
        root.put("createdAt", createdAtMillis)
        root.put("settings", settings)
        root.put("personalWords", words)
        return root.toString()
    }

    fun decode(text: String): BackupData {
        val root =
            try {
                JSONObject(text)
            } catch (e: Exception) {
                throw BackupFormatException("not a JSON document")
            }
        if (root.optString("format") != FORMAT_TAG) {
            throw BackupFormatException("missing NovaBoard backup format tag")
        }
        val version = root.optInt("version", -1)
        if (version < 1 || version > FORMAT_VERSION) {
            throw BackupFormatException("unsupported backup version: $version")
        }
        val settingsJson = root.optJSONObject("settings") ?: JSONObject()
        val settings = mutableMapOf<String, Any?>()
        val settingKeys = settingsJson.keys()
        while (settingKeys.hasNext()) {
            val key = settingKeys.next()
            when (val value = settingsJson.opt(key)) {
                is Boolean,
                is String,
                is Int,
                is Long,
                is Double -> settings[key] = value
                is Number -> settings[key] = value
                else -> Unit
            }
        }
        val wordsJson = root.optJSONObject("personalWords") ?: JSONObject()
        val words = mutableMapOf<String, Int>()
        val wordKeys = wordsJson.keys()
        while (wordKeys.hasNext() && words.size < MAX_PERSONAL_WORDS) {
            val word = wordKeys.next()
            val count = wordsJson.optInt(word, 0)
            if (word.length >= 2 && count > 0) words[word] = count
        }
        return BackupData(settings, words)
    }
}
