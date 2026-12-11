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
    /** Loads the persisted learned word pairs (previous word -> next word -> count). */
    private val loadPersonalBigrams: () -> Map<String, Map<String, Int>> = { emptyMap() },
    /** Persists the learned word pairs whenever they change. */
    private val savePersonalBigrams: (Map<String, Map<String, Int>>) -> Unit = {},
    /** Whether learning the user's word pairs is enabled in Settings. */
    private val personalBigramLearningEnabled: () -> Boolean = { true },
    /** Looks up the expansion for a finished word (text-expansion snippets), if any. */
    private val snippetFor: (String) -> String? = { null },
    /** Loads the words the user explicitly blocked from suggestions. */
    private val loadUserBlockedWords: () -> Set<String> = { emptySet() },
    /** Persists the user's blocked words whenever they change. */
    private val saveUserBlockedWords: (Set<String>) -> Unit = {},
    /** Loads the bundled offensive-word list. */
    private val loadOffensiveWords: () -> Set<String> = { emptySet() },
    /** Whether the bundled offensive list is enforced (Settings toggle, default off). */
    private val offensiveBlockingEnabled: () -> Boolean = { false },
    /** Loads the words autocorrect must leave alone (learned from undo). */
    private val loadAutocorrectExceptions: () -> Set<String> = { emptySet() },
    /** Persists the autocorrect exception list whenever it changes. */
    private val saveAutocorrectExceptions: (Set<String>) -> Unit = {},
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
    /** Whether auto-correct is enabled in Settings (and allowed in this editor). */
    private val autoCorrectEnabled: () -> Boolean = { false },
    /** Whether emoji suggestions are enabled in Settings. */
    private val emojiSuggestionsEnabled: () -> Boolean = { false },
    /** The emoji to offer for a word, glyph-support already applied; null for none. */
    private val emojiForWord: (String) -> String? = { null },
    /** Whether spell-check underlining is enabled in Settings. */
    private val spellCheckEnabled: () -> Boolean = { false },
    /**
     * Marks the just-committed word as misspelled in the editor; receives the word and
     * the exact separator text that was committed after it.
     */
    private val markMisspelled: (String, String) -> Unit = { _, _ -> },
    /** User-chosen learned-word cap; 0 means unlimited. */
    private val personalDictionaryLimit: () -> Int = { 2000 },
    /**
     * Schedules a delayed flush of learned data. Persisting re-encodes the whole
     * personal dictionary, so learns are batched instead of saved per word —
     * with an Unlimited dictionary that encode grows with every word. The
     * default runs immediately (tests); the service passes a Handler delay.
     */
    private val postDelayed: (Long, () -> Unit) -> Unit = { _, action -> action() },
) {
    private val engine = SuggestionEngine()

    private var personalWordsLoaded = false
    private var dictionariesLoaded = false
    private var wordListsLoaded = false
    private var userBlockedWords: Set<String> = emptySet()
    private var autocorrectExceptions: Set<String> = emptySet()
    private var personalWordsDirty = false
    private var personalBigramsDirty = false
    private var flushScheduled = false

    private fun markPersonalWordsDirty() {
        personalWordsDirty = true
        scheduleFlush()
    }

    private fun markPersonalBigramsDirty() {
        personalBigramsDirty = true
        scheduleFlush()
    }

    private fun scheduleFlush() {
        if (flushScheduled) return
        flushScheduled = true
        postDelayed(FLUSH_DELAY_MS) {
            flushScheduled = false
            flushPendingSaves()
        }
    }

    /** Persists any batched learned data now (keyboard hidden, service ending). */
    fun flushPendingSaves() {
        if (personalWordsDirty) {
            personalWordsDirty = false
            savePersonalWords(engine.personalWords())
        }
        if (personalBigramsDirty) {
            personalBigramsDirty = false
            savePersonalBigrams(engine.personalBigrams())
        }
    }

    private fun ensureWordListsLoaded() {
        if (!wordListsLoaded) {
            wordListsLoaded = true
            userBlockedWords = loadUserBlockedWords()
            autocorrectExceptions = loadAutocorrectExceptions()
            applyBlockedWords()
            engine.setAutocorrectExceptions(autocorrectExceptions)
        }
    }

    /**
     * Pushes the effective blocked set into the engine: the user's own blocklist is
     * always enforced (blocking a word is a deliberate act); the bundled offensive
     * list joins it only while its Settings toggle is on.
     */
    private fun applyBlockedWords() {
        val offensive = if (offensiveBlockingEnabled()) loadOffensiveWords() else emptySet()
        engine.setBlockedWords(userBlockedWords + offensive)
    }

    /** Re-reads the word lists and toggle (Settings changed them); re-renders via caller. */
    fun reloadWordLists() {
        wordListsLoaded = true
        userBlockedWords = loadUserBlockedWords()
        autocorrectExceptions = loadAutocorrectExceptions()
        applyBlockedWords()
        engine.setAutocorrectExceptions(autocorrectExceptions)
    }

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

    /** Applies a changed user cap live; shrinking trims least-frequent words. */
    fun reloadPersonalDictionaryLimit() {
        engine.personalMaxSize = personalDictionaryLimit()
    }

    private fun ensurePersonalWordsLoaded() {
        if (!personalWordsLoaded) {
            personalWordsLoaded = true
            engine.personalMaxSize = personalDictionaryLimit()
            engine.restorePersonalWords(loadPersonalWords())
            engine.restorePersonalBigrams(loadPersonalBigrams())
        }
    }

    /** Recomputes suggestions for the current typing state and renders them. */
    fun refresh() {
        ensurePersonalWordsLoaded()
        ensureWordListsLoaded()
        ensureDictionariesLoaded()
        val current = typing.currentWord.toString()
        if (current.isEmpty() && !nextWordEnabled()) {
            render(emptyList())
            return
        }
        val base = engine.suggest(current, typing.previousWord)
        if (current.isNotEmpty() && emojiSuggestionsEnabled()) {
            val emoji = emojiForWord(current)
            if (emoji != null && emoji !in base) {
                render(listOf(emoji) + base.take(2))
                return
            }
        }
        render(base)
    }

    /**
     * Replaces the in-flight word with the picked [word]: the tracked word's characters are
     * deleted, the word plus a trailing space is committed, the pick is learned, and the bar
     * refreshes into next-word prediction for the following word.
     */
    fun pick(word: String) {
        if (word.isEmpty() || !editorAvailable()) return
        lastCorrection = null
        val previous = typing.previousWord
        val deleteCount = typing.currentWord.length
        typing.advanceTo(word)
        if (deleteCount > 0) deleteSurroundingText(deleteCount)
        commitText("$word ")
        learnIfAllowed(word)
        learnBigramIfAllowed(previous, word)
        refresh()
    }

    /** A just-applied auto-correction, kept so an immediate backspace can undo it. */
    private data class LastCorrection(
        val original: String,
        val corrected: String,
        val separator: String,
    )

    private var lastCorrection: LastCorrection? = null

    /**
     * Finishes the in-flight word for a word-boundary key. [commitSeparator] performs the
     * service's separator commit (plain space, the ". " double-space conversion, comma,
     * period) and returns the exact text it committed, which a correction needs in order
     * to undo and redo the commit around the corrected word. With auto-correct enabled
     * and a confident correction, the typed word is replaced by the correction (the typo
     * itself is never learned); otherwise the word is learned and promoted as usual.
     */
    fun finishWord(commitSeparator: () -> String) {
        ensurePersonalWordsLoaded()
        ensureWordListsLoaded()
        ensureDictionariesLoaded()
        val word = typing.currentWord.toString()
        // Snippet lookup falls back to the lowercase form: auto-capitalisation may have
        // shifted the first letter of the code at a sentence start.
        val expansion =
            if (word.isNotEmpty() && !incognito() && editorAvailable()) {
                snippetFor(word) ?: snippetFor(word.lowercase())
            } else {
                null
            }
        if (expansion != null) {
            // A snippet code expands instead of being learned or corrected: the code is
            // replaced by its expansion, then the separator lands after the expansion.
            // Word tracking resumes from the expansion's last word, if it has one.
            lastCorrection = null
            deleteSurroundingText(word.length)
            commitText(expansion)
            commitSeparator()
            val lastWord = expansion.split(' ').lastOrNull { it.isNotEmpty() }
            if (lastWord != null) typing.advanceTo(lastWord) else typing.reset()
            refresh()
            return
        }
        val correction =
            if (word.isNotEmpty() && autoCorrectEnabled() && !incognito() && editorAvailable()) {
                engine.findCorrection(word)?.let { preserveCase(word, it) }
            } else {
                null
            }
        val separator = commitSeparator()
        if (correction == null || correction == word) {
            lastCorrection = null
            // Known-ness is judged before the commit learns the word: a first-time
            // word is underlined even though it joins the personal dictionary now.
            val wasKnown = engine.isKnownWord(word)
            commitPendingWord()
            if (
                spellCheckEnabled() &&
                    !incognito() &&
                    word.length >= 3 &&
                    word.all { it.isLetter() } &&
                    !wasKnown
            ) {
                markMisspelled(word, separator)
            }
            return
        }
        val previous = typing.previousWord
        deleteSurroundingText(word.length + separator.length)
        commitText(correction + separator)
        learnIfAllowed(correction)
        learnBigramIfAllowed(previous, correction)
        typing.advanceTo(correction)
        lastCorrection = LastCorrection(word, correction, separator)
    }

    /**
     * Undoes the last auto-correction (the user backspaced immediately after it): the
     * corrected word is replaced by what was originally typed. Returns false when there
     * is nothing to undo — including once new characters have been typed.
     */
    fun undoLastCorrection(): Boolean {
        val last = lastCorrection ?: return false
        if (!editorAvailable() || typing.currentWord.isNotEmpty()) return false
        lastCorrection = null
        deleteSurroundingText(last.corrected.length + last.separator.length)
        commitText(last.original + last.separator)
        typing.advanceTo(last.original)
        // The user meant the original word: never correct it again (clearable in
        // Settings -> Typing). Learned only outside incognito, like all learning.
        if (!incognito()) {
            ensureWordListsLoaded()
            autocorrectExceptions = autocorrectExceptions + last.original.lowercase()
            saveAutocorrectExceptions(autocorrectExceptions)
            engine.setAutocorrectExceptions(autocorrectExceptions)
        }
        return true
    }

    /** Drops any pending correction-undo (the typing context was reset or replaced). */
    fun invalidateCorrection() {
        lastCorrection = null
    }

    /** Applies the original word's capitalisation pattern to a lowercase correction. */
    private fun preserveCase(original: String, correction: String): String =
        when {
            original.length > 1 && original.all { it.isUpperCase() } -> correction.uppercase()
            original.first().isUpperCase() ->
                correction.replaceFirstChar { it.uppercase() }
            else -> correction
        }

    /** Learns and promotes the in-flight word (if any) — shared by the space and punctuation
     * paths that commit the typed word and advance to the next one. */
    fun commitPendingWord() {
        if (typing.currentWord.isNotEmpty()) {
            val word = typing.currentWord.toString()
            val previous = typing.previousWord
            learnIfAllowed(word)
            learnBigramIfAllowed(previous, word)
            typing.consumeCurrentWord()
        }
    }

    /**
     * Learns the word pair [previous] -> [next] when pair learning is enabled and the
     * learning policy allows both words (incognito vetoes the pair as a whole).
     */
    private fun learnBigramIfAllowed(previous: String?, next: String) {
        ensurePersonalWordsLoaded()
        ensureWordListsLoaded()
        if (previous == null || !personalBigramLearningEnabled()) return
        if (!shouldLearnWord(incognito(), previous) || !shouldLearnWord(incognito(), next)) return
        engine.learnBigram(previous, next)
        markPersonalBigramsDirty()
    }

    /** Learns [word] unless incognito mode or the learning policy vetoes it. */
    fun learnIfAllowed(word: String) {
        ensurePersonalWordsLoaded()
        ensureWordListsLoaded()
        if (shouldLearnWord(incognito(), word)) {
            engine.learn(word)
            markPersonalWordsDirty()
        }
    }

    /** Forgets one learned word and persists the removal (Settings dictionary page). */
    fun removePersonalWord(word: String) {
        ensurePersonalWordsLoaded()
        ensureWordListsLoaded()
        engine.removePersonalWord(word)
        personalWordsDirty = false
        personalBigramsDirty = false
        savePersonalWords(engine.personalWords())
        savePersonalBigrams(engine.personalBigrams())
    }

    /**
     * Blocks [word] from suggestions at the user's request: it joins the persisted
     * blocklist and is purged from the learned words and pairs, so it cannot resurface
     * through any suggestion path. Manageable later in Settings -> Blocked words.
     */
    fun blockWord(word: String) {
        ensurePersonalWordsLoaded()
        ensureWordListsLoaded()
        val w = word.lowercase()
        userBlockedWords = userBlockedWords + w
        saveUserBlockedWords(userBlockedWords)
        engine.removePersonalWord(w)
        personalWordsDirty = false
        personalBigramsDirty = false
        savePersonalWords(engine.personalWords())
        savePersonalBigrams(engine.personalBigrams())
        applyBlockedWords()
    }

    /** What a long-press on a strip suggestion would do; null when it offers nothing. */
    enum class LongPressAction { DELETE_LEARNED, BLOCK }

    /**
     * The curation action for long-pressing [word] in the strip: a learned word is
     * forgotten, any other word is blocked. Emoji and multi-word suggestions offer
     * neither. The service confirms with the user before [performLongPressAction].
     */
    fun longPressActionFor(word: String): LongPressAction? {
        ensurePersonalWordsLoaded()
        ensureWordListsLoaded()
        val w = word.trim().lowercase()
        if (w.length < 2 || w.any { it.isWhitespace() } || w.none { it.isLetter() }) return null
        return if (engine.isPersonalWord(w)) LongPressAction.DELETE_LEARNED
        else LongPressAction.BLOCK
    }

    /** Executes the long-press curation action for [word] and re-renders the strip. */
    fun performLongPressAction(word: String): LongPressAction? {
        val action = longPressActionFor(word) ?: return null
        when (action) {
            LongPressAction.DELETE_LEARNED -> removePersonalWord(word)
            LongPressAction.BLOCK -> blockWord(word)
        }
        refresh()
        return action
    }

    /** Discards learned frequency data (the Settings "clear typing data" action). */
    fun clearLearnedData() {
        personalWordsLoaded = true
        personalWordsDirty = false
        personalBigramsDirty = false
        engine.clearLearnedData()
        savePersonalWords(emptyMap())
        savePersonalBigrams(emptyMap())
    }

    /** Re-reads the persisted personal words and pairs (a backup import may have replaced them). */
    fun reloadPersonalWords() {
        // Batched learns must land before the persisted state is re-read, or a
        // Settings edit would silently discard them.
        flushPendingSaves()
        personalWordsLoaded = true
        engine.restorePersonalWords(loadPersonalWords())
        engine.restorePersonalBigrams(loadPersonalBigrams())
    }

    /** The engine's live dictionary, exposed for gesture matching over the same vocabulary. */
    fun dictionarySnapshot(): Map<String, Int> {
        ensurePersonalWordsLoaded()
        ensureWordListsLoaded()
        ensureDictionariesLoaded()
        return engine.dictionarySnapshot()
    }

    /**
     * Extra gesture-matching score for words that plausibly follow the previous word:
     * pack bigrams by rank (when next-word suggestions are on), learned personal pairs
     * by observation count (stronger — they reflect this user's own habits). Empty when
     * there is no previous word or both sources are toggled off.
     */
    fun gestureContextBoosts(): Map<String, Int> {
        val previous = typing.previousWord?.lowercase()?.takeIf { it.isNotEmpty() } ?: return emptyMap()
        val boosts = mutableMapOf<String, Int>()
        if (nextWordEnabled()) {
            ensureDictionariesLoaded()
            engine.baseBigramNexts(previous).forEachIndexed { index, next ->
                boosts[next] = (5 - index).coerceAtLeast(1) * GESTURE_PACK_BIGRAM_UNIT
            }
        }
        if (personalBigramLearningEnabled()) {
            ensurePersonalWordsLoaded()
            engine.personalBigrams()[previous]?.forEach { (next, count) ->
                boosts[next] = (boosts[next] ?: 0) + count * GESTURE_PERSONAL_BIGRAM_UNIT
            }
        }
        return boosts
    }

    private companion object {
        /** How long learned data may batch before it is persisted. */
        private const val FLUSH_DELAY_MS = 5_000L
        const val GESTURE_PACK_BIGRAM_UNIT = 6
        const val GESTURE_PERSONAL_BIGRAM_UNIT = 20
    }
}
