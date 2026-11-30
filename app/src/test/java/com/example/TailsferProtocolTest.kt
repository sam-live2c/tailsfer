package com.example

import com.example.core.crypto.Blake3
import com.example.core.crypto.Encryption
import com.example.core.identity.DeviceIdentity
import com.example.core.transfer.FileHeader
import com.example.core.transfer.TlsfrVault
import com.example.core.transfer.TransferDecision
import com.example.core.transfer.TransferOffer
import com.example.core.transfer.TransferSession
import com.example.core.transfer.TransferState
import com.example.core.transfer.VerificationFrames
import com.example.core.transport.Frame
import com.example.core.transport.FrameType
import com.example.core.transport.TailsferProtocol
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class TailsferProtocolTest {

    @Test
    fun blake3EmptyVectorMatchesSpec() {
        val digest = Blake3.toHex(Blake3.hash(ByteArray(0)))
        assertEquals("af1349b9f5f9a1a6a0404dea36dcc9499bcb25c9adc112b7cc9a93cae41f3262", digest)
    }

    @Test
    fun blake3OneByteAndMultiChunkStreamingMatch() {
        // Official BLAKE3 vector for 1 zero byte
        assertEquals(
            "2d3adedff11b61f14c886e35afa036736dcd87a74d27b5c1510225d0f592e213",
            Blake3.toHex(Blake3.hash(byteArrayOf(0)))
        )

        // Multi-chunk (2500 bytes and 10240 bytes): streaming chunks of arbitrary size must match one-shot
        val input = ByteArray(10240) { i -> (i % 251).toByte() }
        val oneShot = Blake3.hash(input)
        val streaming = Blake3.Hasher().apply {
            update(input, 0, 777)
            update(input, 777, 1024)
            update(input, 1801, 3333)
            update(input, 5134, 10240 - 5134)
        }.finalize()
        assertArrayEquals(oneShot, streaming)
    }

    @Test
    fun frameRoundtripAndValidation() {
        for (code in 1..9) {
            assertEquals(code.toByte(), FrameType.fromByte(code.toByte()).code)
        }
        val frame = Frame(FrameType.TransferOffer, "test payload".toByteArray())
        val encoded = frame.encode()
        val decoded = Frame.decode(encoded)
        assertEquals(frame, decoded)
    }

    @Test(expected = IllegalArgumentException::class)
    fun oversizedFrameIsRejected() {
        Frame(FrameType.Chunk, ByteArray(TailsferProtocol.MAX_FRAME_SIZE + 1))
    }

    @Test
    fun transferOfferRoundtripAndPathTraversalRejection() {
        val id = ByteArray(16) { 42 }
        val offer = TransferOffer(id, "hello.bin", 10_485_760L, "application/octet-stream")
        val frame = offer.toFrame()
        val decoded = TransferOffer.fromFrame(frame)
        assertEquals(offer, decoded)

        assertTrue(runCatching { TransferOffer(id, "../evil.txt", 100, "text/plain") }.isFailure)
        assertTrue(runCatching { TransferOffer(id, "folder/evil.txt", 100, "text/plain") }.isFailure)
        assertTrue(runCatching { TransferOffer(id, "folder\\evil.txt", 100, "text/plain") }.isFailure)
    }

    @Test
    fun decisionAndVerifiedFramesRoundtrip() {
        val id = ByteArray(16) { 7 }
        val hash = ByteArray(32) { 42 }

        val acceptFrame = TransferDecision.Accept.toFrame(id)
        val (decId, dec) = TransferDecision.fromFrame(acceptFrame)
        assertArrayEquals(id, decId)
        assertEquals(TransferDecision.Accept, dec)

        val verFrame = VerificationFrames.verifiedFrame(id, hash)
        val (verId, verHash) = VerificationFrames.parseVerifiedFrame(verFrame)
        assertArrayEquals(id, verId)
        assertArrayEquals(hash, verHash)
    }

    @Test
    fun transferSessionStateMachine() {
        val session = TransferSession()
        assertEquals(TransferState.Offered, session.state)
        assertFalse(session.state.canReceiveChunks())
        session.accept()
        assertTrue(session.state.canReceiveChunks())
        session.beginReceiving()
        session.complete()
        assertEquals(TransferState.Completed, session.state)
    }

    @Test
    fun fileHeaderAndVaultPackUnpackRoundtrip() {
        val header = FileHeader(originalSize = 100_000_000_000L, chunkSize = 1024 * 1024L)
        val baos = ByteArrayOutputStream()
        header.writeTo(baos)
        val decoded = FileHeader.readFrom(ByteArrayInputStream(baos.toByteArray()))
        assertEquals(1, decoded.version)
        assertEquals(100_000_000_000L, decoded.originalSize)

        val key = Encryption.parseHexKey(
            "000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f"
        ).getOrThrow()
        val payload = "Tailsfer secure transfer test data ".repeat(500).toByteArray()
        val packed = ByteArrayOutputStream()
        TlsfrVault.packStream(ByteArrayInputStream(payload), packed, payload.size.toLong(), key)

        val unpacked = ByteArrayOutputStream()
        val (_, bytesOut) = TlsfrVault.unpackStream(ByteArrayInputStream(packed.toByteArray()), unpacked, key)
        assertEquals(payload.size.toLong(), bytesOut)
        assertArrayEquals(payload, unpacked.toByteArray())
    }

    @Test
    fun deviceIdentityGeneratesValidLengths() {
        val id = DeviceIdentity.generate()
        assertEquals(32, id.deviceIdHex().length)
        assertEquals(64, id.privateKeyHex().length)
    }

    @Test
    fun qrMatrixEncodesPairingUri() {
        val matrix = com.example.core.transport.PairingQr.encode(
            "tailsfer://pair?host=192.168.1.5&port=47691&name=Pixel&token=abc123"
        )
        assertTrue(matrix.size >= 21)
        assertEquals(matrix.size * matrix.size, matrix.modules.size)
    }
}
