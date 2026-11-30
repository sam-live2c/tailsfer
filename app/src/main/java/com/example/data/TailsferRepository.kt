package com.example.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.core.transport.TransferDirection
import com.example.core.transport.TransferOutcome
import com.example.core.transport.TransferRecord
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class TransferRecordDto(
    val id: String,
    val direction: String,
    val fileName: String,
    val fileSize: Long,
    val mimeType: String,
    val peerName: String,
    val outcome: String,
    val status: String,
    val savedFilePath: String? = null,
    val timestampMs: Long
)

data class PickedFileInfo(
    val uri: Uri,
    val fileName: String,
    val fileSize: Long,
    val mimeType: String
)

class TailsferRepository(private val context: Context) {
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
    }

    val receivedDir: File = File(context.filesDir, "received").apply { mkdirs() }
    private val historyFile = File(context.filesDir, "transfer_history.json")

    fun loadHistory(): List<TransferRecord> {
        return runCatching {
            if (!historyFile.exists()) return emptyList()
            json.decodeFromString<List<TransferRecordDto>>(historyFile.readText()).map { dto ->
                TransferRecord(
                    id = dto.id,
                    direction = if (dto.direction == "Send") TransferDirection.Send else TransferDirection.Receive,
                    fileName = dto.fileName,
                    fileSize = dto.fileSize,
                    mimeType = dto.mimeType,
                    peerName = dto.peerName,
                    outcome = runCatching { TransferOutcome.valueOf(dto.outcome) }
                        .getOrDefault(TransferOutcome.Success),
                    status = dto.status,
                    savedFilePath = dto.savedFilePath,
                    timestampMs = dto.timestampMs
                )
            }
        }.getOrDefault(emptyList())
    }

    fun saveHistory(records: List<TransferRecord>) {
        runCatching {
            val dtos = records.take(60).map { rec ->
                TransferRecordDto(
                    id = rec.id,
                    direction = rec.direction.name,
                    fileName = rec.fileName,
                    fileSize = rec.fileSize,
                    mimeType = rec.mimeType,
                    peerName = rec.peerName,
                    outcome = rec.outcome.name,
                    status = rec.status,
                    savedFilePath = rec.savedFilePath,
                    timestampMs = rec.timestampMs
                )
            }
            historyFile.writeText(json.encodeToString(dtos))
        }
    }

    fun resolvePickedFile(uri: Uri): PickedFileInfo? {
        val resolver = context.contentResolver
        var displayName = "file.bin"
        var size = -1L

        resolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIndex >= 0) {
                    displayName = cursor.getString(nameIndex) ?: displayName
                }
                if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) {
                    size = cursor.getLong(sizeIndex)
                }
            }
        }

        if (size < 0L) {
            size = runCatching {
                resolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
            }.getOrDefault(-1L)
        }

        if (size < 0L) {
            size = runCatching {
                resolver.openInputStream(uri)?.use { stream ->
                    var count = 0L
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = stream.read(buf)
                        if (n <= 0) break
                        count += n
                    }
                    count
                } ?: 0L
            }.getOrDefault(0L)
        }

        val mime = resolver.getType(uri) ?: detectMimeFromName(displayName)
        return PickedFileInfo(
            uri = uri,
            fileName = displayName,
            fileSize = size.coerceAtLeast(0L),
            mimeType = mime
        )
    }

    companion object {
        fun detectMimeFromName(name: String): String {
            return when (name.substringAfterLast('.', "").lowercase()) {
                "txt" -> "text/plain"
                "jpg", "jpeg" -> "image/jpeg"
                "png" -> "image/png"
                "gif" -> "image/gif"
                "mp4" -> "video/mp4"
                "mp3" -> "audio/mpeg"
                "pdf" -> "application/pdf"
                "zip" -> "application/zip"
                "json" -> "application/json"
                else -> "application/octet-stream"
            }
        }
    }
}
