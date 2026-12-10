package com.novaboard.ime.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class BackupCryptoTest {

    private val plain = """{"format":"novaboard-backup","version":1,"settings":{}}"""

    @Test
    fun encryptDecryptRoundTripsTheDocument() {
        val envelope = BackupCrypto.encrypt(plain, "correct horse")

        assertTrue(BackupCrypto.isEncrypted(envelope))
        assertEquals(plain, BackupCrypto.decrypt(envelope, "correct horse"))
    }

    @Test
    fun plainDocumentsAreNotDetectedAsEncrypted() {
        assertFalse(BackupCrypto.isEncrypted(plain))
        assertFalse(BackupCrypto.isEncrypted("not json at all"))
    }

    @Test
    fun wrongPassphraseFailsToDecrypt() {
        val envelope = BackupCrypto.encrypt(plain, "right")

        try {
            BackupCrypto.decrypt(envelope, "wrong")
            fail("expected BackupDecryptException")
        } catch (expected: BackupDecryptException) {
            // Wrong passphrase must surface as a decrypt failure, never as garbage plaintext.
        }
    }

    @Test
    fun tamperedEnvelopeFailsToDecrypt() {
        val envelope = BackupCrypto.encrypt(plain, "pw")
        val tampered = envelope.replaceFirst(Regex("[A-Za-z0-9+/]{12}"), "AAAAAAAAAAAA")

        try {
            BackupCrypto.decrypt(tampered, "pw")
            fail("expected BackupDecryptException")
        } catch (expected: BackupDecryptException) {
            // The GCM tag must reject modified ciphertext/parameters.
        }
    }

    @Test
    fun emptyPassphraseIsRejected() {
        try {
            BackupCrypto.encrypt(plain, "")
            fail("expected IllegalArgumentException")
        } catch (expected: IllegalArgumentException) {
            // An empty passphrase would give a false sense of protection.
        }
    }

    @Test
    fun eachEncryptionUsesFreshSaltAndIv() {
        val first = BackupCrypto.encrypt(plain, "pw")
        val second = BackupCrypto.encrypt(plain, "pw")

        assertTrue(first != second)
        assertEquals(plain, BackupCrypto.decrypt(first, "pw"))
        assertEquals(plain, BackupCrypto.decrypt(second, "pw"))
    }
}
