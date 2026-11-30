package com.example.core.transfer

import com.example.core.crypto.Encryption
import com.example.core.transport.Frame
import com.example.core.transport.FrameType
import com.example.core.transport.TailsferProtocol
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.Deflater
import java.util.zip.Inflater

const val CHUNK_SIZE: Int = 1024 * 1024 // 1 MiB

data class TransferOffer(
    val transferId: ByteArray,
    val fileName: String,
    val fileSize: Long,
    val mimeType: String
) {
    init {
        require(transferId.size == 16) { "transfer ID must be 16 bytes" }
        validateFileName(fileName)
        validateMimeType(mimeType)
    }

    fun transferIdHex(): String = Encryption.toHex(transferId)

    fun encodePayload(): ByteArray {
        val nameBytes = fileName.toByteArray(Charsets.UTF_8)
        val mimeBytes = mimeType.toByteArray(Charsets.UTF_8)
        require(nameBytes.size <= TailsferProtocol.MAX_FILE_NAME_LEN) { "file name is too long" }
        require(mimeBytes.size <= TailsferProtocol.MAX_MIME_TYPE_LEN) { "MIME type is too long" }

        val capacity = 16 + 2 + nameBytes.size + 8 + 2 + mimeBytes.size
        val buffer = ByteBuffer.allocate(capacity).order(ByteOrder.BIG_ENDIAN)
        buffer.put(transferId)
        buffer.putShort(nameBytes.size.toShort())
        buffer.put(nameBytes)
        buffer.putLong(fileSize)
        buffer.putShort(mimeBytes.size.toShort())
        buffer.put(mimeBytes)
        return buffer.array()
    }

    fun toFrame(): Frame = Frame(FrameType.TransferOffer, encodePayload())

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is TransferOffer) return false
        return transferId.contentEquals(other.transferId) &&
            fileName == other.fileName &&
            fileSize == other.fileSize &&
            mimeType == other.mimeType
    }

    override fun hashCode(): Int {
        var result = transferId.contentHashCode()
        result = 31 * result + fileName.hashCode()
        result = 31 * result + fileSize.hashCode()
        result = 31 * result + mimeType.hashCode()
        return result
    }

    companion object {
        fun validateFileName(name: String) {
            require(name.isNotEmpty()) { "file name cannot be empty" }
            require(name.toByteArray(Charsets.UTF_8).size <= TailsferProtocol.MAX_FILE_NAME_LEN) {
                "file name is too long"
            }
            require(!name.contains('\u0000')) { "file name contains NUL byte" }
            require(name != "." && name != "..") { "invalid file name" }
            require(!name.contains('/') && !name.contains('\\')) {
                "file name must not contain path separators"
            }
        }

        fun validateMimeType(mimeType: String) {
            require(mimeType.isNotEmpty()) { "MIME type cannot be empty" }
            require(mimeType.toByteArray(Charsets.UTF_8).size <= TailsferProtocol.MAX_MIME_TYPE_LEN) {
                "MIME type is too long"
            }
            require(!mimeType.contains('\u0000')) { "MIME type contains NUL byte" }
        }

        fun decodePayload(payload: ByteArray): TransferOffer {
            require(payload.size >= 16 + 2 + 8 + 2) { "truncated transfer offer" }
            val buffer = ByteBuffer.wrap(payload).order(ByteOrder.BIG_ENDIAN)

            val transferId = ByteArray(16)
            buffer.get(transferId)

            val fileNameLen = buffer.getShort().toInt() and 0xFFFF
            require(fileNameLen <= TailsferProtocol.MAX_FILE_NAME_LEN) { "file name is too long" }
            require(buffer.remaining() >= fileNameLen + 8 + 2) { "truncated file name" }
            val fileNameBytes = ByteArray(fileNameLen)
            buffer.get(fileNameBytes)
            val fileName = String(fileNameBytes, Charsets.UTF_8)

            val fileSize = buffer.getLong()

            val mimeTypeLen = buffer.getShort().toInt() and 0xFFFF
            require(mimeTypeLen <= TailsferProtocol.MAX_MIME_TYPE_LEN) { "MIME type is too long" }
            require(buffer.remaining() == mimeTypeLen) {
                if (buffer.remaining() < mimeTypeLen) "truncated MIME type"
                else "unexpected bytes after transfer offer"
            }
            val mimeTypeBytes = ByteArray(mimeTypeLen)
            buffer.get(mimeTypeBytes)
            val mimeType = String(mimeTypeBytes, Charsets.UTF_8)

            return TransferOffer(
                transferId = transferId,
                fileName = fileName,
                fileSize = fileSize,
                mimeType = mimeType
            )
        }

        fun fromFrame(frame: Frame): TransferOffer {
            require(frame.frameType == FrameType.TransferOffer) { "frame is not a transfer offer" }
            return decodePayload(frame.payload)
        }
    }
}

