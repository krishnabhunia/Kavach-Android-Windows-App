package com.krishna.kavach.kid.capture

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.krishna.kavach.kid.data.FirebaseRepo

/** Catches an incoming SMS and uploads sender + body to Firestore. */
class SmsReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return

        val repo = FirebaseRepo()
        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        // A multipart SMS arrives as several parts; join the bodies, keep one record.
        val address = messages.firstOrNull()?.displayOriginatingAddress
        val body = messages.joinToString("") { it.displayMessageBody ?: "" }
        if (body.isNotEmpty()) {
            repo.writeSms(uid, address, body, "in")
            Log.i(TAG, "SMS captured")
        }
    }

    private companion object {
        const val TAG = "KavachSms"
    }
}
