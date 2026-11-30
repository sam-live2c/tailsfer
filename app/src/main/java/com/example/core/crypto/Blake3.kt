package com.example.core.crypto

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Spec-compliant pure-Kotlin implementation of the BLAKE3 cryptographic hash function (256-bit output).
 * Matches Rust `blake3` crate output byte-for-byte.
 */
object Blake3 {
    const val OUT_LEN = 32
    private const val KEY_LEN = 32
    private const val BLOCK_LEN = 64
    private const val CHUNK_LEN = 1024

    private const val CHUNK_START = 1
    private const val CHUNK_END = 2
    private const val PARENT = 4
    private const val ROOT = 8

    private val IV = intArrayOf(
        0x6A09E667,
        0xBB67AE85.toInt(),
        0x3C6EF372,
        0xA54FF53A.toInt(),
        0x510E527F,
        0x9B05688C.toInt(),
        0x1F83D9AB,
        0x5BE0CD19
    )

    private val MSG_PERMUTATION = intArrayOf(
        2, 6, 3, 10, 7, 0, 4, 13, 1, 11, 12, 5, 9, 14, 15, 8
    )

    fun hash(input: ByteArray): ByteArray {
        val hasher = Hasher()
        hasher.update(input)
        return hasher.finalize()
    }

    fun toHex(hash: ByteArray): String = buildString(hash.size * 2) {
        for (b in hash) {
            append("%02x".format(b.toInt() and 0xFF))
        }
    }

    private fun g(state: IntArray, a: Int, b: Int, c: Int, d: Int, mx: Int, my: Int) {
        state[a] = state[a] + state[b] + mx
        state[d] = Integer.rotateRight(state[d] xor state[a], 16)
        state[c] = state[c] + state[d]
        state[b] = Integer.rotateRight(state[b] xor state[c], 12)
        state[a] = state[a] + state[b] + my
        state[d] = Integer.rotateRight(state[d] xor state[a], 8)
        state[c] = state[c] + state[d]
        state[b] = Integer.rotateRight(state[b] xor state[c], 7)
    }

    private fun round(state: IntArray, m: IntArray) {
        g(state, 0, 4, 8, 12, m[0], m[1])
        g(state, 1, 5, 9, 13, m[2], m[3])
        g(state, 2, 6, 10, 14, m[4], m[5])
        g(state, 3, 7, 11, 15, m[6], m[7])
        g(state, 0, 5, 10, 15, m[8], m[9])
        g(state, 1, 6, 11, 12, m[10], m[11])
        g(state, 2, 7, 8, 13, m[12], m[13])
        g(state, 3, 4, 9, 14, m[14], m[15])
    }

    private fun permute(m: IntArray) {
        val copy = m.copyOf()
        for (i in 0 until 16) {
            m[i] = copy[MSG_PERMUTATION[i]]
        }
    }

    private fun compress(
        chainingValue: IntArray,
        blockWords: IntArray,
        counter: Long,
        blockLen: Int,
        flags: Int
    ): IntArray {
        val state = intArrayOf(
            chainingValue[0], chainingValue[1], chainingValue[2], chainingValue[3],
            chainingValue[4], chainingValue[5], chainingValue[6], chainingValue[7],
            IV[0], IV[1], IV[2], IV[3],
            counter.toInt(), (counter ushr 32).toInt(), blockLen, flags
        )
        val block = blockWords.copyOf()
        round(state, block)
        permute(block)
        round(state, block)
        permute(block)
        round(state, block)
        permute(block)
        round(state, block)
        permute(block)
        round(state, block)
        permute(block)
        round(state, block)
        permute(block)
        round(state, block)

        for (i in 0 until 8) {
            state[i] = state[i] xor state[i + 8]
            state[i + 8] = state[i + 8] xor chainingValue[i]
        }
        return state
    }

