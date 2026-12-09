package com.novaboard.ime.view

import com.novaboard.ime.AppConfig
import kotlin.math.abs

/**
 * Pure gesture thresholds and repeat timing for [KeyboardView], extracted so the numbers that
 * decide "was that a swipe, a drag, a double-tap, and how long until the next delete tick" can be
 * unit-tested without a View. The view keeps the Android pieces — MotionEvent plumbing, the
 * Handler, the trail Path — and asks here only for the decisions, mirroring how
 * [com.novaboard.ime.hotkeys.HotkeyVisibilityPolicy] separated policy from the service.
 */
object KeyboardGesturePolicy {

    /**
     * Horizontal travel in px from the last anchor at which a spacebar drag steps the cursor, and a
     * leftward backspace drag counts as a quick-delete swipe.
     */
    const val DRAG_STEP_PX: Float = 18f

    /** Two shift taps closer together than this (ms) toggle caps lock instead of shift. */
    const val DOUBLE_TAP_WINDOW_MS: Long = 300L

    /**
     * Extra pause (ms) after a multi-event delete burst, on top of the per-event spacing, so
     * foreign editors can honor the whole burst before the next tick.
     */
    const val BURST_BASE_DELAY_MS: Long = 160L

    /** Pause (ms) after a plain single-character delete tick, when quick-delete is off. */
    const val SINGLE_DELETE_DELAY_MS: Long = 90L

    /** Distance (px) a press must travel before it stops being a tap and becomes a gesture. */
    fun minTravelPx(density: Float): Float = AppConfig.GESTURE_MIN_TRAVEL_DP * density

    /**
     * Whether a finished trail is long enough to commit as a gesture-typed word; shorter trails
     * fall back to a normal tap on the starting key.
     */
    fun isGestureTrail(trailLength: Int): Boolean = trailLength >= AppConfig.GESTURE_MIN_TRAIL_KEYS

    /**
     * Whether a leftward drag of the held backspace key (by [dxSinceAnchor] px) triggers an
     * immediate quick-delete.
     */
    fun isQuickDeleteDrag(dxSinceAnchor: Float): Boolean = dxSinceAnchor < -DRAG_STEP_PX

    /** Whether a spacebar drag of [dxSinceAnchor] px steps the cursor once. */
    fun isCursorDrag(dxSinceAnchor: Float): Boolean = abs(dxSinceAnchor) >= DRAG_STEP_PX

    /** Whether two taps [DOUBLE_TAP_WINDOW_MS]-close together count as a double-tap. */
    fun isDoubleTap(nowMs: Long, lastTapMs: Long): Boolean =
        nowMs - lastTapMs < DOUBLE_TAP_WINDOW_MS

    /**
     * Delay (ms) before the next held-backspace repeat tick, given how many deletions the last tick
     * queued ([queued]): a multi-event burst first waits out its own delivery spacing plus
     * [BURST_BASE_DELAY_MS]; a single word delete waits the full quick-delete repeat interval so
     * each removed word is perceptible; a plain character delete repeats fastest.
     */
    fun deleteRepeatDelayMs(queued: Int): Long =
        when {
            queued > 1 -> (queued - 1) * AppConfig.QUICK_DELETE_KEY_SPACING_MS + BURST_BASE_DELAY_MS
            queued == 1 -> AppConfig.QUICK_DELETE_REPEAT_MS
            else -> SINGLE_DELETE_DELAY_MS
        }
}
