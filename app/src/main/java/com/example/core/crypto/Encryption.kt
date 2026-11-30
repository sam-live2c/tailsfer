package com.example.core.crypto

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

data class EncryptedPayload(
    val ciphertext: ByteArray,
    val nonce: ByteArray
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is EncryptedPayload) return false
        return ciphertext.contentEquals(other.ciphertext) && nonce.contentEquals(other.nonce)
    }

    override fun hashCode(): Int {
        var result = ciphertext.contentHashCode()
        result = 31 * result + nonce.contentHashCode()
        return result
    }
}

/**
 * Port of `src/crypto/encryption.rs` using Android's built-in ChaCha20-Poly1305 AEAD cipher.
 */
object Encryption {
    const val KEY_SIZE = 32
    const val NONCE_SIZE = 12
    const val TAG_SIZE = 16

    private val random = SecureRandom()

    fun generateKey(): ByteArray {
        val key = ByteArray(KEY_SIZE)
        random.nextBytes(key)
        return key
    }

    fun encrypt(key: ByteArray, plaintext: ByteArray): Result<EncryptedPayload> = runCatching {
        require(key.size == KEY_SIZE) { "invalid encryption key" }
        val nonce = ByteArray(NONCE_SIZE)
        random.nextBytes(nonce)

        val cipher = Cipher.getInstance("ChaCha20-Poly1305")
        val keySpec = SecretKeySpec(key, "ChaCha20")
        val ivSpec = IvParameterSpec(nonce)
        cipher.init(Cipher.ENCRYPT_MODE, keySpec, ivSpec)
        val ciphertext = cipher.doFinal(plaintext)
        EncryptedPayload(ciphertext = ciphertext, nonce = nonce)
    }

    fun decrypt(key: ByteArray, nonce: ByteArray, ciphertext: ByteArray): Result<ByteArray> = runCatching {
        require(key.size == KEY_SIZE) { "invalid encryption key" }
        require(nonce.size == NONCE_SIZE) { "invalid nonce length" }

        val cipher = Cipher.getInstance("ChaCha20-Poly1305")
        val keySpec = SecretKeySpec(key, "ChaCha20")
        val ivSpec = IvParameterSpec(nonce)
        cipher.init(Cipher.DECRYPT_MODE, keySpec, ivSpec)
        cipher.doFinal(ciphertext)
    }

    fun parseHexKey(value: String): Result<ByteArray> = runCatching {
        val trimmed = value.trim()
        require(trimmed.length == KEY_SIZE * 2) {
            "key must contain exactly ${KEY_SIZE * 2} hexadecimal characters"
        }
        ByteArray(KEY_SIZE) { i ->
            val start = i * 2
            trimmed.substring(start, start + 2).toIntOrNull(16)?.toByte()
                ?: throw IllegalArgumentException("key contains invalid hexadecimal characters")
        }
    }

    fun toHex(bytes: ByteArray): String = buildString(bytes.size * 2) {
        for (b in bytes) {
            append("%02x".format(b.toInt() and 0xFF))
        }
    }
}
