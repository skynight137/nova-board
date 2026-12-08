package com.novaboard.ime.clipboard

import java.io.ByteArrayInputStream
import org.junit.Assert.assertEquals
import org.junit.Test

class ImageContentHashTest {
    @Test
    fun sha256HexMatchesKnownVector() {
        // FIPS 180-4 example: SHA-256("abc").
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            ImageContentHash.sha256Hex("abc".toByteArray(Charsets.UTF_8)),
        )
    }

    @Test
    fun digestStreamHashesTheBytesReadThroughIt() {
        val bytes = ByteArray(10_000) { (it % 251).toByte() }
        val stream = ImageContentHash.digestStream(ByteArrayInputStream(bytes))

        val readBack = stream.readBytes()

        assertEquals(bytes.toList(), readBack.toList())
        assertEquals(ImageContentHash.sha256Hex(bytes), ImageContentHash.hexDigest(stream))
    }
}
