package com.krishna.kavach.family.data

/** One step of a duplicate-pairing merge: move [from]'s history into [into], then delete [from]. */
data class MergeStep(val from: String, val into: String)

/**
 * Duplicate pairing merge planner (pure, unit-tested). Same rules as Kavach
 * Desktop's src/shared/merge.js: only records with the SAME hwId (Android ID,
 * unchanged by a reinstall) are one phone; every older one merges into the
 * newest (latest pairedAt, which only the server sets). Records without hwId (before Kavach
 * Kid 1.6.0) are never merged automatically - a name match is not proof.
 */
object DeviceMerge {

    /** Telemetry moved by a merge. Commands are never moved. */
    val COLLECTIONS = listOf("sms", "calls", "locations")

    // Only pairedAt counts: the Firestore rules let the server alone set it (at pairing)
    // and never change it, whereas lastSeen is written by the phone. No pairedAt = oldest.
    private fun recency(d: ChildDevice): Long = d.pairedAt ?: 0L

    fun plan(devices: List<ChildDevice>): List<MergeStep> =
        devices.filter { !it.hwId.isNullOrBlank() }
            .groupBy { it.hwId!!.trim() }
            .values
            .flatMap { group ->
                val sorted = group.sortedWith(
                    compareByDescending<ChildDevice> { recency(it) }.thenByDescending { it.childId }
                )
                sorted.drop(1).map { MergeStep(it.childId, sorted.first().childId) }
            }

    /**
     * Same telemetry data, ignoring mergedFrom: only an identical record under
     * the new pairing counts as "already moved" (see FamilyRepo.mergeOne).
     * Firestore values (Timestamp, Long, Double, String, Map, List) compare by equals.
     */
    fun sameRecord(a: Map<String, Any?>, b: Map<String, Any?>): Boolean =
        (a - "mergedFrom") == (b - "mergedFrom")
}
