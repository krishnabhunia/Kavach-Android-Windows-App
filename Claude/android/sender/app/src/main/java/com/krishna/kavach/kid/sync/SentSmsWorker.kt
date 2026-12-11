package com.krishna.kavach.kid.sync

import android.content.Context
import android.util.Log
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.krishna.kavach.kid.location.LocateResponder
import com.krishna.kavach.kid.data.PairState

/**
 * The 15-minute safety net. Answers pending Locate requests, then Drains the incremental backlog by id first (covers
 * long offline gaps and busy days, no time/size cap), then runs the bounded
 * recent-window reconcile to catch any message that moved into the sent box
 * with an older id.
 */
class SentSmsWorker(context: Context, params: WorkerParameters) : Worker(context, params) {

    override fun doWork(): Result = try {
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
}
