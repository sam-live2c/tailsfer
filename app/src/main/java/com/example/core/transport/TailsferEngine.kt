package com.example.core.transport

import com.example.core.crypto.Blake3
import com.example.core.transfer.CHUNK_SIZE
import com.example.core.transfer.TransferDecision
import com.example.core.transfer.TransferOffer
import com.example.core.transfer.TransferSession
import com.example.core.transfer.TransferState
import com.example.core.transfer.VerificationFrames
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket

enum class ReceivePolicy(val label: String) {
    Manual("Ask First"),
    Auto("Auto Accept")
}

enum class TransferDirection {
    Send,
    Receive
}

enum class TransferOutcome {
    Success,
    Pending,
    MidStopped,
    Failed
}

data class PendingOffer(
    val offer: TransferOffer,
    val remoteAddress: String
)

data class ActiveTransfer(
    val transferIdHex: String,
    val direction: TransferDirection,
    val fileName: String,
    val mimeType: String,
    val totalBytes: Long,
    val transferredBytes: Long,
    val peerName: String,
    val sessionState: TransferState,
    val outcome: TransferOutcome,
    val statusDetail: String
)

data class TransferRecord(
    val id: String,
    val direction: TransferDirection,
    val fileName: String,
    val fileSize: Long,
    val mimeType: String,
    val peerName: String,
    val outcome: TransferOutcome,
    val status: String,
    val savedFilePath: String?,
    val timestampMs: Long = System.currentTimeMillis()
)

