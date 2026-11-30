package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.example.core.transport.ActiveTransfer
import com.example.core.transport.PendingOffer
import com.example.core.transport.TransferDirection
import com.example.core.transport.TransferOutcome
import com.example.ui.AppToastMessage
import com.example.ui.ConnectionStatus
import com.example.ui.ToastTone
import com.example.ui.theme.ButtonBlue
import com.example.ui.theme.FailRed
import com.example.ui.theme.FailRedBg
import com.example.ui.theme.FailRedText
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.LightBorder
import com.example.ui.theme.MidStopPink
import com.example.ui.theme.MidStopPinkBg
import com.example.ui.theme.MidStopPinkText
import com.example.ui.theme.PendingYellow
import com.example.ui.theme.PendingYellowBg
import com.example.ui.theme.PendingYellowText
import com.example.ui.theme.SuccessGreen
import com.example.ui.theme.SuccessGreenBg
import com.example.ui.theme.SuccessGreenText
import java.util.Locale

fun formatByteSize(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kib = bytes / 1024.0
    if (kib < 1024.0) return String.format(Locale.US, "%.1f KB", kib)
    val mib = kib / 1024.0
    if (mib < 1024.0) return String.format(Locale.US, "%.1f MB", mib)
    val gib = mib / 1024.0
    return String.format(Locale.US, "%.2f GB", gib)
}

@Composable
fun ConnectionStatusLabel(
    status: ConnectionStatus,
    modifier: Modifier = Modifier
) {
    val (word, wordColor) = when (status) {
        is ConnectionStatus.Idle -> "pending" to PendingYellow
        is ConnectionStatus.WaitingForPeer, is ConnectionStatus.Connecting -> "pending" to PendingYellow
        is ConnectionStatus.Stabilized -> "healthy" to SuccessGreen
        is ConnectionStatus.Bad -> "bad" to MidStopPink
        is ConnectionStatus.Failed -> "failed" to FailRed
    }

    Text(
        text = buildAnnotatedString {
            withStyle(SpanStyle(color = InkSecondary, fontWeight = FontWeight.Normal)) {
                append("connection status: ")
            }
            withStyle(SpanStyle(color = wordColor, fontWeight = FontWeight.SemiBold)) {
                append(word)
            }
        },
        style = MaterialTheme.typography.bodyMedium,
        modifier = modifier.testTag("connection_status_label")
    )
}

@Composable
fun FloatingStatusToast(
    toast: AppToastMessage,
    modifier: Modifier = Modifier
) {
    val (icon, iconColor) = when (toast.tone) {
        ToastTone.Success -> Icons.Rounded.CheckCircle to SuccessGreen
        ToastTone.Pending -> Icons.Rounded.HourglassTop to PendingYellow
        ToastTone.Failed -> Icons.Rounded.Error to FailRed
        ToastTone.MidStop -> Icons.Rounded.StopCircle to MidStopPink
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 6.dp,
        border = BorderStroke(1.dp, LightBorder)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = toast.tone.name,
                tint = iconColor,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = toast.text,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
fun PendingOfferCard(
    pendingOffer: PendingOffer,
    onAccept: () -> Unit,
    onReject: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = PendingYellowBg),
        border = BorderStroke(1.5.dp, PendingYellow)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.HourglassTop,
                    contentDescription = "Incoming file pending approval",
                    tint = PendingYellowText
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Incoming file",
                        style = MaterialTheme.typography.labelLarge,
                        color = PendingYellowText
                    )
                    Text(
                        text = "${pendingOffer.offer.fileName} (${formatByteSize(pendingOffer.offer.fileSize)})",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onReject,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("reject_offer_button"),
                    border = BorderStroke(1.dp, FailRed),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = FailRed)
                ) {
                    Text("Decline")
                }
                Button(
                    onClick = onAccept,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("accept_offer_button"),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SuccessGreen,
                        contentColor = Color.White
                    )
                ) {
                    Text("Accept")
                }
            }
        }
    }
}

@Composable
fun ActiveTransferCard(
    transfer: ActiveTransfer,
    onMidStop: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val progress = if (transfer.totalBytes > 0L) {
        (transfer.transferredBytes.toFloat() / transfer.totalBytes.toFloat()).coerceIn(0f, 1f)
    } else if (transfer.outcome == TransferOutcome.Success) {
        1f
    } else {
        0f
    }

    val (bg, accent, textCol, icon) = when (transfer.outcome) {
        TransferOutcome.Success -> QuadColor(SuccessGreenBg, SuccessGreen, SuccessGreenText, Icons.Rounded.CheckCircle)
        TransferOutcome.Pending -> QuadColor(PendingYellowBg, ButtonBlue, PendingYellowText, Icons.Rounded.HourglassTop)
        TransferOutcome.MidStopped -> QuadColor(MidStopPinkBg, MidStopPink, MidStopPinkText, Icons.Rounded.StopCircle)
        TransferOutcome.Failed -> QuadColor(FailRedBg, FailRed, FailRedText, Icons.Rounded.Cancel)
    }

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = bg),
        border = BorderStroke(1.5.dp, accent.copy(alpha = 0.6f))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = transfer.statusDetail,
                    tint = textCol
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = transfer.fileName,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${if (transfer.direction == TransferDirection.Send) "Sending" else "Receiving"} • ${transfer.statusDetail}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = textCol
                    )
                }
                if (transfer.outcome == TransferOutcome.Pending) {
                    Button(
                        onClick = onMidStop,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MidStopPink,
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .heightIn(min = 44.dp)
                            .testTag("mid_stop_button")
                    ) {
                        Text("Stop")
                    }
                } else {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("dismiss_transfer_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Dismiss",
                            tint = textCol
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(CircleShape),
                color = accent,
                trackColor = LightBorder
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "${(progress * 100).toInt()}%",
                    style = MaterialTheme.typography.labelLarge,
                    color = textCol
                )
                Text(
                    text = "${formatByteSize(transfer.transferredBytes)} / ${formatByteSize(transfer.totalBytes)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

private data class QuadColor(
    val bg: Color,
    val accent: Color,
    val textColor: Color,
    val icon: androidx.compose.ui.graphics.vector.ImageVector
)
