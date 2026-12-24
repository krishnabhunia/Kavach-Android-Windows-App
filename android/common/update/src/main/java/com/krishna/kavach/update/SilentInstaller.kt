package com.krishna.kavach.update

import android.app.ActivityManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import java.io.File

/**
 * Installs a downloaded, checksum-verified update of this very app with no
 * screen and no tap. Android 12+ allows that for an app updating itself when
 * it holds UPDATE_PACKAGES_WITHOUT_USER_ACTION and "Install unknown apps".
 * Android still refuses an APK signed with a different key, and may still ask
 * for a confirmation (a phone maker's installer, Play Protect): the result
 * arrives in [InstallResultReceiver], which then falls back to one tap.
 */
object SilentInstaller {

    private const val TAG = "KavachUpdate"
    const val ACTION_RESULT = "com.krishna.kavach.update.INSTALL_RESULT"
    const val EXTRA_VERSION = "kavach_version"
    const val EXTRA_APP_NAME = "kavach_app_name"

    /** "Install unknown apps" is allowed for this app (always true before Android 8). */
    fun mayInstallPackages(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            try {
                ctx.packageManager.canRequestPackageInstalls()
            } catch (e: Exception) {
                Log.e(TAG, "Install permission could not be read", e)
                false
            }

    /** An activity of this app is in front of the user right now. */
    fun onScreen(): Boolean = try {
        val info = ActivityManager.RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(info)
        info.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
    } catch (e: Exception) {
        Log.e(TAG, "App state could not be read", e)
        false
    }

    /** Hands [apk] to Android's package installer. Throws when the session cannot be written. */
    @RequiresApi(Build.VERSION_CODES.S)
    fun install(ctx: Context, apk: File, version: String, appName: String) {
        val installer = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(ctx.packageName)
            setSize(apk.length())
            setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val sessionId = installer.createSession(params)
        try {
            installer.openSession(sessionId).use { session ->
                session.openWrite("base.apk", 0, apk.length()).use { out ->
                    apk.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
                val result = Intent(ctx, InstallResultReceiver::class.java)
                    .setAction(ACTION_RESULT)
                    .putExtra(EXTRA_VERSION, version)
                    .putExtra(EXTRA_APP_NAME, appName)
                // Android adds the status to this intent, so it has to be mutable; it names our own receiver.
                val pending = PendingIntent.getBroadcast(
                    ctx, sessionId, result, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                )
                session.commit(pending.intentSender)
            }
        } catch (e: Exception) {
            try {
                installer.abandonSession(sessionId)
            } catch (e2: Exception) {
                Log.e(TAG, "Install session could not be abandoned", e2)
            }
            throw e
        }
    }
}

/** What Android answered to a silent install started by [SilentInstaller]. */
class InstallResultReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != SilentInstaller.ACTION_RESULT) return
        val ctx = context.applicationContext
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val version = intent.getStringExtra(SilentInstaller.EXTRA_VERSION)
        val appName = intent.getStringExtra(SilentInstaller.EXTRA_APP_NAME) ?: "Kavach"
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        when (status) {
            PackageInstaller.STATUS_SUCCESS -> {
                UpdatePrefs.setNeedsTap(ctx, null)
                UpdatePrefs.setNote(ctx, null)
            }
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                // Never open Android's confirmation from the background: remember it and wait for a tap.
                Log.e(TAG, "Android asked for a confirmation to install $version; falling back to one tap")
                abandon(ctx, intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1))
                UpdatePrefs.setNeedsTap(ctx, version)
                UpdatePrefs.setNote(ctx, "Android on this phone did not allow a silent install. One tap finishes it.")
                if (version != null) UpdateNotifier.maybeNotify(ctx, appName, version)
            }
            else -> {
                Log.e(TAG, "Silent install of $version failed: status $status, $message")
                UpdatePrefs.setNeedsTap(ctx, version)
                UpdatePrefs.setNote(ctx, "Automatic install failed (${message ?: "status $status"}). Tap Update to try by hand.")
            }
        }
    }

    private fun abandon(ctx: Context, sessionId: Int) {
        if (sessionId < 0) return
        try {
            ctx.packageManager.packageInstaller.abandonSession(sessionId)
        } catch (e: Exception) {
            Log.e(TAG, "Pending install session could not be abandoned", e)
        }
    }

    private companion object {
        const val TAG = "KavachUpdate"
    }
}

/** The one update notification: shown once per version, and only where the app may notify. */
object UpdateNotifier {

    private const val TAG = "KavachUpdate"
    private const val CHANNEL = "kavach_updates"
    private const val NOTIFICATION_ID = 7310

    fun maybeNotify(ctx: Context, appName: String, version: String) {
        if (!UpdatePrefs.mayNotify(ctx) || UpdatePrefs.notifiedVersion(ctx) == version) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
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
                .setContentTitle("$appName $version is ready")
                .setContentText("Open $appName › Settings › Updates and tap Update.")
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build()
            NotificationManagerCompat.from(ctx).notify(NOTIFICATION_ID, n)
            UpdatePrefs.setNotifiedVersion(ctx, version)
        } catch (e: SecurityException) {
            Log.e(TAG, "Update notification not allowed", e)
        }
    }
}
