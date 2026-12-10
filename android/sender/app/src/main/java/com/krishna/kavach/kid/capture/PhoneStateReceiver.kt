package com.krishna.kavach.kid.capture

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.TelephonyManager
import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.krishna.kavach.kid.data.FirebaseRepo

/**
 * Fires on phone-state changes. When a call ends (state returns to IDLE), it
 * reads the newest call-log entry and uploads it, de-duplicated by row id so
 * the repeated IDLE broadcasts don't write the same call twice.
 */
class PhoneStateReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val state = intent.getStringExtra(TelephonyManager.EXTRA_STATE)
        if (state != TelephonyManager.EXTRA_STATE_IDLE) return
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return

        // The call-log row can lag the IDLE broadcast slightly.
        val entry = CallLogReader.latest(context) ?: return

        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getLong(KEY_LAST_ID, -1L) == entry.id) return
        prefs.edit().putLong(KEY_LAST_ID, entry.id).apply()

        FirebaseRepo().writeCall(uid, entry.number, entry.type, entry.durationSeconds)
        Log.i(TAG, "Call captured: ${entry.type}")
    }

    private companion object {
        const val TAG = "KavachCall"
        const val PREFS = "kavach_calls"
        const val KEY_LAST_ID = "last_call_id"
    }
}
