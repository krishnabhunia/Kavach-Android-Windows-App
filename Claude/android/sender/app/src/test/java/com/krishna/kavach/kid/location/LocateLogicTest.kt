package com.krishna.kavach.kid.location

import com.krishna.kavach.kid.data.PermItem
import com.krishna.kavach.kid.data.Permissions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LocateLogicTest {
    @Test fun failureReasons() {
        assertEquals("no_permission", LocateFailure.check(hasPermission = false, locationOn = true))
        assertEquals("no_permission", LocateFailure.check(hasPermission = false, locationOn = false))
        assertEquals("location_off", LocateFailure.check(hasPermission = true, locationOn = false))
        assertNull(LocateFailure.check(hasPermission = true, locationOn = true))
    }

    @Test fun requestsOlderThanAnHourExpire() {
        assertEquals(60 * 60_000L, LocateResponder.MAX_AGE_MS)
    }

    @Test fun permissionCount() {
        val items = listOf(PermItem("a", "A", "", true), PermItem("b", "B", "", false), PermItem("c", "C", "", false))
        assertEquals(2, Permissions.needAttention(items))
        assertEquals(0, Permissions.needAttention(items.map { it.copy(ok = true) }))
    }
}
