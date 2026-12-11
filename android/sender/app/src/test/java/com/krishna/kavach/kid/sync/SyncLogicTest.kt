package com.krishna.kavach.kid.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.concurrent.TimeUnit

class SyncLogicTest {

    @Test
    fun docId_isStableAndPrefixed() {
        assertEquals("out-42", SentSmsSync.docId(42))
        assertEquals("out-1001", SentSmsSync.docId(1001))
    }

    @Test
    fun firstRunSince_onlyOnFirstRun() {
        val now = 1_796_000_000_000L
        // No last id yet: sync only the recent window.
        val since = SentSmsSync.firstRunSince(-1L, now)
        assertEquals(now - TimeUnit.HOURS.toMillis(SentSmsSync.FIRST_RUN_WINDOW_HOURS), since)
        // Once a last id is known, there is no time floor (id-based incremental sync).
        assertNull(SentSmsSync.firstRunSince(500L, now))
    }

    @Test
    fun syncMode_keysRoundTrip() {
        assertEquals(SyncMode.REALTIME, SyncMode.fromKey("realtime"))
        assertEquals(SyncMode.PERIODIC, SyncMode.fromKey("periodic"))
        // Unknown / missing falls back to the default (real-time).
        assertEquals(SyncMode.DEFAULT, SyncMode.fromKey(null))
        assertEquals(SyncMode.DEFAULT, SyncMode.fromKey("nonsense"))
        assertEquals(SyncMode.REALTIME, SyncMode.DEFAULT)
    }
}
