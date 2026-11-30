package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.MoveToInbox
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.transport.ReceivePolicy
import com.example.core.transport.TransferOutcome
import com.example.ui.ConnectionStatus
import com.example.ui.TailsferUiState
import com.example.ui.components.ActiveTransferCard
import com.example.ui.components.PendingOfferCard
import com.example.ui.components.formatByteSize
import com.example.ui.theme.BlueSoftBg
import com.example.ui.theme.ButtonBlue
import com.example.ui.theme.FailRed
import com.example.ui.theme.FailRedText
import com.example.ui.theme.LightBorder
import com.example.ui.theme.LightSurface
import com.example.ui.theme.MidStopPink
import com.example.ui.theme.MidStopPinkText
import com.example.ui.theme.PendingYellow
import com.example.ui.theme.PendingYellowBg
import com.example.ui.theme.PendingYellowText
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.SuccessGreenBg
import com.example.ui.theme.SuccessGreenText
import java.io.File

@Composable
fun TransferScreen(
    state: TailsferUiState,
    onFilesPicked: (List<Uri>) -> Unit,
    onClearFiles: () -> Unit,
    onToggleReceivePolicy: () -> Unit,
    onOpenQrGenerator: () -> Unit,
    onOpenQrScanner: () -> Unit,
    onStartTransfer: () -> Unit,
    onStopMidTransfer: () -> Unit,
    onAcceptOffer: () -> Unit,
    onRejectOffer: () -> Unit,
    onDismissActiveTransfer: () -> Unit,
    onClearHistory: () -> Unit,
    onShareFile: (File, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            onFilesPicked(uris)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 560.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Center Drop-Box / Inbox Container Button
            val hasFiles = state.selectedFiles.isNotEmpty()
            val dashColor = if (hasFiles) ButtonBlue else LightBorder

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 190.dp)
                    .clip(MaterialTheme.shapes.large)
                    .drawBehind {
                        drawRoundRect(
                            color = LightSurface,
                            cornerRadius = CornerRadius(22.dp.toPx())
                        )
                        drawRoundRect(
                            color = dashColor,
                            cornerRadius = CornerRadius(22.dp.toPx()),
                            style = Stroke(
                                width = 2.dp.toPx(),
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(18f, 12f), 0f)
                            )
                        )
                    }
                    .clickable { filePicker.launch(arrayOf("*/*")) }
                    .padding(20.dp)
                    .testTag("dropbox_select_files_button"),
                contentAlignment = Alignment.Center
            ) {
                if (!hasFiles) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            color = BlueSoftBg,
                            shape = CircleShape,
                            modifier = Modifier.size(64.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.MoveToInbox,
                                    contentDescription = "Select files inbox",
                                    tint = ButtonBlue,
                                    modifier = Modifier.size(34.dp)
                                )
                            }
                        }
                        Text(
                            text = stringResource(R.string.dropbox_title),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.dropbox_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                } else {
                    val totalSize = state.selectedFiles.sumOf { it.fileSize }
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Surface(
                                color = BlueSoftBg,
                                shape = CircleShape
                            ) {
                                Text(
                                    text = if (state.selectedFiles.size == 1) "1 file ready"
                                    else "${state.selectedFiles.size} files ready",
                                    color = ButtonBlue,
                                    style = MaterialTheme.typography.labelLarge,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                            IconButton(
                                onClick = onClearFiles,
                                modifier = Modifier.testTag("clear_files_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Clear selected files"
                                )
                            }
                        }
                        Text(
                            text = if (state.selectedFiles.size == 1) {
                                state.selectedFiles.first().fileName
                            } else {
                                state.selectedFiles.joinToString(", ") { it.fileName }
                            },
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = "Total: ${formatByteSize(totalSize)} • Tap to change",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Below Drop-Box: Left (You / Sender) <-> Right (Receiver / Target Peer)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Left Side: This Device (You)
                Card(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 108.dp)
                        .clickable { onToggleReceivePolicy() }
                        .testTag("left_self_device_card"),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Smartphone,
                                contentDescription = "Your device",
                                tint = ButtonBlue,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.from_label),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = state.localDeviceName,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (state.receivePolicy == ReceivePolicy.Auto) "Auto receive" else "Ask before saving",
                            style = MaterialTheme.typography.bodyMedium,
                            color = ButtonBlue
                        )
                    }
                }

                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                    contentDescription = "Send direction",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp)
                )

                // Right Side: Receiver / Target Peer
                val peerBorderColor = when (state.connectionStatus) {
                    is ConnectionStatus.Stabilized -> SuccessGreen
                    is ConnectionStatus.WaitingForPeer, is ConnectionStatus.Connecting -> PendingYellow
                    is ConnectionStatus.Bad -> MidStopPink
                    is ConnectionStatus.Failed -> FailRed
                    is ConnectionStatus.Idle -> MaterialTheme.colorScheme.outline
                }
                val peerBg = when (state.connectionStatus) {
                    is ConnectionStatus.Stabilized -> SuccessGreenBg
                    is ConnectionStatus.WaitingForPeer, is ConnectionStatus.Connecting -> PendingYellowBg
                    else -> MaterialTheme.colorScheme.surface
                }
                val peerLabel = when (val cs = state.connectionStatus) {
                    is ConnectionStatus.Stabilized -> cs.peerName
                    is ConnectionStatus.WaitingForPeer -> "Waiting for scan"
                    is ConnectionStatus.Connecting -> "Connecting..."
                    is ConnectionStatus.Bad -> "Bad connection"
                    is ConnectionStatus.Failed -> "Connection failed"
                    is ConnectionStatus.Idle -> "Select peer"
                }
                val peerSub = when (val cs = state.connectionStatus) {
                    is ConnectionStatus.Stabilized -> "healthy"
                    is ConnectionStatus.WaitingForPeer -> "pending"
                    is ConnectionStatus.Connecting -> "pending"
                    is ConnectionStatus.Bad -> "bad"
                    is ConnectionStatus.Failed -> "failed"
                    is ConnectionStatus.Idle -> "Tap to scan QR"
                }
                val peerSubColor = when (state.connectionStatus) {
                    is ConnectionStatus.Stabilized -> SuccessGreenText
                    is ConnectionStatus.WaitingForPeer, is ConnectionStatus.Connecting -> PendingYellowText
                    is ConnectionStatus.Bad -> MidStopPinkText
                    is ConnectionStatus.Failed -> FailRedText
                    is ConnectionStatus.Idle -> ButtonBlue
                }

                Card(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 108.dp)
                        .clickable { onOpenQrScanner() }
                        .testTag("right_receiver_device_card"),
                    colors = CardDefaults.cardColors(containerColor = peerBg),
                    border = BorderStroke(1.5.dp, peerBorderColor)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Devices,
                                contentDescription = "Receiver device",
                                tint = peerSubColor,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.to_label),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = peerLabel,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = peerSub,
                            style = MaterialTheme.typography.bodyMedium,
                            color = peerSubColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Primary Start / Mid-Stop Button + QR Connect Controls
            Button(
                onClick = if (state.isTransferring) onStopMidTransfer else onStartTransfer,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .testTag("start_transfer_button"),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (state.isTransferring) MidStopPink else ButtonBlue,
                    contentColor = Color.White
                )
            ) {
                Icon(
                    imageVector = if (state.isTransferring) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                    contentDescription = if (state.isTransferring) "Stop transfer" else "Start transfer",
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = when {
                        state.isTransferring -> stringResource(R.string.stop_button)
                        state.connectionStatus is ConnectionStatus.Stabilized -> stringResource(R.string.start_button)
                        else -> "Start & Connect"
                    },
                    style = MaterialTheme.typography.titleMedium
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = onOpenQrGenerator,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("show_qr_button"),
                    border = BorderStroke(1.dp, ButtonBlue),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = ButtonBlue)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.QrCode2,
                        contentDescription = "Show QR code",
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.show_qr_button))
                }

                Button(
                    onClick = onOpenQrScanner,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("scan_qr_button"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ButtonBlue,
                        contentColor = Color.White
                    )
                ) {
                    Icon(
                        imageVector = Icons.Rounded.QrCodeScanner,
                        contentDescription = "Scan QR code",
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.scan_qr_button))
                }
            }

            // Pending Incoming Approval
            if (state.pendingOffer != null) {
                PendingOfferCard(
                    pendingOffer = state.pendingOffer,
                    onAccept = onAcceptOffer,
                    onReject = onRejectOffer
                )
            }

            // Active / Completed / Stopped / Failed Status Card
            if (state.activeTransfer != null) {
                ActiveTransferCard(
                    transfer = state.activeTransfer,
                    onMidStop = onStopMidTransfer,
                    onDismiss = onDismissActiveTransfer
                )
            }

            // Minimal Transfer Activity List (only when items exist)
            if (state.history.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Recent Transfers",
                        style = MaterialTheme.typography.titleMedium
                    )
                    TextButton(
                        onClick = onClearHistory,
                        modifier = Modifier.testTag("clear_history_button")
                    ) {
                        Text("Clear")
                    }
                }

                state.history.take(15).forEach { rec ->
                    val statusColor = when (rec.outcome) {
                        TransferOutcome.Success -> SuccessGreenText
                        TransferOutcome.Pending -> PendingYellowText
                        TransferOutcome.MidStopped -> MidStopPinkText
                        TransferOutcome.Failed -> FailRedText
                    }
                    val borderColor = when (rec.outcome) {
                        TransferOutcome.Success -> SuccessGreen.copy(alpha = 0.45f)
                        TransferOutcome.Pending -> PendingYellow.copy(alpha = 0.45f)
                        TransferOutcome.MidStopped -> MidStopPink.copy(alpha = 0.45f)
                        TransferOutcome.Failed -> FailRed.copy(alpha = 0.45f)
                    }
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, borderColor)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = rec.fileName,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${formatByteSize(rec.fileSize)} • ${rec.status}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = statusColor
                                )
                            }
                            val saved = rec.savedFilePath?.let { File(it) }
                            if (saved != null && saved.exists()) {
                                IconButton(
                                    onClick = { onShareFile(saved, rec.mimeType) },
                                    modifier = Modifier.testTag("share_received_file_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Share,
                                        contentDescription = "Open or share ${rec.fileName}",
                                        tint = ButtonBlue
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
