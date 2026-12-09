package com.novaboard.ime.suggestion

import kotlin.math.min

/**
 * A compact, on-device suggestion engine. It's intentionally simple (frequency dictionary + bigram
 * next-word map + edit-distance fuzzy completion) so it needs no network calls or model download;
 * swap `wordFrequency`/`bigrams` for a larger corpus, or replace this class with an ML Kit /
 * on-device LLM-backed implementation later without touching the IME service.
 */
class SuggestionEngine {

    // Common-English seed dictionary (~160 words, highest frequency first); extend freely.
    // Keep "the" as the highest-frequency word: PERSONAL_PRIORITY (1000) is sized against it.
    private val seedWordFrequency =
        mapOf(
            "the" to 100,
            "be" to 99,
            "to" to 98,
            "of" to 97,
            "and" to 96,
            "a" to 95,
            "in" to 94,
            "it" to 93,
            "that" to 92,
            "have" to 91,
            "I" to 90,
            "for" to 89,
            "not" to 88,
            "on" to 87,
            "with" to 86,
            "he" to 85,
            "as" to 84,
            "you" to 83,
            "do" to 82,
            "at" to 81,
            "this" to 80,
            "but" to 79,
            "his" to 78,
            "by" to 77,
            "from" to 76,
            "they" to 75,
            "we" to 74,
            "her" to 73,
            "she" to 72,
            "or" to 71,
            "an" to 70,
            "will" to 69,
            "my" to 68,
            "one" to 67,
            "all" to 66,
            "would" to 65,
            "there" to 64,
            "their" to 63,
            "what" to 62,
            "so" to 61,
            "up" to 60,
            "out" to 59,
            "if" to 58,
            "about" to 57,
            "who" to 56,
            "get" to 55,
            "which" to 54,
            "go" to 53,
            "me" to 52,
            "when" to 51,
            "make" to 50,
            "can" to 49,
            "like" to 48,
            "time" to 47,
            "no" to 46,
            "just" to 45,
            "him" to 44,
            "know" to 43,
            "take" to 42,
            "people" to 41,
            "into" to 40,
            "year" to 39,
            "your" to 38,
            "good" to 37,
            "some" to 36,
            "could" to 35,
            "them" to 34,
            "see" to 33,
            "other" to 32,
            "than" to 31,
            "then" to 30,
            "now" to 29,
            "look" to 28,
            "only" to 27,
            "come" to 26,
            "its" to 25,
            "over" to 24,
            "think" to 23,
            "also" to 22,
            "say" to 21,
            "is" to 20,
            "was" to 19,
            "are" to 18,
            "has" to 17,
            "had" to 16,
            "been" to 15,
            "how" to 14,
            "what's" to 13,
            "don't" to 12,
            "can't" to 11,
            "i'm" to 10,
            "it's" to 9,
            "that's" to 8,
            "we're" to 7,
            "there's" to 6,
            "you're" to 5,
            "i'll" to 4,
            "i've" to 3,
            "he's" to 2,
            "they're" to 1,
            // Content words (tied at 0 — map order defines filler ranking).
            "hello" to 0,
            "world" to 0,
            "yes" to 0,
            "please" to 0,
            "okay" to 0,
            "thanks" to 0,
            "thank" to 0,
            "love" to 0,
            "sorry" to 0,
            "name" to 0,
            "right" to 0,
            "back" to 0,
            "sure" to 0,
            "fine" to 0,
            "glad" to 0,
            "great" to 0,
            "hi" to 0,
            "hey" to 0,
            "maybe" to 0,
            "yeah" to 0,
            "day" to 0,
            "work" to 0,
            "want" to 0,
            "need" to 0,
            "help" to 0,
            "call" to 0,
            "text" to 0,
            "here" to 0,
            "home" to 0,
            "night" to 0,
            "morning" to 0,
            "week" to 0,
            "month" to 0,
            "happy" to 0,
            "tired" to 0,
            "hungry" to 0,
            "sick" to 0,
            "busy" to 0,
            "free" to 0,
            "food" to 0,
            "water" to 0,
            "coffee" to 0,
            "tea" to 0,
            "bread" to 0,
            "rice" to 0,
            "meat" to 0,
            "chicken" to 0,
            "fish" to 0,
            "egg" to 0,
            "milk" to 0,
            "sugar" to 0,
            "salt" to 0,
            "apple" to 0,
            "banana" to 0,
            "orange" to 0,
            "fruit" to 0,
            "salad" to 0,
            "house" to 0,
            "room" to 0,
            "door" to 0,
            "window" to 0,
            "table" to 0,
            "chair" to 0,
            "bed" to 0,
            "kitchen" to 0,
            "bathroom" to 0,
            "garden" to 0,
            "street" to 0,
            "city" to 0,
            "school" to 0,
            "office" to 0,
            "shop" to 0,
            "store" to 0,
            "market" to 0,
            "car" to 0,
            "bus" to 0,
            "train" to 0,
            "plane" to 0,
            "bike" to 0,
            "road" to 0,
            "bridge" to 0,
            "park" to 0,
            "hospital" to 0,
            "doctor" to 0,
            "nurse" to 0,
            "medicine" to 0,
            "friend" to 0,
            "family" to 0,
            "mother" to 0,
            "father" to 0,
            "brother" to 0,
            "sister" to 0,
            "child" to 0,
            "baby" to 0,
            "money" to 0,
            "bank" to 0,
            "price" to 0,
            "buy" to 0,
            "sell" to 0,
            "pay" to 0,
            "cost" to 0,
            "cheap" to 0,
            "expensive" to 0,
            "phone" to 0,
            "computer" to 0,
            "screen" to 0,
            "button" to 0,
            "game" to 0,
            "music" to 0,
            "song" to 0,
            "movie" to 0,
            "video" to 0,
            "photo" to 0,
            "picture" to 0,
            "book" to 0,
            "pen" to 0,
            "paper" to 0,
            "desk" to 0,
            "bag" to 0,
            "key" to 0,
            "lock" to 0,
            "map" to 0,
            "clock" to 0,
            "watch" to 0,
            "radio" to 0,
            "camera" to 0,
            "battery" to 0,
            "charger" to 0,
            "cable" to 0,
            "email" to 0,
            "message" to 0,
            "chat" to 0,
            "link" to 0,
            "code" to 0,
        )
    private val wordFrequency = seedWordFrequency.toMutableMap()