enum class TransferDecision(val label: String, val frameType: FrameType) {
    Accept("ACCEPT", FrameType.Accept),
    Reject("REJECT", FrameType.Reject);

    fun toFrame(transferId: ByteArray): Frame {
        require(transferId.size == 16) { "transfer ID must be 16 bytes" }
        return Frame(frameType, transferId.copyOf())
    }

    companion object {
        fun fromFrame(frame: Frame): Pair<ByteArray, TransferDecision> {
            val decision = when (frame.frameType) {
                FrameType.Accept -> Accept
                FrameType.Reject -> Reject
                else -> throw IllegalArgumentException("frame is not an accept/reject decision")
            }
            require(frame.payload.size == 16) { "invalid transfer decision payload length" }
            return frame.payload.copyOf() to decision
        }
    }
}

object VerificationFrames {
    fun completeFrame(transferId: ByteArray, hash: ByteArray): Frame {
        require(transferId.size == 16 && hash.size == 32) { "invalid complete frame sizes" }
        return Frame(FrameType.Complete, transferId + hash)
    }

    fun parseCompleteFrame(frame: Frame): Pair<ByteArray, ByteArray> {
        require(frame.frameType == FrameType.Complete) { "frame is not a complete frame" }
        require(frame.payload.size == 48) { "invalid complete frame payload length" }
        return frame.payload.copyOfRange(0, 16) to frame.payload.copyOfRange(16, 48)
    }

    fun verifiedFrame(transferId: ByteArray, hash: ByteArray): Frame {
        require(transferId.size == 16 && hash.size == 32) { "invalid verified frame sizes" }
        return Frame(FrameType.Verified, transferId + hash)
    }

    fun parseVerifiedFrame(frame: Frame): Pair<ByteArray, ByteArray> {
        require(frame.frameType == FrameType.Verified) { "frame is not a verified frame" }
        require(frame.payload.size == 48) { "invalid verified frame payload length" }
        return frame.payload.copyOfRange(0, 16) to frame.payload.copyOfRange(16, 48)
    }
}

enum class TransferState {
    Offered,
    Accepted,
    Rejected,
    Receiving,
    Completed,
    Cancelled;

    fun canReceiveChunks(): Boolean = this == Accepted || this == Receiving
}

class TransferSession(
    initialState: TransferState = TransferState.Offered
) {
    var state: TransferState = initialState
        private set

    fun accept() {
        check(state == TransferState.Offered) { "transfer cannot be accepted in current state" }
        state = TransferState.Accepted
    }

    fun reject() {
        check(state == TransferState.Offered) { "transfer cannot be rejected in current state" }
        state = TransferState.Rejected
    }

    fun beginReceiving() {
        check(state == TransferState.Accepted) { "transfer has not been accepted" }
        state = TransferState.Receiving
    }

    fun complete() {
        check(state == TransferState.Receiving) { "transfer cannot be completed" }
        state = TransferState.Completed
    }

    fun cancel() {
        check(
            state == TransferState.Offered ||
                state == TransferState.Accepted ||
                state == TransferState.Receiving
        ) { "transfer cannot be cancelled" }
        state = TransferState.Cancelled
    }
}

/**
 * Port of `src/transfer/format.rs` (`TLSFR001` encrypted container header) & `src/transfer/pipeline.rs`.
 */
data class FileHeader(
    val version: Int = 1,
    val originalSize: Long,
    val chunkSize: Long = CHUNK_SIZE.toLong()
) {
    fun writeTo(output: OutputStream) {
        val buf = ByteBuffer.allocate(HEADER_SIZE).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(MAGIC)
        buf.putInt(version)
        buf.putLong(originalSize)
        buf.putLong(chunkSize)
        output.write(buf.array())
    }

    companion object {
        val MAGIC = "TLSFR001".toByteArray(Charsets.US_ASCII)
        const val HEADER_SIZE = 8 + 4 + 8 + 8

        fun readFrom(input: InputStream): FileHeader {
            val dis = DataInputStream(input)
            val data = ByteArray(HEADER_SIZE)
            dis.readFully(data)
            val magic = data.copyOfRange(0, 8)
            require(magic.contentEquals(MAGIC)) { "invalid Tailsfer file" }
            val buf = ByteBuffer.wrap(data, 8, HEADER_SIZE - 8).order(ByteOrder.LITTLE_ENDIAN)
            return FileHeader(
                version = buf.getInt(),
                originalSize = buf.getLong(),
                chunkSize = buf.getLong()
            )
        }
    }
}

