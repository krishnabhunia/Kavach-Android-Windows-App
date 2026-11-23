package com.krishna.kavach.kid.data

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore

/**
 * Thin wrapper over Firebase Auth + Firestore for the Kavach Kid sender.
 *
 * The device's own anonymous auth uid is used both as the device record id
 * (childId) and as deviceUid. ownerUid is filled in by [pairWithCode].
 */
class FirebaseRepo {

    private val auth get() = FirebaseAuth.getInstance()
    private val db get() = FirebaseFirestore.getInstance()

    fun uid(): String? = auth.currentUser?.uid

    fun ensureSignedIn(onReady: (String) -> Unit) {
        val current = auth.currentUser
        if (current != null) {
            onReady(current.uid)
            return
        }
        auth.signInAnonymously().addOnSuccessListener { result ->
            result.user?.uid?.let(onReady)
        }
    }

    private fun deviceRef(uid: String) = db.collection("devices").document(uid)

    fun ensureDeviceDoc(uid: String) {
        val data = mapOf(
            "deviceUid" to uid,
            "name" to android.os.Build.MODEL,
            "lastSeen" to FieldValue.serverTimestamp()
        )
        deviceRef(uid).set(data, com.google.firebase.firestore.SetOptions.merge())
    }

    fun updateFcmToken(uid: String, token: String) {
        deviceRef(uid).set(
            mapOf("fcmToken" to token, "lastSeen" to FieldValue.serverTimestamp()),
            com.google.firebase.firestore.SetOptions.merge()
        )
    }

    fun writeLocation(
        uid: String,
        lat: Double,
        lng: Double,
        accuracy: Float,
        onComplete: (Boolean) -> Unit = {}
    ) {
        val point = mapOf(
            "lat" to lat,
            "lng" to lng,
            "accuracy" to accuracy,
            "ts" to FieldValue.serverTimestamp()
        )
        deviceRef(uid).collection("locations").add(point)
            .addOnSuccessListener { onComplete(true) }
            .addOnFailureListener { onComplete(false) }
    }

    fun markCommandDone(uid: String, commandId: String) {
        deviceRef(uid).collection("commands").document(commandId)
            .set(mapOf("status" to "done"), com.google.firebase.firestore.SetOptions.merge())
    }

    /**
     * Reads pairingCodes/{code} written by the parent, then binds ownerUid on
     * this device record. Calls back on the main-thread via the listener's thread.
     */
    fun pairWithCode(uid: String, code: String, onResult: (Boolean) -> Unit) {
        if (code.isBlank()) {
            onResult(false)
            return
        }
        db.collection("pairingCodes").document(code).get()
            .addOnSuccessListener { snap ->
                val ownerUid = snap.getString("ownerUid")
                if (ownerUid == null) {
                    onResult(false)
                } else {
                    deviceRef(uid).set(
                        mapOf("ownerUid" to ownerUid),
                        com.google.firebase.firestore.SetOptions.merge()
                    ).addOnSuccessListener { onResult(true) }
                        .addOnFailureListener { onResult(false) }
                }
            }
            .addOnFailureListener { onResult(false) }
    }

    fun isPaired(uid: String, onResult: (Boolean) -> Unit) {
        deviceRef(uid).get().addOnSuccessListener { snap ->
            onResult(snap.getString("ownerUid") != null)
        }.addOnFailureListener { onResult(false) }
    }
}
