package com.novaboard.ime

/**
 * Central application configuration. Every app-level tunable constant lives here so behaviour can
 * be reviewed and adjusted in one place. Module-local constants (log file names, layout spans,
 * SharedPreferences filenames, etc.) intentionally stay with their owning class.
 */
object AppConfig {
    // region Quick delete
    /** Spacing used when delivering a burst of DEL key events to foreign/terminal editors. */
    const val QUICK_DELETE_KEY_SPACING_MS = 100L

    /**
     * Repeat cadence for held quick-delete, matched to the long-press trigger so word deletion
     * stays controllable.
     */
    const val QUICK_DELETE_REPEAT_MS = 350L
    // endregion

    // region Cursor / gesture
    const val SURROUNDING_TEXT_LIMIT = 125
    const val CURSOR_REPEAT_INITIAL_DELAY_MS = 350L
    const val CURSOR_REPEAT_INTERVAL_MS = 75L
    const val SUGGESTION_REFRESH_DELAY_MS = 50L
    // endregion

    // region Word boundaries
    /**
     * Punctuation that ends the in-flight word: committing one promotes the tracked word so
     * suggestions restart from a clean word. `.` is listed defensively — it is committed by the
     * dedicated period key path, not this set.
     */
    val WORD_BOUNDARY_CHARS = setOf('.', '!', '?')
    // endregion

    // region Gesture typing
    /** Minimum pointer travel (dp) before a letter-key press is treated as a gesture. */
    const val GESTURE_MIN_TRAVEL_DP = 20

    /**
     * Minimum distinct keys in a trail before it is committed as a word gesture. Two-key slides are
     * too easily produced by a drifting tap, so they fall back to tapping the first key.
     */
    const val GESTURE_MIN_TRAIL_KEYS = 3

    /** Maximum gesture word candidates considered when committing a trail. */
    const val GESTURE_MAX_RESULTS = 3

    /** Score bonus when the matched word ends on the trail's final key. */
    const val GESTURE_ENDPOINT_BONUS = 40

    /** Score bonus when the word's key path exactly matches the collapsed trail. */
    const val GESTURE_EXACT_PATH_BONUS = 25

    /** Score penalty per extra key crossed between matched letters. */
    const val GESTURE_SKIP_PENALTY = 8
    // endregion

    // region GIF
    const val GIF_PER_PAGE = 24
    const val GIF_PREVIEW_MAX_BYTES = 8 * 1024 * 1024
    const val GIF_CACHE_DIRECTORY = "gif-share"
    const val GIF_SHARE_AUTHORITY = "com.novaboard.ime.gif-share"
    const val MAX_GIF_BYTES = 15L * 1024L * 1024L
    const val DOWNLOAD_BUFFER_SIZE = 16 * 1024
    const val GIF_RETENTION_MS = 10 * 60 * 1000L
    const val GIF_LOAD_MORE_DEBOUNCE_MS = 250L
    const val GIF_CACHE_MAX_ENTRIES = 64
    // endregion

    // region Sharing
    /** Maximum number of images stored from a single ACTION_SEND_MULTIPLE share. */
    const val SHARE_MAX_IMAGES = 10
    // endregion

    // region Deletion
    /** Bounded so an unobservable buffer cannot trigger an unbounded run of deletes. */
    const val BEFORE_CURSOR_LIMIT = 125
    // endregion

    // region Preference keys
    /** Per-row height of the main keyboard, in dp (mirrored by every panel search keyboard). */
    const val KEY_ROW_HEIGHT_DP = 50

    /** Height of the hotkeys bar shown above a panel search keyboard, in dp. */
    const val HOTKEYS_HEIGHT_DP = 50

    /** Height of the clipboard item-detail action bar, in dp. */
    const val PANEL_ACTION_BAR_HEIGHT_DP = 50

