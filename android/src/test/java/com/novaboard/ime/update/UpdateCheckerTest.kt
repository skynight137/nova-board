package com.novaboard.ime.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {
    @Test
    fun newerPatchMinorMajor() {
        assertTrue(UpdateChecker.isNewer("1.22.1", "1.22.0"))
        assertTrue(UpdateChecker.isNewer("v1.23.0", "1.22.9"))
        assertTrue(UpdateChecker.isNewer("2.0.0", "1.99.99"))
    }

    @Test
    fun sameOrOlderIsNotNewer() {
        assertFalse(UpdateChecker.isNewer("1.22.0", "1.22.0"))
        assertFalse(UpdateChecker.isNewer("v1.22.0", "1.22.0"))
        assertFalse(UpdateChecker.isNewer("1.21.0", "1.22.0"))
        assertFalse(UpdateChecker.isNewer("1.22.0", "1.22.1"))
    }

    @Test
    fun suffixesIgnored() {
        assertFalse(UpdateChecker.isNewer("1.22.0", "1.22.0+build"))
        assertTrue(UpdateChecker.isNewer("1.23.0", "1.22.0-dev.1"))
    }
}
