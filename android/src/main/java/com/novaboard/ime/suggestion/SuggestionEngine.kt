package com.novaboard.ime.suggestion

import kotlin.math.min

/**
 * A compact, on-device suggestion engine. It's intentionally simple (frequency dictionary +
 * bigram next-word map + edit-distance fuzzy completion) so it needs no network calls or model
 * download.
 *
 * The dictionary is whatever the user opted into: the service loads the [LanguagePack] assets
 * of the enabled languages and hands them to [setBaseDictionaries]. With no language enabled
 * the dictionary is empty and only the personal (learned) words are suggested.
 */
class SuggestionEngine {

    /** The merged dictionaries of the enabled languages; empty until packs are loaded. */
    private var baseFrequency: Map<String, Int> = emptyMap()

    /** Live frequencies: the base dictionary plus the small bumps [learn] adds over time. */
    private val wordFrequency = mutableMapOf<String, Int>()

    /**
     * Replaces the active dictionary with the merge of [packs]; when several packs contain
     * the same word, its strongest frequency wins. Learned bumps are reset (the personal
     * tally below is untouched and keeps outranking the dictionary on its own).
     */
    fun setBaseDictionaries(packs: List<Map<String, Int>>) {
        val merged = mutableMapOf<String, Int>()
        for (pack in packs) {
            for ((word, freq) in pack) {
                if (freq > (merged[word] ?: 0)) merged[word] = freq
            }
        }
        baseFrequency = merged
        wordFrequency.clear()
        wordFrequency.putAll(merged)
        topBaseWords =
            merged.entries.sortedByDescending { it.value }.take(50).map { it.key }
    }

    /** The most frequent dictionary words, precomputed as prediction filler. */
    private var topBaseWords: List<String> = emptyList()

    /**
     * Personal (learned) word counts, kept separate from the base dictionary so a learned word
     * can be ranked above the built-in corpus regardless of how common the dictionary word is.
     */
    private val personalFrequency = mutableMapOf<String, Int>()

    /**
     * User-chosen cap on the size of [personalFrequency]; 0 means unlimited. Learned
     * words are a map, so growth is one entry per distinct word — how far that goes
     * is the user's call (Settings -> Typing), not a built-in limit.
     */
    var personalMaxSize: Int = 2000
        set(value) {
            field = value.coerceAtLeast(0)
            trimPersonalFrequency()
        }

    /** Evicts least-frequent learned words until the user-chosen cap holds. */
    private fun trimPersonalFrequency() {
        val limit = personalMaxSize
        if (limit <= 0 || personalFrequency.size <= limit) return
        val keep =
            personalFrequency.entries
                .sortedByDescending { it.value }
                .take(limit)
                .mapTo(mutableSetOf()) { it.key }
        val removed = personalFrequency.keys - keep
        personalFrequency.keys.retainAll(keep)
        for (word in removed) reconcileWordFrequency(word)
    }

    /**
     * Flat priority added to any learned word before sorting. High enough that a single learned
     * word always outranks the most frequent dictionary term (max 100), so personal vocabulary
     * surfaces immediately instead of being buried under the built-in dictionary.
     */
    private val PERSONAL_PRIORITY = 1000

    /** How far past the cap learning may grow before a batch trim runs. */
    private val TRIM_MARGIN = 64

    /** Frequency added to the personal tally on each commit (recency/repeat reinforcement). */
    private val PERSONAL_LEARN_STEP = 5

    /**
     * Learned word pairs: previous word -> (next word -> times observed). Lets next-word
     * prediction reflect the user's own phrasing, not just the language packs' statistics.
     */
    private val personalBigrams = mutableMapOf<String, MutableMap<String, Int>>()

    /** Caps keeping the learned pair table bounded (see [restorePersonalBigrams] trimming). */
    private val PERSONAL_BIGRAM_MAX_PREVIOUS = 500
    private val PERSONAL_BIGRAM_MAX_NEXT = 8

