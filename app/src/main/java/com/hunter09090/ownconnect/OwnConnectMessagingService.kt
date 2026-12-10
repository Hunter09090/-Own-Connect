package com.hunter09090.ownconnect

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

class OwnConnectMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        getSharedPreferences("own_connect_push", MODE_PRIVATE).edit().putString("fcm_token", token).apply()
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val data = message.data
        if (data["type"] != "incoming_call") return
        val callId = data["call_id"].orEmpty()
        val conversationId = data["conversation_id"].orEmpty()
        val callerName = data["caller_name"].orEmpty().ifBlank { "Own Connect member" }
        val callType = data["call_type"].orEmpty()
        if (callId.isBlank() || conversationId.isBlank()) return

        val manager = getSystemService(NotificationManager::class.java)
        val channelId = "own_connect_incoming_calls"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && manager.getNotificationChannel(channelId) == null) {
            val channel = NotificationChannel(channelId, "Incoming calls", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Incoming Own Connect audio and video calls"
                setSound(android.provider.Settings.System.DEFAULT_RINGTONE_URI, null)
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 500, 300, 500, 300, 500)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            }
            manager.createNotificationChannel(channel)
        }

        val launch = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("own_connect_call_id", callId)
            putExtra("own_connect_conversation_id", conversationId)
            putExtra("own_connect_call_type", callType)
        }
        val pending = PendingIntent.getActivity(
            this, callId.hashCode(), launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.drawable.own_connect_logo)
            .setContentTitle("Incoming ${if (callType == "video") "video" else "audio"} call")
            .setContentText(callerName)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()
        runCatching { NotificationManagerCompat.from(this).notify(callId.hashCode(), notification) }
    }
}
