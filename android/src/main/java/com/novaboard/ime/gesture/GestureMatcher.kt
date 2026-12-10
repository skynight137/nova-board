package com.novaboard.ime.gesture

import com.novaboard.ime.AppConfig

/**
 * Android-free gesture-to-word matcher.
 *
 * A gesture trail is the sequence of letter keys the finger visited while sliding (consecutive
 * repeats included, e.g. "hhelllo" for a deliberate slide through h-e-l-l-o). A dictionary word
 * matches when its letters can be consumed in order from the trail: each letter must appear at or
 * after the previously consumed trail position, and a repeated word letter (the double-l in
 * "hello") may be covered by dwelling on the same trail key. Extra keys crossed on the way are
 * tolerated but penalized, so noisy paths still resolve to the intended word.
 *
 * Kept free of Android types so matching can be unit-tested without an InputMethodService,
 * mirroring the narrow-slice pattern used by [com.novaboard.ime.typing.TypingController].
 */
class GestureMatcher(
    private val dictionary: Map<String, Int>,
    /**
     * Extra score per word (lowercase keys) for candidates that fit the typing context —
     * e.g. words likely to follow the previous word. Context can break ties and lift a
     * contextually-right word above a merely frequent one, but the path bonuses keep a
     * clearly better-traced word ahead.
     */
    private val contextBoosts: Map<String, Int> = emptyMap(),
) {

    data class Match(val word: String, val score: Int)

    /**
     * Returns up to [maxResults] dictionary words matching [trail], best score first. The trail's
     * first key must match the word's first letter — a gesture starts intentionally on the first
     * letter of the word.
     */
    fun match(trail: String, maxResults: Int = AppConfig.GESTURE_MAX_RESULTS): List<Match> {
        val t = trail.lowercase()
        if (t.isEmpty()) return emptyList()
        val collapsedTrail = collapseRepeats(t)
        val scored = mutableListOf<Match>()
        for ((word, frequency) in dictionary) {
            val w = word.lowercase()
            if (w.length < 2) continue
            if (w.first() != t.first()) continue
            val pathScore = scoreMatch(w, t, collapsedTrail, frequency) ?: continue
            scored += Match(word, pathScore + (contextBoosts[w] ?: 0))
        }
        return scored
            .sortedWith(compareByDescending<Match> { it.score }.thenBy { it.word.length })
            .take(maxResults)
    }

    /**
     * Fallback text committed when no dictionary word matches the trail: the trail with consecutive
     * repeats collapsed, which is usually close to what the user meant to type.
     */
    fun literalFallback(trail: String): String = collapseRepeats(trail.lowercase())

    private fun scoreMatch(
        word: String,
        trail: String,
        collapsedTrail: String,
        frequency: Int,
    ): Int? {
        var trailIndex = 0
        var skips = 0
        for (wordIndex in word.indices) {
            val letter = word[wordIndex]
            if (wordIndex > 0 && word[wordIndex - 1] == letter) {
                // Repeated word letter: consume a fresh matching trail key when present (the
                // finger actually crossed it again), otherwise dwell on the previous key.
                if (trailIndex < trail.length && trail[trailIndex] == letter) {
                    trailIndex++
                    continue
                }
                if (trailIndex > 0 && trail[trailIndex - 1] == letter) continue
            }
            val found = trail.indexOf(letter, trailIndex)
            if (found < 0) return null
            skips += found - trailIndex
            trailIndex = found + 1
        }
        var score = frequency
        if (word.last() == trail.last()) score += AppConfig.GESTURE_ENDPOINT_BONUS
        if (collapseRepeats(word) == collapsedTrail) score += AppConfig.GESTURE_EXACT_PATH_BONUS
        score -= skips * AppConfig.GESTURE_SKIP_PENALTY
        return score
    }

    companion object {
        /** Collapses consecutive duplicate characters: "hhelllo" -> "helo". */
        fun collapseRepeats(text: String): String = buildString {
            var previous: Char? = null
            for (c in text) {
                if (c != previous) append(c)
                previous = c
            }
        }
    }
}
