package com.krishna.kavach.kid.capture

/**
 * Maps the integer call type from CallLog.Calls.TYPE to a short label.
 * Kept free of android imports so it can be unit-tested on the JVM.
 * Values mirror CallLog.Calls: 1 INCOMING, 2 OUTGOING, 3 MISSED,
 * 4 VOICEMAIL, 5 REJECTED, 6 BLOCKED.
 */
object CallMapper {
    fun type(callLogType: Int): String = when (callLogType) {
        1 -> "in"
        2 -> "out"
        3 -> "missed"
        4 -> "voicemail"
        5 -> "rejected"
        6 -> "blocked"
        else -> "other"
    }
}
