package com.krishna.kavach.kid.sync

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.krishna.kavach.kid.MainActivity
import com.krishna.kavach.kid.R
import com.krishna.kavach.kid.data.FirebaseRepo
import com.krishna.kavach.update.UpdatePrefs
import com.krishna.kavach.update.Updater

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

    private fun reportNewVersion(ctx: Context) {
        try {
            UpdatePrefs.noteInstalled(ctx, Updater.currentVersion(ctx), System.currentTimeMillis())
            Updater.schedule(ctx, MainActivity.APP_KEY, ctx.getString(R.string.app_name))
            val uid = FirebaseAuth.getInstance().currentUser?.uid
            if (uid == null) {
                Log.e(TAG, "Not signed in yet: the new version is reported with the next battery report")
                return
            }
            FirebaseRepo().reportVersion(uid, UpdatePrefs.lastUpdate(ctx)?.third)
        } catch (e: Exception) {
            Log.e(TAG, "Reporting the new version failed", e)
        }
    }

    private companion object {
        const val TAG = "KavachBoot"
    }
}
