package com.krishna.kavach.kid.sync

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Telephony
import android.util.Log
import androidx.annotation.WorkerThread
import androidx.core.content.ContextCompat
import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.FirebaseAuth
import com.krishna.kavach.kid.data.FirebaseRepo
import com.krishna.kavach.kid.data.PairState
import java.util.concurrent.TimeUnit

/**
 * Uploads SENT SMS. Android announces incoming SMS (SmsReceiver) but not
 * outgoing ones, so the sent box is read from the SMS provider instead.
 *
 * Each sent SMS is written as sms/out-<provider id>, so re-uploading the same
 * message overwrites one document instead of duplicating it.
 *
 * Two passes, both idempotent:
 *  - INCREMENTAL [run(reconcile=false)]: every row with _ID greater than the
 *    last uploaded id, drained in BATCH-sized rounds until there is nothing
 *    left (bounded by [MAX_DRAIN_ROUNDS]). This is the source of truth and is
 *    NOT limited to any time window, so a long offline gap or a very busy day
 *    cannot strand messages. The observer and app-start use this.
 *  - RECONCILE [run(reconcile=true)]: a bounded pass over the last
 *    [RECONCILE_WINDOW_HOURS] by date, to catch a message that was queued/failed
 *    and later moved into the sent box with an OLDER id (so the id high-water
 *    mark skipped it). The 15-minute worker runs the incremental drain FIRST,
 *    then this overlay.
 *
 * The first ever run uploads only the last [FIRST_RUN_WINDOW_HOURS] hours so an
 * old phone does not flood the parent.
 *
 * NOTE: LIMIT is never put in the sort order — hardened TelephonyProvider builds
 * reject that and the query throws. Caps are enforced while iterating.
 */
object SentSmsSync {

    private const val TAG = "KavachSentSms"
    private const val PREFS = "kavach_sms"
    private const val KEY_LAST_ID = "last_sent_id"
    private const val BATCH = 200
    private const val MAX_DRAIN_ROUNDS = 25      // up to 25*200 = 5000 messages per run
    private const val RECONCILE_MAX = 500
    const val FIRST_RUN_WINDOW_HOURS = 24L
    const val RECONCILE_WINDOW_HOURS = 24L

    private val COLUMNS = arrayOf(
        Telephony.Sms._ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE
    )

