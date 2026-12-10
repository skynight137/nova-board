package com.novaboard.ime.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsSearchTest {

    private val destinations =
        listOf(
            SettingsDestination(1, "Layout", "keys size one-handed"),
            SettingsDestination(2, "Languages", "dictionary english indonesian bahasa"),
            SettingsDestination(3, "Export backup", "backup save file"),
        )

    @Test
    fun matchesByTitleCaseInsensitively() {
        assertEquals(
            listOf(destinations[1]),
            filterSettingsDestinations("LANG", destinations),
        )
    }

    @Test
    fun matchesByKeyword() {
        assertEquals(
            listOf(destinations[2]),
            filterSettingsDestinations("save", destinations),
        )
        assertEquals(
            listOf(destinations[1]),
            filterSettingsDestinations("bahasa", destinations),
        )
    }

    @Test
    fun blankQueryReturnsNoResults() {
        assertTrue(filterSettingsDestinations("", destinations).isEmpty())
        assertTrue(filterSettingsDestinations("   ", destinations).isEmpty())
    }

    @Test
    fun unknownQueryReturnsNoResults() {
        assertTrue(filterSettingsDestinations("wallpaper", destinations).isEmpty())
    }
}
