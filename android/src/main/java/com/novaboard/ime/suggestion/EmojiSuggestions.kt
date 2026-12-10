package com.novaboard.ime.suggestion

import com.novaboard.ime.emoji.EMOJI_ITEMS

/**
 * Maps a word being typed to an emoji worth offering in the suggestion strip.
 *
 * Two sources, in priority order: a small curated alias table for common words
 * whose natural emoji is not literally named by the word (English + Indonesian),
 * and an index over the dataset's emoji names — every name token points at the
 * first dataset emoji carrying it, so "heart" finds the red heart and "pizza"
 * finds the pizza. Glyph support is the caller's concern (EmojiSupport), this
 * object is pure data and unit-testable.
 */
object EmojiSuggestions {

    private val ALIASES: Map<String, String> =
        mapOf(
            "love" to "❤️",
            "cinta" to "❤️",
            "sayang" to "❤️",
            "happy" to "😄",
            "senang" to "😄",
            "sad" to "😢",
            "sedih" to "😢",
            "angry" to "😠",
            "marah" to "😠",
            "fire" to "🔥",
            "api" to "🔥",
            "ok" to "👌",
            "okay" to "👌",
            "thanks" to "🙏",
            "thank" to "🙏",
            "please" to "🙏",
            "makasih" to "🙏",
            "yes" to "✅",
            "good" to "👍",
            "great" to "👍",
            "bad" to "👎",
            "cool" to "😎",
            "laugh" to "😂",
            "lol" to "😂",
            "cry" to "😭",
            "sleep" to "😴",
            "sleepy" to "😴",
            "tidur" to "😴",
            "hungry" to "😋",
            "sick" to "🤒",
            "money" to "💰",
            "uang" to "💰",
            "gift" to "🎁",
            "party" to "🎉",
            "congrats" to "🎉",
            "congratulations" to "🎉",
            "music" to "🎵",
            "coffee" to "☕",
            "kopi" to "☕",
            "beer" to "🍺",
            "dog" to "🐶",
            "anjing" to "🐶",
            "cat" to "🐱",
            "kucing" to "🐱",
            "sun" to "☀️",
            "matahari" to "☀️",
            "rain" to "🌧️",
            "hujan" to "🌧️",
            "star" to "⭐",
            "bintang" to "⭐",
            "heart" to "❤️",
            "kiss" to "😘",
            "wow" to "😮",
            "omg" to "😱",
            "hello" to "👋",
            "hi" to "👋",
            "bye" to "👋",
            "birthday" to "🎂",
            "makan" to "🍽️",
            "bunga" to "🌸",
        )

    /** Name token -> first dataset emoji whose name contains the token. */
    private val nameIndex: Map<String, String> by lazy {
        val out = mutableMapOf<String, String>()
        for (item in EMOJI_ITEMS) {
            for (token in item.name.lowercase().split(Regex("[^a-z]+"))) {
                if (token.length >= 3 && token !in out) out[token] = item.emoji
            }
        }
        out
    }

    /** The emoji to offer for [word], or null when the word maps to nothing. */
    fun forWord(word: String): String? {
        val w = word.lowercase()
        if (w.length < 2) return null
        return ALIASES[w] ?: nameIndex[w]
    }
}