    /** Minimum dictionary frequency for an auto-correct candidate (packs scale 1..100). */
    private val MIN_CORRECTION_FREQUENCY = 15

    /** Letters considered when generating single-edit correction variants. */
    private val CORRECTION_ALPHABET = "abcdefghijklmnopqrstuvwxyz'"

    /**
     * Previous word -> likely next words, ordered by likelihood. Merged from the enabled
     * language packs' bigram tables; empty when no language is enabled.
     */
    private var baseBigrams: Map<String, List<String>> = emptyMap()

    /** Replaces the bigram table with the merged result of the enabled language packs. */
    fun setBaseBigrams(merged: Map<String, List<String>>) {
        baseBigrams = merged
    }

    /** The pack-bigram next words recorded for [previous] (empty when none). */
    fun baseBigramNexts(previous: String): List<String> = baseBigrams[previous] ?: emptyList()

    /**
     * Words that must never be suggested or learned: the user's own blocklist plus,
     * when the offensive-blocking toggle is on, the bundled offensive list. The
     * controller computes the effective set; typing a blocked word manually still
     * works — blocking only governs what the keyboard offers and remembers.
     */
    private var blockedWords: Set<String> = emptySet()

    /** Replaces the effective blocked-word set (stored lowercase). */
    fun setBlockedWords(words: Set<String>) {
        blockedWords = words.mapTo(mutableSetOf()) { it.lowercase() }
    }

    fun isBlocked(word: String): Boolean = word.lowercase() in blockedWords

    /**
     * Words autocorrect must leave alone, learned when the user undoes a correction:
     * undoing "recieve -> receive" once means the user meant "recieve", so it is never
     * corrected again. Managed (cleared) from Settings -> Typing.
     */
    private var autocorrectExceptions: Set<String> = emptySet()

    /** Replaces the autocorrect exception set (stored lowercase). */
    fun setAutocorrectExceptions(words: Set<String>) {
        autocorrectExceptions = words.mapTo(mutableSetOf()) { it.lowercase() }
    }

    /** Whether [word] is in the learned personal dictionary. */
    fun isPersonalWord(word: String): Boolean = word.lowercase() in personalFrequency



    /** Whether [word] is already vocabulary: in an enabled pack or personally learned. */
    fun isKnownWord(word: String): Boolean {
        val w = word.lowercase()
        return w in wordFrequency || w in personalFrequency
    }

    /**
     * The most likely intended word for a just-finished [word], or null when the word is
     * already known or no confident correction exists. Adjacent-letter transpositions
     * ("teh" -> "the") and single-edit typos resolve to the strongest dictionary
     * candidate; words of seven or more letters also accept edit distance 2. Candidates
     * must be reasonably common (or personally learned) so rare words never replace
     * what the user typed.
     */
    fun findCorrection(word: String): String? {
        val w = word.lowercase()
        if (w.length < 3 || !w.all { it.isLetter() || it == '\'' }) return null
        if (w in blockedWords) return null // typed deliberately; never "fix" it away
        if (w in autocorrectExceptions) return null // user undid this correction before
        if (w in wordFrequency || w in personalFrequency) return null
        val candidates = mutableSetOf<String>()
        // Adjacent transpositions.
        for (i in 0 until w.length - 1) {
            val swapped = w.substring(0, i) + w[i + 1] + w[i] + w.substring(i + 2)
            if (swapped in wordFrequency || swapped in personalFrequency) candidates += swapped
        }
        // Single-edit variants (deletion, substitution, insertion).
        if (candidates.isEmpty()) {
            candidates +=
                editVariants(w).filter { it in wordFrequency || it in personalFrequency }
        }
        val best =
            candidates
                .filter { it !in blockedWords }
                .filter {
                    it in personalFrequency ||
                        (wordFrequency[it] ?: 0) >= MIN_CORRECTION_FREQUENCY
                }
                .maxByOrNull { rankScore(it) }
        if (best != null) return best
        if (w.length >= 7) {
            return (wordFrequency.keys + personalFrequency.keys)
                .filter { it !in blockedWords }
                .filter {
                    kotlin.math.abs(it.length - w.length) <= 2 && editDistance(it, w) == 2
                }
                .filter {
                    it in personalFrequency ||
                        (wordFrequency[it] ?: 0) >= MIN_CORRECTION_FREQUENCY
                }
                .maxByOrNull { rankScore(it) }
        }
        return null
    }

