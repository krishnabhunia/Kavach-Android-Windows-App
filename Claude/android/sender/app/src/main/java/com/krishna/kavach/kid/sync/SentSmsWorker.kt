package com.krishna.kavach.kid.sync

import android.content.Context
import android.util.Log
import androidx.work.Worker
import androidx.work.WorkerParameters

/** The 15-minute safety net: uploads any sent SMS the service missed. */
class SentSmsWorker(context: Context, params: WorkerParameters) : Worker(context, params) {

    override fun doWork(): Result = try {
        SentSmsSync.run(applicationContext, reconcile = true)
        Result.success()
    } catch (e: Exception) {
        Log.e("KavachSentSmsWorker", "Sent SMS worker failed", e)
        Result.retry()
    }
}
