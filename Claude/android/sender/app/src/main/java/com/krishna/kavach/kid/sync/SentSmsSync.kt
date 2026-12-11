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
import java.util.concurrent.TimeUnit

/**
 * Uploads SENT SMS. Android announces incoming SMS (SmsReceiver) but not
 * outgoing ones, so the sent box is read from the SMS provider instead.
 *
 * Each sent SMS is written as sms/out-<provider id>, so re-uploading the same
 * message overwrites one document instead of duplicating it.
 *
 * Two scan strategies, both idempotent:
 *  - INCREMENTAL (observer + app start): rows with _ID greater than the last
 *    uploaded id. Cheap; runs often.
 *  - RECONCILE (the 15-minute worker): rows from the last [RECONCILE_WINDOW_HOURS]
 *    hours by date. Catches a message that was queued/failed and later moved into
 *    the sent box with an older id (so the incremental high-water mark missed it).
 *    It only runs every 15 minutes, so the repeated (idempotent) writes stay bounded.
 *
 * The first ever run uploads only the last [FIRST_RUN_WINDOW_HOURS] hours so an
 * old phone does not flood the parent.
 *
 * NOTE: LIMIT is never put in the sort order — hardened TelephonyProvider builds
 * reject that and the query throws. The batch size is enforced while iterating.
 */
object SentSmsSync {

    private const val TAG = "KavachSentSms"
    private const val PREFS = "kavach_sms"
    private const val KEY_LAST_ID = "last_sent_id"
    private const val BATCH = 200
    private const val RECONCILE_MAX = 500
    const val FIRST_RUN_WINDOW_HOURS = 24L
    const val RECONCILE_WINDOW_HOURS = 24L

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
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        var lastId = prefs.getLong(KEY_LAST_ID, -1L)
        val firstRun = lastId < 0

        // Build selection without ever putting LIMIT in the sort order.
        val selection: String?
        val args: Array<String>?
        val sortOrder: String
        val cap: Int
        when {
            reconcile -> {
                val since = System.currentTimeMillis() - TimeUnit.HOURS.toMillis(RECONCILE_WINDOW_HOURS)
                selection = "${Telephony.Sms.DATE} >= ?"
                args = arrayOf(since.toString())
                sortOrder = "${Telephony.Sms.DATE} ASC"
                cap = RECONCILE_MAX
            }
            firstRun -> {
                val since = firstRunSince(lastId, System.currentTimeMillis())!!
                selection = "${Telephony.Sms.DATE} >= ?"
                args = arrayOf(since.toString())
                sortOrder = "${Telephony.Sms.DATE} ASC"
                cap = RECONCILE_MAX
            }
            else -> {
                selection = "${Telephony.Sms._ID} > ?"
                args = arrayOf(lastId.toString())
                sortOrder = "${Telephony.Sms._ID} ASC"
                cap = BATCH
            }
        }

        val repo = FirebaseRepo()
        var uploaded = 0
        var sawAnyRow = false
        try {
            context.contentResolver.query(
                Telephony.Sms.Sent.CONTENT_URI,
                arrayOf(Telephony.Sms._ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE),
                selection,
                args,
                sortOrder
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
                    if (!ok) break // retry from here next time; checkpoint NOT advanced past it
                    if (id > lastId) {
                        lastId = id
                        prefs.edit().putLong(KEY_LAST_ID, lastId).apply()
                    }
                    uploaded++
                }
            }
            // Establish the baseline only when a first run genuinely found no messages,
            // never after an upload failure (which would skip the failed message forever).
            if (shouldSetBaseline(firstRun, sawAnyRow)) {
                prefs.edit().putLong(KEY_LAST_ID, newestSentId(context)).apply()
            }
        } catch (e: SecurityException) {
            Log.e(TAG, "SMS provider refused access", e)
        } catch (e: Exception) {
            Log.e(TAG, "Sent SMS sync failed", e)
        }
        if (uploaded > 0) Log.i(TAG, "Uploaded $uploaded sent SMS (reconcile=$reconcile)")
        return uploaded
    }

    private fun newestSentId(context: Context): Long =
        context.contentResolver.query(
            Telephony.Sms.Sent.CONTENT_URI,
            arrayOf(Telephony.Sms._ID),
            null, null,
            "${Telephony.Sms._ID} DESC"
        )?.use { c -> if (c.moveToFirst()) c.getLong(0) else 0L } ?: 0L
}
