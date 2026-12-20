package com.krishna.kavach.family.data

/** Text for calls, battery, "seen" and Locate (pure, unit-tested; mirrors Desktop's format.js). */
object FamilyText {

    fun callLabel(type: String): String = when (type) {
        "in" -> "Incoming"
        "out" -> "Outgoing"
        "missed" -> "Missed"
        "rejected" -> "Rejected"
        else -> "Call"
    }

    fun duration(seconds: Long): String = when {
        seconds <= 0 -> "—"
        seconds < 60 -> "${seconds}s"
        else -> "${seconds / 60}m ${seconds % 60}s"
    }

    fun ago(ms: Long?, now: Long): String {
        if (ms == null) return "never"
        val s = (now - ms) / 1000
        return when {
            s < 60 -> "just now"
            s < 3600 -> "${s / 60} min ago"
            s < 86400 -> "${s / 3600} h ago"
            else -> "${s / 86400} d ago"
        }
    }

    fun battery(level: Int?, charging: Boolean): String =
        if (level == null) "🔋 ?" else "🔋 $level%" + if (charging) " ⚡" else ""

    fun locateStatus(status: String, reason: String?): String = when (status) {
        "done" -> "Location received."
        "pending" -> "Waiting for the phone to answer…"
        "failed" -> "The phone could not get a location" + when (reason) {
            "no_permission" -> ": location permission is off in Kavach Kid."
            "location_off" -> ": location is turned off on the phone."
            "no_fix" -> ": no GPS fix within 30 seconds."
            "expired" -> ": the request was over an hour old when the phone saw it."
            "write_failed" -> ": the phone could not upload the location."
            else -> "."
        }
        else -> ""
    }

    const val LOCATE_SLOW_HINT =
        "No answer yet. Kavach Kid answers within seconds in Real-time mode, or within 15 minutes in No-notification mode (or when the phone is next online)."

    fun mapsUrl(lat: Double, lng: Double): String = "https://www.google.com/maps/search/?api=1&query=$lat,$lng"
}
