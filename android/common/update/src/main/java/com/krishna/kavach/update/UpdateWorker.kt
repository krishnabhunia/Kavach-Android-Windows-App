package com.krishna.kavach.update

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Worker
import androidx.work.WorkerParameters

/** The once-a-day update check. Notifies once per new version, when allowed. */
class UpdateWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {

    override fun doWork(): Result {
        val appKey = inputData.getString(Updater.KEY_APP) ?: return Result.failure()
        val appName = inputData.getString(Updater.KEY_NAME) ?: appKey
        return try {
            val update = Updater.checkBlocking(applicationContext, appKey)
            if (update != null) maybeNotify(appName, update)
            Result.success()
        } catch (e: Exception) {
            Log.e(TAG, "Daily update check failed", e)
            Result.retry()
        }
    }

    private fun maybeNotify(appName: String, update: AppUpdate) {
        val ctx = applicationContext
        if (!UpdatePrefs.mayNotify(ctx) || UpdatePrefs.notifiedVersion(ctx) == update.version) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ctx.getSystemService(NotificationManager::class.java)?.createNotificationChannel(
                    NotificationChannel(CHANNEL, "App updates", NotificationManager.IMPORTANCE_DEFAULT)
                )
            }
            val open = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)
            val pi = open?.let {
                PendingIntent.getActivity(ctx, 0, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            }
            val n = NotificationCompat.Builder(ctx, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("$appName ${update.version} is available")
                .setContentText("Open $appName and tap Update.")
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build()
            NotificationManagerCompat.from(ctx).notify(NOTIFICATION_ID, n)
            UpdatePrefs.setNotifiedVersion(ctx, update.version)
        } catch (e: SecurityException) {
            Log.e(TAG, "Update notification not allowed", e)
        }
    }

    private companion object {
        const val TAG = "KavachUpdate"
        const val CHANNEL = "kavach_updates"
        const val NOTIFICATION_ID = 7310
    }
}
