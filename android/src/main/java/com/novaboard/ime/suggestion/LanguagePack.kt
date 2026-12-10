package com.novaboard.ime.suggestion

import com.novaboard.ime.AppConfig

/**
 * A bundled suggestion dictionary for one language. Packs are strictly opt-in: the user
 * enables the languages they want on the Settings Languages page, and only those packs are
 * loaded and used. No enabled language means no dictionary suggestions (the personal,
 * learned dictionary still applies).
 */
enum class LanguagePack(
    val code: String,
    val assetPath: String,
    val bigramAssetPath: String,
    val preferenceKey: String,
    /** BCP-47 tag used when this pack's language drives voice recognition. */
    val localeTag: String,
) {
    ENGLISH("en", "dict/en.txt", "dict/en_bigrams.txt", AppConfig.LANGUAGE_ENGLISH, "en-US"),
    INDONESIAN("id", "dict/id.txt", "dict/id_bigrams.txt", AppConfig.LANGUAGE_INDONESIAN, "id-ID"),
}

/**
 * The voice-recognition language for the enabled packs: the first enabled pack's locale
 * tag (a recognition session takes exactly one language), or null when no language is
 * enabled — the recognizer then stays at the device default.
 */
fun preferredVoiceLanguageTag(enabled: List<LanguagePack>): String? =
    enabled.firstOrNull()?.localeTag

/**
 * Parses a generated bigram asset: one entry per line,
 * "previous<TAB>next1,next2,next3" with next words in likelihood order.
 */
object BigramParser {

    fun parse(text: String): Map<String, List<String>> {
        val out = mutableMapOf<String, List<String>>()
        for (line in text.lineSequence()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
            val sep = trimmed.indexOf('\t')
            if (sep <= 0) continue
            val nexts =
                trimmed
                    .substring(sep + 1)
                    .split(',')
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
            if (nexts.isNotEmpty()) out[trimmed.substring(0, sep)] = nexts
        }
        return out
    }
}

/** Parses a plain word-list asset (the offensive blocklist): one word per line, '#' comments. */
object WordListParser {

    fun parse(text: String): Set<String> =
        text
            .lineSequence()
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .toSet()
}

/** Parses a generated dictionary asset: one "word frequency" pair per line, '#' comments. */
object DictionaryParser {

    fun parse(text: String): Map<String, Int> {
        val out = mutableMapOf<String, Int>()
        for (line in text.lineSequence()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
            val sep = trimmed.lastIndexOf(' ')
            if (sep <= 0) continue
            val freq = trimmed.substring(sep + 1).toIntOrNull() ?: continue
            if (freq > 0) out[trimmed.substring(0, sep)] = freq
        }
        return out
    }
}