    /** A new pairing starts like a fresh install: only the last 24 h is sent, never the gap. */
    fun resetForNewPairing(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong(KEY_LAST_ID, -1L).apply()
    }

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) ==
            PackageManager.PERMISSION_GRANTED

    /** Firestore document id for a sent SMS (stable, so re-syncing is idempotent). */
    fun docId(providerId: Long): String = "out-$providerId"

    /** Lower time bound for the very first incremental sync; null once a last id is known. */
    fun firstRunSince(lastId: Long, nowMillis: Long): Long? =
        if (lastId < 0) nowMillis - TimeUnit.HOURS.toMillis(FIRST_RUN_WINDOW_HOURS) else null

    /** The baseline (newest id) is set only when the query returned no rows on a first run. */
    fun shouldSetBaseline(firstRun: Boolean, sawAnyRow: Boolean): Boolean = firstRun && !sawAnyRow

    /** Blocking; call off the main thread. Returns how many SMS were uploaded. */
    @WorkerThread
    @Synchronized
    fun run(context: Context, reconcile: Boolean = false): Int {
        if (!hasPermission(context)) {
            Log.w(TAG, "READ_SMS not granted; sent SMS not synced")
            return 0
        }
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return 0
        if (!PairState.isPaired(context)) return 0   // removed by the parent / not paired
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val repo = FirebaseRepo()
        return try {
            if (reconcile) reconcileRecent(context, uid, repo, prefs)
            else drainIncremental(context, uid, repo, prefs)
        } catch (e: SecurityException) {
            Log.e(TAG, "SMS provider refused access", e); 0
        } catch (e: Exception) {
            Log.e(TAG, "Sent SMS sync failed", e); 0
        }
    }

    /** Result of scanning one query: how many uploaded, rows seen, and whether an upload failed. */
    private data class Scan(val uploaded: Int, val sawAnyRow: Boolean, val failed: Boolean)

    /**
     * Runs one query and uploads up to [cap] rows. [onId] is called with every
     * successfully uploaded provider id (to advance the checkpoint). Stops at the
     * first upload failure so nothing past it is skipped.
     */
    private fun scan(
        context: Context,
        uid: String,
        repo: FirebaseRepo,
        selection: String?,
        args: Array<String>?,
        sortOrder: String,
        cap: Int,
        onId: (Long) -> Unit
    ): Scan {
        var uploaded = 0
        var sawAnyRow = false
        var failed = false
        context.contentResolver.query(
            Telephony.Sms.Sent.CONTENT_URI, COLUMNS, selection, args, sortOrder
        )?.use { c ->
            var processed = 0
            while (c.moveToNext() && processed < cap) {
                sawAnyRow = true
                processed++
                val id = c.getLong(0)
                val ok = runCatching {
                    Tasks.await(
                        repo.writeSentSms(uid, id, c.getString(1), c.getString(2), c.getLong(3)),
                        30, TimeUnit.SECONDS
                    )
                }.onFailure { e -> Log.e(TAG, "Sent SMS $id upload failed", e) }.isSuccess
                if (!ok) { failed = true; break }
                onId(id)
                uploaded++
            }
        }
        return Scan(uploaded, sawAnyRow, failed)
    }

    /**
     * Uploads every message newer than the checkpoint, in BATCH-sized rounds
     * until drained — not limited to any time window, so offline backlogs and
     * busy days are fully covered. The first ever run is limited to the recent
     * window to avoid flooding.
     */
    private fun drainIncremental(context: Context, uid: String, repo: FirebaseRepo, prefs: android.content.SharedPreferences): Int {
        var lastId = prefs.getLong(KEY_LAST_ID, -1L)

        if (lastId < 0) { // first run: bounded recent window establishes the baseline
            val since = firstRunSince(lastId, System.currentTimeMillis())!!
            val s = scan(context, uid, repo, "${Telephony.Sms.DATE} >= ?", arrayOf(since.toString()),
                "${Telephony.Sms.DATE} ASC", RECONCILE_MAX) { id ->
                if (id > lastId) { lastId = id; prefs.edit().putLong(KEY_LAST_ID, lastId).apply() }
            }
            if (shouldSetBaseline(firstRun = true, sawAnyRow = s.sawAnyRow)) {
                prefs.edit().putLong(KEY_LAST_ID, newestSentId(context)).apply()
            }
            if (s.uploaded > 0) Log.i(TAG, "Uploaded ${s.uploaded} sent SMS (first run)")
            return s.uploaded
        }

        var uploaded = 0
        var round = 0
        while (round < MAX_DRAIN_ROUNDS) {
            round++
            val s = scan(context, uid, repo, "${Telephony.Sms._ID} > ?", arrayOf(lastId.toString()),
                "${Telephony.Sms._ID} ASC", BATCH) { id ->
                if (id > lastId) { lastId = id; prefs.edit().putLong(KEY_LAST_ID, lastId).apply() }
            }
            uploaded += s.uploaded
            if (s.failed || s.uploaded < BATCH) break // drained (or will retry after a failure)
        }
        if (uploaded > 0) Log.i(TAG, "Uploaded $uploaded sent SMS (incremental)")
        return uploaded
    }

    /**
     * Idempotent safety overlay: re-scans the recent window by date so a message
     * that moved into the sent box with an older id is still caught. Repeated
     * uploads overwrite the same out-<id> docs. Bounded by [RECONCILE_MAX]; the
     * incremental drain (run first by the worker) is what guarantees nothing is
     * missed, so this cap never strands data.
     */
    private fun reconcileRecent(context: Context, uid: String, repo: FirebaseRepo, prefs: android.content.SharedPreferences): Int {
        var lastId = prefs.getLong(KEY_LAST_ID, -1L)
        val since = System.currentTimeMillis() - TimeUnit.HOURS.toMillis(RECONCILE_WINDOW_HOURS)
        val s = scan(context, uid, repo, "${Telephony.Sms.DATE} >= ?", arrayOf(since.toString()),
            "${Telephony.Sms.DATE} ASC", RECONCILE_MAX) { id ->
            if (id > lastId) { lastId = id; prefs.edit().putLong(KEY_LAST_ID, lastId).apply() }
        }
        if (s.uploaded > 0) Log.i(TAG, "Reconciled ${s.uploaded} sent SMS")
        return s.uploaded
    }

    private fun newestSentId(context: Context): Long =
        context.contentResolver.query(
            Telephony.Sms.Sent.CONTENT_URI, arrayOf(Telephony.Sms._ID), null, null,
            "${Telephony.Sms._ID} DESC"
        )?.use { c -> if (c.moveToFirst()) c.getLong(0) else 0L } ?: 0L
}
