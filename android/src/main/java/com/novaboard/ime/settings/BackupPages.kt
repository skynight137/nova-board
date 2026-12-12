package com.novaboard.ime.settings

import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import com.novaboard.ime.R
import com.novaboard.ime.backup.BackupCodec
import com.novaboard.ime.backup.BackupCrypto
import com.novaboard.ime.backup.BackupData
import com.novaboard.ime.backup.BackupDecryptException
import com.novaboard.ime.backup.BackupFormatException
import com.novaboard.ime.backup.BackupManager
import com.novaboard.ime.util.AppLog

/**
 * Backup export/import dialogs, extracted from [MainActivity] as extension
 * functions. The activity-result launchers stay on the activity (they must be
 * registered before it starts); these functions only drive the dialogs and
 * hand off to them.
 */

internal fun MainActivity.decodeAndConfirmBackup(text: String) {
    runCatching { BackupCodec.decode(text) }
        .onSuccess { data -> showImportBackupDialog(data) }
        .onFailure {
            AppLog.e("MainActivity", "Failed to decode backup", it)
            val message =
                if (it is BackupFormatException) R.string.backup_invalid_file
                else R.string.backup_import_failed
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        }
}

/** Asks for the passphrase of an encrypted backup, then continues as a plain import. */
internal fun MainActivity.showDecryptBackupDialog(envelopeText: String) {
    val field = passphraseField(getString(R.string.backup_passphrase))
    val container =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(field)
        }
    AlertDialog.Builder(this)
        .setTitle(R.string.backup_encrypted_title)
        .setMessage(R.string.backup_encrypted_prompt)
        .setView(container)
        .setNegativeButton(android.R.string.cancel, null)
        .setPositiveButton(R.string.backup_decrypt_action) { _, _ ->
            runCatching { BackupCodec.decode(BackupCrypto.decrypt(envelopeText, field.text.toString())) }
                .onSuccess { data -> showImportBackupDialog(data) }
                .onFailure {
                    AppLog.e("MainActivity", "Failed to open encrypted backup", it)
                    val message =
                        when (it) {
                            is BackupDecryptException -> R.string.backup_wrong_passphrase
                            is BackupFormatException -> R.string.backup_invalid_file
                            else -> R.string.backup_import_failed
                        }
                    Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                }
        }
        .show()
}

/** A password-style text field for the backup passphrase dialogs. */
internal fun MainActivity.passphraseField(hint: String): EditText =
    EditText(this).apply {
        this.hint = hint
        inputType =
            android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        setSingleLine(true)
    }

/** TEMPORARY quick-delete diagnostic. Remove with every other "NovaBoardDel" reference. */

internal fun MainActivity.launchBackupExport() {
    val options =
        arrayOf(
            getString(R.string.backup_export_plain),
            getString(R.string.backup_export_encrypted),
        )
    AlertDialog.Builder(this)
        .setTitle(R.string.export_backup)
        .setItems(options) { _, which ->
            if (which == 1) showExportPassphraseDialog() else startBackupDocument()
        }
        .setNegativeButton(android.R.string.cancel, null)
        .show()
}

/** Collects and confirms the passphrase for an encrypted export. */
internal fun MainActivity.showExportPassphraseDialog() {
    val first = passphraseField(getString(R.string.backup_passphrase))
    val second = passphraseField(getString(R.string.backup_passphrase_confirm))
    val container =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(first)
            addView(second)
        }
    AlertDialog.Builder(this)
        .setTitle(R.string.backup_encrypted_title)
        .setView(container)
        .setNegativeButton(android.R.string.cancel, null)
        .setPositiveButton(R.string.backup_encrypt_action) { _, _ ->
            val passphrase = first.text.toString()
            when {
                passphrase.isEmpty() ->
                    Toast.makeText(this, R.string.backup_passphrase_empty, Toast.LENGTH_LONG)
                        .show()
                passphrase != second.text.toString() ->
                    Toast.makeText(
                            this,
                            R.string.backup_passphrase_mismatch,
                            Toast.LENGTH_LONG,
                        )
                        .show()
                else -> {
                    pendingExportPassphrase = passphrase
                    startBackupDocument()
                }
            }
        }
        .show()
}

internal fun MainActivity.startBackupDocument() {
    try {
        createBackup.launch("NovaBoard-backup.json")
    } catch (_: ActivityNotFoundException) {
        pendingExportPassphrase = null
        Toast.makeText(this, R.string.backup_export_failed, Toast.LENGTH_LONG).show()
    }
}

internal fun MainActivity.launchBackupImport() {
    try {
        openBackup.launch(arrayOf("application/json", "text/plain"))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(this, R.string.backup_import_failed, Toast.LENGTH_LONG).show()
    }
}

internal fun MainActivity.showImportBackupDialog(data: BackupData) {
    val summary = BackupCodec.summarize(data)
    val preview = StringBuilder()
    if (summary.createdAtMillis > 0) {
        val created =
            java.text.DateFormat.getDateTimeInstance(
                    java.text.DateFormat.MEDIUM,
                    java.text.DateFormat.SHORT,
                )
                .format(java.util.Date(summary.createdAtMillis))
        preview.append(
            getString(R.string.backup_preview_created, created, summary.version)
        )
        preview.append("\n\n")
    }
    preview.append(
        listOf(
                R.plurals.backup_preview_settings to summary.settingsCount,
                R.plurals.backup_preview_words to summary.personalWordsCount,
                R.plurals.backup_preview_pairs to summary.bigramPairsCount,
                R.plurals.backup_preview_snippets to summary.snippetsCount,
                R.plurals.backup_preview_blocked to summary.blockedWordsCount,
                R.plurals.backup_preview_emoji_recents to summary.emojiRecentsCount,
                R.plurals.backup_preview_pinned_clips to summary.pinnedClipsCount,
            )
            .joinToString("\n") { (plurals, count) ->
                resources.getQuantityString(plurals, count, count)
            }
    )
    preview.append("\n\n")
    preview.append(getString(R.string.backup_import_confirm_message))
    AlertDialog.Builder(this)
        .setTitle(R.string.backup_import_confirm_title)
        .setMessage(preview.toString())
        .setPositiveButton(android.R.string.ok) { _, _ ->
            runCatching { BackupManager.applyBackup(this, data) }
                .onSuccess { applied ->
                    Toast.makeText(
                            this,
                            getString(
                                R.string.backup_imported,
                                resources.getQuantityString(
                                    R.plurals.backup_imported_settings,
                                    applied.settings.size,
                                    applied.settings.size,
                                ),
                                resources.getQuantityString(
                                    R.plurals.backup_imported_words,
                                    applied.personalWords.size,
                                    applied.personalWords.size,
                                ),
                            ),
                            Toast.LENGTH_LONG,
                        )
                        .show()
                }
                .onFailure {
                    AppLog.e("MainActivity", "Failed to apply backup", it)
                    Toast.makeText(this, R.string.backup_import_failed, Toast.LENGTH_LONG)
                        .show()
                }
        }
        .setNegativeButton(android.R.string.cancel, null)
        .show()
}

