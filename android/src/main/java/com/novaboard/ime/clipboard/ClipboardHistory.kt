package com.novaboard.ime.clipboard

import android.content.ClipData
import android.content.ClipboardManager as SystemClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.novaboard.ime.AppConfig
import com.novaboard.ime.settings.KeyboardPreferences
import java.io.File
import java.util.UUID
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

enum class ClipType {
    TEXT,
    IMAGE,
}

data class ClipboardItem(
    val id: Long,
    val type: ClipType,
    val text: String? = null,
    val imageUri: String? = null,
    val pinned: Boolean = false,
)

/**
 * Listens to the system clipboard and keeps a capped, persisted history. Text and images are both
 * supported. Image content is copied into app-private storage and exposed through
 * [ClipboardContentProvider], so provider grants do not need to survive a restart.
 */
class ClipboardHistoryManager(private val context: Context) {

    companion object {
        private const val PREFS = "novaboard_clipboard"
        private const val KEY_ITEMS = "items"
        private const val MAX_UNPINNED = 40
        private const val IMAGE_DIR = "clipboard-images"
        private const val OWN_AUTHORITY = "com.novaboard.ime.clipboard"

        /**
         * Removes persisted image entries and all private image files without touching text
         * history. Safe to call repeatedly.
         */
        fun clearStoredImageHistory(context: Context): Int {
            val preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val raw = preferences.getString(KEY_ITEMS, null)
            if (raw == null) return 0
            val cleanup = ClipboardPersistence.removeImageEntries(raw) ?: return 0
            preferences.edit().putString(KEY_ITEMS, cleanup.remainingJson).apply()
            if (cleanup.removedCount > 0) {
                File(context.filesDir, IMAGE_DIR).listFiles()?.forEach { it.delete() }
            }
            return cleanup.removedCount
        }

        /**
         * Stores an image explicitly shared from another app into the persisted history. Explicit
         * sharing expresses user intent directly, so it bypasses the passive image-retention
         * preference; incognito mode still suppresses storage. Returns the stored item, or null
         * when nothing was stored.
         */
        fun addSharedImage(context: Context, source: Uri, mimeType: String): ClipboardItem? {
            if (KeyboardPreferences.isIncognitoMode(context)) return null
            val storedUri = copyImage(context, source, mimeType) ?: return null
            return addSharedEntry(
                context,
                ClipboardItem(0L, ClipType.IMAGE, imageUri = storedUri.toString()),
            )
        }

        /**
         * Stores text explicitly shared from another app into the persisted history. Incognito mode
         * suppresses storage. Returns the stored item, or null when nothing was stored.
         */
        fun addSharedText(context: Context, text: String): ClipboardItem? {
            if (KeyboardPreferences.isIncognitoMode(context)) return null
            val clean = clipboardText(directText = text, coercedText = null) ?: return null
            return addSharedEntry(context, ClipboardItem(0L, ClipType.TEXT, text = clean))
        }

        private fun addSharedEntry(context: Context, candidate: ClipboardItem): ClipboardItem? {
            val preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val result =
                ClipboardPersistence.addEntry(
                    preferences.getString(KEY_ITEMS, null),
                    candidate,
                    MAX_UNPINNED,
                )
            if (result == null) {
                // Consecutive duplicate: content is already at the head of the history.
                if (candidate.type == ClipType.IMAGE) {
                    candidate.imageUri?.let { deleteImageFile(context, Uri.parse(it)) }
                }
                return candidate
            }
            preferences.edit().putString(KEY_ITEMS, result.json).apply()
            result.evictedImageUris.forEach { deleteImageFile(context, Uri.parse(it)) }
            return result.storedItem
        }

        private fun copyImage(context: Context, source: Uri, mimeType: String): Uri? {
            val extension = if (mimeType.endsWith("png")) ".png" else ".bin"
            val directory = File(context.filesDir, IMAGE_DIR).apply { mkdirs() }
            val file = File(directory, "${UUID.randomUUID()}$extension")
            return runCatching {
                    context.contentResolver.openInputStream(source).use { input ->
                        checkNotNull(input) { "Image source is unreadable" }
                        file.outputStream().use { output -> input.copyTo(output) }
                    }
                    Uri.parse("content://$OWN_AUTHORITY/${file.name}")
                }
                .getOrElse {
                    file.delete()
                    null
                }
        }

        private fun deleteImageFile(context: Context, uri: Uri) {
            if (uri.authority == OWN_AUTHORITY) {
                File(File(context.filesDir, IMAGE_DIR), uri.lastPathSegment.orEmpty()).delete()
            }
        }
    }

    private val systemClipboard =
        context.getSystemService(Context.CLIPBOARD_SERVICE) as SystemClipboardManager

    private val items = mutableListOf<ClipboardItem>()
    private var nextId = 1L
    private var listener: (() -> Unit)? = null
    private val worker: ExecutorService = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var stopped = false
    private var captureEnabled = false

    private val clipListener = SystemClipboardManager.OnPrimaryClipChangedListener {
        if (!stopped)
            systemClipboard.primaryClip?.let { clip ->
                runCatching { worker.execute { addFromClipData(clip) } }
            }
    }

    fun start() {
        worker.execute {
            load()
            setCaptureEnabledInternal(!KeyboardPreferences.isIncognitoMode(context))
        }
    }

