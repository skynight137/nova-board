package com.novaboard.ime.clipboard

import android.content.ClipData
import android.content.ClipboardManager as SystemClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.core.content.edit
import androidx.core.net.toUri
import com.novaboard.ime.AppConfig
import com.novaboard.ime.settings.KeyboardPreferences
import java.io.File
import java.util.UUID
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Ids to drop under the retention policy, computed as a pure function for testability: [maxSize]
 * oldest unpinned entries (list order = newest first), plus unpinned entries whose
 * [ClipboardItem.lastTouchedAtMs] is older than [maxAgeDays] before [nowMs] (0 = no age limit).
 * Pinned entries are never doomed. Zero timestamps (legacy saves) never expire by age.
 */
internal fun retentionDoomed(
    items: List<ClipboardItem>,
    maxSize: Int,
    maxAgeDays: Int,
    nowMs: Long,
): Set<Long> {
    val doomed = mutableSetOf<Long>()
    if (maxAgeDays > 0) {
        val cutoff = nowMs - maxAgeDays.toLong() * 24L * 60L * 60L * 1000L
        items.filter { !it.pinned && it.lastTouchedAtMs in 1..cutoff }.forEach { doomed += it.id }
    }
    val unpinned = items.filter { !it.pinned && it.id !in doomed }
    if (unpinned.size > maxSize) {
        doomed += unpinned.drop(maxSize).map { it.id }
    }
    return doomed
}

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
    /** When the clip entered history (copy/share time), in epoch millis. */
    val createdAtMs: Long = 0L,
    /** When it was last copied again, pasted, pinned or otherwise touched; expiry clock. */
    val lastTouchedAtMs: Long = 0L,
    /**
     * SHA-256 of the image bytes, for IMAGE entries whose bytes were hashed at capture
     * time; null for text and for image entries stored before hashing existed. Every image
     * capture lands in a fresh file with a fresh URI, so the URI alone can never recognize
     * the same picture copied twice — the content hash can.
     */
    val contentHash: String? = null,
) {
    /**
     * Content equality for dedupe: same text, and the same image — by URI, or by content
     * hash when both sides carry one (the re-copied picture always has a new URI).
     */
    fun hasSameContentAs(other: ClipboardItem): Boolean =
        text == other.text &&
            (imageUri == other.imageUri ||
                (contentHash != null && contentHash == other.contentHash))
}

/**
 * Listens to the system clipboard and keeps a capped, persisted history. Text and images are both
 * supported. Image content is copied into app-private storage and exposed through
 * [ClipboardContentProvider], so provider grants do not need to survive a restart.
 */
class ClipboardHistoryManager(private val context: Context) {

    companion object {
        private const val PREFS = "novaboard_clipboard"
        private const val KEY_ITEMS = "items"
        private const val DAY_MS = 24L * 60L * 60L * 1000L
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
            preferences.edit { putString(KEY_ITEMS, cleanup.remainingJson) }
            if (cleanup.removedCount > 0) {
                File(context.filesDir, IMAGE_DIR).listFiles()?.forEach { it.delete() }
            }
            return cleanup.removedCount
        }

