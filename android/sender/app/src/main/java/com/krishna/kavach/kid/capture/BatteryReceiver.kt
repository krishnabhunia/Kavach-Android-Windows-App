package com.krishna.kavach.kid.capture

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.krishna.kavach.kid.data.FirebaseRepo

/**
 * Fires on plug/unplug (and boot). Reads the current battery snapshot and
 * updates the device record so the parent sees charging state change live.
 */
class BatteryReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        val snapshot = BatteryReader.read(context) ?: return
        if (snapshot.level < 0) return
        FirebaseRepo().updateBattery(uid, snapshot.level, snapshot.charging)
        Log.i(TAG, "Battery ${snapshot.level}% charging=${snapshot.charging}")
    }

    private companion object {
        const val TAG = "KavachBattery"
    }
}
