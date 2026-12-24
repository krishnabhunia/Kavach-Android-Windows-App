package com.krishna.kavach.kid.data

import android.util.Log
import com.google.android.gms.tasks.Task
import com.google.firebase.Timestamp
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.SetOptions
import com.krishna.kavach.kid.BuildConfig
import com.krishna.kavach.update.AutoUpdate
import java.util.Date

/**
 * Thin wrapper over Firebase Auth + Firestore for the Kavach Kid sender.
 *
 * The device's own anonymous auth uid is used both as the device record id
 * (childId) and as deviceUid. ownerUid is filled in by [pairWithCode].
 * Every failure is logged and, where the user should know, reported via onError.
 */
class FirebaseRepo {

    private val auth get() = FirebaseAuth.getInstance()
    private val db get() = FirebaseFirestore.getInstance()

    fun uid(): String? = auth.currentUser?.uid

    fun ensureSignedIn(onReady: (String) -> Unit, onError: (String) -> Unit = {}) {
        val current = auth.currentUser
        if (current != null) {
            onReady(current.uid)
            return
        }
        auth.signInAnonymously()
            .addOnSuccessListener { result ->
                val uid = result.user?.uid
                if (uid != null) {
                    onReady(uid)
                } else {
                    Log.e(TAG, "Anonymous sign-in returned no user")
                    onError(FailureText.message(FailureKind.OTHER, "sign-in returned no user"))
                }
            }
            .addOnFailureListener { e -> report("Anonymous sign-in", e, onError) }
    }

    private fun deviceRef(uid: String) = db.collection("devices").document(uid)

    /**
     * hwId is Android's per-app device id (Settings.Secure.ANDROID_ID). It stays
     * the same across reinstalls signed with the same key, so the parent apps can
     * recognise "the same phone paired again" and merge the old entry into the new one.
     */
    fun ensureDeviceDoc(uid: String, hwId: String?, onError: (String) -> Unit = {}) {
        val data = mutableMapOf<String, Any>(
            "deviceUid" to uid,
            "name" to android.os.Build.MODEL,
            // The parent cannot open this phone to look, so the app says exactly which build it is.
            *versionFields().toList().toTypedArray(),
            "lastSeen" to FieldValue.serverTimestamp()
        )
        if (!hwId.isNullOrBlank()) data["hwId"] = hwId
        deviceRef(uid).set(data, SetOptions.merge())
            .addOnFailureListener { e -> report("Device registration", e, onError) }
    }

    /**
     * The exact build this phone runs. appVersion (x.y.z) is what the parent apps
     * compare; appBuild also names a beta ("1.24.0-beta.412"), which carries the
     * same x.y.z as the release it leads to.
     */
    private fun versionFields(updatedAt: Long? = null): Map<String, Any> {
        val fields = mutableMapOf<String, Any>(
            "appVersion" to BuildConfig.VERSION_NAME,
            "appVersionCode" to BuildConfig.VERSION_CODE,
            "appBuild" to BuildConfig.BUILD_LABEL,
            "appChannel" to (if (AutoUpdate.channel(BuildConfig.BUILD_LABEL) == "Beta") "beta" else "release"),
            "appBuiltOn" to BuildConfig.RELEASE_DATE
        )
        // When this phone changed to this version; repeated with every heartbeat so it cannot be lost.
        if (updatedAt != null && updatedAt > 0) fields["appUpdatedAt"] = Timestamp(Date(updatedAt))
        return fields
    }

    /** Right after an update: the new build at once, with when this phone changed to it. */
    fun reportVersion(uid: String, updatedAt: Long?, onDone: (Boolean) -> Unit = {}) {
        val data = versionFields(updatedAt).toMutableMap()
        data["lastSeen"] = FieldValue.serverTimestamp()
        deviceRef(uid).set(data, SetOptions.merge())
            .addOnSuccessListener { onDone(true) }
            .addOnFailureListener { e -> Log.e(TAG, "Version report after the update failed", e); onDone(false) }
    }

    fun updateFcmToken(uid: String, token: String) {
        deviceRef(uid).set(
            mapOf("fcmToken" to token, "lastSeen" to FieldValue.serverTimestamp()),
            SetOptions.merge()
        ).addOnFailureListener { e -> Log.e(TAG, "FCM token update failed", e) }
    }

