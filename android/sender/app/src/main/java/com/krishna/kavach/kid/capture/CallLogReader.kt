package com.krishna.kavach.kid.capture

import android.content.Context
import android.provider.CallLog

/** Reads the most recent entry from the device call log. */
object CallLogReader {

    data class Entry(
        val id: Long,
        val number: String?,
        val type: String,
        val durationSeconds: Long
    )

    fun latest(context: Context): Entry? {
        val projection = arrayOf(
            CallLog.Calls._ID,
            CallLog.Calls.NUMBER,
            CallLog.Calls.TYPE,
            CallLog.Calls.DURATION
        )
        val cursor = context.contentResolver.query(
            CallLog.Calls.CONTENT_URI,
            projection,
            null,
            null,
            CallLog.Calls.DATE + " DESC"
        ) ?: return null

        cursor.use {
            if (!it.moveToFirst()) return null
            return Entry(
                id = it.getLong(0),
                number = it.getString(1),
                type = CallMapper.type(it.getInt(2)),
                durationSeconds = it.getLong(3)
            )
        }
    }
}
