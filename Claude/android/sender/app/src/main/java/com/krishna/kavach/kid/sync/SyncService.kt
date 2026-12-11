package com.krishna.kavach.kid.sync

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.provider.Telephony
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.krishna.kavach.kid.MainActivity
import com.krishna.kavach.kid.R
import com.krishna.kavach.kid.capture.BatteryReceiver

/**
 * "Real-time" mode: an always-on foreground service that watches the SMS store
 * and uploads sent SMS within seconds. While it runs it also keeps the
 * plug/unplug battery receiver alive in the background.
 *
 * Android requires the visible "Kavach is active" notification for this.
 */
class SyncService : Service() {

    private var worker: HandlerThread? = null
    private var handler: Handler? = null
    private var observer: ContentObserver? = null
    private var batteryReceiver: BatteryReceiver? = null

    private val syncNow = Runnable {
        try {
            SentSmsSync.run(applicationContext)
        } catch (e: Exception) {
            Log.e(TAG, "Sent SMS sync failed", e)
        }
    }

    override fun onCreate() {
        super.onCreate()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else 0
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification(), type)
        } catch (e: Exception) {
            Log.e(TAG, "startForeground refused; stopping", e)
            stopSelf()
            return
        }

        val thread = HandlerThread("kavach-sms-sync").also { it.start() }
        worker = thread
        val h = Handler(thread.looper)
        handler = h

        observer = object : ContentObserver(h) {
            override fun onChange(selfChange: Boolean) {
                // The provider fires several changes per message; sync once, 2 s later.
                h.removeCallbacks(syncNow)
                h.postDelayed(syncNow, DEBOUNCE_MS)
            }
        }.also { obs ->
            try {
                contentResolver.registerContentObserver(Telephony.Sms.CONTENT_URI, true, obs)
            } catch (e: SecurityException) {
                Log.e(TAG, "Cannot watch the SMS store (READ_SMS missing?)", e)
            }
        }

        batteryReceiver = runCatching { BatteryReceiver.register(this) }
            .onFailure { e -> Log.e(TAG, "Battery receiver registration failed", e) }
            .getOrNull()

        h.post(syncNow) // catch up on anything sent while the service was down
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        observer?.let { runCatching { contentResolver.unregisterContentObserver(it) } }
        batteryReceiver?.let { runCatching { unregisterReceiver(it) } }
        handler?.removeCallbacksAndMessages(null)
        worker?.quitSafely()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun buildNotification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager?.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, getString(R.string.sync_channel), NotificationManager.IMPORTANCE_LOW)
            )
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle(getString(R.string.sync_notification_title))
            .setContentText(getString(R.string.sync_notification_text))
            .setContentIntent(open)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private companion object {
        const val TAG = "KavachSyncService"
        const val CHANNEL_ID = "kavach_active"
        const val NOTIFICATION_ID = 4101
        const val DEBOUNCE_MS = 2_000L
    }
}
