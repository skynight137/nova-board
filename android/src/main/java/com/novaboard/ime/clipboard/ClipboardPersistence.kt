package com.novaboard.ime.clipboard

import org.json.JSONArray
import org.json.JSONObject

data class ClipboardLoadResult(
    val items: List<ClipboardItem>,
    val nextId: Long,
)

data class ImageCleanupResult(
    val remainingJson: String,
    val removedCount: Int,
)

data class ClipboardAddResult(
    val json: String,
    val storedItem: ClipboardItem,
    val evictedImageUris: List<String>,
)

internal object ClipboardPersistence {
    fun decode(raw: String): ClipboardLoadResult {
        val array =
            runCatching { JSONArray(raw) }.getOrNull()
                ?: return ClipboardLoadResult(emptyList(), 1L)
        val items = buildList {
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index)?.let(::decodeItem) ?: continue
                add(item)
            }
        }
        return ClipboardLoadResult(items, items.maxOfOrNull { it.id }?.plus(1) ?: 1L)
    }

    fun encode(items: List<ClipboardItem>): String =
        JSONArray()
            .apply {
                items.forEach { item ->
                    put(
                        JSONObject().apply {
                            put("id", item.id)
                            put("type", item.type.name)
                            put("text", item.text ?: JSONObject.NULL)
                            put("imageUri", item.imageUri ?: JSONObject.NULL)
                            put("pinned", item.pinned)
                            if (item.createdAtMs != 0L) put("createdAtMs", item.createdAtMs)
                            if (item.lastTouchedAtMs != 0L)
                                put("lastTouchedAtMs", item.lastTouchedAtMs)
                        }
                    )
                }
            }
            .toString()

    fun removeImageEntries(raw: String): ImageCleanupResult? {
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return null
        var removed = 0
        val retained = JSONArray()
        for (index in 0 until array.length()) {
            val entry = array.opt(index)
            if (entry is org.json.JSONObject && entry.optString("type") == ClipType.IMAGE.name) {
                removed++
            } else {
                retained.put(entry)
            }
        }
        return ImageCleanupResult(retained.toString(), removed)
    }

    /**
     * Prepends a shared item to the persisted history, assigning the next id, skipping a
     * consecutive duplicate, and trimming unpinned entries down to [maxUnpinned]. Returns null when
     * the item duplicates the current head and nothing changed. The caller is responsible for
     * deleting any evicted image files reported in [ClipboardAddResult.evictedImageUris].
     */
    fun addEntry(raw: String?, candidate: ClipboardItem, maxUnpinned: Int): ClipboardAddResult? {
        val loaded = raw?.let(::decode) ?: ClipboardLoadResult(emptyList(), 1L)
        val existing = loaded.items
        val head = existing.firstOrNull()
        if (head != null && head.text == candidate.text && head.imageUri == candidate.imageUri) {
            return null
        }
        val stored = candidate.copy(id = loaded.nextId)
        val merged = listOf(stored) + existing
        val unpinned = merged.filterNot { it.pinned }
        val evicted = if (unpinned.size > maxUnpinned) unpinned.drop(maxUnpinned) else emptyList()
        val evictedIds = evicted.map { it.id }.toSet()
        val retained = merged.filterNot { it.id in evictedIds }
        return ClipboardAddResult(
            json = encode(retained),
            storedItem = stored,
            evictedImageUris = evicted.mapNotNull { it.imageUri },
        )
    }

    private fun decodeItem(entry: JSONObject): ClipboardItem? =
        runCatching {
                val id = entry.optLong("id", Long.MIN_VALUE).takeIf { it > 0 } ?: return null
                val type =
                    (entry.opt("type") as? String)?.let { value ->
                        runCatching { ClipType.valueOf(value) }.getOrNull()
                    } ?: return null
                ClipboardItem(
                    id,
                    type,
                    entry.optionalString("text"),
                    entry.optionalString("imageUri"),
                    entry.optBoolean("pinned", false),
                    entry.optLong("createdAtMs", 0L),
                    entry.optLong("lastTouchedAtMs", 0L),
                )
            }
            .getOrNull()

    private fun JSONObject.optionalString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        return opt(key) as? String ?: error("$key must be a string or null")
    }
}
