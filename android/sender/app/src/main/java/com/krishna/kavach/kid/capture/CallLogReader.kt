package com.krishna.kavach.kid.capture

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CallLog
import android.util.Log
import androidx.core.content.ContextCompat

/** Reads the most recent entry from the device call log. */
object CallLogReader {

    data class Entry(
        val id: Long,
        val number: String?,
        val type: String,
        val durationSeconds: Long
    )

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG) ==
            PackageManager.PERMISSION_GRANTED

    /**
     * Newest call-log entry, or null if the log is empty, unreadable, or the
     * Call-log permission is denied/revoked (never throws SecurityException).
     */
    fun latest(context: Context): Entry? {
        if (!hasPermission(context)) return null
        val projection = arrayOf(
            CallLog.Calls._ID,
            CallLog.Calls.NUMBER,
            CallLog.Calls.TYPE,
            CallLog.Calls.DURATION
        )
        return try {
            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                projection,
                null,
                null,
                CallLog.Calls.DATE + " DESC"
            )?.use { c ->
                if (!c.moveToFirst()) null
                else Entry(
                    id = c.getLong(0),
                    number = c.getString(1),
                    type = CallMapper.type(c.getInt(2)),
                    durationSeconds = c.getLong(3)
                )
            }
        } catch (e: SecurityException) {
            Log.e(TAG, "Call-log read denied", e)
            null
        }
    }

    private const val TAG = "KavachCallLog"
}
