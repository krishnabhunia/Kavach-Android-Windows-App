package com.krishna.kavach.update

import android.content.Context
import android.util.Log
import androidx.work.Worker
import androidx.work.WorkerParameters

/**
 * The once-a-day job of "Update automatically": checks the release feed and,
 * when a newer full release exists, installs it with no screen. Where Android
 * will not do that (before Android 12, or "Install unknown apps" not allowed)
 * it leaves the update waiting for one tap and says so once.
 */
class UpdateWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {

    override fun doWork(): Result {
        val ctx = applicationContext
        val appKey = inputData.getString(Updater.KEY_APP) ?: return Result.failure()
        val appName = inputData.getString(Updater.KEY_NAME) ?: appKey
        val wait = inputData.getBoolean(Updater.KEY_WAIT, false)
        UpdatePrefs.noteInstalled(ctx, Updater.currentVersion(ctx), System.currentTimeMillis())
        if (!UpdatePrefs.isAuto(ctx)) return Result.success()   // unticked meanwhile: nothing by itself
        return try {
            val update = Updater.checkBlocking(ctx, appKey)
            val step = Updater.nextStep(ctx, update, wait)
            when {
                update == null || step == AutoUpdate.Step.NOTHING -> Result.success()
                step == AutoUpdate.Step.WAIT -> Result.retry()
                step == AutoUpdate.Step.NEEDS_TAP -> {
                    UpdatePrefs.setNeedsTap(ctx, update.version)
                    UpdateNotifier.maybeNotify(ctx, appName, update.version)
                    Result.success()
                }
                else ->
                    if (Updater.installSilentlyBlocking(ctx, appKey, appName, update, wait) { !isStopped }) Result.success()
                    else Result.retry()   // opened during the download: not under the user's hands
            }
        } catch (e: Exception) {
            Log.e(TAG, "Automatic update failed; it is tried again later", e)
            Result.retry()
        }
    }

    private companion object {
        const val TAG = "KavachUpdate"
    }
}
