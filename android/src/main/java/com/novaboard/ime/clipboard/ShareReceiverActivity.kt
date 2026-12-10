package com.novaboard.ime.clipboard

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Parcelable
import android.widget.Toast
import com.novaboard.ime.AppConfig
import com.novaboard.ime.R
import com.novaboard.ime.settings.KeyboardPreferences
import com.novaboard.ime.util.AppLog

/**
 * Share target that stores content shared from other apps (gallery, browser, ...) into clipboard
 * history. Runs without UI: shared content URIs only carry temporary read grants for the lifetime
 * of this activity, so bytes are copied into app-private storage synchronously before [finish].
 */
class ShareReceiverActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (KeyboardPreferences.isIncognitoMode(this)) {
            Toast.makeText(this, R.string.share_blocked_incognito, Toast.LENGTH_LONG).show()
            finish()
            return
        }
        val saved = storeSharedContent(intent)
        val message =
            when {
                saved > 1 -> resources.getQuantityString(R.plurals.share_saved_to_clipboard_count, saved, saved)
                saved == 1 -> getString(R.string.share_saved_to_clipboard)
                else -> getString(R.string.share_save_failed)
            }
        Toast.makeText(this, message, if (saved > 0) Toast.LENGTH_SHORT else Toast.LENGTH_LONG)
            .show()
        finish()
    }

    private fun storeSharedContent(intent: Intent): Int =
        when (intent.action) {
            Intent.ACTION_SEND -> storeSingle(intent)
            Intent.ACTION_SEND_MULTIPLE -> storeMultiple(intent)
            else -> 0
        }

    private fun storeSingle(intent: Intent): Int {
        val type = intent.type.orEmpty()
        return when {
            type.startsWith("image/") -> {
                val uri = intent.getParcelableExtraCompat(Intent.EXTRA_STREAM, Uri::class.java)
                if (uri != null) storeImage(uri, type) else 0
            }
            type.startsWith("text/") -> storeText(intent.getStringExtra(Intent.EXTRA_TEXT))
            else -> 0
        }
    }

    private fun storeMultiple(intent: Intent): Int {
        val type = intent.type.orEmpty()
        if (!type.startsWith("image/")) return 0
        val uris =
            intent.getParcelableArrayListExtraCompat(Intent.EXTRA_STREAM, Uri::class.java)
                ?: return 0
        return uris.take(AppConfig.SHARE_MAX_IMAGES).count { uri -> storeImage(uri, type) == 1 }
    }

    private fun storeImage(uri: Uri, mimeType: String): Int =
        runCatching { ClipboardHistoryManager.addSharedImage(this, uri, mimeType) }
            .onFailure { AppLog.e("ShareReceiver", "Failed to store shared image", it) }
            .getOrNull()
            ?.let { 1 } ?: 0

    private fun storeText(text: String?): Int =
        runCatching { ClipboardHistoryManager.addSharedText(this, text.orEmpty()) }
            .onFailure { AppLog.e("ShareReceiver", "Failed to store shared text", it) }
            .getOrNull()
            ?.let { 1 } ?: 0

    private fun <T : Parcelable> Intent.getParcelableExtraCompat(
        name: String,
        type: Class<T>,
    ): T? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getParcelableExtra(name, type)
        } else {
            @Suppress("DEPRECATION")
            getParcelableExtra(name) as? T
        }

    private fun <T : Parcelable> Intent.getParcelableArrayListExtraCompat(
        name: String,
        type: Class<T>,
    ): ArrayList<T>? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getParcelableArrayListExtra(name, type)
        } else {
            @Suppress("DEPRECATION") getParcelableArrayListExtra(name)
        }
}
