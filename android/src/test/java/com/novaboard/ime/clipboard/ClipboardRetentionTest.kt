package com.novaboard.ime.clipboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure retention policy: the user picks a row budget and an age limit; pinned clips are exempt from
 * both. Legacy rows (no timestamps, serialized before the feature) must never expire by age — only
 * by the size ladder.
 */
class ClipboardRetentionTest {

    private fun item(
        id: Long,
        pinned: Boolean = false,
        touched: Long = 0L,
    ) = ClipboardItem(id, ClipType.TEXT, text = "t$id", pinned = pinned, lastTouchedAtMs = touched)

    private val now = 1_700_000_000_000L
    private val day = 24L * 60L * 60L * 1000L

    @Test
    fun sizeBudgetDropsOldestUnpinnedAndKeepsPinned() {
        val items = listOf(item(5), item(4, pinned = true), item(3), item(2), item(1))
        val doomed = retentionDoomed(items, maxSize = 2, maxAgeDays = 0, nowMs = now)
        // list order = newest first: keep the two newest UNPINNED (5, 3); pinned exempt; 2, 1 die
        assertEquals(setOf(2L, 1L), doomed)
    }

    @Test
    fun ageLimitExpiresUntouchedUnpinnedButPinsSurvive() {
        val items =
            listOf(
                item(4, touched = now), // fresh
                item(3, pinned = true, touched = now - 400 * day), // ancient but pinned
                item(2, touched = now - 10 * day), // older than 7-day budget
                item(1, touched = 0L), // legacy row: no clock -> age-exempt
            )
        val doomed = retentionDoomed(items, maxSize = 40, maxAgeDays = 7, nowMs = now)
        assertEquals(setOf(2L), doomed)
    }

    @Test
    fun zeroAgeMeansKeepForever() {
        val items = listOf(item(1, touched = 1L))
        assertTrue(retentionDoomed(items, maxSize = 40, maxAgeDays = 0, nowMs = now).isEmpty())
    }

    @Test
    fun freshTouchRescuesFromAge() {
        val doomed =
            retentionDoomed(
                listOf(item(1, touched = now - 6 * day)),
                maxSize = 40,
                maxAgeDays = 7,
                nowMs = now,
            )
        assertFalse(1L in doomed)
    }
}
