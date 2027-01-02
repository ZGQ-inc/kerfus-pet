package com.zgqinc.kerfusouo.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.zgqinc.kerfusouo.KerfusApp
import com.zgqinc.kerfusouo.MainActivity
import com.zgqinc.kerfusouo.R
import com.zgqinc.kerfusouo.data.MqttStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Optional quiet foreground service keeping the shared MQTT client alive while backgrounded.
 */
class KerfusKeepAliveService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        val notif = buildNotification(MqttStatus.CONNECTING)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notif)
        }

        val runtime = (application as KerfusApp).runtime
        runtime.ensureInitialized()
        runtime.reconnectMqtt()

        serviceScope.launch {
            val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            runtime.mqttStatus.collect { status ->
                nm.notify(NOTIF_ID, buildNotification(status))
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            val runtime = (application as KerfusApp).runtime
            runtime.updateSettings { it.copy(backgroundKeepAlive = false) }
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
            val ch = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                setShowBadge(false)
            }
            nm.createNotificationChannel(ch)
        }
    }

    private fun buildNotification(status: MqttStatus): Notification {
        val statusRes = when (status) {
            MqttStatus.OFF -> R.string.mqtt_status_off
            MqttStatus.CONNECTING -> R.string.mqtt_status_connecting
            MqttStatus.CONNECTED -> R.string.mqtt_status_connected
            MqttStatus.ERROR -> R.string.mqtt_status_error
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopPending = PendingIntent.getService(
            this,
            1,
            Intent(this, KerfusKeepAliveService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_mono)
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(getString(R.string.mqtt_status_fmt, getString(statusRes)))
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(openPending)
            .addAction(0, getString(R.string.notif_stop), stopPending)
            .build()
    }

    private companion object {
        const val CHANNEL_ID = "kerfus_mqtt_keep_alive"
        const val NOTIF_ID = 2401
        const val ACTION_STOP = "com.zgqinc.kerfusouo.action.STOP_KEEP_ALIVE"
    }
}