    /**
     * Personal (learned) word counts, kept separate from the seed dictionary so a learned word can
     * be ranked above the built-in corpus regardless of how common the seed word is.
     */
    private val personalFrequency = mutableMapOf<String, Int>()

    /**
     * Hard cap on the size of [personalFrequency]; once exceeded the least-frequent learned word is
     * evicted so a long-lived IME session can't grow the personal dictionary without bound.
     */
    private val PERSONAL_MAX_SIZE = 2000

    /**
     * Flat priority added to any learned word before sorting. High enough that a single learned
     * word always outranks the most frequent seed term (max 100), so personal vocabulary surfaces
     * immediately instead of being buried under the built-in dictionary.
     */
    private val PERSONAL_PRIORITY = 1000

    /** Frequency added to the personal tally on each commit (recency/repeat reinforcement). */
    private val PERSONAL_LEARN_STEP = 5

    // previous word -> likely next words, ordered by likelihood. Small seed set.
    private val bigrams: Map<String, List<String>> =
        mapOf(
            "i" to listOf("am", "think", "know", "will", "have"),
            "and" to listOf("the", "then", "which", "so", "but"),
            "the" to listOf("best", "same", "first", "world", "way"),
            "how" to listOf("are", "do", "to", "is", "much"),
            "thank" to listOf("you", "you!", "you so"),
            "let" to listOf("me", "us", "know"),
        )

    /** Call whenever the user commits a word, to bias future suggestions toward their habits. */
    fun learn(word: String) {
        val w = word.lowercase()
        if (w.length < 2) return
        wordFrequency[w] = (wordFrequency[w] ?: 0) + 3
        personalFrequency[w] = (personalFrequency[w] ?: 0) + PERSONAL_LEARN_STEP
        if (personalFrequency.size > PERSONAL_MAX_SIZE) {
            val leastFrequent = personalFrequency.minByOrNull { it.value }?.key
            if (leastFrequent != null) personalFrequency.remove(leastFrequent)
        }
    }

