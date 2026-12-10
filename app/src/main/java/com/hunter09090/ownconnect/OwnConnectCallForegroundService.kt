package com.hunter09090.ownconnect

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

internal object OwnCallForeground {
    fun start(context: Context, callType: String) {
        val intent = Intent(context, OwnConnectCallForegroundService::class.java)
            .putExtra("call_type", callType)
        ContextCompat.startForegroundService(context, intent)
    }

    fun stop(context: Context) {
        runCatching { context.stopService(Intent(context, OwnConnectCallForegroundService::class.java)) }
    }
}

class OwnConnectCallForegroundService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (wakeLock?.isHeld != true) {
            val powerManager = getSystemService(PowerManager::class.java)
            wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "OwnConnect:ActiveCall").apply { acquire() }
        }
        val callType = intent?.getStringExtra("call_type").orEmpty()
        val channelId = "own_connect_active_call"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            if (manager.getNotificationChannel(channelId) == null) {
                manager.createNotificationChannel(
                    NotificationChannel(channelId, "Active calls", NotificationManager.IMPORTANCE_LOW).apply {
                        description = "Keeps an active Own Connect call running"
                        setSound(null, null)
                        enableVibration(false)
                    }
                )
            }
        }
        val launch = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pending = android.app.PendingIntent.getActivity(
            this, 9001, launch,
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
        )
        val notification: Notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.drawable.own_connect_logo)
            .setContentTitle(if (callType == "video") "Own Connect video call" else "Own Connect audio call")
            .setContentText("Call in progress")
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setOngoing(true)
            .setContentIntent(pending)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

        if (Build.VERSION.SDK_INT >= 34) {
            var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            if (callType == "video") type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            ServiceCompat.startForeground(this, 9001, notification, type)
        } else if (Build.VERSION.SDK_INT >= 30) {
            var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            if (callType == "video") type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            ServiceCompat.startForeground(this, 9001, notification, type)
        } else if (Build.VERSION.SDK_INT >= 29 && callType == "video") {
            ServiceCompat.startForeground(this, 9001, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA)
        } else {
            startForeground(9001, notification)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        wakeLock = null
        super.onDestroy()
    }
}