    /** All strings one deletion, substitution or insertion away from [w]. */
    private fun editVariants(w: String): Set<String> {
        val out = mutableSetOf<String>()
        for (i in w.indices) {
            out += w.substring(0, i) + w.substring(i + 1)
            for (c in CORRECTION_ALPHABET) {
                out += w.substring(0, i) + c + w.substring(i + 1)
            }
        }
        for (i in 0..w.length) {
            for (c in CORRECTION_ALPHABET) {
                out += w.substring(0, i) + c + w.substring(i)
            }
        }
        return out
    }

    /** Call whenever the user commits a word, to bias future suggestions toward their habits. */
    fun learn(word: String) {
        // Pure symbol strings (a picked emoji, punctuation) are not vocabulary.
        if (word.none { it.isLetter() }) return
        val w = word.lowercase()
        if (w.length < 2 || w in blockedWords) return
        wordFrequency[w] = (wordFrequency[w] ?: 0) + 3
        personalFrequency[w] = (personalFrequency[w] ?: 0) + PERSONAL_LEARN_STEP
        // Batch eviction: only trim once the cap is exceeded by a margin, so
        // learning past the cap does not sort the whole table per word.
        if (personalMaxSize > 0 && personalFrequency.size > personalMaxSize + TRIM_MARGIN) {
            trimPersonalFrequency()
        }
    }

    /** The learned personal words and their counts — the part worth persisting and backing up. */
    fun personalWords(): Map<String, Int> = personalFrequency.toMap()

    /** Replaces the learned words with [words] (invalid entries dropped, cap enforced). */
    fun restorePersonalWords(words: Map<String, Int>) {
        val valid = words.filter { (word, count) -> word.length >= 2 && count > 0 }
        val removed = personalFrequency.keys - valid.keys
        personalFrequency.clear()
        personalFrequency.putAll(
            if (personalMaxSize <= 0 || valid.size <= personalMaxSize) valid
            else
                valid.entries
                    .sortedByDescending { it.value }
                    .take(personalMaxSize)
                    .associate { it.key to it.value }
        )
        // A word that left the personal dictionary (deleted in Settings, or dropped by a
        // backup import) must also lose the frequency bump learning gave it, or it would
        // keep surfacing as an ordinary dictionary word.
        for (word in removed) reconcileWordFrequency(word)
    }

    /**
     * Forgets one learned word: it leaves the personal dictionary and its learned
     * frequency bump is undone, so it is no longer suggested unless a language pack
     * contains it (in which case it keeps exactly its pack frequency). Learned pairs
     * involving the word are forgotten too.
     */
    fun removePersonalWord(word: String) {
        val w = word.lowercase()
        if (personalFrequency.remove(w) != null) reconcileWordFrequency(w)
        personalBigrams.remove(w)
        val iterator = personalBigrams.entries.iterator()
        while (iterator.hasNext()) {
            val nexts = iterator.next().value
            nexts.remove(w)
            if (nexts.isEmpty()) iterator.remove()
        }
    }

    /** Records that [next] followed [previous] in the user's own typing. */
    fun learnBigram(previous: String, next: String) {
        val prev = previous.lowercase()
        val nxt = next.lowercase()
        if (prev.length < 2 || nxt.length < 2 || nxt.none { it.isLetter() }) return
        if (prev in blockedWords || nxt in blockedWords) return
        val nexts = personalBigrams.getOrPut(prev) { mutableMapOf() }
        nexts[nxt] = (nexts[nxt] ?: 0) + 1
        if (personalBigrams.size > PERSONAL_BIGRAM_MAX_PREVIOUS) {
            val weakest =
                personalBigrams.entries.minByOrNull { it.value.values.sum() }?.key
            if (weakest != null && weakest != prev) personalBigrams.remove(weakest)
        }
    }

