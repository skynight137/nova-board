package com.novaboard.ime.backup

import android.content.Context
import com.novaboard.ime.AppConfig
import com.novaboard.ime.settings.KeyboardPreferences
import org.json.JSONObject

/**
 * Persists the suggestion engine's learned words in the shared preferences, as a JSON object of
 * word -> count under [AppConfig.PERSONAL_DICTIONARY]. Both the IME service (which learns) and the
 * settings screens (which back up / restore and manage the words) go through here, so they never
 * disagree about the format; the service also watches the key and reloads when it changes.
 */
object PersonalDictionaryStore {

    fun load(context: Context): Map<String, Int> =
        decode(
            KeyboardPreferences.snapshotSettings(context)[AppConfig.PERSONAL_DICTIONARY] as? String
        )

    fun save(context: Context, words: Map<String, Int>) {
        // The user-chosen cap holds on every write path (manual add, restore),
        // not just in the engine; 0 means unlimited.
        val limit = KeyboardPreferences.getPersonalDictionaryLimit(context)
        val trimmed =
            if (limit <= 0 || words.size <= limit) words
            else
                words.entries
                    .sortedByDescending { it.value }
                    .take(limit)
                    .associate { it.key to it.value }
        KeyboardPreferences.applySettings(
            context,
            mapOf(AppConfig.PERSONAL_DICTIONARY to encode(trimmed)),
        )
    }

    fun clear(context: Context) {
        save(context, emptyMap())
    }

    /** Serialises [words] as the JSON object stored under the preference key. */
    fun encode(words: Map<String, Int>): String {
        val json = JSONObject()
        for ((word, count) in words) json.put(word, count)
        return json.toString()
    }

    /**
     * Parses the stored JSON back into word -> count. Anything unusable (missing, malformed,
     * too-short words, non-positive counts) is dropped rather than failing the load.
     */
    fun decode(raw: String?): Map<String, Int> {
        if (raw == null) return emptyMap()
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

    /**
     * Count given to a word added manually on the management screen: like a word
     * typed ten times, so an explicit add outranks incidental learning.
     */
    const val MANUAL_ADD_COUNT = 50

    /** [words] with [word] added (or boosted to at least the manual-add count). */
    fun addWord(words: Map<String, Int>, word: String): Map<String, Int> =
        words + (word to maxOf(words[word] ?: 0, MANUAL_ADD_COUNT))

    /** [bigrams] with every pair involving [word] removed (blocking a word purges it). */
    fun purgeFromBigrams(
        bigrams: Map<String, Map<String, Int>>,
        word: String,
    ): Map<String, Map<String, Int>> =
        bigrams
            .filterKeys { it != word }
            .mapValues { (_, nexts) -> nexts - word }
            .filterValues { it.isNotEmpty() }

    /** Display order for the management screen: most-used words first, ties alphabetical. */
    fun sortedEntries(words: Map<String, Int>): List<Pair<String, Int>> =
        words.entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .map { it.key to it.value }

    /**
     * Display order for the pairs management screen: strongest pairs first, ties
     * alphabetical by previous then next word. Each entry is (previous, next, count).
     */
    fun sortedBigramEntries(
        bigrams: Map<String, Map<String, Int>>
    ): List<Triple<String, String, Int>> =
        bigrams
            .flatMap { (previous, nexts) ->
                nexts.map { (next, count) -> Triple(previous, next, count) }
            }
            .sortedWith(
                compareByDescending<Triple<String, String, Int>> { it.third }
                    .thenBy { it.first }
                    .thenBy { it.second }
            )

    fun loadBigrams(context: Context): Map<String, Map<String, Int>> =
        decodeBigrams(
            KeyboardPreferences.snapshotSettings(context)[AppConfig.PERSONAL_BIGRAMS] as? String
        )

    fun saveBigrams(context: Context, bigrams: Map<String, Map<String, Int>>) {
        KeyboardPreferences.applySettings(
            context,
            mapOf(AppConfig.PERSONAL_BIGRAMS to encodeBigrams(bigrams)),
        )
    }

    /** Serialises learned word pairs as {"previous":{"next":count,...},...}. */
    fun encodeBigrams(bigrams: Map<String, Map<String, Int>>): String {
        val json = JSONObject()
        for ((previous, nexts) in bigrams) {
            val inner = JSONObject()
            for ((next, count) in nexts) inner.put(next, count)
            json.put(previous, inner)
        }
        return json.toString()
    }

    /** Parses stored word pairs; malformed or unusable entries are dropped like in [decode]. */
    fun decodeBigrams(raw: String?): Map<String, Map<String, Int>> {
        if (raw == null) return emptyMap()
        return runCatching {
                val json = JSONObject(raw)
                buildMap {
                    val previousKeys = json.keys()
                    while (previousKeys.hasNext()) {
                        val previous = previousKeys.next()
                        val inner = json.optJSONObject(previous) ?: continue
                        val nexts = buildMap {
                            val nextKeys = inner.keys()
                            while (nextKeys.hasNext()) {
                                val next = nextKeys.next()
                                val count = inner.optInt(next, 0)
                                if (next.length >= 2 && count > 0) put(next, count)
                            }
                        }
                        if (previous.length >= 2 && nexts.isNotEmpty()) put(previous, nexts)
                    }
                }
            }
            .getOrDefault(emptyMap())
    }
}
