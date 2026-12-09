package com.novaboard.ime.emoji

import android.graphics.Paint
import androidx.core.graphics.PaintCompat

/**
 * Which dataset emoji this device's emoji font can actually draw.
 *
 * The dataset targets Unicode 15.1, but the panel renders emoji as plain text, so the system font
 * decides what appears: on devices whose font predates part of the dataset, unsupported emoji show
 * as tofu boxes and unsupported ZWJ sequences fall apart into their components. Rather than cutting
 * the dataset down for everyone, the panel asks the font — once, cached — and hides what this
 * device cannot render; newer devices keep the full catalog.
 */
object EmojiSupport {

    private val paint = Paint()

    @Volatile private var supportedCache: Set<String>? = null

    /** Whether [emoji] has a glyph in the device's emoji font. */
    fun isSupported(emoji: String): Boolean = supportedSet().contains(emoji)

    /** The dataset reduced to what this device can render, in dataset order. */
    fun supportedItems(): List<EmojiItem> = EMOJI_ITEMS.filter { isSupported(it.emoji) }

    /** [supportedItems] grouped by category; categories with nothing renderable are absent. */
    fun supportedByCategory(): Map<EmojiCategory, List<EmojiItem>> =
        groupByCategory(supportedItems())

    /** Pure grouping half of the filter, split out so the rules are unit-testable. */
    fun groupByCategory(items: List<EmojiItem>): Map<EmojiCategory, List<EmojiItem>> =
        items.groupBy {
            it.category
        }

    /** Pure selection half of the filter: the subset of [emojis] the given glyph test passes. */
    fun selectSupported(emojis: List<String>, hasGlyph: (String) -> Boolean): Set<String> =
        emojis.filter(hasGlyph).toSet()

    private fun supportedSet(): Set<String> =
        supportedCache
            ?: synchronized(this) {
                supportedCache
                    ?: selectSupported(EMOJI_ITEMS.map { it.emoji }) {
                            PaintCompat.hasGlyph(paint, it)
                        }
                        .also { supportedCache = it }
            }
}
