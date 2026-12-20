package com.krishna.kavach.kid.messaging

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.krishna.kavach.kid.data.FirebaseRepo
import com.krishna.kavach.kid.location.LocateResponder

/**
 * Keeps the FCM token fresh. If a "locate" push ever arrives (e.g. from a
 * future server), it answers all pending Locate requests the same way the
 * real-time service and the 15-minute job do.
 */
class KavachMessagingService : FirebaseMessagingService() {

    private val repo = FirebaseRepo()

    override fun onNewToken(token: String) {
        FirebaseAuth.getInstance().currentUser?.uid?.let { uid ->
            repo.updateFcmToken(uid, token)
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        if (message.data["type"] != "locate") return
        LocateResponder.checkOnce(applicationContext)
    }
}
