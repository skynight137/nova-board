package com.novaboard.ime.gesture

import com.novaboard.ime.AppConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GestureMatcherTest {

    private fun matcherOf(vararg entries: Pair<String, Int>) = GestureMatcher(mapOf(*entries))

    @Test
    fun `context boost lifts the contextual word above a frequent rival`() {
        // The trail "tiome" traces both "time" (freq 90) and "tome" (freq 40) with one
        // skip each, so frequency decides until a context boost closes the gap.
        val plain = GestureMatcher(mapOf("time" to 90, "tome" to 40))
        assertEquals("time", plain.match("tiome").first().word)

        val boosted = GestureMatcher(mapOf("time" to 90, "tome" to 40), mapOf("tome" to 80))
        assertEquals("tome", boosted.match("tiome").first().word)
    }

    @Test
    fun `context boost does not rescue a word the trail cannot trace`() {
        val matcher = GestureMatcher(mapOf("zebra" to 10), mapOf("zebra" to 500))

        assertTrue(matcher.match("these").isEmpty())
    }

    @Test
    fun `exact trail matches the word`() {
        val matches = matcherOf("this" to 67).match("this")

        assertEquals("this", matches.first().word)
    }

    @Test
    fun `trail matching is case insensitive`() {
        val matches = matcherOf("this" to 67).match("THIS")

        assertEquals("this", matches.first().word)
    }

    @Test
    fun `repeated word letters are covered by dwelling on one key`() {
        val matcher = matcherOf("hello" to 50)

        assertEquals("hello", matcher.match("helo").first().word)
        assertEquals("hello", matcher.match("hhelllo").first().word)
    }

    @Test
    fun `exact trail with repeated letters keeps the full score`() {
        val matches = matcherOf("book" to 10).match("book")

        assertEquals(
            10 + AppConfig.GESTURE_ENDPOINT_BONUS + AppConfig.GESTURE_EXACT_PATH_BONUS,
            matches.first().score,
        )
    }

    @Test
    fun `extra keys crossed on the path are tolerated`() {
        val matches = matcherOf("this" to 67).match("tghis")

        assertEquals("this", matches.first().word)
    }

    @Test
    fun `first key must match the first word letter`() {
        val matches = matcherOf("this" to 67).match("hthis")

        assertTrue(matches.isEmpty())
    }

    @Test
    fun `higher frequency ranks first when paths are equally noisy`() {
        val lowFirst = matcherOf("abc" to 10, "adc" to 50).match("abdc")
        val highFirst = matcherOf("abc" to 50, "adc" to 10).match("abdc")

        assertEquals("adc", lowFirst.first().word)
        assertEquals("abc", highFirst.first().word)
    }

    @Test
    fun `clean endpoint outranks equal frequency with a worse ending`() {
        val matches = matcherOf("ab" to 50, "ax" to 50).match("abx")

        assertEquals("ax", matches.first().word)
    }

    @Test
    fun `single letter dictionary entries never match`() {
        val matches = matcherOf("a" to 91, "an" to 56).match("an")

        assertEquals(listOf("an"), matches.map { it.word })
    }

    @Test
    fun `empty trail returns no matches`() {
        assertTrue(matcherOf("this" to 67).match("").isEmpty())
    }

    @Test
    fun `unresolvable trail returns no matches`() {
        assertTrue(matcherOf("the" to 100).match("zzz").isEmpty())
    }

    @Test
    fun `results are limited to maxResults`() {
        val matcher = matcherOf("abc" to 30, "adc" to 20, "abdc" to 10)

        assertEquals(2, matcher.match("abdc", maxResults = 2).size)
    }

    @Test
    fun `default result limit matches AppConfig`() {
        val matcher =
            matcherOf("abc" to 40, "adc" to 30, "abdc" to 20, "ac" to 10, "abcx" to 5)
                .match("abdc", maxResults = AppConfig.GESTURE_MAX_RESULTS)

        assertTrue(matcher.size <= AppConfig.GESTURE_MAX_RESULTS)
    }

    @Test
    fun `literal fallback collapses repeats and lowercases`() {
        assertEquals("helo", matcherOf().literalFallback("HHelllo"))
    }

    @Test
    fun `collapse repeats keeps single occurrences intact`() {
        assertEquals("abc", GestureMatcher.collapseRepeats("abc"))
        assertEquals("helo", GestureMatcher.collapseRepeats("hhelllo"))
        assertEquals("", GestureMatcher.collapseRepeats(""))
    }
}
