package com.krishna.kavach.kid.location

import android.content.Context
import android.location.Location
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions

/**
 * Answers the parent's continuous-track requests (commands with type "track").
 *
 * On a pending track command it captures a fix immediately, then one every
 * intervalSec, writing each to locations/ (tagged track:true, cmdId) until the
 * duration elapses — or the parent sets the command's status to "stop". The
 * loop runs on the main looper inside the already-running foreground service,
 * so it needs no extra wakelock beyond what the service holds.
 *
 * Only one track runs at a time; a new one supersedes the old. A track that was
 * "running" when the process died is not resumed (the parent can re-request);
 * [reap] just closes such a stale command once its window is past.
 */
object TrackResponder {

    private const val TAG = "KavachTrack"
    private const val FIX_TIMEOUT_MS = 30_000L

    private val main = Handler(Looper.getMainLooper())

    @Volatile private var activeCmd: String? = null
    private var tick: Runnable? = null
    /** cmdIds reserved before their async read, so two deliveries can't both start one. */
    private val starting = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    private fun db() = FirebaseFirestore.getInstance()
    private fun commands(uid: String) = db().collection("devices").document(uid).collection("commands")
    private fun locations(uid: String) = db().collection("devices").document(uid).collection("locations")

    /** Begin a fresh pending track; supersedes any track already in flight. */
    fun start(context: Context, uid: String, cmdId: String) {
        if (cmdId == activeCmd) return
        // Reserve synchronously: if the real-time listener and checkOnce() both
        // deliver this pending command, only the first reservation proceeds.
        if (!starting.add(cmdId)) return
        val app = context.applicationContext
        commands(uid).document(cmdId).get().addOnSuccessListener { doc ->
            if (doc.getString("status") != "pending" || cmdId == activeCmd) { starting.remove(cmdId); return@addOnSuccessListener }
            val durationMin = TrackPlan.clampDurationMin((doc.getLong("durationMin") ?: 60L).toInt())
            // A request left unanswered for longer than its own window is closed, not started.
            val requestedAt = doc.getTimestamp("requestedAt")?.toDate()?.time
            if (TrackPlan.isPendingExpired(requestedAt, durationMin, System.currentTimeMillis())) {
                Log.e(TAG, "Track request $cmdId expired before this phone saw it; not started")
                starting.remove(cmdId)
                commands(uid).document(cmdId).set(
                    mapOf("status" to "expired", "endedAt" to FieldValue.serverTimestamp()),
                    SetOptions.merge()
                ).addOnFailureListener { e -> Log.e(TAG, "Closing expired track request failed", e) }
                return@addOnSuccessListener
            }
            val intervalSec = TrackPlan.clampIntervalSec((doc.getLong("intervalSec") ?: TrackPlan.DEFAULT_INTERVAL_SEC.toLong()).toInt())
            cancelActive(uid)
            activeCmd = cmdId
            starting.remove(cmdId)
            val startedAt = System.currentTimeMillis()
            commands(uid).document(cmdId).set(
                mapOf("status" to "running", "startedAt" to FieldValue.serverTimestamp()),
                SetOptions.merge()
            )
            loop(app, uid, cmdId, durationMin, intervalSec, startedAt)
        }.addOnFailureListener { e -> Log.e(TAG, "Reading track command failed", e); starting.remove(cmdId) }
    }

    private fun loop(app: Context, uid: String, cmdId: String, durationMin: Int, intervalSec: Int, startedAt: Long) {
        if (cmdId != activeCmd) return
        // Honour a parent "stop" and the window end before each capture.
        commands(uid).document(cmdId).get().addOnSuccessListener { doc ->
            if (cmdId != activeCmd) return@addOnSuccessListener
            val status = doc.getString("status")
            if (status == "stop") return@addOnSuccessListener finish(uid, cmdId, "stopped")
            if (status == null) return@addOnSuccessListener clear(cmdId) // command deleted
            if (TrackPlan.isWindowOver(startedAt, durationMin, System.currentTimeMillis())) {
                return@addOnSuccessListener finish(uid, cmdId, "done")
            }
            capture(app) { loc ->
                if (cmdId != activeCmd) return@capture
                if (loc != null) writeFix(uid, cmdId, loc)
                tick = Runnable { loop(app, uid, cmdId, durationMin, intervalSec, startedAt) }
                main.postDelayed(tick!!, intervalSec * 1000L)
            }
        }.addOnFailureListener {
            // Transient read error: try again next interval rather than abort.
            tick = Runnable { loop(app, uid, cmdId, durationMin, intervalSec, startedAt) }
            main.postDelayed(tick!!, intervalSec * 1000L)
        }
    }

    private fun writeFix(uid: String, cmdId: String, loc: Location) {
        val point = mutableMapOf<String, Any>(
            "lat" to loc.latitude, "lng" to loc.longitude,
            "accuracy" to loc.accuracy.toDouble(), "ts" to FieldValue.serverTimestamp(),
            "cmdId" to cmdId, "track" to true
        )
        val fixAge = System.currentTimeMillis() - loc.time
        if (fixAge > 2 * 60_000) point["fixAgeSec"] = fixAge / 1000
        locations(uid).add(point).addOnFailureListener { e -> Log.e(TAG, "Track fix write failed", e) }
    }

    private fun finish(uid: String, cmdId: String, status: String) {
        commands(uid).document(cmdId).set(
            mapOf("status" to status, "endedAt" to FieldValue.serverTimestamp()),
            SetOptions.merge()
        )
        clear(cmdId)
    }

    private fun clear(cmdId: String) {
        if (cmdId == activeCmd) { activeCmd = null; tick?.let { main.removeCallbacks(it) }; tick = null }
    }

    private fun cancelActive(uid: String) {
        val prev = activeCmd ?: return
        tick?.let { main.removeCallbacks(it) }; tick = null
        activeCmd = null
        commands(uid).document(prev).set(
            mapOf("status" to "superseded", "endedAt" to FieldValue.serverTimestamp()),
            SetOptions.merge()
        )
    }

    /** One fresh fix within 30 s, else the last known one (mirrors LocateResponder). */
    private fun capture(app: Context, onResult: (Location?) -> Unit) {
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
}
