package com.krishna.kavach.family

import com.krishna.kavach.family.data.ChildDevice
import com.krishna.kavach.family.data.DeviceMerge
import com.krishna.kavach.family.data.MergeStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceMergeTest {

    private fun dev(id: String, hw: String?, name: String, pairedAt: Long?, lastSeen: Long? = null) =
        ChildDevice(id, name, hw, pairedAt, lastSeen)

    @Test
    fun sameHwId_olderRecordsMergeIntoNewest() {
        val plan = DeviceMerge.plan(
            listOf(
                dev("old", "abc", "SM-A515F", 1000, 1500),
                dev("new", "abc", "SM-A515F", 2000, 2100),
                dev("older", "abc", "SM-A515F", null, 500),
                dev("other", "xyz", "Pixel 7", 1800, 3000)
            )
        )
        assertEquals(
            listOf(MergeStep("old", "new", "same-phone"), MergeStep("older", "new", "same-phone")),
            plan
        )
    }

    @Test
    fun noDuplicates_emptyPlan() {
        assertTrue(DeviceMerge.plan(listOf(dev("a", "1", "X", 1), dev("b", "2", "X", 2))).isEmpty())
        assertTrue(DeviceMerge.plan(emptyList()).isEmpty())
    }

    @Test
    fun legacy_mergesIntoOnlySameNamePhonePairedAfterItWentSilent() {
        assertEquals(
            listOf(MergeStep("legacy", "new", "legacy-same-name")),
            DeviceMerge.plan(listOf(dev("legacy", null, "SM-A515F", null, 1000), dev("new", "abc", "SM-A515F", 2000, 2500)))
        )
        // still reporting after the new pairing -> a different phone
        assertTrue(DeviceMerge.plan(listOf(dev("legacy", null, "SM-A515F", null, 5000), dev("new", "abc", "SM-A515F", 2000))).isEmpty())
    }

    @Test
    fun legacy_ambiguousOrDifferentName_leftAlone() {
        assertTrue(
            DeviceMerge.plan(
                listOf(dev("legacy", null, "SM-A515F", null, 1000), dev("n1", "a", "SM-A515F", 2000), dev("n2", "b", "SM-A515F", 3000))
            ).isEmpty()
        )
        assertTrue(DeviceMerge.plan(listOf(dev("legacy", null, "Pixel 7", null, 1000), dev("n1", "a", "SM-A515F", 2000))).isEmpty())
        assertTrue(DeviceMerge.plan(listOf(dev("l1", null, "X", null, 1), dev("l2", null, "X", null, 2))).isEmpty())
    }

    @Test
    fun commandsAreNeverMoved() {
        assertEquals(listOf("sms", "calls", "locations"), DeviceMerge.COLLECTIONS)
    }
}
