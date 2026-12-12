package com.krishna.kavach.family.data

/** Child-phone names and alert rules (pure, unit-tested; mirrored in Kavach Desktop). */
object DeviceNames {
    const val REMOVE_WORD = "REMOVE"
    const val BATTERY_LOW = 15
    const val SILENT_AFTER_MS = 24 * 60 * 60 * 1000L

    /** The parent's rename first, then the phone model, then the record id. */
    fun display(alias: String?, model: String?, id: String): String =
        alias?.trim()?.takeIf { it.isNotEmpty() } ?: model?.trim()?.takeIf { it.isNotEmpty() } ?: id.take(8)

    /** A rename is 1-40 characters after trimming; spaces squeezed. */
    fun cleanAlias(text: String?): String? {
        val t = text.orEmpty().replace(Regex("\\s+"), " ").trim()
        return if (t.length in 1..40) t else null
    }

    fun isRemoveConfirmed(text: String?): Boolean = text.orEmpty().trim() == REMOVE_WORD

    /** Alert once per drop below 15% while not charging. */
    fun batteryAlert(prevLevel: Int?, prevCharging: Boolean, level: Int?, charging: Boolean): Boolean {
        if (level == null || charging || level >= BATTERY_LOW) return false
        val wasLow = prevLevel != null && prevLevel < BATTERY_LOW && !prevCharging
        return !wasLow
    }

    fun isSilent(lastSeen: Long?, now: Long): Boolean = lastSeen != null && now - lastSeen >= SILENT_AFTER_MS

    fun isMissedCall(type: String?): Boolean = type == "missed" || type == "rejected"
}
