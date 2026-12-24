package com.krishna.kavach.family.data

import com.krishna.kavach.update.Versions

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

    // --- Which Kavach Kid the child's phone runs (the parent cannot open that phone to look) ---

    /** The first Kavach Kid that reports its version. */
    const val KID_REPORTS_FROM = "1.20.0"

    private val BUILD = Regex("^[0-9A-Za-z.\\-]{1,40}$")

    /** A build label is shown only when it is plain and belongs to [appVersion]. */
    private fun cleanBuild(appVersion: String, appBuild: String?): String? =
        appBuild?.trim()?.takeIf { BUILD.matches(it) && it.startsWith(appVersion) }

    fun kidIsBeta(appBuild: String?, appChannel: String?): Boolean =
        appChannel == "beta" || appBuild?.contains("-beta", ignoreCase = true) == true

    /** The Kid's version as shown: "1.23.0", "1.24.0-beta.412" for a beta, or null for an old Kid. */
    private fun kidShown(appVersion: String?, appBuild: String?, appChannel: String?): String? {
        val v = appVersion?.trim().orEmpty()
        if (Versions.parse(v) == null) return null
        return if (kidIsBeta(appBuild, appChannel)) cleanBuild(v, appBuild) ?: v else v
    }

    /** "Kavach Kid 1.23.0", "Kavach Kid 1.24.0-beta.412", or the wording for an old Kid. Only the version (VB1, 1.24.0). */
    fun kidVersion(appVersion: String?, appBuild: String?, appChannel: String?): String =
        kidShown(appVersion, appBuild, appChannel)?.let { "Kavach Kid $it" } ?: "Kavach Kid older than $KID_REPORTS_FROM"

    /**
     * True when this Kid is not the latest, which is drawn in red: older than [newest], the newest
     * full release this app knows of. A beta counts as older than the full release of the same
     * number, and a Kid too old to report a version is always behind. With no [newest] known,
     * only that old Kid is behind.
     */
    fun kidBehind(appVersion: String?, appBuild: String?, appChannel: String?, newest: String?): Boolean {
        val v = appVersion?.trim()
        if (Versions.parse(v) == null) return true
        val n = newest?.trim()
        if (Versions.parse(n) == null) return false
        val c = Versions.compare(v, n)
        return if (kidIsBeta(appBuild, appChannel)) c <= 0 else c < 0
    }

    /** The newest full release this app knows of: its own version or the one the update check saw, whichever is newer. */
    fun newestKnown(ownRelease: String?, latest: String?): String? {
        val own = ownRelease?.trim()?.takeIf { Versions.parse(it) != null }
        val seen = latest?.trim()?.takeIf { Versions.parse(it) != null }
        return when {
            own == null -> seen
            seen == null -> own
            else -> if (Versions.compare(seen, own) > 0) seen else own
        }
    }

    /**
     * "Build 1023000 · built 24-Dec-2026 · updated itself on 24-Dec-2026, 03:12" - only the parts the Kid sent.
     * [newestIfBehind]: for a Kid that is behind, the newest full release, named at the end.
     */
    fun kidDetail(versionCode: Long?, builtOn: String?, updatedOn: String?, newestIfBehind: String? = null): String = listOfNotNull(
        versionCode?.takeIf { it > 0 }?.let { "Build $it" },
        builtOn?.trim()?.takeIf { it.isNotEmpty() && it.length <= 20 }?.let { "built $it" },
        updatedOn?.takeIf { it.isNotEmpty() }?.let { "updated itself on $it" },
        newestIfBehind?.trim()?.takeIf { Versions.parse(it) != null }?.let { "newest release is $it" }
    ).joinToString(" · ")

    /** Short form for the home screen: "Kid 1.23.0", "Kid 1.24.0-beta.412" for a beta, or "" for an old Kid. */
    fun kidShort(appVersion: String?, appBuild: String? = null, appChannel: String? = null): String =
        kidShown(appVersion, appBuild, appChannel)?.let { "Kid $it" }.orEmpty()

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
