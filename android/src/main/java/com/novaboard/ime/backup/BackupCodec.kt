package com.novaboard.ime.backup

import org.json.JSONArray
import org.json.JSONObject

/** Thrown when a backup file is not a NovaBoard backup or is malformed. */
class BackupFormatException(message: String) : Exception(message)

/** The contents of a NovaBoard backup: preference values plus the learned personal words. */
data class BackupData(
    val settings: Map<String, Any?>,
    val personalWords: Map<String, Int>,
    val personalBigrams: Map<String, Map<String, Int>> = emptyMap(),
    /** Recently picked emojis, most recent first; empty in backups written before this section. */
    val emojiRecents: List<String> = emptyList(),
    /** Pinned clipboard texts, newest first; empty in backups written before this section. */
    val pinnedClips: List<String> = emptyList(),
    /** When the backup file was created, epoch millis; 0 when unknown. */
    val createdAtMillis: Long = 0L,
    /** Backup format version the file declared; 0 when unknown. */
    val version: Int = 0,
)

/** What a backup contains, for the restore preview shown before anything is applied. */
data class BackupSummary(
    val settingsCount: Int,
    val personalWordsCount: Int,
    val bigramPairsCount: Int,
    val snippetsCount: Int,
    val blockedWordsCount: Int,
    val emojiRecentsCount: Int,
    val pinnedClipsCount: Int,
    val createdAtMillis: Long,
    val version: Int,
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
    // Sanity bound against a malformed/hostile file, not a product limit: the
    // user-chosen dictionary cap is enforced when the backup is applied.
    private const val MAX_PERSONAL_WORDS = 200_000
    private const val MAX_EMOJI_RECENTS = 64
    private const val MAX_PINNED_CLIPS = 512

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
        val bigrams = JSONObject()
        for ((previous, nexts) in data.personalBigrams) {
            val inner = JSONObject()
            for ((next, count) in nexts) inner.put(next, count)
            bigrams.put(previous, inner)
        }
        val root = JSONObject()
        root.put("format", FORMAT_TAG)
        root.put("version", FORMAT_VERSION)
        root.put("createdAt", createdAtMillis)
        root.put("settings", settings)
        root.put("personalWords", words)
        root.put("personalBigrams", bigrams)
        root.put("emojiRecents", JSONArray(data.emojiRecents))
        root.put("pinnedClips", JSONArray(data.pinnedClips))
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
        // Optional section (absent in backups written before pair learning existed).
        val bigramsJson = root.optJSONObject("personalBigrams") ?: JSONObject()
        val bigrams = mutableMapOf<String, Map<String, Int>>()
        val previousKeys = bigramsJson.keys()
        while (previousKeys.hasNext() && bigrams.size < MAX_PERSONAL_WORDS) {
            val previous = previousKeys.next()
            val inner = bigramsJson.optJSONObject(previous) ?: continue
            val nexts = mutableMapOf<String, Int>()
            val nextKeys = inner.keys()
            while (nextKeys.hasNext()) {
                val next = nextKeys.next()
                val count = inner.optInt(next, 0)
                if (next.length >= 2 && count > 0) nexts[next] = count
            }
            if (previous.length >= 2 && nexts.isNotEmpty()) bigrams[previous] = nexts
        }
        // Optional section (absent in backups written before recents joined the backup).
        val recentsJson = root.optJSONArray("emojiRecents") ?: JSONArray()
        val recents = mutableListOf<String>()
        for (i in 0 until minOf(recentsJson.length(), MAX_EMOJI_RECENTS)) {
            val emoji = recentsJson.optString(i)
            if (emoji.isNotEmpty() && emoji !in recents) recents.add(emoji)
        }
        val clipsJson = root.optJSONArray("pinnedClips") ?: JSONArray()
        val clips = mutableListOf<String>()
        for (i in 0 until minOf(clipsJson.length(), MAX_PINNED_CLIPS)) {
            val clip = clipsJson.optString(i)
            if (clip.isNotEmpty() && clip !in clips) clips.add(clip)
        }
        return BackupData(
            settings,
            words,
            bigrams,
            emojiRecents = recents,
            pinnedClips = clips,
            createdAtMillis = root.optLong("createdAt", 0L),
            version = version,
        )
    }

    /**
     * Counts what [data] would restore, for the preview dialog. Snippets and blocked
     * words travel inside the settings section as JSON strings, so they are counted
     * by parsing those values; malformed values count as zero rather than failing.
     */
    fun summarize(data: BackupData): BackupSummary {
        val snippets =
            (data.settings[com.novaboard.ime.AppConfig.SNIPPETS] as? String)?.let {
                runCatching { JSONObject(it).length() }.getOrDefault(0)
            } ?: 0
        val blocked =
            (data.settings[com.novaboard.ime.AppConfig.BLOCKED_WORDS] as? String)?.let {
                runCatching { org.json.JSONArray(it).length() }.getOrDefault(0)
            } ?: 0
        return BackupSummary(
            settingsCount = data.settings.size,
            personalWordsCount = data.personalWords.size,
            bigramPairsCount = data.personalBigrams.values.sumOf { it.size },
            snippetsCount = snippets,
            blockedWordsCount = blocked,
            emojiRecentsCount = data.emojiRecents.size,
            pinnedClipsCount = data.pinnedClips.size,
            createdAtMillis = data.createdAtMillis,
            version = data.version,
        )
    }
}
