package com.krishna.kavach.family.data

/** One step of a duplicate-pairing merge: move [from]'s history into [into], then delete [from]. */
data class MergeStep(val from: String, val into: String, val reason: String)

/**
 * Duplicate pairing merge planner (pure, unit-tested). Same rules as Kavach
 * Desktop's src/shared/merge.js:
 *  1. Same hwId (Android ID, same on reinstall): older records merge into the
 *     newest (latest pairedAt, else lastSeen).
 *  2. Records from before hwId existed merge only into the single same-name
 *     phone paired after the old record last reported; ambiguous -> left alone.
 */
object DeviceMerge {

    /** Telemetry moved by a merge. Commands are never moved. */
    val COLLECTIONS = listOf("sms", "calls", "locations")

    private fun recency(d: ChildDevice): Long = d.pairedAt ?: d.lastSeen ?: 0L

    fun plan(devices: List<ChildDevice>): List<MergeStep> {
        val steps = ArrayList<MergeStep>()
        val kept = ArrayList<ChildDevice>()
        devices.filter { !it.hwId.isNullOrBlank() }
            .groupBy { it.hwId!!.trim() }
            .forEach { (_, group) ->
                val sorted = group.sortedWith(
                    compareByDescending<ChildDevice> { recency(it) }.thenByDescending { it.childId }
                )
                kept += sorted.first()
                sorted.drop(1).forEach { steps += MergeStep(it.childId, sorted.first().childId, "same-phone") }
            }
        for (d in devices) {
            if (!d.hwId.isNullOrBlank()) continue
            val name = d.name.trim()
            if (name.isEmpty()) continue
            val silentSince = d.lastSeen ?: 0L
            val targets = kept.filter {
                it.name.trim() == name && it.pairedAt != null && it.pairedAt >= silentSince && it.childId != d.childId
            }
            if (targets.size == 1) steps += MergeStep(d.childId, targets[0].childId, "legacy-same-name")
        }
        return steps
    }
}
