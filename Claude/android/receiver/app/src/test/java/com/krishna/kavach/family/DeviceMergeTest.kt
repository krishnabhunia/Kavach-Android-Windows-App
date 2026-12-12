package com.krishna.kavach.family

import com.krishna.kavach.family.data.ChildDevice
import com.krishna.kavach.family.data.DeviceMerge
import com.krishna.kavach.family.data.MergeStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
            listOf(MergeStep("old", "new"), MergeStep("older", "new")),
            plan
        )
    }

    @Test
    fun noDuplicates_emptyPlan() {
        assertTrue(DeviceMerge.plan(listOf(dev("a", "1", "X", 1), dev("b", "2", "X", 2))).isEmpty())
        assertTrue(DeviceMerge.plan(emptyList()).isEmpty())
    }

    @Test
    fun recordsWithoutHwId_neverMergedAutomatically() {
        assertTrue(DeviceMerge.plan(listOf(dev("legacy", null, "SM-A515F", null, 1000), dev("new", "abc", "SM-A515F", 2000, 2500))).isEmpty())
        assertTrue(DeviceMerge.plan(listOf(dev("l1", null, "X", null, 1), dev("l2", "  ", "X", null, 2))).isEmpty())
    }

    @Test
    fun commandsAreNeverMoved() {
        assertEquals(listOf("sms", "calls", "locations"), DeviceMerge.COLLECTIONS)
    }

    @Test
    fun sameRecord_identicalIgnoringMergedFrom() {
        val a = mapOf("address" to "+91", "body" to "hi", "type" to "out", "ts" to 5L)
        assertTrue(DeviceMerge.sameRecord(a, a + ("mergedFrom" to "old")))
        assertTrue(DeviceMerge.sameRecord(a + ("mergedFrom" to "x"), a + ("mergedFrom" to "y")))
        assertFalse(DeviceMerge.sameRecord(a, a + ("body" to "FAKE")))
        assertFalse(DeviceMerge.sameRecord(a, a + ("extra" to 1L)))
        assertFalse(DeviceMerge.sameRecord(a, a - "ts"))
    }

    @Test
    fun onlyServerPairedAtOrders_phoneWrittenLastSeenCannotWin() {
        assertEquals(
            listOf(MergeStep("tampered", "current")),
            DeviceMerge.plan(listOf(dev("current", "abc", "X", 2000, 2100), dev("tampered", "abc", "X", null, 9_000_000_000_000)))
        )
    }
}
