package com.krishna.kavach.kid.location

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.SetOptions
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Answers the parent's "Locate now" requests (devices/{uid}/commands with
 * status "pending") without any push or server:
 *  - [listen]: the real-time service watches for new requests and answers in seconds;
 *  - [checkOnce]: the 15-minute job and app open answer anything still pending.
 *
 * Each request ends as "done" (with the location written to locations/) or
 * "failed" with a short reason the parent apps show.
 */
object LocateResponder {

    private const val TAG = "KavachLocate"
    private const val FIX_TIMEOUT_MS = 30_000L
    /** Requests older than this are closed as "expired" instead of answered late. */
    const val MAX_AGE_MS = 60 * 60_000L

    private val inFlight = ConcurrentHashMap.newKeySet<String>()

    private fun db() = FirebaseFirestore.getInstance()
    private fun commands(uid: String) = db().collection("devices").document(uid).collection("commands")

    fun listen(context: Context): ListenerRegistration? {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return null
        val app = context.applicationContext
        return commands(uid).whereEqualTo("status", "pending")
            .addSnapshotListener { snap, e ->
                if (e != null) { Log.e(TAG, "Watching Locate requests failed", e); return@addSnapshotListener }
                snap?.documents?.forEach { d -> handle(app, uid, d.id, d.getString("type"), d.getTimestamp("requestedAt")?.toDate()?.time) }
            }
    }

    /** Blocking: answers every pending request, waiting up to ~40 s. For WorkManager. */
    fun checkOnceBlocking(context: Context) {
        val latch = CountDownLatch(1)
        checkOnce(context) { latch.countDown() }
        latch.await(FIX_TIMEOUT_MS + 10_000, TimeUnit.MILLISECONDS)
    }

    fun checkOnce(context: Context, onDone: () -> Unit = {}) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return onDone()
        val app = context.applicationContext
        commands(uid).whereEqualTo("status", "pending").get()
            .addOnSuccessListener { snap ->
                val docs = snap.documents
                if (docs.isEmpty()) return@addOnSuccessListener onDone()
                var left = docs.size
                docs.forEach { d ->
                    handle(app, uid, d.id, d.getString("type"), d.getTimestamp("requestedAt")?.toDate()?.time) {
                        if (--left == 0) onDone()
                    }
                }
            }
            .addOnFailureListener { e -> Log.e(TAG, "Reading Locate requests failed", e); onDone() }
    }

    private fun handle(app: Context, uid: String, cmdId: String, type: String?, requestedAt: Long?, onDone: () -> Unit = {}) {
        if (type == "track") { TrackResponder.start(app, uid, cmdId); return onDone() }
        if (type != "locate" || !inFlight.add(cmdId)) return onDone()
        val finish: (Map<String, Any>) -> Unit = { fields ->
            commands(uid).document(cmdId)
                .set(fields + ("answeredAt" to FieldValue.serverTimestamp()), SetOptions.merge())
                .addOnCompleteListener { inFlight.remove(cmdId); onDone() }
        }
        val age = if (requestedAt != null) System.currentTimeMillis() - requestedAt else 0L
        if (age > MAX_AGE_MS) return finish(failed("expired"))
        val reason = LocateFailure.check(hasPermission(app), locationOn(app))
        if (reason != null) return finish(failed(reason))

        fix(app) { loc ->
            if (loc == null) return@fix finish(failed("no_fix"))
            val point = mutableMapOf<String, Any>(
                "lat" to loc.latitude, "lng" to loc.longitude,
                "accuracy" to loc.accuracy.toDouble(), "ts" to FieldValue.serverTimestamp(),
                "cmdId" to cmdId
            )
            val fixAge = System.currentTimeMillis() - loc.time
            if (fixAge > 2 * 60_000) point["fixAgeSec"] = fixAge / 1000
            db().collection("devices").document(uid).collection("locations").add(point)
                .addOnSuccessListener { finish(mapOf("status" to "done")) }
                .addOnFailureListener { e -> Log.e(TAG, "Location write failed", e); finish(failed("write_failed")) }
        }
    }

    private fun failed(reason: String) = mapOf<String, Any>("status" to "failed", "reason" to reason)

    /** One fresh high-accuracy fix within 30 s, else the last known one. */
    private fun fix(app: Context, onResult: (Location?) -> Unit) {
        val main = Handler(Looper.getMainLooper())
        var answered = false
        val provider = LocationProvider(app)
        val fallback = Runnable {
            if (answered) return@Runnable
            answered = true
            provider.lastLocation { onResult(it) }
        }
        main.postDelayed(fallback, FIX_TIMEOUT_MS)
        provider.currentLocation { loc ->
            main.post {
                if (answered) return@post
                if (loc != null) { answered = true; main.removeCallbacks(fallback); onResult(loc) }
                else { main.removeCallbacks(fallback); fallback.run() }
            }
        }
    }

    fun hasPermission(c: Context) =
        ContextCompat.checkSelfPermission(c, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(c, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun locationOn(c: Context): Boolean =
        runCatching { c.getSystemService(LocationManager::class.java)?.isLocationEnabled ?: true }.getOrDefault(true)
}

/** Why a Locate request could not be answered (pure, unit-tested). */
object LocateFailure {
    fun check(hasPermission: Boolean, locationOn: Boolean): String? = when {
        !hasPermission -> "no_permission"
        !locationOn -> "location_off"
        else -> null
    }
}
