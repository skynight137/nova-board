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
    /**
     * Read window for [com.novaboard.ime.editing.DeletingEditor.textBeforeCursor] — how much text
     * before the cursor the IME may inspect when measuring a word. It is NOT a delete count: the
     * number of characters removed is decided by the word boundary in
     * [com.novaboard.ime.editing.quickDeleteCount].
     *
     * Sized so a long unbroken token (URLs, hashes, base64) is measured whole instead of being
     * truncated mid-word, which would otherwise need several quick-delete ticks to clear.
     *
     * Note the worst case is bounded by this window: a window consisting entirely of separators (a
     * whitespace run) is returned in full as the delete count, and an unverifiable buffer delivers
     * that as one DEL key event per character at [QUICK_DELETE_KEY_SPACING_MS]. At 1000 that is a
     * ~100s burst — stop it by lifting the finger (see KeyboardView's delete-gesture-end callback),
     * or clamp the burst count if that is too long to leave unattended.
     */
    const val BEFORE_CURSOR_LIMIT = 1000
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
    const val DEDICATED_EMOJI_KEY = "dedicated_emoji_key"
    const val SOUND_ON_KEYPRESS = "sound_on_keypress"
    const val VIBRATION_ON_KEYPRESS = "vibration_on_keypress"
    const val EMOJI_FONT = "emoji_font"
    const val CLEAR_TYPING_DATA = "clear_typing_data"
    const val INCOGNITO_MODE = "incognito_mode"
    const val IMAGE_CLIPBOARD_HISTORY = "image_clipboard_history"
    const val KEYBOARD_HEIGHT_SCALE = "keyboard_height_scale"
    const val TOOLBAR_ORDER = "toolbar_order"
    const val HOTKEY_LOCK_ENABLED = "hotkey_lock_enabled"
    const val HOTKEY_ORDER = "hotkey_order"
    const val HOTKEY_MACROS = "hotkey_macros"
    const val DEFAULT_IMAGE_CLIPBOARD_HISTORY = false
    const val DEFAULT_KEYBOARD_HEIGHT_SCALE = 100
    // endregion

    // region Theme
    const val KEY_THEME = "theme_mode"
    // endregion
}
