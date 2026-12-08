package com.novaboard.ime.clipboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardPersistenceTest {
    @Test
    fun malformedEntriesDoNotBlockValidEntriesOrNextId() {
        val raw =
            """[
                {"id": 4, "type": "TEXT", "text": "valid", "imageUri": null, "pinned": false},
                {"id": "bad", "type": "TEXT", "text": "skip"},
                {"id": 8, "type": "UNKNOWN", "text": "skip"},
                {"id": 9, "type": "TEXT", "text": 12},
                {"id": 7, "type": "TEXT", "text": "also valid"}
            ]"""

        val result = ClipboardPersistence.decode(raw)

        assertEquals(listOf(4L, 7L), result.items.map { it.id })
        assertEquals(8L, result.nextId)
    }

    @Test
    fun validNullFieldsRoundTripWithoutInventingContent() {
        val items =
            listOf(
                ClipboardItem(3L, ClipType.TEXT, text = "hello"),
                ClipboardItem(
                    5L,
                    ClipType.IMAGE,
                    imageUri = "content://com.novaboard.ime.clipboard/a.png",
                    pinned = true,
                ),
            )

        val decoded = ClipboardPersistence.decode(ClipboardPersistence.encode(items))

        assertEquals(items, decoded.items)
        assertEquals(6L, decoded.nextId)
    }

    @Test
    fun invalidTopLevelJsonProducesEmptyHistory() {
        val result = ClipboardPersistence.decode("not json")

        assertTrue(result.items.isEmpty())
        assertEquals(1L, result.nextId)
    }

    @Test
    fun imageCleanupRetainsTextEntries() {
        val raw =
            ClipboardPersistence.encode(
                listOf(
                    ClipboardItem(1L, ClipType.TEXT, text = "keep me"),
                    ClipboardItem(2L, ClipType.IMAGE, imageUri = "content://image"),
                )
            )

        val cleanup = ClipboardPersistence.removeImageEntries(raw)

        assertEquals(1, cleanup?.removedCount)
        assertEquals(
            listOf("keep me"),
            ClipboardPersistence.decode(cleanup!!.remainingJson).items.map { it.text },
        )
    }

    @Test
    fun malformedImageCleanupDoesNotProduceReplacementHistory() {
        assertEquals(null, ClipboardPersistence.removeImageEntries("not json"))
    }

    @Test
    fun repeatedImageCleanupIsIdempotent() {
        val raw =
            ClipboardPersistence.encode(listOf(ClipboardItem(1L, ClipType.TEXT, text = "keep me")))

        val first = ClipboardPersistence.removeImageEntries(raw)!!
        val second = ClipboardPersistence.removeImageEntries(first.remainingJson)!!

        assertEquals(0, first.removedCount)
        assertEquals(0, second.removedCount)
        assertEquals(first.remainingJson, second.remainingJson)
    }

    @Test
    fun addEntryToEmptyHistoryAssignsFirstId() {
        val result =
            ClipboardPersistence.addEntry(
                null,
                ClipboardItem(0L, ClipType.TEXT, text = "shared"),
                maxUnpinned = 40,
            )!!

        assertEquals(1L, result.storedItem.id)
        assertEquals(
            listOf("shared"),
            ClipboardPersistence.decode(result.json).items.map { it.text },
        )
        assertTrue(result.evictedImageUris.isEmpty())
    }

    @Test
    fun addEntryPrependsAndAssignsNextIdAboveExistingMaximum() {
        val raw =
            ClipboardPersistence.encode(
                listOf(
                    ClipboardItem(4L, ClipType.TEXT, text = "newest"),
                    ClipboardItem(2L, ClipType.TEXT, text = "oldest"),
                )
            )

        val result =
            ClipboardPersistence.addEntry(
                raw,
                ClipboardItem(0L, ClipType.TEXT, text = "shared"),
                maxUnpinned = 40,
            )!!

        assertEquals(5L, result.storedItem.id)
        assertEquals(
            listOf("shared", "newest", "oldest"),
            ClipboardPersistence.decode(result.json).items.map { it.text },
        )
    }

    @Test
    fun addEntryConsecutiveDuplicateKeepsSingleEntryAtTop() {
        // Move-to-top semantics: re-adding the head's content stores no second copy; the
        // single entry is re-issued with the next id so it stays the newest.
        val raw =
            ClipboardPersistence.encode(listOf(ClipboardItem(1L, ClipType.TEXT, text = "same")))

        val result =
            ClipboardPersistence.addEntry(
                raw,
                ClipboardItem(0L, ClipType.TEXT, text = "same"),
                maxUnpinned = 40,
            )!!

        val items = ClipboardPersistence.decode(result.json).items
        assertEquals(listOf("same"), items.map { it.text })
        assertEquals(2L, result.storedItem.id)
    }

    @Test
    fun addEntryTrimEvictsOldestUnpinnedAndReportsImageUris() {
        val raw =
            ClipboardPersistence.encode(
                listOf(
                    ClipboardItem(2L, ClipType.TEXT, text = "keep"),
                    ClipboardItem(
                        1L,
                        ClipType.IMAGE,
                        imageUri = "content://com.novaboard.ime.clipboard/a.bin",
                    ),
                )
            )

        val result =
            ClipboardPersistence.addEntry(
                raw,
                ClipboardItem(0L, ClipType.TEXT, text = "shared"),
                maxUnpinned = 2,
            )!!

        assertEquals(
            listOf("shared", "keep"),
            ClipboardPersistence.decode(result.json).items.map { it.text },
        )
        assertEquals(
            listOf("content://com.novaboard.ime.clipboard/a.bin"),
            result.evictedImageUris,
        )
    }

    @Test
    fun addEntryTrimNeverEvictsPinnedItems() {
        val raw =
            ClipboardPersistence.encode(
                listOf(
                    ClipboardItem(2L, ClipType.TEXT, text = "pinned", pinned = true),
                    ClipboardItem(1L, ClipType.TEXT, text = "old unpinned"),
                )
            )

        val result =
            ClipboardPersistence.addEntry(
                raw,
                ClipboardItem(0L, ClipType.TEXT, text = "shared"),
                maxUnpinned = 1,
            )!!

        val decoded = ClipboardPersistence.decode(result.json).items
        assertEquals(listOf("shared", "pinned"), decoded.map { it.text })
        assertTrue(decoded.single { it.text == "pinned" }.pinned)
        assertTrue(result.evictedImageUris.isEmpty())
    }

    @Test
    fun addEntryNonConsecutiveDuplicateMovesToTopWithoutDuplicating() {
        val raw =
            ClipboardPersistence.encode(
                listOf(
                    ClipboardItem(3L, ClipType.TEXT, text = "alpha"),
                    ClipboardItem(2L, ClipType.TEXT, text = "beta"),
                    ClipboardItem(1L, ClipType.TEXT, text = "gamma"),
                )
            )

        val result =
            ClipboardPersistence.addEntry(
                raw,
                ClipboardItem(0L, ClipType.TEXT, text = "gamma"),
                maxUnpinned = 40,
            )!!

        val items = ClipboardPersistence.decode(result.json).items
        assertEquals(listOf("gamma", "alpha", "beta"), items.map { it.text })
        assertEquals(3, items.size)
        assertEquals(4L, result.storedItem.id)
    }

    @Test
    fun addEntryDuplicateOfPinnedEntryChangesNothing() {
        val raw =
            ClipboardPersistence.encode(
                listOf(
                    ClipboardItem(2L, ClipType.TEXT, text = "keep", pinned = true),
                    ClipboardItem(1L, ClipType.TEXT, text = "alpha"),
                )
            )

        val result =
            ClipboardPersistence.addEntry(
                raw,
                ClipboardItem(0L, ClipType.TEXT, text = "keep"),
                maxUnpinned = 40,
            )

        assertEquals(null, result)
    }

    @Test
    fun contentHashRoundTripsAndLegacyEntriesDecodeWithoutOne() {
        val hashed =
            ClipboardItem(
                3L,
                ClipType.IMAGE,
                imageUri = "content://com.novaboard.ime.clipboard/a.png",
                contentHash = "abc123",
            )

        val decoded = ClipboardPersistence.decode(ClipboardPersistence.encode(listOf(hashed)))

        assertEquals(listOf(hashed), decoded.items)

        val legacy =
            ClipboardPersistence.decode(
                """[{"id": 1, "type": "IMAGE", "text": null, "imageUri": "content://x/a.png", "pinned": false}]"""
            )
        assertEquals(null, legacy.items.single().contentHash)
    }

    @Test
    fun addEntrySameImageHashDifferentUriMovesToTopAndEvictsOldFile() {
        // The same picture copied twice lands in two different private files (fresh URI
        // per capture); the content hash is what recognizes it as one clip.
        val raw =
            ClipboardPersistence.encode(
                listOf(
                    ClipboardItem(
                        2L,
                        ClipType.IMAGE,
                        imageUri = "content://com.novaboard.ime.clipboard/newer.png",
                        contentHash = "hash-b",
                    ),
                    ClipboardItem(
                        1L,
                        ClipType.IMAGE,
                        imageUri = "content://com.novaboard.ime.clipboard/older.png",
                        contentHash = "hash-a",
                    ),
                )
            )

        val result =
            ClipboardPersistence.addEntry(
                raw,
                ClipboardItem(
                    0L,
                    ClipType.IMAGE,
                    imageUri = "content://com.novaboard.ime.clipboard/recopy.png",
                    contentHash = "hash-a",
                ),
                maxUnpinned = 40,
            )

        assertTrue(result != null)
        val items = ClipboardPersistence.decode(result!!.json).items
        assertEquals(2, items.size)
        assertEquals("content://com.novaboard.ime.clipboard/recopy.png", items.first().imageUri)
        assertEquals(
            listOf("content://com.novaboard.ime.clipboard/older.png"),
            result.evictedImageUris,
        )
    }

    @Test
    fun addEntryDifferentImageHashStoresSeparateEntry() {
        val raw =
            ClipboardPersistence.encode(
                listOf(
                    ClipboardItem(
                        1L,
                        ClipType.IMAGE,
                        imageUri = "content://com.novaboard.ime.clipboard/a.png",
                        contentHash = "hash-a",
                    )
                )
            )

        val result =
            ClipboardPersistence.addEntry(
                raw,
                ClipboardItem(
                    0L,
                    ClipType.IMAGE,
                    imageUri = "content://com.novaboard.ime.clipboard/b.png",
                    contentHash = "hash-b",
                ),
                maxUnpinned = 40,
            )

        assertTrue(result != null)
        assertEquals(2, ClipboardPersistence.decode(result!!.json).items.size)
        assertTrue(result.evictedImageUris.isEmpty())
    }
}
