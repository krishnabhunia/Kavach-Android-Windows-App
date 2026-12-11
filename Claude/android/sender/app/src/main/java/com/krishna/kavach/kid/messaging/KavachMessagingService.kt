package com.krishna.kavach.kid.messaging

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.krishna.kavach.kid.data.FirebaseRepo
import com.krishna.kavach.kid.location.LocationProvider

/**
 * Receives the high-priority "locate" push from the parent, takes one GPS fix,
 * writes it to Firestore, and marks the command done.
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
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        val commandId = message.data["cmdId"]

        LocationProvider(applicationContext).currentLocation { location ->
            // No fix available — leave the command pending rather than reporting
            // a false success; a later request can still fulfil it.
            if (location == null) return@currentLocation

            repo.writeLocation(uid, location.latitude, location.longitude, location.accuracy) { ok ->
                // Only mark the command done once the location is actually persisted.
                if (ok && commandId != null) {
                    repo.markCommandDone(uid, commandId)
                }
            }
        }
    }
}
