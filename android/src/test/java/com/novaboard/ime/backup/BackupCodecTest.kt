package com.novaboard.ime.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class BackupCodecTest {

    @Test
    fun roundTripPreservesPersonalBigrams() {
        val data =
            BackupData(
                settings = emptyMap(),
                personalWords = mapOf("halo" to 5),
                personalBigrams = mapOf("selamat" to mapOf("pagi" to 3)),
            )

        val decoded = BackupCodec.decode(BackupCodec.encode(data, 42L))

        assertEquals(mapOf("selamat" to mapOf("pagi" to 3)), decoded.personalBigrams)
    }

    @Test
    fun legacyBackupWithoutPairsDecodesWithEmptyPairs() {
        val legacy =
            """{"format":"novaboard-backup","version":1,"createdAt":1,"settings":{},"personalWords":{"halo":5}}"""

        val decoded = BackupCodec.decode(legacy)

        assertTrue(decoded.personalBigrams.isEmpty())
        assertEquals(mapOf("halo" to 5), decoded.personalWords)
    }

    @Test
    fun roundTripPreservesSettingsAndWords() {
        val data =
            BackupData(
                settings =
                    mapOf(
                        "show_number_row" to true,
                        "keyboard_height_scale" to 105,
                        "toolbar_order" to "clipboard,emoji",
                        "some_float" to 1.5,
                    ),
                personalWords = mapOf("halo" to 25, "terima" to 10),
            )

        val decoded = BackupCodec.decode(BackupCodec.encode(data, 123456789L))

        assertEquals(true, decoded.settings["show_number_row"])
        assertEquals("clipboard,emoji", decoded.settings["toolbar_order"])
        // JSON numbers come back as Int/Long/Double depending on magnitude — compare numerically.
        assertEquals(105, (decoded.settings["keyboard_height_scale"] as Number).toInt())
        assertEquals(1.5, (decoded.settings["some_float"] as Number).toDouble(), 0.0)
        assertEquals(mapOf("halo" to 25, "terima" to 10), decoded.personalWords)
    }

    @Test
    fun encodeWritesFormatTagAndVersion() {
        val text = BackupCodec.encode(BackupData(emptyMap(), emptyMap()), 0L)

        assertTrue(text.contains("\"format\":\"novaboard-backup\""))
        assertTrue(text.contains("\"version\":1"))
    }

    @Test
    fun decodeRejectsForeignAndMalformedDocuments() {
        for (bad in
            listOf(
                "not json",
                "{}",
                "{\"format\":\"other\",\"version\":1}",
                "{\"format\":\"novaboard-backup\",\"version\":99}",
            )) {
            try {
                BackupCodec.decode(bad)
                fail("expected BackupFormatException for: $bad")
            } catch (expected: BackupFormatException) {
                // expected
            }
        }
    }

    @Test
    fun decodeDropsInvalidWordsAndSettings() {
        val text =
            "{\"format\":\"novaboard-backup\",\"version\":1," +
                "\"settings\":{\"ok\":true,\"nested\":{\"a\":1}}," +
                "\"personalWords\":{\"baik\":5,\"x\":3,\"nol\":0}}"

        val decoded = BackupCodec.decode(text)

        assertEquals(mapOf("ok" to true), decoded.settings)
        assertEquals(mapOf("baik" to 5), decoded.personalWords)
    }

    @Test
    fun decodeToleratesMissingSections() {
        val decoded = BackupCodec.decode("{\"format\":\"novaboard-backup\",\"version\":1}")

        assertEquals(emptyMap<String, Any?>(), decoded.settings)
        assertEquals(emptyMap<String, Int>(), decoded.personalWords)
    }
}
