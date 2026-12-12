package com.krishna.kavach.family.alerts

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.google.android.gms.tasks.Tasks
import com.google.firebase.Timestamp
import com.google.firebase.firestore.Query
import com.krishna.kavach.family.MainActivity
import com.krishna.kavach.family.R
import com.krishna.kavach.family.data.Accounts
import com.krishna.kavach.family.data.DeviceNames
import com.krishna.kavach.family.data.FamilyPrefs
import com.krishna.kavach.family.data.FamilyRepo
import com.krishna.kavach.family.data.SmsFormat
import java.util.Date
import java.util.concurrent.TimeUnit

/** Whether a record after the saved cursor still needs an alert (pure, unit-tested). */
object AlertCursor {
    fun isNew(ts: Long, id: String, cursor: Long, seenAtCursor: Set<String>): Boolean =
        ts > cursor || (ts == cursor && id !in seenAtCursor)
}

/**
 * Alerts for every signed-in account, checked every 15 minutes (Android's
 * shortest background interval; no server needed): new SMS, missed / rejected
 * call, battery below 15%, phone silent for 24 h. The first check only sets
 * the starting point, so old history never alerts.
 */
class AlertWorker(context: Context, params: WorkerParameters) : Worker(context, params) {

    override fun doWork(): Result {
        val ctx = applicationContext
        return try {
            Accounts.ensure(ctx)
            Accounts.list(ctx).forEach { acc ->
                runCatching { checkAccount(ctx, acc.key) }.onFailure { e -> Log.e(TAG, "Alert check for ${acc.email} failed", e) }
            }
            Result.success()
        } catch (e: Exception) {
            Log.e(TAG, "Alert check failed", e)
            Result.retry()
        }
    }

    private fun checkAccount(ctx: Context, key: String) {
        val repo = FamilyRepo(key)
        val db = Accounts.db(key)
        val now = System.currentTimeMillis()
        repo.devicesOnce().forEach { d ->
            val id = "$key|${d.childId}"
            val device = db.collection("devices").document(d.childId)
            // New SMS / missed calls since the last check.
            newSince(ctx, "sms|$id", device.collection("sms")) { doc ->
                if (!FamilyPrefs.alert(ctx, FamilyPrefs.ALERT_SMS)) return@newSince
                val dir = if (doc.getString("type") == "out") "sent" else "received"
                notify(ctx, key, d.childId, "Kavach · ${d.name} $dir an SMS",
                    SmsFormat.counterpart(doc.getString("address").orEmpty()) + ": " + doc.getString("body").orEmpty())
            }
            newSince(ctx, "calls|$id", device.collection("calls")) { doc ->
                val type = doc.getString("type")
                if (!FamilyPrefs.alert(ctx, FamilyPrefs.ALERT_MISSED) || !DeviceNames.isMissedCall(type)) return@newSince
                notify(ctx, key, d.childId, "Kavach · ${d.name} — ${if (type == "rejected") "rejected" else "missed"} call",
                    SmsFormat.counterpart(doc.getString("number").orEmpty()))
            }
            // Battery below 15% (once per drop).
            val lowKey = "low|$id"
            val wasLow = FamilyPrefs.flag(ctx, lowKey)
            val isLow = d.batteryLevel != null && d.batteryLevel < DeviceNames.BATTERY_LOW && !d.charging
            if (isLow && !wasLow && FamilyPrefs.alert(ctx, FamilyPrefs.ALERT_BATTERY)) {
                notify(ctx, key, d.childId, "Kavach · ${d.name} battery low", "Battery is at ${d.batteryLevel}% and not charging.")
            }
            FamilyPrefs.setFlag(ctx, lowKey, isLow)
            // Silent for 24 h (once until it reports again).
            val silentKey = "silent|$id"
            val silent = DeviceNames.isSilent(d.lastSeen, now)
            if (silent && !FamilyPrefs.flag(ctx, silentKey) && FamilyPrefs.alert(ctx, FamilyPrefs.ALERT_SILENT)) {
                notify(ctx, key, d.childId, "Kavach · ${d.name} is silent",
                    "No report from Kavach Kid for 24 hours. The phone may be off, offline or Kavach Kid stopped.")
            }
            FamilyPrefs.setFlag(ctx, silentKey, silent)
        }
    }

    private fun newSince(
        ctx: Context, cursorKey: String, coll: com.google.firebase.firestore.CollectionReference,
        onNew: (com.google.firebase.firestore.DocumentSnapshot) -> Unit
    ) {
        val cursor = FamilyPrefs.cursor(ctx, cursorKey)
        if (cursor < 0) { FamilyPrefs.setCursor(ctx, cursorKey, System.currentTimeMillis()); return }
        // Millisecond cursor + the ids already alerted at that millisecond: server
        // timestamps are finer than a millisecond, so ">=" plus the id check never
        // repeats an alert and never skips one.
        val seen = FamilyPrefs.cursorIds(ctx, cursorKey)
        val docs = Tasks.await(
            coll.whereGreaterThanOrEqualTo("ts", Timestamp(Date(cursor))).orderBy("ts", Query.Direction.ASCENDING)
                .limit(MAX_PER_CHECK + seen.size).get(),
            30, TimeUnit.SECONDS
        ).documents
        var newest = cursor
        val atNewest = HashSet(seen)
        docs.forEach { doc ->
            val ts = doc.getTimestamp("ts")?.toDate()?.time ?: return@forEach
            if (!AlertCursor.isNew(ts, doc.id, cursor, seen)) return@forEach
            if (ts > newest) { newest = ts; atNewest.clear() }
            if (ts == newest) atNewest += doc.id
            onNew(doc)
        }
        FamilyPrefs.setCursor(ctx, cursorKey, newest)
        FamilyPrefs.setCursorIds(ctx, cursorKey, atNewest)
    }

    companion object {
        private const val TAG = "KavachAlerts"
        private const val WORK_NAME = "kavach-family-alerts"
        private const val CHANNEL = "kavach_alerts"
        private const val MAX_PER_CHECK = 10L

        /** Schedules the 15-minute check while any alert is switched on. */
        fun schedule(ctx: Context) {
            val wm = WorkManager.getInstance(ctx.applicationContext)
            if (!FamilyPrefs.anyAlert(ctx)) { wm.cancelUniqueWork(WORK_NAME); return }
            val req = PeriodicWorkRequestBuilder<AlertWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            wm.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, req)
        }

        private fun notify(ctx: Context, accountKey: String, childId: String, title: String, text: String) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) { Log.w(TAG, "Notifications not allowed; alert dropped"); return }
            val nm = ctx.getSystemService(NotificationManager::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                nm?.createNotificationChannel(NotificationChannel(CHANNEL, ctx.getString(R.string.alerts_channel), NotificationManager.IMPORTANCE_DEFAULT))
            }
            val open = PendingIntent.getActivity(
                ctx, (accountKey + childId).hashCode(),
                Intent(ctx, MainActivity::class.java)
                    .putExtra(MainActivity.EXTRA_ACCOUNT, accountKey)
                    .putExtra(MainActivity.EXTRA_CHILD, childId)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val n = NotificationCompat.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle(title)
                .setContentText(text.take(200))
                .setStyle(NotificationCompat.BigTextStyle().bigText(text.take(400)))
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
            try {
                NotificationManagerCompat.from(ctx).notify((title + text + System.nanoTime()).hashCode(), n)
            } catch (e: SecurityException) {
                Log.e(TAG, "Posting the alert failed", e)
            }
        }
    }
}
