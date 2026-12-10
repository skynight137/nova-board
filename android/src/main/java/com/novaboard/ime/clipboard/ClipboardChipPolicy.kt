package com.novaboard.ime.clipboard

/**
 * Decides whether the suggestion strip offers a one-tap paste chip for a freshly
 * copied text clip, and what its preview looks like. Pure, so the freshness and
 * dismissal rules are unit-testable; the service owns the toggle, incognito and
 * password-editor gates.
 */
object ClipboardChipPolicy {

    /** A clip counts as fresh for one hour after it was copied. */
    const val MAX_AGE_MS = 60L * 60L * 1000L

    /** Preview length cap for the strip's centre slot. */
    const val PREVIEW_MAX_CHARS = 24

    /**
     * The clip to offer, or null: the newest text clip by copy time, still fresh,
     * and not the one the user already pasted or dismissed (identified by
     * [dismissedId] + [dismissedCreatedAtMs]; re-copying the same text creates a
     * new entry, so it is offered again).
     */
    fun chipItem(
        items: List<ClipboardItem>,
        nowMs: Long,
        dismissedId: Long = -1L,
        dismissedCreatedAtMs: Long = -1L,
    ): ClipboardItem? =
        items
            .filter { it.type == ClipType.TEXT && !it.text.isNullOrBlank() }
            .maxByOrNull { it.createdAtMs }
            ?.takeIf { item ->
                item.createdAtMs in 1..nowMs &&
                    nowMs - item.createdAtMs <= MAX_AGE_MS &&
                    !(item.id == dismissedId && item.createdAtMs == dismissedCreatedAtMs)
            }

    /** One-line preview: whitespace collapsed, truncated with an ellipsis. */
    fun preview(text: String): String {
        val collapsed = text.replace(Regex("\\s+"), " ").trim()
        return if (collapsed.length <= PREVIEW_MAX_CHARS) collapsed
        else collapsed.take(PREVIEW_MAX_CHARS - 1).trimEnd() + "…"
    }
}
