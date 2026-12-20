package com.krishna.kavach.kid.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackPlanTest {

    @Test fun durationClampsToOneDay() {
        assertEquals(1, TrackPlan.clampDurationMin(0))
        assertEquals(15, TrackPlan.clampDurationMin(15))
        assertEquals(1440, TrackPlan.clampDurationMin(1440))
        assertEquals(1440, TrackPlan.clampDurationMin(5000))
    }

    @Test fun intervalClampsToSaneRange() {
        assertEquals(30, TrackPlan.clampIntervalSec(5))
        assertEquals(60, TrackPlan.clampIntervalSec(60))
        assertEquals(3600, TrackPlan.clampIntervalSec(100000))
    }

    @Test fun windowEndsAfterTheDuration() {
        val start = 1_000_000L
        val end = TrackPlan.endAt(start, 60)
        assertEquals(start + 60 * 60_000L, end)
        assertFalse(TrackPlan.isWindowOver(start, 60, end - 1))
        assertTrue(TrackPlan.isWindowOver(start, 60, end))
        assertTrue(TrackPlan.isWindowOver(start, 60, end + 5_000))
    }

    @Test fun plannedFixesCountsTheImmediateOnePlusEachInterval() {
        // 15 min at 60 s = 1 + 15 = 16 fixes
        assertEquals(16, TrackPlan.plannedFixes(15, 60))
        // 1 h at 60 s = 1 + 60 = 61 fixes
        assertEquals(61, TrackPlan.plannedFixes(60, 60))
    }

    @Test fun pendingRequestExpiresAfterItsDurationPlusTheGrace() {
        val asked = 1_800_000_000_000L
        val min = 60_000L
        assertEquals(15, TrackPlan.PENDING_GRACE_MIN)
        assertFalse(TrackPlan.isPendingExpired(asked, 15, asked + 30 * min - 1))
        assertTrue(TrackPlan.isPendingExpired(asked, 15, asked + 30 * min))
        // A 15 min request found 19 hours later (Kavach Kid just updated) must not start.
        assertTrue(TrackPlan.isPendingExpired(asked, 15, asked + 19 * 60 * min))
        // A 24 h request is still good 19 hours later.
        assertFalse(TrackPlan.isPendingExpired(asked, 1440, asked + 19 * 60 * min))
    }

    @Test fun pendingRequestWithoutAKnownTimeNeverExpires() {
        assertFalse(TrackPlan.isPendingExpired(null, 15, Long.MAX_VALUE / 2))
        assertFalse(TrackPlan.isPendingExpired(0L, 15, Long.MAX_VALUE / 2))
        assertFalse(TrackPlan.isPendingExpired(-1L, 15, Long.MAX_VALUE / 2))
    }

    @Test fun offeredDurationsMatchTheParentPresets() {
        assertEquals(listOf(15, 60, 120, 480, 1440), TrackPlan.DURATIONS_MIN)
    }
}