    /** The learned word pairs — the part worth persisting alongside the personal words. */
    fun personalBigrams(): Map<String, Map<String, Int>> =
        personalBigrams.mapValues { it.value.toMap() }

    /** Replaces the learned pairs with [bigrams] (invalid entries dropped, caps enforced). */
    fun restorePersonalBigrams(bigrams: Map<String, Map<String, Int>>) {
        personalBigrams.clear()
        val valid =
            bigrams
                .filter { (prev, nexts) -> prev.length >= 2 && nexts.isNotEmpty() }
                .mapValues { (_, nexts) ->
                    nexts
                        .filter { (next, count) -> next.length >= 2 && count > 0 }
                        .entries
                        .sortedByDescending { it.value }
                        .take(PERSONAL_BIGRAM_MAX_NEXT)
                        .associate { it.key to it.value }
                }
                .filter { it.value.isNotEmpty() }
        val kept =
            if (valid.size <= PERSONAL_BIGRAM_MAX_PREVIOUS) valid
            else
                valid.entries
                    .sortedByDescending { it.value.values.sum() }
                    .take(PERSONAL_BIGRAM_MAX_PREVIOUS)
                    .associate { it.key to it.value }
        for ((prev, nexts) in kept) personalBigrams[prev] = nexts.toMutableMap()
    }

    /** Resets [word]'s live frequency to its pack value, or drops it when no pack has it. */
    private fun reconcileWordFrequency(word: String) {
        val base = baseFrequency[word]
        if (base != null) wordFrequency[word] = base else wordFrequency.remove(word)
    }

    /** Discard learned frequency changes while retaining the base dictionary. */
    fun clearLearnedData() {
        wordFrequency.clear()
        wordFrequency.putAll(baseFrequency)
        personalFrequency.clear()
        personalBigrams.clear()
    }

    /** Snapshot of the live frequency dictionary, used as the gesture-matching word list. */
    fun dictionarySnapshot(): Map<String, Int> {
        val merged = wordFrequency.toMutableMap()
        for ((word, count) in personalFrequency) {
            merged[word] = (merged[word] ?: 0) + count
        }
        // Gesture matching must not offer blocked words either.
        for (word in blockedWords) merged.remove(word)
        return merged
    }

    /**
     * Ranking score combines the dictionary frequency with a flat priority for any personally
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
        val candidates = (wordFrequency.keys + personalFrequency.keys) - blockedWords
        val prefixMatches =
            candidates
                .filter { it.startsWith(lower) }
                .sortedWith(
                    compareByDescending<String> { rankScore(it) }
                        .thenByDescending { wordFrequency[it] }
                )

        val result = prefixMatches.toMutableList()
        if (result.size < 3) {
            // fall back to fuzzy (typo-tolerant) matches within edit distance 2; the
            // length pre-filter keeps this cheap over a large dictionary (an edit
            // distance of 2 implies the lengths differ by at most 2)
            val fuzzy =
                candidates
                    .filter {
                        it !in result &&
                            kotlin.math.abs(it.length - lower.length) <= 2 &&
                            editDistance(it, lower) <= 2
                    }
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
        val next = prev?.let { baseBigrams[it] } ?: emptyList()
        val learnedNext =
            prev?.let { personalBigrams[it] }
                ?.entries
                ?.sortedByDescending { it.value }
                ?.map { it.key }
                ?: emptyList()
        val personal =
            personalFrequency.keys.sortedWith(
                compareByDescending<String> { personalFrequency[it] }
                    .thenByDescending { wordFrequency[it] }
            )
        return (learnedNext + next + personal + topBaseWords)
            .filter { it !in blockedWords }
            .distinct()
            .take(3)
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
