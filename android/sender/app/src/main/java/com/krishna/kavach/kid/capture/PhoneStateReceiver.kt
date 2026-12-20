package com.krishna.kavach.kid.capture

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.TelephonyManager
import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.krishna.kavach.kid.data.FirebaseRepo
import com.krishna.kavach.kid.data.PairState

/**
 * Fires on phone-state changes. When a call ends (state returns to IDLE), it
 * waits briefly for the call-log row to be written (it can lag the IDLE
 * broadcast), reads the newest entry, and uploads it — de-duplicated by row id
 * so repeated IDLE broadcasts don't write the same call twice.
 */
class PhoneStateReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val state = intent.getStringExtra(TelephonyManager.EXTRA_STATE)
        if (state != TelephonyManager.EXTRA_STATE_IDLE) return
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        if (!PairState.isPaired(context)) return   // removed by the parent / not paired
        if (!CallLogReader.hasPermission(context)) return

        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val lastId = prefs.getLong(KEY_LAST_ID, -1L)
        val pending = goAsync()

        // Poll on a background thread: the row may not exist the instant IDLE fires.
        Thread {
            try {
                var entry: CallLogReader.Entry? = null
                var attempt = 0
                while (attempt < MAX_ATTEMPTS) {
                    val latest = CallLogReader.latest(context)
                    if (latest != null && latest.id != lastId) {
                        entry = latest
                        break
                    }
                    Thread.sleep(POLL_MS)
                    attempt++
                }
                if (entry == null) {
                    pending.finish()
                    return@Thread
                }
                prefs.edit().putLong(KEY_LAST_ID, entry.id).apply()
                FirebaseRepo().writeCall(uid, entry.number, entry.type, entry.durationSeconds) { ok ->
                    Log.i(TAG, "Call captured ${entry.type} ok=$ok")
                    pending.finish()
                }
            } catch (e: InterruptedException) {
                pending.finish()
            }
        }.start()
    }

    private companion object {
        const val TAG = "KavachCall"
        const val PREFS = "kavach_calls"
        const val KEY_LAST_ID = "last_call_id"
        const val MAX_ATTEMPTS = 6
        const val POLL_MS = 500L
    }
}
