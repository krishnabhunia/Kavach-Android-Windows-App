package com.krishna.kavach.kid.sync

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.krishna.kavach.kid.MainActivity
import com.krishna.kavach.kid.R
import com.krishna.kavach.kid.data.FirebaseRepo
import com.krishna.kavach.update.UpdatePrefs
import com.krishna.kavach.update.Updater
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Restores the chosen sent-SMS mode after a reboot or an app update. After an
 * update (also a silent one) it tells the parent apps the new version at once,
 * instead of with the next battery report.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED -> SyncMode.apply(context)
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                SyncMode.apply(context)
                reportNewVersion(context.applicationContext)
            }
        }
    }

    /**
     * Keeps this receiver (and so the process) alive until the report is
     * written, or for [REPORT_WAIT_MS] at most: in the no-notification sync mode
     * nothing else holds the process after a silent update. Every later
     * heartbeat repeats the same fields, so a report that could not be sent now
     * is not lost.
     */
    private fun reportNewVersion(ctx: Context) {
        val pending = goAsync()
        val finished = AtomicBoolean(false)
        val finish = { if (finished.compareAndSet(false, true)) pending.finish() }
        try {
            UpdatePrefs.noteInstalled(ctx, Updater.currentVersion(ctx), System.currentTimeMillis())
            Updater.schedule(ctx, MainActivity.APP_KEY, ctx.getString(R.string.app_name))
            val uid = FirebaseAuth.getInstance().currentUser?.uid
            if (uid == null) {
                Log.e(TAG, "Not signed in yet: the new version is reported with the next battery report")
                finish()
                return
            }
            Handler(Looper.getMainLooper()).postDelayed({ finish() }, REPORT_WAIT_MS)
            FirebaseRepo().reportVersion(uid, UpdatePrefs.lastUpdate(ctx)?.third) { ok ->
                Log.i(TAG, "New version reported: $ok")
                finish()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Reporting the new version failed", e)
            finish()
        }
    }

    private companion object {
        const val TAG = "KavachBoot"
        /** Well inside the time Android gives a broadcast receiver. */
        const val REPORT_WAIT_MS = 8_000L
    }
}
