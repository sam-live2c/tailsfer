package com.example.core.identity

import com.example.core.crypto.Encryption
import java.io.File
import java.security.SecureRandom

/**
 * Port of `src/identity/mod.rs`.
 * Stores 16-byte Device ID + 32-byte Private Key in binary format (48 bytes total).
 */
data class DeviceIdentity(
    val deviceId: ByteArray,
    val privateKey: ByteArray
) {
    fun deviceIdHex(): String = Encryption.toHex(deviceId)

    fun privateKeyHex(): String = Encryption.toHex(privateKey)

    fun save(file: File) {
        file.parentFile?.mkdirs()
        val data = ByteArray(DEVICE_ID_SIZE + DEVICE_KEY_SIZE)
        System.arraycopy(deviceId, 0, data, 0, DEVICE_ID_SIZE)
        System.arraycopy(privateKey, 0, data, DEVICE_ID_SIZE, DEVICE_KEY_SIZE)
        file.writeBytes(data)
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is DeviceIdentity) return false
        return deviceId.contentEquals(other.deviceId) && privateKey.contentEquals(other.privateKey)
    }

    override fun hashCode(): Int {
        var result = deviceId.contentHashCode()
        result = 31 * result + privateKey.contentHashCode()
        return result
    }

    companion object {
        const val DEVICE_ID_SIZE = 16
        const val DEVICE_KEY_SIZE = 32

        private val random = SecureRandom()

        fun generate(): DeviceIdentity {
            val deviceId = ByteArray(DEVICE_ID_SIZE)
            val privateKey = ByteArray(DEVICE_KEY_SIZE)
            random.nextBytes(deviceId)
            random.nextBytes(privateKey)
            return DeviceIdentity(deviceId = deviceId, privateKey = privateKey)
        }

        fun load(file: File): DeviceIdentity {
            val data = file.readBytes()
            require(data.size == DEVICE_ID_SIZE + DEVICE_KEY_SIZE) {
                "invalid Tailsfer identity file"
            }
            val deviceId = data.copyOfRange(0, DEVICE_ID_SIZE)
            val privateKey = data.copyOfRange(DEVICE_ID_SIZE, DEVICE_ID_SIZE + DEVICE_KEY_SIZE)
            return DeviceIdentity(deviceId = deviceId, privateKey = privateKey)
        }

        fun loadOrCreate(file: File): DeviceIdentity {
            if (file.exists()) {
                return load(file)
            }
            val identity = generate()
            identity.save(file)
            return identity
        }

        fun defaultIdentityFile(filesDir: File): File =
            File(File(filesDir, ".tailsfer"), "identity")
    }
}
