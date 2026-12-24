package com.krishna.kavach.kid.capture

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.util.Log
import androidx.core.content.ContextCompat
import com.google.firebase.auth.FirebaseAuth
import com.krishna.kavach.kid.data.FirebaseRepo
import com.krishna.kavach.update.UpdatePrefs

/**
 * Reads the current battery snapshot and updates the device record so the
 * parent sees charging state change.
 *
 * ACTION_POWER_CONNECTED / ACTION_POWER_DISCONNECTED are implicit broadcasts
 * that Android 8+ does NOT deliver to a manifest-registered receiver, so they
 * are registered dynamically via [register] while the app is alive. Only
 * BOOT_COMPLETED stays in the manifest. (Background plug/unplug while the app
 * is not running is Phase 6 foreground-service work.)
 */
class BatteryReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        val snapshot = BatteryReader.read(context) ?: return
        if (snapshot.level < 0) return

        val pending = goAsync()
        FirebaseRepo().updateBattery(uid, snapshot.level, snapshot.charging, UpdatePrefs.lastUpdate(context)?.third) { ok ->
            Log.i(TAG, "Battery ${snapshot.level}% charging=${snapshot.charging} ok=$ok")
            pending.finish()
        }
    }

    companion object {
        private const val TAG = "KavachBattery"

        /** Register for plug/unplug while a component is alive; returns the instance to unregister. */
        fun register(context: Context): BatteryReceiver {
            val receiver = BatteryReceiver()
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_POWER_CONNECTED)
                addAction(Intent.ACTION_POWER_DISCONNECTED)
            }
            ContextCompat.registerReceiver(
                context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED
            )
            return receiver
        }
    }
}
