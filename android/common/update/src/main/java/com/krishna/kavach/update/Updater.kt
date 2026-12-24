package com.krishna.kavach.update

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * App updates from the Kavach repo's own GitHub Releases. With "Update
 * automatically" ticked: one check a day and a silent install of a newer full
 * release (see [AutoUpdate], [SilentInstaller]). Unticked: check and install
 * only when the user asks, through Android's own package installer.
 * [appKey] is the app's name in latest.json ("KavachKid" / "KavachFamily").
 */
object Updater {

    private const val TAG = "KavachUpdate"
    private const val WORK_NAME = "kavach-daily-update-check"
    const val KEY_APP = "app_key"
    const val KEY_NAME = "app_name"
    const val KEY_WAIT = "wait_while_on_screen"
    private const val WORK_NOW = "kavach-update-now"

    private val executor = Executors.newSingleThreadExecutor()

    /** One automatic install at a time: the daily job and "Check now" can run side by side. */
    private val silentLock = Any()

    /**
     * A file of its own for one download. Only left-overs that no attempt can
     * still be using are cleared away, never another attempt's file.
     */
    private fun newApkFile(app: Context, appKey: String, version: String): File {
        val dir = File(app.cacheDir, "updates").apply { mkdirs() }
        val now = System.currentTimeMillis()
        dir.listFiles()?.filter { AutoUpdate.isStaleApk(it.lastModified(), now) }?.forEach { it.delete() }
        return File(dir, AutoUpdate.apkFileName(appKey, version, UUID.randomUUID().toString()))
    }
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
        UpdatePrefs.saveCheck(ctx, newer, System.currentTimeMillis(), update?.version)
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

    private fun work(appKey: String, appName: String, waitWhileOnScreen: Boolean) =
        workDataOf(KEY_APP to appKey, KEY_NAME to appName, KEY_WAIT to waitWhileOnScreen)

