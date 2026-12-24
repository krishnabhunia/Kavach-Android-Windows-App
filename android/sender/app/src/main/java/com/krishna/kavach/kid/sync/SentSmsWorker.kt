package com.krishna.kavach.kid.sync

import android.content.Context
import android.util.Log
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.krishna.kavach.kid.location.LocateResponder
import com.google.firebase.auth.FirebaseAuth
import com.krishna.kavach.kid.capture.BatteryReader
import com.krishna.kavach.kid.data.FirebaseRepo
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import com.krishna.kavach.kid.data.PairState
import com.krishna.kavach.update.UpdatePrefs

/**
 * The 15-minute safety net. Answers pending Locate requests, then Drains the incremental backlog by id first (covers
 * long offline gaps and busy days, no time/size cap), then runs the bounded
 * recent-window reconcile to catch any message that moved into the sent box
 * with an older id.
 */
class SentSmsWorker(context: Context, params: WorkerParameters) : Worker(context, params) {

    override fun doWork(): Result = try {
        // Battery sample + heartbeat every 15 minutes: lets the parents see the level
        // fall below 15% while unplugged, and keeps "last seen" fresh.
        runCatching { heartbeat() }.onFailure { e -> Log.e("KavachSentSmsWorker", "Heartbeat failed", e) }
        runCatching { PairState.checkOnce(applicationContext) }
            .onFailure { e -> Log.e("KavachSentSmsWorker", "Pairing check failed", e) }
        // Answer any "Locate now" still pending (the only way in No-notification mode).
        runCatching { LocateResponder.checkOnceBlocking(applicationContext) }
            .onFailure { e -> Log.e("KavachSentSmsWorker", "Locate check failed", e) }
        SentSmsSync.run(applicationContext, reconcile = false)
        SentSmsSync.run(applicationContext, reconcile = true)
        Result.success()
    } catch (e: Exception) {
        Log.e("KavachSentSmsWorker", "Sent SMS worker failed", e)
        Result.retry()
    }

    private fun heartbeat() {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        val s = BatteryReader.read(applicationContext) ?: return
        if (s.level < 0) return
        val done = CountDownLatch(1)
        FirebaseRepo().updateBattery(uid, s.level, s.charging, UpdatePrefs.lastUpdate(applicationContext)?.third) { done.countDown() }
        done.await(30, TimeUnit.SECONDS)
    }
}
