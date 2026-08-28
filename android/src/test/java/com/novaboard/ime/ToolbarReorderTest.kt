package com.novaboard.ime

import org.junit.Assert.assertEquals
import org.junit.Test

class ToolbarReorderTest {
    // Siblings laid out left-to-right, each 100px wide, at x = 0, 100, 200, 300.
    private val lefts = listOf(0, 100, 200, 300)
    private val widths = listOf(100, 100, 100, 100)
    private val visible = listOf(true, true, true, true)

    private fun childLeft(i: Int) = lefts[i].toFloat()

    private fun childWidth(i: Int) = widths[i]

    private fun childVisible(i: Int) = visible[i]

    @Test
    fun `drag past right sibling midpoint swaps right`() {
        // Dragged view at index 0, center moved to 160 (> right midpoint 150).
        assertEquals(1, computeReorderIndex(0, 4, 160f, ::childLeft, ::childWidth, ::childVisible))
    }

    @Test
    fun `no swap when within right sibling midpoint`() {
        assertEquals(0, computeReorderIndex(0, 4, 120f, ::childLeft, ::childWidth, ::childVisible))
    }

    @Test
    fun `drag past left sibling midpoint swaps left`() {
        // Dragged view at index 2, center moved to 140 (< left midpoint 150).
        assertEquals(1, computeReorderIndex(2, 4, 140f, ::childLeft, ::childWidth, ::childVisible))
    }

    @Test
    fun `no swap when within left sibling midpoint`() {
        assertEquals(2, computeReorderIndex(2, 4, 170f, ::childLeft, ::childWidth, ::childVisible))
    }

    @Test
    fun `first item cannot move left`() {
        assertEquals(0, computeReorderIndex(0, 4, 10f, ::childLeft, ::childWidth, ::childVisible))
    }

    @Test
    fun `last item cannot move right`() {
        assertEquals(3, computeReorderIndex(3, 4, 500f, ::childLeft, ::childWidth, ::childVisible))
    }

    @Test
    fun `invisible siblings are ignored`() {
        val vis = listOf(true, false, true, true)
        // Index 0, center past index 1 midpoint, but index 1 is invisible -> no swap.
        assertEquals(0, computeReorderIndex(0, 4, 160f, ::childLeft, ::childWidth) { vis[it] })
    }
}
