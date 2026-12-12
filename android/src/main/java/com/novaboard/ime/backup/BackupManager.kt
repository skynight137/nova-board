package com.novaboard.ime.backup

import android.content.Context
import com.novaboard.ime.AppConfig
import com.novaboard.ime.clipboard.ClipboardHistoryManager
import com.novaboard.ime.emoji.EmojiRecents
import com.novaboard.ime.settings.KeyboardPreferences

/**
 * Builds and applies full local backups: every user preference plus the learned personal
 * dictionary, as one JSON file the user keeps wherever they like. No network, no account — the
 * privacy model stays intact.
 *
 * Three stored keys are deliberately excluded from the settings section: the personal dictionary
 * and the learned word pairs (they travel as their own sections) and the one-shot
 * clear-typing-data trigger, which is an action, not a setting.
 */
object BackupManager {

    private val EXCLUDED_SETTING_KEYS =
        setOf(AppConfig.CLEAR_TYPING_DATA, AppConfig.PERSONAL_DICTIONARY, AppConfig.PERSONAL_BIGRAMS)

    fun createBackup(context: Context, nowMillis: Long = System.currentTimeMillis()): String {
        val settings =
            KeyboardPreferences.snapshotSettings(context).filterKeys {
                it !in EXCLUDED_SETTING_KEYS
            }
        return BackupCodec.encode(
            BackupData(
                settings,
                PersonalDictionaryStore.load(context),
                PersonalDictionaryStore.loadBigrams(context),
                emojiRecents = EmojiRecents.get(context),
                pinnedClips = ClipboardHistoryManager.pinnedTexts(context),
            ),
            nowMillis,
        )
    }

    /** Decodes and applies [json] over the current state; returns what was restored. */
    fun applyBackup(context: Context, json: String): BackupData =
        applyBackup(context, BackupCodec.decode(json))

    /** Applies an already-decoded [data] over the current state. */
    fun applyBackup(context: Context, data: BackupData): BackupData {
        KeyboardPreferences.applySettings(context, data.settings)
        PersonalDictionaryStore.save(context, data.personalWords)
        PersonalDictionaryStore.saveBigrams(context, data.personalBigrams)
        EmojiRecents.setAll(context, data.emojiRecents)
        ClipboardHistoryManager.restorePinnedTexts(context, data.pinnedClips)
        return data
    }
}
