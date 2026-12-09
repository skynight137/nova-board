package com.novaboard.ime.view

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardGesturePolicyTest {

    @Test
    fun minTravelScalesWithDensity() {
        assertEquals(20f, KeyboardGesturePolicy.minTravelPx(1f))
        assertEquals(40f, KeyboardGesturePolicy.minTravelPx(2f))
        assertEquals(60f, KeyboardGesturePolicy.minTravelPx(3f))
    }

    @Test
    fun gestureTrailNeedsAtLeastThreeKeys() {
        assertFalse(KeyboardGesturePolicy.isGestureTrail(2))
        assertTrue(KeyboardGesturePolicy.isGestureTrail(3))
        assertTrue(KeyboardGesturePolicy.isGestureTrail(9))
    }

    @Test
    fun quickDeleteDragNeedsLeftwardTravelPastTheStep() {
        assertFalse(KeyboardGesturePolicy.isQuickDeleteDrag(-18f))
        assertTrue(KeyboardGesturePolicy.isQuickDeleteDrag(-19f))
        assertFalse(KeyboardGesturePolicy.isQuickDeleteDrag(0f))
        assertFalse(KeyboardGesturePolicy.isQuickDeleteDrag(30f))
    }

    @Test
    fun cursorDragStepsAtTheStepInEitherDirection() {
        assertFalse(KeyboardGesturePolicy.isCursorDrag(17f))
        assertTrue(KeyboardGesturePolicy.isCursorDrag(18f))
        assertTrue(KeyboardGesturePolicy.isCursorDrag(-18f))
    }

    @Test
    fun doubleTapWindowIsExclusive() {
        assertTrue(KeyboardGesturePolicy.isDoubleTap(nowMs = 1_299L, lastTapMs = 1_000L))
        assertFalse(KeyboardGesturePolicy.isDoubleTap(nowMs = 1_300L, lastTapMs = 1_000L))
    }

    @Test
    fun deleteRepeatDelayDependsOnQueuedBurstSize() {
        // Plain character delete (quick-delete off): fastest repeat.
        assertEquals(90L, KeyboardGesturePolicy.deleteRepeatDelayMs(0))
        // One word deleted: the full quick-delete interval, so the removal is perceptible.
        assertEquals(350L, KeyboardGesturePolicy.deleteRepeatDelayMs(1))
        // Bursts wait out their own per-event spacing plus the base pause.
        assertEquals(100L + 160L, KeyboardGesturePolicy.deleteRepeatDelayMs(2))
        assertEquals(4 * 100L + 160L, KeyboardGesturePolicy.deleteRepeatDelayMs(5))
    }
}
