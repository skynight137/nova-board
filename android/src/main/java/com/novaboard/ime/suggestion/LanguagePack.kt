package com.novaboard.ime.suggestion

import com.novaboard.ime.AppConfig

/**
 * A bundled suggestion dictionary for one language. Packs are strictly opt-in: the user
 * enables the languages they want on the Settings Languages page, and only those packs are
 * loaded and used. No enabled language means no dictionary suggestions (the personal,
 * learned dictionary still applies).
 */
enum class LanguagePack(val code: String, val assetPath: String, val preferenceKey: String) {
    ENGLISH("en", "dict/en.txt", AppConfig.LANGUAGE_ENGLISH),
    INDONESIAN("id", "dict/id.txt", AppConfig.LANGUAGE_INDONESIAN),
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
