package com.example.core.transport

import java.io.DataInputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Port of `src/transport/protocol.rs`.
 */
object TailsferProtocol {
    const val PROTOCOL_VERSION: Byte = 1
    const val ALPN: String = "tailsfer/1"
    const val TAILSFER_PORT: Int = 47691
    const val RENDEZVOUS_PORT: Int = 47690
    const val MAX_FRAME_SIZE: Int = 1024 * 1024 + 4096
    const val MAX_FILE_NAME_LEN: Int = 255
    const val MAX_MIME_TYPE_LEN: Int = 127
}

enum class FrameType(val code: Byte) {
    Hello(1),
    Session(2),
    TransferOffer(3),
    Accept(4),
    Reject(5),
    Chunk(6),
    Complete(7),
    Cancel(8),
    Verified(9);

    companion object {
        fun fromByte(value: Byte): FrameType =
            entries.firstOrNull { it.code == value }
                ?: throw IllegalArgumentException("unknown frame type: ${value.toInt() and 0xFF}")
    }
}

data class Frame(
    val frameType: FrameType,
    val payload: ByteArray
) {
    init {
        require(payload.size <= TailsferProtocol.MAX_FRAME_SIZE) {
            "frame payload exceeds maximum size"
        }
    }

    fun encode(): ByteArray {
        require(payload.size <= TailsferProtocol.MAX_FRAME_SIZE) {
            "frame payload exceeds maximum size"
        }
        val buffer = ByteBuffer.allocate(5 + payload.size).order(ByteOrder.BIG_ENDIAN)
        buffer.put(frameType.code)
        buffer.putInt(payload.size)
        buffer.put(payload)
        return buffer.array()
    }

    fun writeTo(output: OutputStream) {
        output.write(encode())
        output.flush()
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is Frame) return false
        return frameType == other.frameType && payload.contentEquals(other.payload)
    }

    override fun hashCode(): Int {
        var result = frameType.hashCode()
        result = 31 * result + payload.contentHashCode()
        return result
    }

    companion object {
        fun decode(data: ByteArray): Frame {
            require(data.size >= 5) { "truncated frame header" }
            val buffer = ByteBuffer.wrap(data).order(ByteOrder.BIG_ENDIAN)
            val frameType = FrameType.fromByte(buffer.get())
            val payloadLen = buffer.getInt()
            require(payloadLen in 0..TailsferProtocol.MAX_FRAME_SIZE) {
                "frame payload exceeds maximum size"
            }
            val expectedTotal = 5 + payloadLen
            require(data.size == expectedTotal) {
                "frame length does not match payload"
            }
            val payload = ByteArray(payloadLen)
            buffer.get(payload)
            return Frame(frameType = frameType, payload = payload)
        }

        fun readFrom(input: InputStream): Frame {
            val dis = DataInputStream(input)
            val header = ByteArray(5)
            dis.readFully(header)
            val buf = ByteBuffer.wrap(header).order(ByteOrder.BIG_ENDIAN)
            val frameType = FrameType.fromByte(buf.get())
            val payloadLen = buf.getInt()
            require(payloadLen in 0..TailsferProtocol.MAX_FRAME_SIZE) {
                "frame payload exceeds maximum size"
            }
            val payload = ByteArray(payloadLen)
            dis.readFully(payload)
            return Frame(frameType = frameType, payload = payload)
        }
    }
}