        /** Pinned text clips, newest first, for backup. Image clips never travel. */
        fun pinnedTexts(context: Context): List<String> {
            val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_ITEMS, null) ?: return emptyList()
            return ClipboardPersistence.decode(raw).items
                .filter { it.pinned && it.type == ClipType.TEXT }
                .mapNotNull { it.text }
        }

        /**
         * Replaces the pinned text clips with [texts] (backup restore), keeping unpinned
         * history and image clips untouched.
         */
        fun restorePinnedTexts(context: Context, texts: List<String>) {
            val preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val existing = preferences.getString(KEY_ITEMS, null)
                ?.let { ClipboardPersistence.decode(it) }
            val kept = existing?.items.orEmpty()
                .filterNot { it.pinned && it.type == ClipType.TEXT }
            var nextId = existing?.nextId ?: 1L
            val now = System.currentTimeMillis()
            val restored = texts.distinct().map { text ->
                ClipboardItem(
                    id = nextId++,
                    type = ClipType.TEXT,
                    text = text,
                    pinned = true,
                    createdAtMs = now,
                    lastTouchedAtMs = now,
                )
            }
            preferences.edit {
                putString(KEY_ITEMS, ClipboardPersistence.encode(restored + kept))
            }
        }

        /**
         * Stores an image explicitly shared from another app into the persisted history. Explicit
         * sharing expresses user intent directly, so it bypasses the passive image-retention
         * preference; incognito mode still suppresses storage. Returns the stored item, or null
         * when nothing was stored.
         */
        fun addSharedImage(context: Context, source: Uri, mimeType: String): ClipboardItem? {
            if (KeyboardPreferences.isIncognitoMode(context)) return null
            val copied = copyImage(context, source, mimeType) ?: return null
            return addSharedEntry(
                context,
                ClipboardItem(
                    0L,
                    ClipType.IMAGE,
                    imageUri = copied.uri.toString(),
                    createdAtMs = System.currentTimeMillis(),
                    lastTouchedAtMs = System.currentTimeMillis(),
                    contentHash = copied.contentHash,
                ),
            )
        }

        /**
         * Stores text explicitly shared from another app into the persisted history. Incognito mode
         * suppresses storage. Returns the stored item, or null when nothing was stored.
         */
        fun addSharedText(context: Context, text: String): ClipboardItem? {
            if (KeyboardPreferences.isIncognitoMode(context)) return null
            val clean = clipboardText(directText = text, coercedText = null) ?: return null
            val now = System.currentTimeMillis()
            return addSharedEntry(
                context,
                ClipboardItem(
                    0L,
                    ClipType.TEXT,
                    text = clean,
                    createdAtMs = now,
                    lastTouchedAtMs = now,
                ),
            )
        }

        private fun addSharedEntry(context: Context, candidate: ClipboardItem): ClipboardItem? {
            val preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val maxItems =
                com.novaboard.ime.settings.CLIPBOARD_SIZE_CHOICES[
                        KeyboardPreferences.getClipboardMaxItems(context)]
            val result =
                ClipboardPersistence.addEntry(
                    preferences.getString(KEY_ITEMS, null),
                    candidate,
                    maxItems,
                )
            if (result == null) {
                // Consecutive duplicate: content is already at the head of the history.
                if (candidate.type == ClipType.IMAGE) {
                    candidate.imageUri?.let { deleteImageFile(context, it.toUri()) }
                }
                return candidate
            }
            preferences.edit { putString(KEY_ITEMS, result.json) }
            result.evictedImageUris.forEach { deleteImageFile(context, it.toUri()) }
            return result.storedItem
        }

        /** A freshly stored private copy of a captured image, with its content hash. */
        internal data class CopiedImage(val uri: Uri, val contentHash: String)

        private fun copyImage(context: Context, source: Uri, mimeType: String): CopiedImage? {
            val extension = if (mimeType.endsWith("png")) ".png" else ".bin"
            val directory = File(context.filesDir, IMAGE_DIR).apply { mkdirs() }
            val file = File(directory, "${UUID.randomUUID()}$extension")
            return runCatching {
                    val digest =
                        context.contentResolver.openInputStream(source).use { input ->
                            checkNotNull(input) { "Image source is unreadable" }
                            val hashing = ImageContentHash.digestStream(input)
                            file.outputStream().use { output -> hashing.copyTo(output) }
                            hashing
                        }
                    CopiedImage(
                        "content://$OWN_AUTHORITY/${file.name}".toUri(),
                        ImageContentHash.hexDigest(digest),
                    )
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
    private val changedListeners = mutableListOf<() -> Unit>()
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

    /** Additional change listener (the panel owns [setOnChangedListener]'s slot). */
    fun addOnChangedListener(l: () -> Unit) {
        synchronized(changedListeners) { changedListeners += l }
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
                            val now = System.currentTimeMillis()
                            ClipboardItem(
                                nextId++,
                                ClipType.TEXT,
                                text = text,
                                createdAtMs = now,
                                lastTouchedAtMs = now,
                            )
                        }
                item.uri != null && desc.hasMimeType("image/*") ->
                    copyImage(context, item.uri, desc.getMimeType(0) ?: "image/*")?.let { copied ->
                        val now = System.currentTimeMillis()
                        ClipboardItem(
                            nextId++,
                            ClipType.IMAGE,
                            imageUri = copied.uri.toString(),
                            createdAtMs = now,
                            lastTouchedAtMs = now,
                            contentHash = copied.contentHash,
                        )
                    }
                else -> null
            } ?: return

        synchronized(items) {
            // The history never holds the same content twice. A re-copy of content that is
            // already stored moves that content back to the top (the fresh entry carries the
            // newest id, which is what getItems() sorts by) instead of adding a duplicate row;
            // a pinned duplicate is only touched, so its retention clock restarts without
            // disturbing the pin. A fresh copy still counts as a touch either way, so an entry
            // in active use never silently expires.
            val duplicateIdx = items.indexOfFirst { it.hasSameContentAs(newEntry) }
            if (duplicateIdx >= 0) {
                val duplicate = items[duplicateIdx]
                if (duplicate.pinned) {
                    items[duplicateIdx] =
                        duplicate.copy(lastTouchedAtMs = System.currentTimeMillis())
                    // The fresh copy is not stored; its private file must not be orphaned.
                    if (newEntry.type == ClipType.IMAGE && newEntry.imageUri != duplicate.imageUri) {
                        deleteImageFile(newEntry)
                    }
                    save()
                    return
                }
                items.removeAt(duplicateIdx)
                // The superseded entry's image file is replaced by the fresh copy's file.
                if (duplicate.type == ClipType.IMAGE && duplicate.imageUri != newEntry.imageUri) {
                    deleteImageFile(duplicate)
                }
            }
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
            items[idx] =
                items[idx].copy(
                    pinned = !items[idx].pinned,
                    lastTouchedAtMs = System.currentTimeMillis(),
                )
            save()
            notifyChanged()
        }
    }

    /** Records that a clip was pasted: restarts its retention clock without moving its row. */
    fun touch(id: Long) {
        worker.execute {
            if (stopped) return@execute
            val idx = items.indexOfFirst { it.id == id }
            if (idx == -1) return@execute
            if (items[idx].lastTouchedAtMs == System.currentTimeMillis()) return@execute
            items[idx] = items[idx].copy(lastTouchedAtMs = System.currentTimeMillis())
            save()
        }
    }

    /** Re-applies retention after the size/age settings changed; safe from any thread. */
    fun retrim() {
        runCatching {
            worker.execute {
                if (stopped) return@execute
                synchronized(items) {
                    val before = items.size
                    trim()
                    if (items.size != before) save()
                }
                notifyChanged()
            }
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
        mainHandler.post {
            if (!stopped) {
                listener?.invoke()
                synchronized(changedListeners) { changedListeners.toList() }.forEach { it() }
            }
        }
    }

    /**
     * Enforces the user's two clipboard budgets: an age limit (unpinned clips untouched for longer
     * than the chosen lifetime expire) and a row limit (oldest unpinned clips beyond the chosen
     * size are dropped). Pinned clips are exempt from both. Reads the settings fresh so a change in
     * the Settings app applies to the very next capture/load.
     */
    private fun trim() {
        val maxAgeDays =
            com.novaboard.ime.settings.CLIPBOARD_AGE_CHOICES[
                    KeyboardPreferences.getClipboardMaxAgeDays(context)]
        val now = System.currentTimeMillis()
        val maxSize =
            com.novaboard.ime.settings.CLIPBOARD_SIZE_CHOICES[
                    KeyboardPreferences.getClipboardMaxItems(context)]
        val doomed = retentionDoomed(items, maxSize, maxAgeDays, now)
        if (doomed.isNotEmpty()) {
            items.filter { it.id in doomed }.forEach(::deleteImageFile)
            items.removeAll { it.id in doomed }
        }
    }

    private fun deleteImageFile(item: ClipboardItem) {
        val uri = item.imageUri?.let(Uri::parse) ?: return
        deleteImageFile(context, uri)
    }

    private fun save() {
        context
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit {
                putString(KEY_ITEMS, ClipboardPersistence.encode(items))
            }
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
        val uri = rawUri.toUri()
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
