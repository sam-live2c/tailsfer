package com.example.ui

import android.app.Application
import android.net.Uri
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.notifications.TailsferNotifier
import com.example.core.transport.ActiveTransfer
import com.example.core.transport.PairingPayload
import com.example.core.transport.PairingQr
import com.example.core.transport.PendingOffer
import com.example.core.transport.QrMatrix
import com.example.core.transport.ReceivePolicy
import com.example.core.transport.TailsferEngine
import com.example.core.transport.TailsferProtocol
import com.example.core.transport.TransferDirection
import com.example.core.transport.TransferOutcome
import com.example.core.transport.TransferRecord
import com.example.data.PickedFileInfo
import com.example.data.TailsferRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class ToastTone {
    Success,
    Pending,
    Failed,
    MidStop
}

data class AppToastMessage(
    val text: String,
    val tone: ToastTone
)

sealed interface ConnectionStatus {
    data object Idle : ConnectionStatus
    data object WaitingForPeer : ConnectionStatus
    data object Connecting : ConnectionStatus
    data class Stabilized(val peerName: String, val host: String, val port: Int) : ConnectionStatus
    data class Bad(val reason: String) : ConnectionStatus
    data class Failed(val reason: String) : ConnectionStatus
}

data class TailsferUiState(
    val localDeviceName: String,
    val localIp: String,
    val isListening: Boolean = false,
    val listenPort: Int = TailsferProtocol.TAILSFER_PORT,
    val receivePolicy: ReceivePolicy = ReceivePolicy.Auto,
    val selectedFiles: List<PickedFileInfo> = emptyList(),
    val connectionStatus: ConnectionStatus = ConnectionStatus.Idle,
    val isTransferring: Boolean = false,
    val pendingOffer: PendingOffer? = null,
    val activeTransfer: ActiveTransfer? = null,
    val history: List<TransferRecord> = emptyList(),
    val qrMatrix: QrMatrix? = null,
    val qrUriString: String = "",
    val showQrSheet: Boolean = false,
    val showScanner: Boolean = false
)

class TailsferViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = TailsferRepository(application)
    private val notifier = TailsferNotifier(application)
    private val deviceName = Build.MODEL?.takeIf { it.isNotBlank() } ?: "This Device"
    private val engine = TailsferEngine(viewModelScope, repository.receivedDir, deviceName)

    private var transferJob: Job? = null

    private val _uiState = MutableStateFlow(
        TailsferUiState(
            localDeviceName = deviceName,
            localIp = TailsferEngine.getLocalIpAddresses().firstOrNull() ?: "127.0.0.1",
            history = repository.loadHistory()
        )
    )
    val uiState: StateFlow<TailsferUiState> = _uiState.asStateFlow()

    private val _messages = MutableSharedFlow<AppToastMessage>(extraBufferCapacity = 16)
    val messages: SharedFlow<AppToastMessage> = _messages.asSharedFlow()

    init {
        engine.setReceivePolicy(ReceivePolicy.Auto)
        engine.startListening(TailsferProtocol.TAILSFER_PORT)

        viewModelScope.launch {
            engine.isListening.collect { listening ->
                _uiState.update {
                    it.copy(
                        isListening = listening,
                        localIp = TailsferEngine.getLocalIpAddresses().firstOrNull() ?: "127.0.0.1"
                    )
                }
            }
        }
        viewModelScope.launch {
            engine.listenPort.collect { port ->
                _uiState.update { it.copy(listenPort = port) }
            }
        }
        viewModelScope.launch {
            engine.receivePolicy.collect { policy ->
                _uiState.update { it.copy(receivePolicy = policy) }
            }
        }
        viewModelScope.launch {
            engine.pendingOffer.collect { offer ->
                _uiState.update { it.copy(pendingOffer = offer) }
                if (offer != null) {
                    _messages.tryEmit(
                        AppToastMessage("Incoming file waiting for approval", ToastTone.Pending)
                    )
                }
            }
        }
        viewModelScope.launch {
            engine.activeTransfer.collect { active ->
                _uiState.update { it.copy(activeTransfer = active) }
            }
        }
        viewModelScope.launch {
            engine.pairedPeerEvent.collect { peerName ->
                _uiState.update {
                    it.copy(
                        connectionStatus = ConnectionStatus.Stabilized(
                            peerName = peerName,
                            host = it.localIp,
                            port = it.listenPort
                        ),
                        showQrSheet = false
                    )
                }
                notifier.notifyConnectionStabilized(peerName)
                _messages.tryEmit(
                    AppToastMessage("Encrypted connection stabilized with $peerName", ToastTone.Success)
                )
            }
        }
        viewModelScope.launch {
            engine.completedEvents.collect { record ->
                _uiState.update { state ->
                    val updated = listOf(record) + state.history
                    repository.saveHistory(updated)
                    state.copy(history = updated)
                }
                when (record.outcome) {
                    TransferOutcome.Success -> {
                        notifier.notifyTransferComplete(
                            fileName = record.fileName,
                            isReceiving = record.direction == TransferDirection.Receive
                        )
                        _messages.tryEmit(
                            AppToastMessage("${record.fileName} completed", ToastTone.Success)
                        )
                    }
                    TransferOutcome.MidStopped -> {
                        notifier.notifyTransferStopped(record.fileName)
                        _uiState.update {
                            it.copy(connectionStatus = ConnectionStatus.Bad("Interrupted mid-transfer"))
                        }
                        _messages.tryEmit(
                            AppToastMessage("Stopped mid-transfer", ToastTone.MidStop)
                        )
                    }
                    TransferOutcome.Failed -> {
                        _uiState.update {
                            it.copy(connectionStatus = ConnectionStatus.Failed(record.status))
                        }
                        _messages.tryEmit(
                            AppToastMessage(record.status, ToastTone.Failed)
                        )
                    }
                    TransferOutcome.Pending -> Unit
                }
            }
        }
    }

    fun onFilesPicked(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            val resolved = uris.mapNotNull { repository.resolvePickedFile(it) }
            if (resolved.isNotEmpty()) {
                _uiState.update { it.copy(selectedFiles = resolved) }
            } else {
                _messages.tryEmit(AppToastMessage("Could not read selected files", ToastTone.Failed))
            }
        }
    }

    fun clearSelectedFiles() {
        _uiState.update { it.copy(selectedFiles = emptyList()) }
    }

    fun toggleReceivePolicy() {
        val next = if (_uiState.value.receivePolicy == ReceivePolicy.Auto) {
            ReceivePolicy.Manual
        } else {
            ReceivePolicy.Auto
        }
        engine.setReceivePolicy(next)
    }

    fun openQrGenerator() {
        if (!engine.isListening.value) {
            engine.startListening(TailsferProtocol.TAILSFER_PORT)
        }
        val ip = TailsferEngine.getLocalIpAddresses().firstOrNull() ?: "127.0.0.1"
        val port = _uiState.value.listenPort
        val payload = PairingPayload(
            host = ip,
            port = port,
            deviceName = deviceName,
            token = engine.pairingToken
        )
        val uriString = payload.toUriString()
        viewModelScope.launch(Dispatchers.Default) {
            val matrix = PairingQr.encode(uriString)
            _uiState.update {
                it.copy(
                    localIp = ip,
                    qrMatrix = matrix,
                    qrUriString = uriString,
                    showQrSheet = true,
                    connectionStatus = if (it.connectionStatus is ConnectionStatus.Stabilized) {
                        it.connectionStatus
                    } else {
                        ConnectionStatus.WaitingForPeer
                    }
                )
            }
            _messages.tryEmit(AppToastMessage("Waiting for peer to scan QR", ToastTone.Pending))
        }
    }

    fun closeQrGenerator() {
        _uiState.update { state ->
            val nextStatus = if (state.connectionStatus is ConnectionStatus.WaitingForPeer) {
                ConnectionStatus.Idle
            } else {
                state.connectionStatus
            }
            state.copy(showQrSheet = false, connectionStatus = nextStatus)
        }
    }

    fun openQrScanner() {
        _uiState.update { it.copy(showScanner = true) }
    }

    fun closeQrScanner() {
        _uiState.update { it.copy(showScanner = false) }
    }

    fun onQrScanned(rawValue: String) {
        val parsed = PairingPayload.parse(rawValue)
        if (parsed == null) {
            _uiState.update {
                it.copy(
                    showScanner = false,
                    connectionStatus = ConnectionStatus.Failed("Invalid pairing QR code")
                )
            }
            _messages.tryEmit(AppToastMessage("Invalid pairing QR code", ToastTone.Failed))
            return
        }
        connectWithPayload(parsed)
    }

    fun pairSelfLoopback() {
        if (!engine.isListening.value) {
            engine.startListening(TailsferProtocol.TAILSFER_PORT)
        }
        val payload = PairingPayload(
            host = "127.0.0.1",
            port = _uiState.value.listenPort,
            deviceName = "$deviceName (Loopback)",
            token = engine.pairingToken
        )
        connectWithPayload(payload)
    }

    private fun connectWithPayload(payload: PairingPayload) {
        _uiState.update {
            it.copy(
                showScanner = false,
                showQrSheet = false,
                connectionStatus = ConnectionStatus.Connecting
            )
        }
        _messages.tryEmit(AppToastMessage("Connecting to ${payload.deviceName}...", ToastTone.Pending))

        viewModelScope.launch {
            val result = engine.verifyPairingHandshake(
                host = payload.host,
                port = payload.port,
                expectedToken = payload.token
            )
            result.onSuccess { confirmedName ->
                val finalName = confirmedName.ifBlank { payload.deviceName }
                _uiState.update {
                    it.copy(
                        connectionStatus = ConnectionStatus.Stabilized(
                            peerName = finalName,
                            host = payload.host,
                            port = payload.port
                        )
                    )
                }
                notifier.notifyConnectionStabilized(finalName)
                _messages.tryEmit(
                    AppToastMessage("Encrypted connection stabilized", ToastTone.Success)
                )
            }.onFailure { err ->
                val msg = err.message ?: "Connection failed"
                _uiState.update {
                    it.copy(connectionStatus = ConnectionStatus.Failed(msg))
                }
                _messages.tryEmit(AppToastMessage("Connection failed: $msg", ToastTone.Failed))
            }
        }
    }

    fun startTransfer() {
        val state = _uiState.value
        val conn = state.connectionStatus
        if (conn !is ConnectionStatus.Stabilized) {
            openQrScanner()
            return
        }
        if (state.selectedFiles.isEmpty()) {
            _messages.tryEmit(AppToastMessage("Select files to send first", ToastTone.Pending))
            return
        }

        _messages.tryEmit(AppToastMessage("Starting transfer...", ToastTone.Pending))
        transferJob?.cancel()
        transferJob = viewModelScope.launch {
            _uiState.update { it.copy(isTransferring = true) }
            for (file in state.selectedFiles) {
                val res = engine.sendFile(
                    host = conn.host,
                    port = conn.port,
                    peerLabel = conn.peerName,
                    fileName = file.fileName,
                    fileSize = file.fileSize,
                    mimeType = file.mimeType,
                    openStream = { getApplication<Application>().contentResolver.openInputStream(file.uri) }
                )
                if (res.isFailure) break
            }
            _uiState.update { it.copy(isTransferring = false) }
        }
    }

    fun stopMidTransfer() {
        engine.cancelActiveTransfer()
        transferJob?.cancel()
        transferJob = null
        _uiState.update {
            it.copy(
                isTransferring = false,
                connectionStatus = ConnectionStatus.Bad("Stopped mid-transfer")
            )
        }
    }

    fun respondToPendingOffer(accept: Boolean) {
        val offer = _uiState.value.pendingOffer ?: return
        engine.respondToPendingOffer(offer.offer.transferIdHex(), accept)
    }

    fun dismissActiveTransfer() {
        engine.clearActiveTransfer()
    }

    fun clearHistory() {
        repository.saveHistory(emptyList())
        _uiState.update { it.copy(history = emptyList()) }
    }

    override fun onCleared() {
        super.onCleared()
        engine.stopListening()
    }
}
