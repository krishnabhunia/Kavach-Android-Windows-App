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
 * Each sent SMS is written as sms/out-<provider id>, so running this again
 * (service observer + 15-minute worker + app start) never duplicates a record.
 * The last uploaded provider id is remembered; the first run uploads only the
 * last [FIRST_RUN_WINDOW_HOURS] hours so an old phone does not flood the parent.
 */
object SentSmsSync {

    private const val TAG = "KavachSentSms"
    private const val PREFS = "kavach_sms"
    private const val KEY_LAST_ID = "last_sent_id"
    private const val BATCH = 200
    const val FIRST_RUN_WINDOW_HOURS = 24L

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) ==
            PackageManager.PERMISSION_GRANTED

    /** Firestore document id for a sent SMS (stable, so re-syncing is idempotent). */
    fun docId(providerId: Long): String = "out-$providerId"

    /** Lower time bound for the very first sync; null once a last id is known. */
    fun firstRunSince(lastId: Long, nowMillis: Long): Long? =
        if (lastId < 0) nowMillis - TimeUnit.HOURS.toMillis(FIRST_RUN_WINDOW_HOURS) else null

    /** Blocking; call off the main thread. Returns how many SMS were uploaded. */
    @WorkerThread
    @Synchronized
    fun run(context: Context): Int {
        if (!hasPermission(context)) {
            Log.w(TAG, "READ_SMS not granted; sent SMS not synced")
            return 0
        }
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return 0
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        var lastId = prefs.getLong(KEY_LAST_ID, -1L)
        val since = firstRunSince(lastId, System.currentTimeMillis())

        val selection: String
        val args: Array<String>
        if (since != null) {
            selection = "${Telephony.Sms.DATE} >= ?"
            args = arrayOf(since.toString())
        } else {
            selection = "${Telephony.Sms._ID} > ?"
            args = arrayOf(lastId.toString())
        }

        val repo = FirebaseRepo()
        var uploaded = 0
        try {
            context.contentResolver.query(
                Telephony.Sms.Sent.CONTENT_URI,
                arrayOf(Telephony.Sms._ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE),
                selection,
                args,
                "${Telephony.Sms._ID} ASC LIMIT $BATCH"
            )?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val ok = runCatching {
                        Tasks.await(
                            repo.writeSentSms(uid, id, c.getString(1), c.getString(2), c.getLong(3)),
                            30, TimeUnit.SECONDS
                        )
                    }.onFailure { e -> Log.e(TAG, "Sent SMS $id upload failed", e) }.isSuccess
                    if (!ok) break // retry from this id next time
                    lastId = id
                    prefs.edit().putLong(KEY_LAST_ID, lastId).apply()
                    uploaded++
                }
            }
            if (since != null && lastId < 0) {
                // Nothing sent in the window: start from the newest existing id.
                lastId = newestSentId(context)
                prefs.edit().putLong(KEY_LAST_ID, lastId).apply()
            }
        } catch (e: SecurityException) {
            Log.e(TAG, "SMS provider refused access", e)
        } catch (e: Exception) {
            Log.e(TAG, "Sent SMS sync failed", e)
        }
        if (uploaded > 0) Log.i(TAG, "Uploaded $uploaded sent SMS")
        return uploaded
    }

    private fun newestSentId(context: Context): Long =
        context.contentResolver.query(
            Telephony.Sms.Sent.CONTENT_URI,
            arrayOf(Telephony.Sms._ID),
            null, null,
            "${Telephony.Sms._ID} DESC LIMIT 1"
        )?.use { c -> if (c.moveToFirst()) c.getLong(0) else 0L } ?: 0L
}