enum class ChunkCompression(val code: Byte) {
    None(0),
    Deflate(2);

    companion object {
        fun fromByte(code: Byte): ChunkCompression =
            entries.firstOrNull { it.code == code }
                ?: throw IllegalArgumentException("unsupported compression code: $code")
    }
}

object TlsfrVault {
    fun packStream(
        input: InputStream,
        output: OutputStream,
        originalSize: Long,
        key: ByteArray
    ): Long {
        val header = FileHeader(version = 1, originalSize = originalSize, chunkSize = CHUNK_SIZE.toLong())
        header.writeTo(output)

        val buffer = ByteArray(CHUNK_SIZE)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            val chunk = buffer.copyOf(read)
            val compressed = deflateIfSmaller(chunk)
            val (payload, compression) = if (compressed != null) {
                compressed to ChunkCompression.Deflate
            } else {
                chunk to ChunkCompression.None
            }
            val encrypted = Encryption.encrypt(key, payload).getOrThrow()

            val frameHeader = ByteBuffer.allocate(5 + Encryption.NONCE_SIZE).order(ByteOrder.BIG_ENDIAN)
            frameHeader.putInt(encrypted.ciphertext.size)
            frameHeader.put(compression.code)
            frameHeader.put(encrypted.nonce)
            output.write(frameHeader.array())
            output.write(encrypted.ciphertext)
            total += read
        }
        output.flush()
        return total
    }

    fun unpackStream(
        input: InputStream,
        output: OutputStream,
        key: ByteArray
    ): Pair<FileHeader, Long> {
        val header = FileHeader.readFrom(input)
        val dis = DataInputStream(input)
        var total = 0L
        while (total < header.originalSize || header.originalSize == 0L) {
            val lenBytes = ByteArray(4)
            val firstRead = dis.read(lenBytes)
            if (firstRead == -1) break
            if (firstRead < 4) {
                dis.readFully(lenBytes, firstRead, 4 - firstRead)
            }
            val cipherLen = ByteBuffer.wrap(lenBytes).order(ByteOrder.BIG_ENDIAN).getInt()
            require(cipherLen in 1..(CHUNK_SIZE + 4096)) { "invalid encrypted chunk length" }
            val compByte = dis.readByte()
            val compression = ChunkCompression.fromByte(compByte)
            val nonce = ByteArray(Encryption.NONCE_SIZE)
            dis.readFully(nonce)
            val ciphertext = ByteArray(cipherLen)
            dis.readFully(ciphertext)

            val decrypted = Encryption.decrypt(key, nonce, ciphertext).getOrThrow()
            val plaintext = when (compression) {
                ChunkCompression.None -> decrypted
                ChunkCompression.Deflate -> inflate(decrypted)
            }
            output.write(plaintext)
            total += plaintext.size
            if (header.originalSize == 0L) break
        }
        output.flush()
        if (total != header.originalSize) {
            throw EOFException("unpacked size mismatch: expected ${header.originalSize}, got $total")
        }
        return header to total
    }

    private fun deflateIfSmaller(data: ByteArray): ByteArray? {
        if (data.size < 4096) return null
        val deflater = Deflater(Deflater.BEST_SPEED)
        deflater.setInput(data)
        deflater.finish()
        val baos = ByteArrayOutputStream(data.size)
        val buf = ByteArray(8192)
        while (!deflater.finished()) {
            val count = deflater.deflate(buf)
            baos.write(buf, 0, count)
        }
        deflater.end()
        val out = baos.toByteArray()
        return if (out.size + out.size / 20 < data.size) out else null
    }

    private fun inflate(data: ByteArray): ByteArray {
        val inflater = Inflater()
        inflater.setInput(data)
        val baos = ByteArrayOutputStream(data.size * 2)
        val buf = ByteArray(8192)
        while (!inflater.finished()) {
            val count = inflater.inflate(buf)
            if (count == 0 && inflater.needsInput()) break
            baos.write(buf, 0, count)
        }
        inflater.end()
        return baos.toByteArray()
    }
}
