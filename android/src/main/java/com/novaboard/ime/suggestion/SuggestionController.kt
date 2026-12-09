package com.novaboard.ime.suggestion

import com.novaboard.ime.typing.TypingController

/**
 * The suggestion flow's decisions, extracted from the IME service in the same shape as
 * [com.novaboard.ime.clipboard.ClipboardPasteDispatcher]: every platform effect arrives as a
 * constructor lambda, so the sequencing itself is plain and unit-testable.
 *
 * The service owns the Android pieces — the three suggestion views, the debounce handler, the
 * InputConnection, and the incognito preference read. This class owns the order of operations
 * around the [SuggestionEngine] and the tracked typing word: what a refresh renders, what
 * picking a suggestion deletes, commits, and learns (in that order), and when a finished word
 * is learned and promoted to the previous-word slot that drives next-word prediction.
 */
class SuggestionController(
    /** The shared in-flight word tracker; the service's key dispatch appends to it. */
    private val typing: TypingController,
    /** Whether an editor is currently connected; a pick with nowhere to go is dropped whole. */
    private val editorAvailable: () -> Boolean,
    /** Deletes [Int] characters before the cursor in the focused editor. */
    private val deleteSurroundingText: (Int) -> Unit,
    /** Commits text into the focused editor. */
    private val commitText: (String) -> Unit,
    /** Whether incognito mode is on; learning is suppressed while it is. */
    private val incognito: () -> Boolean,
    /** Shows a computed suggestion list (the service maps it onto its three views). */
    private val render: (List<String>) -> Unit,
    /**
     * Loads the persisted personal words (the service wires the on-device store). Loaded lazily on
     * first use: this controller is constructed before the service's context is attached, so the
     * store cannot be touched yet.
     */
    private val loadPersonalWords: () -> Map<String, Int> = { emptyMap() },
    /** Persists the personal words whenever they change (learning, clearing, restoring). */
    private val savePersonalWords: (Map<String, Int>) -> Unit = {},
    /**
     * Loads the dictionary packs of the languages the user enabled (empty when none are).
     * Loaded lazily for the same reason as the personal words.
     */
    private val loadLanguagePacks: () -> List<Map<String, Int>> = { emptyList() },
    /**
     * Loads the merged bigram table of the enabled languages (previous word -> next words).
     * Loaded lazily together with the dictionaries.
     */
    private val loadLanguageBigrams: () -> Map<String, List<String>> = { emptyMap() },
    /** Whether next-word suggestions are enabled in Settings. */
    private val nextWordEnabled: () -> Boolean = { true },
) {
    private val engine = SuggestionEngine()
    private var personalWordsLoaded = false
    private var dictionariesLoaded = false

    private fun ensureDictionariesLoaded() {
        if (!dictionariesLoaded) {
            dictionariesLoaded = true
            engine.setBaseDictionaries(loadLanguagePacks())
            engine.setBaseBigrams(loadLanguageBigrams())
        }
    }

    /** Re-reads the enabled languages' packs (the user toggled a language in Settings). */
    fun reloadDictionaries() {
        dictionariesLoaded = true
        engine.setBaseDictionaries(loadLanguagePacks())
        engine.setBaseBigrams(loadLanguageBigrams())
    }

    private fun ensurePersonalWordsLoaded() {
        if (!personalWordsLoaded) {
            personalWordsLoaded = true
            engine.restorePersonalWords(loadPersonalWords())
        }
    }

    /** Recomputes suggestions for the current typing state and renders them. */
    fun refresh() {
        ensurePersonalWordsLoaded()
        ensureDictionariesLoaded()
        val current = typing.currentWord.toString()
        if (current.isEmpty() && !nextWordEnabled()) {
            render(emptyList())
            return
        }
        render(engine.suggest(current, typing.previousWord))
    }

    /**
     * Replaces the in-flight word with the picked [word]: the tracked word's characters are
     * deleted, the word plus a trailing space is committed, the pick is learned, and the bar
     * refreshes into next-word prediction for the following word.
     */
    fun pick(word: String) {
        if (word.isEmpty() || !editorAvailable()) return
        val deleteCount = typing.currentWord.length
        typing.advanceTo(word)
        if (deleteCount > 0) deleteSurroundingText(deleteCount)
        commitText("$word ")
        learnIfAllowed(word)
        refresh()
    }

    /** Learns and promotes the in-flight word (if any) — shared by the space and punctuation
     * paths that commit the typed word and advance to the next one. */
    fun commitPendingWord() {
        if (typing.currentWord.isNotEmpty()) {
            learnIfAllowed(typing.currentWord.toString())
            typing.consumeCurrentWord()
        }
    }

    /** Learns [word] unless incognito mode or the learning policy vetoes it. */
    fun learnIfAllowed(word: String) {
        ensurePersonalWordsLoaded()
        if (shouldLearnWord(incognito(), word)) {
            engine.learn(word)
            savePersonalWords(engine.personalWords())
        }
    }

    /** Discards learned frequency data (the Settings "clear typing data" action). */
    fun clearLearnedData() {
        personalWordsLoaded = true
        engine.clearLearnedData()
        savePersonalWords(emptyMap())
    }

    /** Re-reads the persisted personal words (a backup import may have replaced them). */
    fun reloadPersonalWords() {
        personalWordsLoaded = true
        engine.restorePersonalWords(loadPersonalWords())
    }

    /** The engine's live dictionary, exposed for gesture matching over the same vocabulary. */
    fun dictionarySnapshot(): Map<String, Int> {
        ensurePersonalWordsLoaded()
        ensureDictionariesLoaded()
        return engine.dictionarySnapshot()
    }
}
