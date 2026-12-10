package com.novaboard.ime.backup

import java.security.SecureRandom
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import org.json.JSONObject

/** Thrown when an encrypted backup cannot be opened (wrong passphrase or corrupted data). */
class BackupDecryptException(message: String) : Exception(message)

/**
 * Passphrase encryption for backup files: PBKDF2-HMAC-SHA256 key derivation plus AES-256-GCM.
 * The envelope is a small JSON document so an encrypted backup is self-describing:
 *
 *     {"format":"novaboard-backup-encrypted","version":1,"iterations":120000,
 *      "salt":"<base64>","iv":"<base64>","ciphertext":"<base64>"}
 *
 * The plaintext inside is the ordinary [BackupCodec] document. Everything runs on-device; the
 * passphrase never leaves the user's hands.
 */
object BackupCrypto {

    const val FORMAT_TAG = "novaboard-backup-encrypted"
    private const val FORMAT_VERSION = 1
    private const val KDF_ITERATIONS = 120_000

    /** Upper bound accepted when reading a file, so a crafted envelope cannot stall the KDF. */
    private const val MAX_KDF_ITERATIONS = 1_000_000
    private const val SALT_BYTES = 16
    private const val IV_BYTES = 12
    private const val KEY_BITS = 256
    private const val GCM_TAG_BITS = 128

    /** Whether [text] is an encrypted-backup envelope rather than a plain backup document. */
    fun isEncrypted(text: String): Boolean =
        runCatching { JSONObject(text).optString("format") == FORMAT_TAG }.getOrDefault(false)

    fun encrypt(plainText: String, passphrase: String): String {
        require(passphrase.isNotEmpty()) { "passphrase must not be empty" }
        val random = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also { random.nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { random.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            deriveKey(passphrase, salt, KDF_ITERATIONS),
            GCMParameterSpec(GCM_TAG_BITS, iv),
        )
        val ciphertext = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        val encoder = Base64.getEncoder()
        val envelope = JSONObject()
        envelope.put("format", FORMAT_TAG)
        envelope.put("version", FORMAT_VERSION)
        envelope.put("iterations", KDF_ITERATIONS)
        envelope.put("salt", encoder.encodeToString(salt))
        envelope.put("iv", encoder.encodeToString(iv))
        envelope.put("ciphertext", encoder.encodeToString(ciphertext))
        return envelope.toString()
    }

    /** Opens an envelope produced by [encrypt]; any failure surfaces as [BackupDecryptException]. */
    fun decrypt(envelopeText: String, passphrase: String): String {
        try {
            val envelope = JSONObject(envelopeText)
            if (envelope.optString("format") != FORMAT_TAG) {
                throw BackupDecryptException("not an encrypted NovaBoard backup")
            }
            val iterations = envelope.optInt("iterations", 0)
            if (iterations <= 0 || iterations > MAX_KDF_ITERATIONS) {
                throw BackupDecryptException("unsupported key derivation parameters")
            }
            val decoder = Base64.getDecoder()
            val salt = decoder.decode(envelope.getString("salt"))
            val iv = decoder.decode(envelope.getString("iv"))
            val ciphertext = decoder.decode(envelope.getString("ciphertext"))
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                deriveKey(passphrase, salt, iterations),
                GCMParameterSpec(GCM_TAG_BITS, iv),
            )
            return String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        } catch (e: BackupDecryptException) {
            throw e
        } catch (e: AEADBadTagException) {
            throw BackupDecryptException("wrong passphrase or corrupted backup")
        } catch (e: Exception) {
            throw BackupDecryptException("cannot open encrypted backup: ${e.message}")
        }
    }

    private fun deriveKey(passphrase: String, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, iterations, KEY_BITS)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        return SecretKeySpec(factory.generateSecret(spec).encoded, "AES")
    }
}