    /** The learned personal words and their counts — the part worth persisting and backing up. */
    fun personalWords(): Map<String, Int> = personalFrequency.toMap()

    /** Replaces the learned words with [words] (invalid entries dropped, cap enforced). */
    fun restorePersonalWords(words: Map<String, Int>) {
        personalFrequency.clear()
        val valid = words.filter { (word, count) -> word.length >= 2 && count > 0 }
        personalFrequency.putAll(
            if (valid.size <= PERSONAL_MAX_SIZE) valid
            else
                valid.entries
                    .sortedByDescending { it.value }
                    .take(PERSONAL_MAX_SIZE)
                    .associate { it.key to it.value }
        )
    }

    /** Discard learned frequency changes while retaining the built-in dictionary. */
    fun clearLearnedData() {
        wordFrequency.clear()
        wordFrequency.putAll(seedWordFrequency)
        personalFrequency.clear()
    }

    /** Snapshot of the live frequency dictionary, used as the gesture-matching word list. */
    fun dictionarySnapshot(): Map<String, Int> {
        val merged = wordFrequency.toMutableMap()
        for ((word, count) in personalFrequency) {
            merged[word] = (merged[word] ?: 0) + count
        }
        return merged
    }

    /**
     * Ranking score combines the seed/built-in frequency with a flat priority for any personally
     * learned word, so the user's own vocabulary always wins over the generic dictionary.
     */
    private fun rankScore(word: String): Int =
        (wordFrequency[word] ?: 0) + if (word in personalFrequency) PERSONAL_PRIORITY else 0

    /**
     * Returns up to 3 suggestions for the given typing state. If [currentWord] is non-empty:
     * completion candidates. If [currentWord] is empty: next-word prediction based on
     * [previousWord].
     */
    fun suggest(currentWord: String, previousWord: String?): List<String> {
        return if (currentWord.isNotEmpty()) {
            completions(currentWord)
        } else {
            predictions(previousWord)
        }
    }

    private fun completions(prefix: String): List<String> {
        val lower = prefix.lowercase()
        val prefixMatches =
            wordFrequency.keys
                .filter { it.startsWith(lower) }
                .sortedWith(
                    compareByDescending<String> { rankScore(it) }
                        .thenByDescending { wordFrequency[it] }
                )

        val result = prefixMatches.toMutableList()
        if (result.size < 3) {
            // fall back to fuzzy (typo-tolerant) matches within edit distance 2
            val fuzzy =
                wordFrequency.keys
                    .filter { it !in result && editDistance(it, lower) <= 2 }
                    .sortedBy { editDistance(it, lower) }
            result += fuzzy
        }
        val out = result.take(3).toMutableList()
        if (out.none { it.equals(prefix, ignoreCase = true) }) {
            out.add(0, prefix) // always allow "keep what I typed"
        }
        return out.take(3)
    }

    private fun predictions(previousWord: String?): List<String> {
        val prev = previousWord?.lowercase()
        val next = prev?.let { bigrams[it] } ?: emptyList()
        val personal =
            personalFrequency.keys.sortedWith(
                compareByDescending<String> { personalFrequency[it] }
                    .thenByDescending { wordFrequency[it] }
            )
        val fill = wordFrequency.keys.sortedByDescending { wordFrequency[it] }
        return (personal + next + fill).distinct().take(3)
    }

    private fun editDistance(a: String, b: String): Int {
        val dp = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) dp[i][0] = i
        for (j in 0..b.length) dp[0][j] = j
        for (i in 1..a.length) {
            for (j in 1..b.length) {
                dp[i][j] =
                    if (a[i - 1] == b[j - 1]) {
                        dp[i - 1][j - 1]
                    } else {
                        1 + min(dp[i - 1][j - 1], min(dp[i][j - 1], dp[i - 1][j]))
                    }
            }
        }
        return dp[a.length][b.length]
    }
}
