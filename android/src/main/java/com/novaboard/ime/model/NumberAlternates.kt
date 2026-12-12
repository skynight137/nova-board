package com.novaboard.ime.model

/**
 * Long-press alternates for digit keys: the superscript form first, then proper fractions with
 * this digit as numerator over every larger denominator up to 9 (2 -> ² ²⁄₃ ²⁄₄ … ²⁄₉).
 * Improper or trivial values (²⁄₂ = 1, anything over 0) are deliberately excluded, so 9 offers
 * only ⁹ and 0 only ⁰.
 */
object NumberAlternates {

    private val SUPERSCRIPTS = listOf("⁰", "¹", "²", "³", "⁴", "⁵", "⁶", "⁷", "⁸", "⁹")
    private val SUBSCRIPTS = listOf("₀", "₁", "₂", "₃", "₄", "₅", "₆", "₇", "₈", "₉")
    private const val FRACTION_SLASH = "⁄"

    /** Alternates for [digit] (0..9), or empty for anything else. */
    fun forDigit(digit: Int): List<String> {
        if (digit !in 0..9) return emptyList()
        val alternates = mutableListOf(SUPERSCRIPTS[digit])
        if (digit == 0) return alternates
        for (denominator in digit + 1..9) {
            alternates.add(SUPERSCRIPTS[digit] + FRACTION_SLASH + SUBSCRIPTS[denominator])
        }
        return alternates
    }

    /** Alternates for a key label, non-empty only for single digit keys. */
    fun forLabel(label: String): List<String> =
        if (label.length == 1 && label[0].isDigit()) forDigit(label[0].digitToInt())
        else emptyList()
}
