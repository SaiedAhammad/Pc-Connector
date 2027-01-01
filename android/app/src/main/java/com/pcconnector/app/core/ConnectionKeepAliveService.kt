package com.pcconnector.app.core

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.pcconnector.app.MainActivity
import com.pcconnector.app.R

/**
 * Foreground keep-alive service that prevents Android (especially Tecno/Xiaomi/Samsung)
 * from killing the local LAN connection socket when the user switches apps.
 */
class ConnectionKeepAliveService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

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

        val title = if (isBangla) "PC Connector সংযুক্ত" else "PC Connector Connected"
        val body = if (isBangla) "$pcName-এর সাথে চালু আছে" else "Connected to $pcName"

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_pc_connector_logo)
            .setContentTitle(title)
            .setContentText(body)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(contentPending)
            .build()

        try {
            startForeground(NOTIFICATION_ID, notification)
        } catch (_: Exception) {
            stopSelf()
        }
        return START_STICKY
    }

    private fun ensureChannel(isBangla: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                if (isBangla) "সংযোগ চালু রাখা" else "Active Connection",
                NotificationManager.IMPORTANCE_LOW
            )
            nm.createNotificationChannel(channel)
        }
    }

    companion object {
        private const val CHANNEL_ID = "pc_connector_keepalive"
        private const val NOTIFICATION_ID = 45802
        private const val ACTION_STOP = "com.pcconnector.app.STOP_KEEPALIVE"
        private const val EXTRA_PC_NAME = "pc_name"
        private const val EXTRA_BANGLA = "is_bangla"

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
