package com.krishna.kavach.kid.location

/**
 * Pure scheduling math for a continuous-track request (unit-tested).
 *
 * A "track" command asks the Kid to capture a location fix now and then every
 * [clampIntervalSec] seconds until [clampDurationMin] minutes have passed,
 * writing each one to locations/. This object holds only the arithmetic; the
 * Android loop and Firestore writes live in TrackResponder.
 */
object TrackPlan {

    /** Durations the parent app offers, in minutes: 15m, 1h, 2h, 8h, 24h. */
    val DURATIONS_MIN = listOf(15, 60, 120, 480, 1440)

    const val DEFAULT_INTERVAL_SEC = 60
    const val MIN_INTERVAL_SEC = 30
    const val MAX_INTERVAL_SEC = 3600
    const val MIN_DURATION_MIN = 1
    const val MAX_DURATION_MIN = 1440

    fun clampDurationMin(m: Int) = m.coerceIn(MIN_DURATION_MIN, MAX_DURATION_MIN)

    fun clampIntervalSec(s: Int) = s.coerceIn(MIN_INTERVAL_SEC, MAX_INTERVAL_SEC)

    /** Epoch millis at which the window closes. */
    fun endAt(startedAt: Long, durationMin: Int): Long =
        startedAt + clampDurationMin(durationMin) * 60_000L

    fun isWindowOver(startedAt: Long, durationMin: Int, now: Long): Boolean =
        now >= endAt(startedAt, durationMin)

    /** Fixes the window will produce: the immediate one plus one per interval. */
    fun plannedFixes(durationMin: Int, intervalSec: Int): Int =
        1 + (clampDurationMin(durationMin) * 60) / clampIntervalSec(intervalSec)
}
