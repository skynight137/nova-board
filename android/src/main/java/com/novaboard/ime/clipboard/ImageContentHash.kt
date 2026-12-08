package com.novaboard.ime.clipboard

import java.io.InputStream
import java.security.DigestInputStream
import java.security.MessageDigest

/** SHA-256 helpers for recognizing identical image content across separate captures. */
internal object ImageContentHash {
    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).toHex()

    /** Wraps [input] so the bytes read through it are hashed; call [hexDigest] after the
     * stream has been fully consumed. */
    fun digestStream(input: InputStream): DigestInputStream =
        DigestInputStream(input, MessageDigest.getInstance("SHA-256"))

    fun hexDigest(stream: DigestInputStream): String = stream.messageDigest.digest().toHex()

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}
