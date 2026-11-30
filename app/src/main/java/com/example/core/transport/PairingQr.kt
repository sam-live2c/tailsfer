package com.example.core.transport

import android.net.Uri
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter

data class PairingPayload(
    val host: String,
    val port: Int,
    val deviceName: String,
    val token: String
) {
    fun toUriString(): String {
        return Uri.Builder()
            .scheme("tailsfer")
            .authority("pair")
            .appendQueryParameter("host", host)
            .appendQueryParameter("port", port.toString())
            .appendQueryParameter("name", deviceName)
            .appendQueryParameter("token", token)
            .build()
            .toString()
    }

    companion object {
        fun parse(raw: String): PairingPayload? {
            val trimmed = raw.trim()
            if (!trimmed.startsWith("tailsfer://pair")) return null
            val uri = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return null
            val host = uri.getQueryParameter("host")?.takeIf { it.isNotBlank() } ?: return null
            val port = uri.getQueryParameter("port")?.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
            val name = uri.getQueryParameter("name")?.takeIf { it.isNotBlank() } ?: "Peer Device"
            val token = uri.getQueryParameter("token")?.takeIf { it.isNotBlank() } ?: return null
            return PairingPayload(host = host, port = port, deviceName = name, token = token)
        }
    }
}

data class QrMatrix(
    val size: Int,
    val modules: BooleanArray
) {
    operator fun get(x: Int, y: Int): Boolean = modules[y * size + x]

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is QrMatrix) return false
        return size == other.size && modules.contentEquals(other.modules)
    }

    override fun hashCode(): Int {
        var result = size
        result = 31 * result + modules.contentHashCode()
        return result
    }
}

object PairingQr {
    fun encode(content: String): QrMatrix {
        val hints = mapOf(
            EncodeHintType.MARGIN to 1
        )
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 0, 0, hints)
        val w = matrix.width
        val h = matrix.height
        val modules = BooleanArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                modules[y * w + x] = matrix.get(x, y)
            }
        }
        return QrMatrix(size = w, modules = modules)
    }
}