    /**
     * Append one SMS record. type is "in" (received) or "out" (sent).
     * onDone fires once the write resolves, so a BroadcastReceiver can keep its
     * process alive (goAsync) until the record is persisted.
     */
    fun writeSms(uid: String, address: String?, body: String?, type: String, onDone: (Boolean) -> Unit = {}) {
        deviceRef(uid).collection("sms").add(
            mapOf(
                "address" to (address ?: ""),
                "body" to (body ?: ""),
                "type" to type,
                "ts" to FieldValue.serverTimestamp()
            )
        ).addOnSuccessListener { onDone(true) }
            .addOnFailureListener { e -> Log.e(TAG, "SMS write failed", e); onDone(false) }
    }

    /**
     * One SENT SMS, stored as sms/out-<provider id> so a re-sync overwrites
     * instead of duplicating. ts is the phone's send time, not upload time.
     */
    fun writeSentSms(uid: String, providerId: Long, address: String?, body: String?, sentAtMillis: Long): Task<Void> =
        deviceRef(uid).collection("sms").document("out-$providerId").set(
            mapOf(
                "address" to (address ?: ""),
                "body" to (body ?: ""),
                "type" to "out",
                "ts" to Timestamp(Date(sentAtMillis)),
                "smsId" to providerId
            )
        )

    /** Append one call-log record. type is "in" / "out" / "missed" / "other". */
    fun writeCall(
        uid: String,
        number: String?,
        type: String,
        durationSeconds: Long,
        onDone: (Boolean) -> Unit = {}
    ) {
        deviceRef(uid).collection("calls").add(
            mapOf(
                "number" to (number ?: ""),
                "type" to type,
                "duration" to durationSeconds,
                "ts" to FieldValue.serverTimestamp()
            )
        ).addOnSuccessListener { onDone(true) }
            .addOnFailureListener { e -> Log.e(TAG, "Call write failed", e); onDone(false) }
    }

    /** Update the battery snapshot stored on the device record (level 0-100, charging). */
    fun updateBattery(uid: String, level: Int, charging: Boolean, updatedAt: Long? = null, onDone: (Boolean) -> Unit = {}) {
        deviceRef(uid).set(
            mapOf(
                "battery" to mapOf(
                    "level" to level,
                    "charging" to charging,
                    "ts" to FieldValue.serverTimestamp()
                ),
                // Every battery report doubles as a heartbeat for the parents' "silent for 24 h" alert,
                // and repeats the app version so an in-place update shows up without a re-pair.
                "lastSeen" to FieldValue.serverTimestamp()
            ) + versionFields(updatedAt),
            SetOptions.merge()
        ).addOnSuccessListener { onDone(true) }
            .addOnFailureListener { e -> Log.e(TAG, "Battery update failed", e); onDone(false) }
    }

    /**
     * Reads pairingCodes/{code} written by the parent, then binds ownerUid on
     * this device record.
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
                    Log.e(TAG, "Pairing code not found or has no ownerUid")
                    onResult(false)
                } else {
                    deviceRef(uid).set(
                        mapOf("ownerUid" to ownerUid, "pairedAt" to FieldValue.serverTimestamp()),
                        SetOptions.merge()
                    )
                        .addOnSuccessListener { onResult(true) }
                        .addOnFailureListener { e ->
                            Log.e(TAG, "Pairing bind failed", e)
                            onResult(false)
                        }
                }
            }
            .addOnFailureListener { e ->
                Log.e(TAG, "Pairing code lookup failed", e)
                onResult(false)
            }
    }

    fun isPaired(uid: String, onResult: (Boolean) -> Unit, onError: (String) -> Unit = {}) {
        deviceRef(uid).get()
            .addOnSuccessListener { snap -> onResult(snap.getString("ownerUid") != null) }
            .addOnFailureListener { e -> report("Paired-status read", e, onError) }
    }

    private fun report(where: String, e: Exception, onError: (String) -> Unit) {
        Log.e(TAG, "$where failed", e)
        onError(FailureText.message(classify(e), e.message))
    }

    private fun classify(e: Exception): FailureKind = when {
        e is FirebaseAuthException && e.errorCode in DISABLED_PROVIDER_CODES ->
            FailureKind.AUTH_PROVIDER_DISABLED
        e is FirebaseNetworkException -> FailureKind.NETWORK
        e is FirebaseFirestoreException &&
            e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED -> FailureKind.PERMISSION_DENIED
        e is FirebaseFirestoreException &&
            e.code == FirebaseFirestoreException.Code.NOT_FOUND -> FailureKind.DATABASE_MISSING
        else -> FailureKind.OTHER
    }

    private companion object {
        const val TAG = "KavachRepo"

        /** Codes Firebase returns when the anonymous provider is turned off. */
        val DISABLED_PROVIDER_CODES = setOf(
            "ERROR_OPERATION_NOT_ALLOWED",
            "ERROR_ADMIN_RESTRICTED_OPERATION"
        )
    }
}