class TailsferEngine(
    private val scope: CoroutineScope,
    private val receivedDir: File,
    private val localDeviceName: String
) {
    private val pendingDecisions = ConcurrentHashMap<String, CompletableDeferred<Boolean>>()
    private val activeSocketRef = AtomicReference<SSLSocket?>(null)
    private val midStopRequested = AtomicBoolean(false)

    private var serverSocket: SSLServerSocket? = null
    private var listenJob: Job? = null

    val pairingToken: String = run {
        val bytes = ByteArray(12)
        SecureRandom().nextBytes(bytes)
        bytes.joinToString("") { "%02x".format(it) }
    }

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _listenPort = MutableStateFlow(TailsferProtocol.TAILSFER_PORT)
    val listenPort: StateFlow<Int> = _listenPort.asStateFlow()

    private val _receivePolicy = MutableStateFlow(ReceivePolicy.Auto)
    val receivePolicy: StateFlow<ReceivePolicy> = _receivePolicy.asStateFlow()

    private val _pendingOffer = MutableStateFlow<PendingOffer?>(null)
    val pendingOffer: StateFlow<PendingOffer?> = _pendingOffer.asStateFlow()

    private val _activeTransfer = MutableStateFlow<ActiveTransfer?>(null)
    val activeTransfer: StateFlow<ActiveTransfer?> = _activeTransfer.asStateFlow()

    private val _pairedPeerEvent = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val pairedPeerEvent: SharedFlow<String> = _pairedPeerEvent.asSharedFlow()

    private val _completedEvents = MutableSharedFlow<TransferRecord>(extraBufferCapacity = 16)
    val completedEvents: SharedFlow<TransferRecord> = _completedEvents.asSharedFlow()

    private val _nodeError = MutableStateFlow<String?>(null)
    val nodeError: StateFlow<String?> = _nodeError.asStateFlow()

    fun setReceivePolicy(policy: ReceivePolicy) {
        _receivePolicy.value = policy
    }

    fun startListening(port: Int = TailsferProtocol.TAILSFER_PORT) {
        if (_isListening.value) return
        _nodeError.value = null
        receivedDir.mkdirs()

        listenJob = scope.launch(Dispatchers.IO) {
            try {
                val sslContext = SelfSignedTls.createServerContext()
                val socket = sslContext.serverSocketFactory.createServerSocket() as SSLServerSocket
                socket.reuseAddress = true
                socket.bind(InetSocketAddress("0.0.0.0", port))
                SelfSignedTls.configureAlpn(socket)
                serverSocket = socket
                _listenPort.value = socket.localPort
                _isListening.value = true

                while (isActive && !socket.isClosed) {
                    val client = try {
                        socket.accept() as SSLSocket
                    } catch (_: Exception) {
                        break
                    }
                    launch { handleIncomingConnection(client) }
                }
            } catch (e: Exception) {
                _nodeError.value = e.message ?: "Failed to start receiver"
            } finally {
                _isListening.value = false
            }
        }
    }

    fun stopListening() {
        listenJob?.cancel()
        listenJob = null
        runCatching { serverSocket?.close() }
        serverSocket = null
        _isListening.value = false
    }

    fun cancelActiveTransfer() {
        midStopRequested.set(true)
        runCatching { activeSocketRef.getAndSet(null)?.close() }
    }

    fun respondToPendingOffer(transferIdHex: String, accept: Boolean) {
        pendingDecisions.remove(transferIdHex)?.complete(accept)
        if (_pendingOffer.value?.offer?.transferIdHex() == transferIdHex) {
            _pendingOffer.value = null
        }
    }

    suspend fun verifyPairingHandshake(
        host: String,
        port: Int,
        expectedToken: String
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val sslContext = SelfSignedTls.createClientContext()
            val socket = sslContext.socketFactory.createSocket() as SSLSocket
            socket.use { tlsSocket ->
                tlsSocket.connect(InetSocketAddress(host, port), 7_000)
                tlsSocket.soTimeout = 7_000
                SelfSignedTls.configureAlpn(tlsSocket)
                tlsSocket.startHandshake()

                val helloPayload = "$expectedToken|$localDeviceName".toByteArray(Charsets.UTF_8)
                Frame(FrameType.Hello, helloPayload).writeTo(tlsSocket.outputStream)

                val reply = Frame.readFrom(tlsSocket.inputStream)
                require(reply.frameType == FrameType.Session) {
                    "Unexpected handshake reply from peer"
                }
                val peerName = String(reply.payload, Charsets.UTF_8).ifBlank { "Peer Device" }
                peerName
            }
        }
    }

    private suspend fun handleIncomingConnection(socket: SSLSocket) {
        val remoteAddr = socket.remoteSocketAddress?.toString()?.removePrefix("/") ?: "Peer"
        socket.use { tlsSocket ->
            try {
                tlsSocket.soTimeout = 30_000
                tlsSocket.startHandshake()
                val input = tlsSocket.inputStream
                val output = tlsSocket.outputStream

                val firstFrame = Frame.readFrom(input)
                if (firstFrame.frameType == FrameType.Hello) {
                    val text = String(firstFrame.payload, Charsets.UTF_8)
                    val parts = text.split("|", limit = 2)
                    val token = parts.getOrNull(0).orEmpty()
                    val peerName = parts.getOrNull(1)?.takeIf { it.isNotBlank() } ?: remoteAddr
                    if (token == pairingToken) {
                        Frame(FrameType.Session, localDeviceName.toByteArray(Charsets.UTF_8)).writeTo(output)
                        _pairedPeerEvent.tryEmit(peerName)
                    } else {
                        Frame(FrameType.Reject, ByteArray(16)).writeTo(output)
                    }
                    return
                }

                val offer = TransferOffer.fromFrame(firstFrame)
                val transferIdHex = offer.transferIdHex()
                val session = TransferSession()

                val accepted = when (_receivePolicy.value) {
                    ReceivePolicy.Auto -> true
                    ReceivePolicy.Manual -> {
                        val deferred = CompletableDeferred<Boolean>()
                        pendingDecisions[transferIdHex] = deferred
                        _pendingOffer.value = PendingOffer(offer = offer, remoteAddress = remoteAddr)
                        try {
                            withTimeout(60_000L) { deferred.await() }
                        } catch (_: Exception) {
                            false
                        } finally {
                            pendingDecisions.remove(transferIdHex)
                            if (_pendingOffer.value?.offer?.transferIdHex() == transferIdHex) {
                                _pendingOffer.value = null
                            }
                        }
                    }
                }

                if (!accepted) {
                    session.reject()
                    TransferDecision.Reject.toFrame(offer.transferId).writeTo(output)
                    _completedEvents.tryEmit(
                        TransferRecord(
                            id = transferIdHex,
                            direction = TransferDirection.Receive,
                            fileName = offer.fileName,
                            fileSize = offer.fileSize,
                            mimeType = offer.mimeType,
                            peerName = remoteAddr,
                            outcome = TransferOutcome.Failed,
                            status = "Declined",
                            savedFilePath = null
                        )
                    )
                    return
                }

                midStopRequested.set(false)
                activeSocketRef.set(tlsSocket)
                session.accept()
                TransferDecision.Accept.toFrame(offer.transferId).writeTo(output)
                session.beginReceiving()

                _activeTransfer.value = ActiveTransfer(
                    transferIdHex = transferIdHex,
                    direction = TransferDirection.Receive,
                    fileName = offer.fileName,
                    mimeType = offer.mimeType,
                    totalBytes = offer.fileSize,
                    transferredBytes = 0L,
                    peerName = remoteAddr,
                    sessionState = session.state,
                    outcome = TransferOutcome.Pending,
                    statusDetail = "Receiving encrypted file..."
                )

                tlsSocket.soTimeout = 300_000
                val outputFile = uniqueOutputFile(receivedDir, offer.fileName)
                val tempFile = File(receivedDir, ".${outputFile.name}.$transferIdHex.tailsfer.part")

                try {
                    val hasher = Blake3.Hasher()
                    val buffer = ByteArray(CHUNK_SIZE.coerceAtMost(256 * 1024))
                    var total = 0L

                    FileOutputStream(tempFile).use { fos ->
                        while (total < offer.fileSize) {
                            if (midStopRequested.get()) {
                                error("Stopped mid-transfer")
                            }
                            val toRead = minOf(buffer.size.toLong(), offer.fileSize - total).toInt()
                            val n = input.read(buffer, 0, toRead)
                            if (n <= 0) break
                            fos.write(buffer, 0, n)
                            hasher.update(buffer, 0, n)
                            total += n
                            _activeTransfer.value = _activeTransfer.value?.copy(
                                transferredBytes = total,
                                statusDetail = "Receiving..."
                            )
                        }
                        fos.flush()
                    }

                    if (midStopRequested.get()) {
                        error("Stopped mid-transfer")
                    }
                    if (total != offer.fileSize) {
                        error("Incomplete transfer ($total of ${offer.fileSize} bytes)")
                    }

                    if (!tempFile.renameTo(outputFile)) {
                        tempFile.copyTo(outputFile, overwrite = true)
                        tempFile.delete()
                    }

                    val hashBytes = hasher.finalize()
                    VerificationFrames.verifiedFrame(offer.transferId, hashBytes).writeTo(output)
                    session.complete()

                    _activeTransfer.value = ActiveTransfer(
                        transferIdHex = transferIdHex,
                        direction = TransferDirection.Receive,
                        fileName = outputFile.name,
                        mimeType = offer.mimeType,
                        totalBytes = offer.fileSize,
                        transferredBytes = total,
                        peerName = remoteAddr,
                        sessionState = session.state,
                        outcome = TransferOutcome.Success,
                        statusDetail = "Received and verified"
                    )

                    _completedEvents.tryEmit(
                        TransferRecord(
                            id = transferIdHex,
                            direction = TransferDirection.Receive,
                            fileName = outputFile.name,
                            fileSize = total,
                            mimeType = offer.mimeType,
                            peerName = remoteAddr,
                            outcome = TransferOutcome.Success,
                            status = "Received",
                            savedFilePath = outputFile.absolutePath
                        )
                    )
                } catch (e: Exception) {
                    tempFile.delete()
                    val isMidStop = midStopRequested.get()
                    runCatching { TransferDecision.Reject.toFrame(offer.transferId).writeTo(output) }
                    val outcome = if (isMidStop) TransferOutcome.MidStopped else TransferOutcome.Failed
                    val detail = if (isMidStop) "Stopped mid-transfer" else (e.message ?: "Receive failed")

                    _activeTransfer.value = ActiveTransfer(
                        transferIdHex = transferIdHex,
                        direction = TransferDirection.Receive,
                        fileName = offer.fileName,
                        mimeType = offer.mimeType,
                        totalBytes = offer.fileSize,
                        transferredBytes = _activeTransfer.value?.transferredBytes ?: 0L,
                        peerName = remoteAddr,
                        sessionState = TransferState.Cancelled,
                        outcome = outcome,
                        statusDetail = detail
                    )
                    _completedEvents.tryEmit(
                        TransferRecord(
                            id = transferIdHex,
                            direction = TransferDirection.Receive,
                            fileName = offer.fileName,
                            fileSize = offer.fileSize,
                            mimeType = offer.mimeType,
                            peerName = remoteAddr,
                            outcome = outcome,
                            status = detail,
                            savedFilePath = null
                        )
                    )
                } finally {
                    activeSocketRef.compareAndSet(tlsSocket, null)
                }
            } catch (_: Exception) {
                // Socket closed or handshake failed
            }
        }
    }

    suspend fun sendFile(
        host: String,
        port: Int,
        peerLabel: String,
        fileName: String,
        fileSize: Long,
        mimeType: String,
        openStream: () -> InputStream?
    ): Result<TransferRecord> = withContext(Dispatchers.IO) {
        midStopRequested.set(false)
        val transferId = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val transferIdHex = Blake3.toHex(transferId)
        val cleanName = sanitizeFileName(fileName)

        runCatching {
            val offer = TransferOffer(
                transferId = transferId,
                fileName = cleanName,
                fileSize = fileSize,
                mimeType = mimeType.ifBlank { "application/octet-stream" }
            )

            _activeTransfer.value = ActiveTransfer(
                transferIdHex = transferIdHex,
                direction = TransferDirection.Send,
                fileName = offer.fileName,
                mimeType = offer.mimeType,
                totalBytes = offer.fileSize,
                transferredBytes = 0L,
                peerName = peerLabel,
                sessionState = TransferState.Offered,
                outcome = TransferOutcome.Pending,
                statusDetail = "Connecting securely..."
            )

            val sslContext = SelfSignedTls.createClientContext()
            val socket = sslContext.socketFactory.createSocket() as SSLSocket
            activeSocketRef.set(socket)
            socket.use { tlsSocket ->
                tlsSocket.connect(InetSocketAddress(host, port), 8_000)
                tlsSocket.soTimeout = 65_000
                SelfSignedTls.configureAlpn(tlsSocket)
                tlsSocket.startHandshake()

                val output = tlsSocket.outputStream
                val input = tlsSocket.inputStream

                offer.toFrame().writeTo(output)
                _activeTransfer.value = _activeTransfer.value?.copy(
                    statusDetail = "Waiting for receiver..."
                )

                val decisionFrame = Frame.readFrom(input)
                val (decisionId, decision) = TransferDecision.fromFrame(decisionFrame)
                require(decisionId.contentEquals(transferId)) {
                    "Receiver responded for a different transfer"
                }

                if (decision == TransferDecision.Reject) {
                    error("Declined by receiver")
                }

                _activeTransfer.value = _activeTransfer.value?.copy(
                    sessionState = TransferState.Receiving,
                    statusDetail = "Sending encrypted file..."
                )

                tlsSocket.soTimeout = 300_000
                val hasher = Blake3.Hasher()
                val buffer = ByteArray(256 * 1024)
                var total = 0L

                val stream = openStream() ?: error("Unable to open selected file")
                stream.use { fis ->
                    while (true) {
                        if (midStopRequested.get()) {
                            error("Stopped mid-transfer")
                        }
                        val n = fis.read(buffer)
                        if (n <= 0) break
                        output.write(buffer, 0, n)
                        hasher.update(buffer, 0, n)
                        total += n
                        _activeTransfer.value = _activeTransfer.value?.copy(
                            transferredBytes = total,
                            statusDetail = "Sending..."
                        )
                    }
                    output.flush()
                }

                if (midStopRequested.get()) {
                    error("Stopped mid-transfer")
                }
                if (total != offer.fileSize) {
                    error("File size changed during transfer")
                }

                val localHash = hasher.finalize()
                _activeTransfer.value = _activeTransfer.value?.copy(
                    statusDetail = "Verifying integrity..."
                )

                val verifyFrame = Frame.readFrom(input)
                when (verifyFrame.frameType) {
                    FrameType.Verified -> {
                        val (verifiedId, receiverHash) = VerificationFrames.parseVerifiedFrame(verifyFrame)
                        require(verifiedId.contentEquals(transferId)) { "Transfer ID mismatch" }
                        require(receiverHash.contentEquals(localHash)) { "Integrity check failed" }

                        _activeTransfer.value = _activeTransfer.value?.copy(
                            sessionState = TransferState.Completed,
                            outcome = TransferOutcome.Success,
                            statusDetail = "Sent and verified"
                        )

                        val record = TransferRecord(
                            id = transferIdHex,
                            direction = TransferDirection.Send,
                            fileName = offer.fileName,
                            fileSize = total,
                            mimeType = offer.mimeType,
                            peerName = peerLabel,
                            outcome = TransferOutcome.Success,
                            status = "Sent",
                            savedFilePath = null
                        )
                        _completedEvents.tryEmit(record)
                        record
                    }

                    FrameType.Reject -> error("Receiver reported verification failure")
                    else -> error("Unexpected response from receiver")
                }
            }
        }.onFailure { err ->
            activeSocketRef.set(null)
            val isMidStop = midStopRequested.get()
            val outcome = if (isMidStop) TransferOutcome.MidStopped else TransferOutcome.Failed
            val detail = if (isMidStop) "Stopped mid-transfer" else (err.message ?: "Transfer failed")

            _activeTransfer.value = _activeTransfer.value?.copy(
                sessionState = TransferState.Cancelled,
                outcome = outcome,
                statusDetail = detail
            )

            _completedEvents.tryEmit(
                TransferRecord(
                    id = transferIdHex,
                    direction = TransferDirection.Send,
                    fileName = cleanName,
                    fileSize = fileSize,
                    mimeType = mimeType,
                    peerName = peerLabel,
                    outcome = outcome,
                    status = detail,
                    savedFilePath = null
                )
            )
        }.also {
            activeSocketRef.set(null)
        }
    }

    fun clearActiveTransfer() {
        _activeTransfer.value = null
    }

    private fun sanitizeFileName(raw: String): String {
        val base = raw.substringAfterLast('/').substringAfterLast('\\').ifBlank { "file.bin" }
        return if (base == "." || base == "..") "file.bin" else base.take(250)
    }

    private fun uniqueOutputFile(dir: File, rawName: String): File {
        val clean = sanitizeFileName(rawName)
        var candidate = File(dir, clean)
        if (!candidate.exists()) return candidate
        val dot = clean.lastIndexOf('.')
        val stem = if (dot > 0) clean.substring(0, dot) else clean
        val ext = if (dot > 0) clean.substring(dot) else ""
        var idx = 1
        while (candidate.exists()) {
            candidate = File(dir, "$stem ($idx)$ext")
            idx++
        }
        return candidate
    }

    companion object {
        fun getLocalIpAddresses(): List<String> {
            val result = mutableListOf<String>()
            runCatching {
                val interfaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching
                for (intf in interfaces) {
                    if (!intf.isUp || intf.isLoopback) continue
                    for (addr in intf.inetAddresses) {
                        if (addr is Inet4Address && !addr.isLoopbackAddress) {
                            addr.hostAddress?.let { result.add(it) }
                        }
                    }
                }
            }
            return result.ifEmpty { listOf("127.0.0.1") }
        }
    }
}