    private fun wordsFromLittleEndianBytes(bytes: ByteArray, offset: Int, len: Int): IntArray {
        val words = IntArray(16)
        val padded = ByteArray(BLOCK_LEN)
        System.arraycopy(bytes, offset, padded, 0, len)
        val buf = ByteBuffer.wrap(padded).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until 16) {
            words[i] = buf.getInt()
        }
        return words
    }

    private class Output(
        val inputChainingValue: IntArray,
        val blockWords: IntArray,
        val counter: Long,
        val blockLen: Int,
        val flags: Int
    ) {
        fun chainingValue(): IntArray {
            return compress(inputChainingValue, blockWords, counter, blockLen, flags).copyOf(8)
        }

        fun rootOutputBytes(outLen: Int = OUT_LEN): ByteArray {
            val out = ByteArray(outLen)
            var outOffset = 0
            var outputBlockCounter = 0L
            while (outOffset < outLen) {
                val words = compress(
                    inputChainingValue,
                    blockWords,
                    outputBlockCounter,
                    blockLen,
                    flags or ROOT
                )
                val buf = ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN)
                for (w in words) {
                    buf.putInt(w)
                }
                val bytes = buf.array()
                val take = minOf(64, outLen - outOffset)
                System.arraycopy(bytes, 0, out, outOffset, take)
                outOffset += take
                outputBlockCounter++
            }
            return out
        }
    }

    private class ChunkState(
        keyWords: IntArray,
        val chunkCounter: Long,
        val flags: Int
    ) {
        var chainingValue: IntArray = keyWords.copyOf()
        val block = ByteArray(BLOCK_LEN)
        var blockLen = 0
        var blocksCompressed = 0

        fun len(): Int = BLOCK_LEN * blocksCompressed + blockLen

        private fun startFlag(): Int = if (blocksCompressed == 0) CHUNK_START else 0

        fun update(input: ByteArray, offset: Int, len: Int) {
            var pos = offset
            var remaining = len
            while (remaining > 0) {
                if (blockLen == BLOCK_LEN) {
                    val blockWords = wordsFromLittleEndianBytes(block, 0, BLOCK_LEN)
                    chainingValue = compress(
                        chainingValue,
                        blockWords,
                        chunkCounter,
                        BLOCK_LEN,
                        flags or startFlag()
                    ).copyOf(8)
                    blocksCompressed++
                    block.fill(0)
                    blockLen = 0
                }
                val want = BLOCK_LEN - blockLen
                val take = minOf(want, remaining)
                System.arraycopy(input, pos, block, blockLen, take)
                blockLen += take
                pos += take
                remaining -= take
            }
        }

        fun output(): Output {
            val blockWords = wordsFromLittleEndianBytes(block, 0, blockLen)
            return Output(
                inputChainingValue = chainingValue,
                blockWords = blockWords,
                counter = chunkCounter,
                blockLen = blockLen,
                flags = flags or startFlag() or CHUNK_END
            )
        }
    }

    class Hasher {
        private val keyWords = IV.copyOf()
        private var chunkState = ChunkState(keyWords, 0L, 0)
        private val cvStack = Array<IntArray?>(54) { null }
        private var cvStackLen = 0

        private fun pushStack(cv: IntArray) {
            cvStack[cvStackLen++] = cv
        }

        private fun popStack(): IntArray {
            val cv = cvStack[--cvStackLen]!!
            cvStack[cvStackLen] = null
            return cv
        }

        private fun parentOutput(leftChildCv: IntArray, rightChildCv: IntArray): Output {
            val blockWords = IntArray(16)
            System.arraycopy(leftChildCv, 0, blockWords, 0, 8)
            System.arraycopy(rightChildCv, 0, blockWords, 8, 8)
            return Output(
                inputChainingValue = keyWords,
                blockWords = blockWords,
                counter = 0L,
                blockLen = BLOCK_LEN,
                flags = PARENT
            )
        }

        private fun addChunkChainingValue(firstCv: IntArray, totalChunksInput: Long) {
            var newCv = firstCv
            var totalChunks = totalChunksInput
            while ((totalChunks and 1L) == 0L) {
                newCv = parentOutput(popStack(), newCv).chainingValue()
                totalChunks = totalChunks ushr 1
            }
            pushStack(newCv)
        }

        fun update(input: ByteArray, offset: Int = 0, len: Int = input.size) {
            var pos = offset
            var remaining = len
            while (remaining > 0) {
                if (chunkState.len() == CHUNK_LEN) {
                    val chunkCv = chunkState.output().chainingValue()
                    val totalChunks = chunkState.chunkCounter + 1L
                    addChunkChainingValue(chunkCv, totalChunks)
                    chunkState = ChunkState(keyWords, totalChunks, 0)
                }
                val want = CHUNK_LEN - chunkState.len()
                val take = minOf(want, remaining)
                chunkState.update(input, pos, take)
                pos += take
                remaining -= take
            }
        }

        fun finalize(outLen: Int = OUT_LEN): ByteArray {
            var output = chunkState.output()
            var parentNodesRemaining = cvStackLen
            while (parentNodesRemaining > 0) {
                parentNodesRemaining--
                output = parentOutput(cvStack[parentNodesRemaining]!!, output.chainingValue())
            }
            return output.rootOutputBytes(outLen)
        }
    }
}
