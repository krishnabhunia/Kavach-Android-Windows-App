package com.krishna.kavach.update

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * App updates from the public kavach-releases repo: check now, a daily
 * background check, and install through Android's own package installer.
 * [appKey] is the app's name in latest.json ("KavachKid" / "KavachFamily").
 */
object Updater {

    private const val TAG = "KavachUpdate"
    private const val WORK_NAME = "kavach-daily-update-check"
    const val KEY_APP = "app_key"
    const val KEY_NAME = "app_name"

    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    fun currentVersion(ctx: Context): String = try {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "0.0"
    } catch (e: Exception) {
        Log.e(TAG, "versionName unavailable", e)
        "0.0"
    }

    private fun userAgent(ctx: Context, appKey: String) = "$appKey/${currentVersion(ctx)} (Android ${Build.VERSION.RELEASE})"

    /** The update found by the last check, if it is newer than this install. */
    fun pending(ctx: Context): AppUpdate? =
        UpdatePrefs.found(ctx)?.takeIf { Versions.isNewer(it.version, currentVersion(ctx)) }

    /** Blocking check: reads the feed, remembers the result, returns a newer update or null. */
    fun checkBlocking(ctx: Context, appKey: String): AppUpdate? {
        val update = UpdateManifest.parse(UpdateClient.fetchManifest(userAgent(ctx, appKey)), appKey)
        val newer = update?.takeIf { Versions.isNewer(it.version, currentVersion(ctx)) }
        UpdatePrefs.saveCheck(ctx, newer, System.currentTimeMillis())
        return newer
    }

    /** Checks in the background; [done] gets (update or null, error message or null) on the main thread. */
    fun checkAsync(ctx: Context, appKey: String, done: (AppUpdate?, String?) -> Unit) {
        val app = ctx.applicationContext
        executor.execute {
            try {
                val u = checkBlocking(app, appKey)
                main.post { done(u, null) }
            } catch (e: Exception) {
                Log.e(TAG, "Update check failed", e)
                main.post { done(null, "Update check failed: ${e.message ?: e.javaClass.simpleName}") }
            }
        }
    }

    /** Schedules (or cancels) the once-a-day check to match the user's setting. */
    fun schedule(ctx: Context, appKey: String, appName: String) {
        val wm = WorkManager.getInstance(ctx.applicationContext)
        if (!UpdatePrefs.isDaily(ctx)) {
            wm.cancelUniqueWork(WORK_NAME)
            return
        }
        val req = PeriodicWorkRequestBuilder<UpdateWorker>(1, TimeUnit.DAYS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInputData(workDataOf(KEY_APP to appKey, KEY_NAME to appName))
            .build()
        wm.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, req)
    }

    /**
     * Downloads [update] and hands it to Android's installer. Android asks the
     * user to confirm, and refuses an APK not signed with this app's key.
     * [status] receives progress / problems on the main thread.
     */
    fun install(activity: Activity, appKey: String, appName: String, update: AppUpdate, status: (String) -> Unit) {
        val pm = activity.packageManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !pm.canRequestPackageInstalls()) {
            status("Allow \"Install unknown apps\" for $appName, then tap Update again.")
            try {
                activity.startActivity(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + activity.packageName))
                )
            } catch (e: ActivityNotFoundException) {
                Log.e(TAG, "Unknown-sources settings not available", e)
            }
            return
        }
        status("Downloading $appName ${update.version}…")
        val app = activity.applicationContext
        executor.execute {
            val dir = File(app.cacheDir, "updates")
            dir.listFiles()?.forEach { it.delete() }   // keep only the APK being installed
            val file = File(dir, "${appKey}_${update.version}.apk")
            try {
                UpdateClient.download(update, file, userAgent(app, appKey))
                main.post {
                    try {
                        val uri = FileProvider.getUriForFile(app, app.packageName + ".updates", file)
                        app.startActivity(
                            Intent(Intent.ACTION_VIEW)
                                .setDataAndType(uri, "application/vnd.android.package-archive")
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                        status("Confirm the update in Android's installer.")
                    } catch (e: Exception) {
                        Log.e(TAG, "Installer could not be opened", e)
                        status("Could not open Android's installer: ${e.message ?: e.javaClass.simpleName}")
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Update download failed", e)
                main.post { status("Download failed: ${e.message ?: e.javaClass.simpleName}") }
            }
        }
    }
}
