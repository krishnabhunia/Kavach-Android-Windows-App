package com.krishna.kavach.kid.capture

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.krishna.kavach.kid.data.FirebaseRepo
import com.krishna.kavach.kid.data.PairState

/** Catches an incoming SMS and uploads sender + body to Firestore. */
class SmsReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        if (!PairState.isPaired(context)) return   // removed by the parent / not paired

        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        // A multipart SMS arrives as several parts; join the bodies, keep one record.
        val address = messages.firstOrNull()?.displayOriginatingAddress
        val body = messages.joinToString("") { it.displayMessageBody ?: "" }
        if (body.isEmpty()) return

        // Keep the process alive until Firestore persists the record.
        val pending = goAsync()
        FirebaseRepo().writeSms(uid, address, body, "in") { ok ->
            Log.i(TAG, "SMS captured ok=$ok")
            pending.finish()
        }
    }

    private companion object {
        const val TAG = "KavachSms"
    }
}
