package com.krishna.kavach.family.data

import android.app.Activity
import android.util.Log
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query

/** A paired child device owned by the signed-in parent. */
data class ChildDevice(val childId: String, val name: String)

/**
 * Firebase Auth + Firestore for the Kavach Family parent app (SMS slice).
 *
 * The parent signs in with email + password. Its auth uid is the ownerUid that
 * pairing writes onto the child's devices/{childId} record; the Firestore rules
 * only let that ownerUid read the device and its sms subcollection.
 */
class FamilyRepo {

    private val auth get() = FirebaseAuth.getInstance()
    private val db get() = FirebaseFirestore.getInstance()

    fun uid(): String? = auth.currentUser?.uid
    fun email(): String? = auth.currentUser?.email

    // Auth callbacks are scoped to the activity, so a result that lands after a
    // rotation never reaches the destroyed instance; the new instance learns the
    // outcome from its AuthStateListener instead.
    fun signIn(activity: Activity, email: String, password: String, onOk: () -> Unit, onError: (String) -> Unit) {
        auth.signInWithEmailAndPassword(email, password)
            .addOnSuccessListener(activity) { onOk() }
            .addOnFailureListener(activity) { e -> onError(describe("Sign-in", e)) }
    }

    fun createAccount(activity: Activity, email: String, password: String, onOk: () -> Unit, onError: (String) -> Unit) {
        auth.createUserWithEmailAndPassword(email, password)
            .addOnSuccessListener(activity) { onOk() }
            .addOnFailureListener(activity) { e -> onError(describe("Create account", e)) }
    }

    fun signOut() = auth.signOut()

    fun addAuthListener(listener: FirebaseAuth.AuthStateListener) = auth.addAuthStateListener(listener)
    fun removeAuthListener(listener: FirebaseAuth.AuthStateListener) = auth.removeAuthStateListener(listener)

    /**
     * Writes pairingCodes/{code} = { ownerUid, createdAt }. The caller picks the
     * code (and remembers it before the write, so it survives a rotation). A code
     * that already belongs to someone else is rejected by the rules (it would be
     * an update): onError gets taken = true so the caller can retry with another.
     */
    fun writePairingCode(
        activity: Activity,
        code: String,
        onOk: () -> Unit,
        onError: (taken: Boolean, message: String) -> Unit
    ) {
        val owner = uid() ?: return onError(false, "Sign in first.")
        db.collection("pairingCodes").document(code)
            .set(mapOf("ownerUid" to owner, "createdAt" to FieldValue.serverTimestamp()))
            .addOnSuccessListener(activity) { onOk() }
            .addOnFailureListener(activity) { e ->
                val taken = (e as? FirebaseFirestoreException)?.code ==
                    FirebaseFirestoreException.Code.PERMISSION_DENIED
                onError(taken, describe("Pairing code", e))
            }
    }

    /** Removes a used / replaced pairing code so it cannot bind another device. */
    fun deletePairingCode(code: String) {
        db.collection("pairingCodes").document(code).delete()
            .addOnFailureListener { e -> Log.w(TAG, "Pairing code delete failed", e) }
    }

    /** Live list of children paired to this parent. */
    fun listenDevices(onDevices: (List<ChildDevice>) -> Unit, onError: (String) -> Unit): ListenerRegistration? {
        val owner = uid() ?: return null
        return db.collection("devices")
            .whereEqualTo("ownerUid", owner)
            .addSnapshotListener { snap, e ->
                if (e != null) {
                    onError(describe("Loading devices", e))
                    return@addSnapshotListener
                }
                val list = snap?.documents.orEmpty().map { d ->
                    ChildDevice(d.id, d.getString("name") ?: d.id.take(8))
                }.sortedBy { it.name }
                onDevices(list)
            }
    }

    /** Live SMS feed for one child, newest first. */
    fun listenSms(childId: String, onSms: (List<SmsItem>) -> Unit, onError: (String) -> Unit): ListenerRegistration =
        db.collection("devices").document(childId).collection("sms")
            .orderBy("ts", Query.Direction.DESCENDING)
            .limit(SMS_LIMIT)
            .addSnapshotListener { snap, e ->
                if (e != null) {
                    onError(describe("Loading SMS", e))
                    return@addSnapshotListener
                }
                val items = snap?.documents.orEmpty().map { d ->
                    SmsItem(
                        id = d.id,
                        address = d.getString("address").orEmpty(),
                        body = d.getString("body").orEmpty(),
                        type = d.getString("type").orEmpty(),
                        ts = d.getTimestamp("ts")?.toDate()?.time
                    )
                }
                onSms(items)
            }

    private fun describe(what: String, e: Exception): String {
        Log.e(TAG, "$what failed", e)
        val reason = when {
            e is FirebaseNetworkException -> "no internet connection"
            e is FirebaseAuthException -> e.message ?: e.errorCode
            e is FirebaseFirestoreException &&
                e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED ->
                "permission denied by Firestore rules"
            else -> e.message ?: e.javaClass.simpleName
        }
        return "$what failed: $reason"
    }

    companion object {
        private const val TAG = "KavachFamily"
        const val MAX_CODE_ATTEMPTS = 3
        const val SMS_LIMIT = 500L
    }
}
