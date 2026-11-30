package com.example.core.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

class TailsferNotifier(private val context: Context) {
    private val channelId = "tailsfer_status_channel"

    init {
        ensureChannel()
    }

    private fun ensureChannel() {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(channelId) == null) {
            val channel = NotificationChannel(
                channelId,
                "Tailsfer Connection & Transfers",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Notifications for encrypted connection status and file transfers"
            }
            manager.createNotificationChannel(channel)
        }
    }

    fun hasPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun notifyConnectionStabilized(peerName: String) {
        post(
            id = 1001,
            title = "Encrypted Connection Stabilized",
            body = "Connected securely to $peerName"
        )
    }

    fun notifyTransferComplete(fileName: String, isReceiving: Boolean) {
        post(
            id = 1002,
            title = if (isReceiving) "File Received" else "File Sent",
            body = "$fileName transferred and verified"
        )
    }

    fun notifyTransferStopped(fileName: String) {
        post(
            id = 1003,
            title = "Transfer Stopped",
            body = "Stopped mid-transfer for $fileName"
        )
    }

    private fun post(id: Int, title: String, body: String) {
        if (!hasPermission()) return
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            id,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(id, notification)
        }
    }
}
