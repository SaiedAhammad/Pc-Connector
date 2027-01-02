package com.pcconnector.app.core

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.pcconnector.app.MainActivity
import com.pcconnector.app.R

/**
 * Foreground keep-alive service that holds a partial CPU wake lock and Wi-Fi lock
 * so Android (Tecno/Xiaomi/Samsung/Pixel) keeps the local LAN socket, PC audio,
 * camera/mic streams, and gamepad alive when switching apps or pressing Back.
 */
class ConnectionKeepAliveService : Service() {
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                releaseLocks()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_DISCONNECT -> {
                onDisconnectRequested?.invoke()
                releaseLocks()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
        }

        acquireLocks()

        val pcName = intent?.getStringExtra(EXTRA_PC_NAME).orEmpty().ifBlank { "Windows PC" }
        val isBangla = intent?.getBooleanExtra(EXTRA_BANGLA, true) ?: true
        ensureChannel(isBangla)

        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        val contentPending = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val disconnectIntent = Intent(this, ConnectionKeepAliveService::class.java).apply {
            action = ACTION_DISCONNECT
        }
        val disconnectPending = PendingIntent.getService(
            this,
            1,
            disconnectIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = if (isBangla) "PC Connector সংযুক্ত" else "PC Connector Connected"
        val body = if (isBangla) "$pcName-এর সাথে ব্যাকগ্রাউন্ডেও চালু আছে" else "Active in background with $pcName"
        val disconnectLabel = if (isBangla) "বিচ্ছিন্ন করুন" else "Disconnect"

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_pc_connector_logo)
            .setContentTitle(title)
            .setContentText(body)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(contentPending)
            .addAction(0, disconnectLabel, disconnectPending)
            .build()

        try {
            val fgType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            }
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgType)
        } catch (_: Exception) {
            runCatching { startForeground(NOTIFICATION_ID, notification) }
                .onFailure {
                    releaseLocks()
                    stopSelf()
                }
        }
        return START_STICKY
    }

    private fun acquireLocks() {
        runCatching {
            if (wakeLock == null) {
                val pm = applicationContext.getSystemService(Context.POWER_SERVICE) as PowerManager
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PCConnector::KeepAliveWake").apply {
                    setReferenceCounted(false)
                }
            }
            if (wakeLock?.isHeld == false) {
                wakeLock?.acquire(6 * 60 * 60 * 1000L) // up to 6 hours
            }
        }
        runCatching {
            if (wifiLock == null) {
                val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                // Use calmer HIGH_PERF lock instead of constant LOW_LATENCY radio hammering on phone hotspots
                @Suppress("DEPRECATION")
                val mode = WifiManager.WIFI_MODE_FULL_HIGH_PERF
                wifiLock = wm.createWifiLock(mode, "PCConnector::KeepAliveWifi").apply {
                    setReferenceCounted(false)
                }
            }
            if (wifiLock?.isHeld == false) {
                wifiLock?.acquire()
            }
        }
    }

    private fun releaseLocks() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        runCatching {
            if (wifiLock?.isHeld == true) wifiLock?.release()
        }
        wakeLock = null
        wifiLock = null
    }

    override fun onDestroy() {
        releaseLocks()
        super.onDestroy()
    }

    private fun ensureChannel(isBangla: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                if (isBangla) "সংযোগ চালু রাখা" else "Active Connection",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    companion object {
        private const val CHANNEL_ID = "pc_connector_keepalive"
        private const val NOTIFICATION_ID = 45802
        private const val ACTION_STOP = "com.pcconnector.app.STOP_KEEPALIVE"
        private const val ACTION_DISCONNECT = "com.pcconnector.app.DISCONNECT_KEEPALIVE"
        private const val EXTRA_PC_NAME = "pc_name"
        private const val EXTRA_BANGLA = "is_bangla"

        @Volatile
        var onDisconnectRequested: (() -> Unit)? = null

        fun start(context: Context, pcName: String, isBangla: Boolean) {
            val intent = Intent(context, ConnectionKeepAliveService::class.java).apply {
                putExtra(EXTRA_PC_NAME, pcName)
                putExtra(EXTRA_BANGLA, isBangla)
            }
            runCatching {
                ContextCompat.startForegroundService(context, intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, ConnectionKeepAliveService::class.java).apply {
                action = ACTION_STOP
            }
            runCatching {
                context.stopService(intent)
            }
        }
    }
}