    private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /**
     * Schedules the once-a-day job while "Update automatically" is ticked, and
     * cancels it when it is not. [waitWhileOnScreen]: never install while the
     * app is in front of the user (Kavach Family); the job then tries again
     * after 30 minutes, and at growing intervals, until the app is closed.
     */
    fun schedule(ctx: Context, appKey: String, appName: String, waitWhileOnScreen: Boolean = false) {
        val app = ctx.applicationContext
        UpdatePrefs.noteInstalled(app, currentVersion(app), System.currentTimeMillis())
        val wm = WorkManager.getInstance(app)
        if (!UpdatePrefs.isAuto(app)) {
            wm.cancelUniqueWork(WORK_NAME)
            wm.cancelUniqueWork(WORK_NOW)
            return
        }
        val req = PeriodicWorkRequestBuilder<UpdateWorker>(1, TimeUnit.DAYS)
            .setConstraints(online)
            .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.MINUTES)
            .setInputData(work(appKey, appName, waitWhileOnScreen))
            .build()
        // UPDATE keeps the running daily rhythm and only replaces the job's settings.
        wm.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, req)
    }

    /** "Check now" with the box ticked: the same job, once, right away. */
    fun runNow(ctx: Context, appKey: String, appName: String, waitWhileOnScreen: Boolean) {
        val req = OneTimeWorkRequestBuilder<UpdateWorker>()
            .setConstraints(online)
            .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.MINUTES)
            .setInputData(work(appKey, appName, waitWhileOnScreen))
            .build()
        WorkManager.getInstance(ctx.applicationContext).enqueueUniqueWork(WORK_NOW, ExistingWorkPolicy.REPLACE, req)
    }

    /** What "Update automatically" does with [update] on this phone, right now. */
    fun nextStep(ctx: Context, update: AppUpdate?, waitWhileOnScreen: Boolean): AutoUpdate.Step = AutoUpdate.decide(
        auto = UpdatePrefs.isAuto(ctx),
        found = update?.version,
        current = currentVersion(ctx),
        sdk = Build.VERSION.SDK_INT,
        targetSdk = ctx.applicationInfo.targetSdkVersion,
        mayInstallPackages = SilentInstaller.mayInstallPackages(ctx),
        onScreen = SilentInstaller.onScreen(),
        waitWhileOnScreen = waitWhileOnScreen
    )

    /**
     * Blocking: downloads [update] (SHA-256 checked) and installs it with no
     * screen. Throws on any failure, so the daily job tries again later.
     * The download can take minutes, so two things are looked at again after it:
     *  - [stillWanted] (the box is still ticked and the job was not stopped): if
     *    not, nothing is installed and true is returned - there is nothing left to do;
     *  - with [waitWhileOnScreen], whether the user opened the app meanwhile: then
     *    nothing is installed and false is returned, so the job tries again later.
     */
    fun installSilentlyBlocking(
        ctx: Context, appKey: String, appName: String, update: AppUpdate, waitWhileOnScreen: Boolean = false,
        stillWanted: () -> Boolean = { true }
    ): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) throw IllegalStateException("silent install needs Android 12")
        val app = ctx.applicationContext
        synchronized(silentLock) {
            if (!UpdatePrefs.isAuto(app) || !stillWanted()) return true   // unticked while waiting for another attempt
            val file = newApkFile(app, appKey, update.version)
            try {
                UpdateClient.download(update, file, userAgent(app, appKey))
                if (!UpdatePrefs.isAuto(app) || !stillWanted()) {
                    Log.i(TAG, "\"Update automatically\" was unticked during the download; nothing is installed")
                    return true
                }
                if (waitWhileOnScreen && SilentInstaller.onScreen()) {
                    Log.i(TAG, "$appName was opened during the download; the install waits until it is closed")
                    return false
                }
                SilentInstaller.install(app, file, update.version, appName)   // copies the file into Android's installer
                return true
            } finally {
                file.delete()   // this attempt's own file only
            }
        }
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
            // Android's installer reads this file after the user confirms, so it is left in place;
            // a later attempt clears it away once it is old.
            val file = newApkFile(app, appKey, update.version)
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
                file.delete()
                main.post { status("Download failed: ${e.message ?: e.javaClass.simpleName}") }
            }
        }
    }

    /** Every published version, newest first; [done] runs on the main thread. */
    fun listVersionsAsync(ctx: Context, appKey: String, done: (List<ReleaseInfo>, String?) -> Unit) {
        val app = ctx.applicationContext
        executor.execute {
            try {
                val list = UpdateManifest.parseReleases(
                    UpdateClient.fetchText(UpdateManifest.RELEASES_API, userAgent(app, appKey), UpdateManifest.MAX_LIST_BYTES)
                )
                main.post { done(list, if (list.isEmpty()) "No versions published yet." else null) }
            } catch (e: Exception) {
                Log.e(TAG, "Listing versions failed", e)
                main.post { done(emptyList(), "Could not list versions: ${e.message ?: e.javaClass.simpleName}") }
            }
        }
    }

    /** This app's download for one chosen version (its release's own latest.json). */
    fun fetchVersionAsync(ctx: Context, appKey: String, tag: String, done: (AppUpdate?, String?) -> Unit) {
        val app = ctx.applicationContext
        executor.execute {
            try {
                val u = UpdateManifest.parse(UpdateClient.fetchText(UpdateManifest.tagFeedUrl(tag), userAgent(app, appKey)), appKey)
                main.post { done(u, if (u == null) "That version has no download for this app." else null) }
            } catch (e: Exception) {
                Log.e(TAG, "Reading version $tag failed", e)
                main.post { done(null, "Could not read that version: ${e.message ?: e.javaClass.simpleName}") }
            }
        }
    }

    /**
     * Downgrade, step 1: Android never installs an older version over a newer
     * one, so the checked APK is saved to Downloads (it must outlive this app);
     * [onSaved] then explains the uninstall + install steps. Android 10+ only.
     */
    fun saveForDowngrade(activity: Activity, appKey: String, appName: String, update: AppUpdate,
                         status: (String) -> Unit, onSaved: (String) -> Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            status("Downgrading needs Android 10 or later on this phone.")
            return
        }
        status("Downloading $appName ${update.version}…")
        val app = activity.applicationContext
        executor.execute {
            val name = "${appKey}_${update.version}.apk"
            val tmp = newApkFile(app, appKey, update.version)
            try {
                UpdateClient.download(update, tmp, userAgent(app, appKey))   // SHA-256 checked
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(MediaStore.MediaColumns.MIME_TYPE, "application/vnd.android.package-archive")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val resolver = app.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw java.io.IOException("Downloads folder not available")
                try {
                    resolver.openOutputStream(uri)?.use { out -> tmp.inputStream().use { it.copyTo(out) } }
                        ?: throw java.io.IOException("could not write to Downloads")
                    resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
                } catch (e: Exception) {
                    runCatching { resolver.delete(uri, null, null) }
                    throw e
                }
                tmp.delete()
                main.post { onSaved(name) }
            } catch (e: Exception) {
                Log.e(TAG, "Saving the older version failed", e)
                tmp.delete()
                main.post { status("Download failed: ${e.message ?: e.javaClass.simpleName}") }
            }
        }
    }

    /** Downgrade, step 2: Android's own "Uninstall this app?" prompt. */
    fun requestUninstall(activity: Activity, status: (String) -> Unit) {
        try {
            activity.startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:" + activity.packageName)))
        } catch (e: ActivityNotFoundException) {
            Log.e(TAG, "Uninstall prompt not available", e)
            status("Open Android Settings › Apps to uninstall, then install the file from Downloads.")
        }
    }
}
