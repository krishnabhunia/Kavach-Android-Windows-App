package com.krishna.kavach.kid.data

import android.annotation.SuppressLint
import android.content.Context
import android.provider.Settings
import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.ListenerRegistration

/**
 * Whether this phone is paired to a parent. When the parent removes the phone
 * (Settings → Children & devices → Remove) its record is deleted: Kavach Kid
 * then stops uploading SMS and calls, registers itself again as "Not paired"
 * and waits for a new pairing code.
 *
 * Unknown (a fresh upgrade) counts as paired, so nothing stops until a check says otherwise.
 */
object PairState {

    private const val TAG = "KavachPairState"
    private const val PREFS = "kavach_pair"
    private const val KEY_PAIRED = "paired"

    fun isPaired(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_PAIRED, true)

    fun set(ctx: Context, paired: Boolean) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_PAIRED, paired).apply()
    }

    @SuppressLint("HardwareIds")
    fun androidId(ctx: Context): String? =
        runCatching { Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ANDROID_ID) }
            .onFailure { e -> Log.e(TAG, "ANDROID_ID unavailable", e) }
            .getOrNull()

    /** Removed by the parent: the record is gone, so reading it is refused. */
    fun isRemovedError(e: Exception?): Boolean =
        (e as? FirebaseFirestoreException)?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED

    private fun onRemoved(ctx: Context, uid: String) {
        Log.i(TAG, "Device record removed by the parent: registering again as not paired")
        set(ctx, false)
        FirebaseRepo().ensureDeviceDoc(uid, androidId(ctx))
    }

    /** Live watch used by the real-time service. */
    fun listen(context: Context): ListenerRegistration? {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return null
        val app = context.applicationContext
        return FirebaseFirestore.getInstance().collection("devices").document(uid)
            .addSnapshotListener { snap, e ->
                if (e != null) {
                    if (isRemovedError(e)) onRemoved(app, uid) else Log.e(TAG, "Watching pairing failed", e)
                    return@addSnapshotListener
                }
                if (snap != null && snap.exists()) set(app, snap.getString("ownerUid") != null)
            }
    }

    /** One check (15-minute job). */
    fun checkOnce(context: Context) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        val app = context.applicationContext
        FirebaseFirestore.getInstance().collection("devices").document(uid).get()
            .addOnSuccessListener { snap -> if (snap.exists()) set(app, snap.getString("ownerUid") != null) }
            .addOnFailureListener { e -> if (isRemovedError(e)) onRemoved(app, uid) else Log.e(TAG, "Pairing check failed", e) }
    }
}
