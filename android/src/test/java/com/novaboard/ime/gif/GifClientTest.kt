package com.novaboard.ime.gif

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GifClientTest {

    private val client = GifClient()

    @Test
    fun parseReadsItemsAndReportsMoreWhenNextPageUrlPresent() {
        val body =
            """
            {
              "result": true,
              "data": {
                "data": [
                  {"slug":"a","title":"A","file":{"md":{"webp":{"url":"https://p/a.webp"},"gif":{"url":"https://c/a.gif"}}}},
                  {"slug":"b","title":"B","file":{"md":{"webp":{"url":"https://p/b.webp"},"gif":{"url":"https://c/b.gif"}}}}
                ],
                "current_page": 1,
                "last_page": 3,
                "next_page_url": "https://api.klipy.com/api/v1/KEY/gifs/trending?page=2"
              }
            }
            """
                .trimIndent()
        val result = client.parse(body)
        assertEquals(2, result.items.size)
        assertEquals("a", result.items[0].slug)
        assertTrue(result.hasMore)
    }

    @Test
    fun parseReportsNoMoreWhenNextPageUrlAbsent() {
        val body =
            """
            {
              "result": true,
              "data": {
                "data": [
                  {"slug":"a","title":"A","file":{"md":{"webp":{"url":"https://p/a.webp"},"gif":{"url":"https://c/a.gif"}}}}
                ],
                "current_page": 1,
                "last_page": 1,
                "next_page_url": null
              }
            }
            """
                .trimIndent()
        val result = client.parse(body)
        assertEquals(1, result.items.size)
        assertFalse(result.hasMore)
    }

    @Test
    fun parseHandlesMissingDataGracefully() {
        val result = client.parse("{\"result\":true}")
        assertEquals(0, result.items.size)
        assertFalse(result.hasMore)
    }

    @Test
    fun parseReportsMoreFromFullPageWhenPaginationMetaAbsent() {
        // When the envelope omits Laravel paging fields, a full page of results must still
        // signal "hasMore" so the panel can load the next page on scroll.
        val items =
            (1..24).joinToString(",") {
                """{"slug":"s$it","title":"T$it","file":{"md":{"webp":{"url":"https://p/$it.webp"},"gif":{"url":"https://c/$it.gif"}}}}"""
            }
        val body = """{"result":true,"data":{"data":[$items]}}""".trimIndent()
        val result = client.parse(body)
        assertEquals(24, result.items.size)
        assertTrue(result.hasMore)
    }
}
