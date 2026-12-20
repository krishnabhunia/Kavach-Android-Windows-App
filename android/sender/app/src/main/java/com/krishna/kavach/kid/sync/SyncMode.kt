package com.krishna.kavach.kid.sync

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

/**
 * How Kavach Kid catches sent SMS (Settings on the main screen).
 *
 * REALTIME - an always-on foreground service watches the SMS store; sent SMS
 *            reach the parent within seconds. Android shows a permanent
 *            "Kavach is active" notification.
 * PERIODIC - no service and no notification; a WorkManager job checks every
 *            15 minutes (Android's minimum), so sent SMS can arrive late.
 *
 * The 15-minute job runs in BOTH modes as a safety net.
 */
enum class SyncMode(val key: String) {
    REALTIME("realtime"),
    PERIODIC("periodic");

    companion object {
        private const val TAG = "KavachSyncMode"
        private const val PREFS = "kavach_settings"
        private const val KEY_MODE = "sent_sms_mode"
        private const val WORK_NAME = "kavach-sent-sms"
        // Discreet by default: no permanent notification. The parent can switch to
        // REALTIME (instant, but Android shows a notification) in Settings.
        val DEFAULT = PERIODIC

        fun fromKey(key: String?): SyncMode = entries.firstOrNull { it.key == key } ?: DEFAULT

        fun load(context: Context): SyncMode =
            fromKey(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_MODE, null))

        fun save(context: Context, mode: SyncMode) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY_MODE, mode.key).apply()
        }

        /** Makes the running state match the saved mode. Safe to call repeatedly. */
        fun apply(context: Context) {
            val app = context.applicationContext
            schedulePeriodic(app)
            val intent = Intent(app, SyncService::class.java)
            try {
                if (load(app) == REALTIME) {
                    ContextCompat.startForegroundService(app, intent)
                } else {
                    app.stopService(intent)
                }
            } catch (e: Exception) {
                // e.g. ForegroundServiceStartNotAllowedException from a background start.
                Log.e(TAG, "Could not change the sync service", e)
            }
        }

        private fun schedulePeriodic(context: Context) {
            val request = PeriodicWorkRequestBuilder<SentSmsWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}
