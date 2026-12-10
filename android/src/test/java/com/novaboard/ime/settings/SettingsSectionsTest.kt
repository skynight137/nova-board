package com.novaboard.ime.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsSectionsTest {

    @Test
    fun sectionsStartCollapsed() {
        assertEquals(SettingsSections.ALL.toSet(), SettingsSections.defaultCollapsed())
        assertEquals(SettingsSections.defaultCollapsed(), SettingsSections.effective(null))
    }

    @Test
    fun togglingFlipsOneSectionOnly() {
        val expanded = SettingsSections.toggled(SettingsSections.defaultCollapsed(), SettingsSections.KEYBOARD)

        assertEquals(setOf(SettingsSections.APP), expanded)
        assertEquals(
            SettingsSections.defaultCollapsed(),
            SettingsSections.toggled(expanded, SettingsSections.KEYBOARD),
        )
    }

    @Test
    fun storedStateWinsOverTheDefault() {
        assertTrue(SettingsSections.effective(emptySet()).isEmpty())
        assertEquals(
            setOf(SettingsSections.KEYBOARD),
            SettingsSections.effective(setOf(SettingsSections.KEYBOARD)),
        )
    }
}