    fun stop() {
        stopped = true
        if (captureEnabled) {
            systemClipboard.removePrimaryClipChangedListener(clipListener)
            captureEnabled = false
        }
        worker.shutdown()
    }

    fun setCaptureEnabled(enabled: Boolean) {
        if (captureEnabled == enabled) return
        runCatching { worker.execute { setCaptureEnabledInternal(enabled) } }
    }

    private fun setCaptureEnabledInternal(enabled: Boolean) {
        if (stopped || captureEnabled == enabled) return
        captureEnabled = enabled
        if (enabled) {
            systemClipboard.addPrimaryClipChangedListener(clipListener)
        } else {
            systemClipboard.removePrimaryClipChangedListener(clipListener)
        }
    }

    fun setOnChangedListener(l: () -> Unit) {
        listener = l
    }

    fun removeOnChangedListener() {
        listener = null
    }

    /**
     * Re-reads persisted history from storage, picking up items written by other components (for
     * example the share target) while this manager instance was alive. Notifies the registered
     * listener once the reload completes.
     */
    fun reloadFromStorage() {
        if (stopped) return
        runCatching {
            worker.execute {
                if (stopped) return@execute
                load()
                notifyChanged()
            }
        }
    }

    fun getItems(): List<ClipboardItem> =
        synchronized(items) {
            items.sortedWith(
                compareByDescending<ClipboardItem> { it.pinned }.thenByDescending { it.id }
            )
        }

    private fun addFromClipData(clip: ClipData) {
        if (!captureEnabled || KeyboardPreferences.isIncognitoMode(context)) return
        if (clip.itemCount == 0) return
        val item = clip.getItemAt(0)
        val desc = clip.description
        val isImage = item.uri != null && desc.hasMimeType("image/*")
        if (
            isImage &&
                !shouldCaptureClipboard(
                    ClipType.IMAGE,
                    KeyboardPreferences.isIncognitoMode(context),
                    KeyboardPreferences.getBoolean(
                        context,
                        AppConfig.IMAGE_CLIPBOARD_HISTORY,
                    ),
                )
        ) {
            return
        }

        val newEntry =
            when {
                !isImage ->
                    clipboardText(
                            directText = item.text?.toString(),
                            coercedText = item.coerceToText(context)?.toString(),
                        )
                        ?.let { text ->
                            ClipboardItem(nextId++, ClipType.TEXT, text = text)
                        }
                item.uri != null && desc.hasMimeType("image/*") ->
                    copyImage(context, item.uri, desc.getMimeType(0) ?: "image/*")?.let { uri ->
                        ClipboardItem(nextId++, ClipType.IMAGE, imageUri = uri.toString())
                    }
                else -> null
            } ?: return

        synchronized(items) {
            // avoid duplicate consecutive entries
            if (
                items.firstOrNull()?.let {
                    it.text == newEntry.text && it.imageUri == newEntry.imageUri
                } == true
            )
                return
            items.add(0, newEntry)
            trim()
            save()
        }
        notifyChanged()
    }

    fun togglePin(id: Long) {
        worker.execute {
            if (stopped) return@execute
            val idx = items.indexOfFirst { it.id == id }
            if (idx == -1) return@execute
            items[idx] = items[idx].copy(pinned = !items[idx].pinned)
            save()
            notifyChanged()
        }
    }

    fun delete(id: Long) {
        worker.execute {
            if (stopped) return@execute
            items.filter { it.id == id }.forEach(::deleteImageFile)
            items.removeAll { it.id == id }
            save()
            notifyChanged()
        }
    }

    private fun notifyChanged() {
        mainHandler.post { if (!stopped) listener?.invoke() }
    }

    private fun trim() {
        val unpinned = items.filter { !it.pinned }
        if (unpinned.size > MAX_UNPINNED) {
            val toDrop = unpinned.drop(MAX_UNPINNED).map { it.id }.toSet()
            items.filter { it.id in toDrop }.forEach(::deleteImageFile)
            items.removeAll { it.id in toDrop }
        }
    }

    private fun deleteImageFile(item: ClipboardItem) {
        val uri = item.imageUri?.let(Uri::parse) ?: return
        deleteImageFile(context, uri)
    }

    private fun save() {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ITEMS, ClipboardPersistence.encode(items))
            .apply()
    }

    private fun load() {
        val raw =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_ITEMS, null)
                ?: return
        val loaded = ClipboardPersistence.decode(raw)
        items.clear()
        nextId = loaded.nextId
        loaded.items.forEach { item ->
            val migrated = if (item.type == ClipType.IMAGE) migrateImage(item) else item
            if (migrated != null) items.add(migrated)
        }
        trim()
        cleanupOrphanImages()
        save()
    }

    private fun migrateImage(item: ClipboardItem): ClipboardItem? {
        val rawUri = item.imageUri ?: return null
        val uri = Uri.parse(rawUri)
        return if (uri.authority == OWN_AUTHORITY) {
            item.takeIf {
                File(File(context.filesDir, IMAGE_DIR), uri.lastPathSegment.orEmpty()).isFile
            }
        } else {
            copyImage(context, uri, "image/*")?.let { item.copy(imageUri = it.toString()) }
        }
    }

    private fun cleanupOrphanImages() {
        val retained = items.mapNotNull { it.imageUri?.let(Uri::parse)?.lastPathSegment }.toSet()
        File(context.filesDir, IMAGE_DIR).listFiles()?.forEach { file ->
            if (file.name !in retained) file.delete()
        }
    }
}