    const val SHOW_NUMBER_ROW = "show_number_row"
    const val SHOW_ARROW_KEYS = "show_arrow_keys"
    const val KEY_POPUPS = "key_popups"
    const val CURSOR_CONTROL = "cursor_control"
    const val QUICK_DELETE = "quick_delete"
    const val GESTURE_TYPING = "gesture_typing"
    const val SHOW_SUGGESTIONS = "show_suggestions"
    const val LANGUAGE_ENGLISH = "language_english"
    const val LANGUAGE_INDONESIAN = "language_indonesian"
    const val AUTO_CAPITALISE = "auto_capitalise"
    const val DOUBLE_SPACE_PERIOD = "double_space_period"
    const val NEXT_WORD_SUGGESTIONS = "next_word_suggestions"
    const val AUTO_CORRECT = "auto_correct"
    const val EMOJI_SUGGESTIONS = "emoji_suggestions"
    const val SPELL_CHECK = "spell_check"
    const val DEDICATED_EMOJI_KEY = "dedicated_emoji_key"
    const val SOUND_ON_KEYPRESS = "sound_on_keypress"
    const val VIBRATION_ON_KEYPRESS = "vibration_on_keypress"
    const val EMOJI_FONT = "emoji_font"
    const val CLEAR_TYPING_DATA = "clear_typing_data"
    const val PERSONAL_DICTIONARY = "personal_dictionary_v1"

    /**
     * User-chosen cap on learned words; 0 means unlimited. The growth of the
     * personal dictionary is the user's call, not a built-in limit.
     */
    const val PERSONAL_DICTIONARY_LIMIT = "personal_dictionary_limit"
    const val DEFAULT_PERSONAL_DICTIONARY_LIMIT = 2000
    val PERSONAL_DICTIONARY_LIMIT_CHOICES = listOf(2000, 5000, 10000, 25000, 0)
    const val SNIPPETS = "text_snippets_v1"
    const val PERSONAL_BIGRAMS = "personal_bigrams_v1"
    const val PERSONAL_BIGRAM_LEARNING = "personal_bigram_learning"
    const val BLOCK_OFFENSIVE_WORDS = "block_offensive_words"

    /** Words the user explicitly blocked from suggestions (JSON array). */
    const val BLOCKED_WORDS = "blocked_words_v1"

    /** Words autocorrect must leave alone, learned from undo (JSON array). */
    const val AUTOCORRECT_EXCEPTIONS = "autocorrect_exceptions_v1"
    const val INCOGNITO_MODE = "incognito_mode"
    const val IMAGE_CLIPBOARD_HISTORY = "image_clipboard_history"
    const val CLIPBOARD_SUGGESTION = "clipboard_suggestion"
    /** Total non-pinned clipboard rows kept (text AND images). See ClipboardHistoryManager. */
    const val CLIPBOARD_MAX_ITEMS = "clipboard_max_items"
    /** Days an unpinned clip survives untouched before expiry. 0 = never expire. */
    const val CLIPBOARD_MAX_AGE_DAYS = "clipboard_max_age_days"
    const val DEFAULT_CLIPBOARD_MAX_ITEMS_INDEX = 2 // 40 rows — the historical cap
    const val DEFAULT_CLIPBOARD_MAX_AGE_INDEX = 0 // 0 = keep forever (historical behavior)
    const val KEYBOARD_HEIGHT_SCALE = "keyboard_height_scale"
    const val ONE_HANDED_MODE = "one_handed_mode"

    /** Settings home: keys of the sections the user collapsed (StringSet). */
    const val SETTINGS_COLLAPSED_SECTIONS = "settings_collapsed_sections"
    const val ONE_HANDED_OFF = 0
    const val ONE_HANDED_LEFT = 1
    const val ONE_HANDED_RIGHT = 2

    /** Width the keyboard occupies in one-handed mode, as a percent of the screen width. */
    const val ONE_HANDED_WIDTH_PERCENT = 78
    const val TOOLBAR_ORDER = "toolbar_order"
    const val HOTKEY_LOCK_ENABLED = "hotkey_lock_enabled"
    const val HOTKEY_ROW_VISIBLE = "hotkey_row_visible"
    const val HOTKEY_ORDER = "hotkey_order"
    const val HOTKEY_MACROS = "hotkey_macros"
    const val DEFAULT_IMAGE_CLIPBOARD_HISTORY = false
    const val DEFAULT_KEYBOARD_HEIGHT_SCALE = 100
    // endregion

    // region Theme
    const val KEY_THEME = "theme_mode"
    const val EMOJI_SKIN_TONE = "emoji_skin_tone"
    // endregion
}
