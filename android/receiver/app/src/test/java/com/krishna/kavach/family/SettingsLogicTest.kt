package com.krishna.kavach.family

import com.krishna.kavach.family.data.Account
import com.krishna.kavach.family.data.AccountList
import com.krishna.kavach.family.data.DeviceNames
import com.krishna.kavach.family.data.FamilyText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsLogicTest {

    @Test fun displayNameAliasThenModelThenId() {
        assertEquals("Riya", DeviceNames.display(" Riya ", "SM-A515F", "abcdefghij"))
        assertEquals("SM-A515F", DeviceNames.display(null, "SM-A515F", "abcdefghij"))
        assertEquals("abcdefgh", DeviceNames.display("  ", null, "abcdefghij"))
    }

    @Test fun renameRules() {
        assertEquals("Riya phone", DeviceNames.cleanAlias("  Riya   phone "))
        assertNull(DeviceNames.cleanAlias("   "))
        assertNull(DeviceNames.cleanAlias("x".repeat(41)))
    }

    @Test fun removeNeedsThePhoneName() {
        assertTrue(DeviceNames.isRemoveConfirmed(" riya  phone ", "Riya phone"))
        assertTrue(DeviceNames.isRemoveConfirmed("Riya phone", "Riya phone"))
        assertFalse(DeviceNames.isRemoveConfirmed("Riya", "Riya phone"))
        assertFalse(DeviceNames.isRemoveConfirmed("REMOVE", "Riya phone"))
        assertFalse(DeviceNames.isRemoveConfirmed(null, ""))
    }

    @Test fun batteryAlertOncePerDrop() {
        assertTrue(DeviceNames.batteryAlert(20, false, 14, false))
        assertFalse(DeviceNames.batteryAlert(14, false, 12, false))
        assertFalse(DeviceNames.batteryAlert(20, false, 10, true))
        assertTrue(DeviceNames.batteryAlert(10, true, 10, false))
        assertTrue(DeviceNames.batteryAlert(null, false, 5, false))
        assertFalse(DeviceNames.batteryAlert(null, false, 15, false))
    }

    @Test fun silentAndMissed() {
        val now = 10 * 86_400_000L
        assertTrue(DeviceNames.isSilent(now - 86_400_000L, now))
        assertFalse(DeviceNames.isSilent(now - 86_399_999L, now))
        assertFalse(DeviceNames.isSilent(null, now))
        assertTrue(DeviceNames.isMissedCall("missed") && DeviceNames.isMissedCall("rejected"))
        assertFalse(DeviceNames.isMissedCall("in"))
    }

    @Test fun accountListUpsertRemoveParse() {
        var l = AccountList.upsert(emptyList(), Account("[DEFAULT]", "a@x", "A"))
        l = AccountList.upsert(l, Account("acct-2", "b@x", "B"))
        l = AccountList.upsert(l, Account("acct-3", "a@x", "A"))
        assertEquals(listOf("acct-2", "acct-3"), l.map { it.key })
        assertEquals(listOf("acct-3"), AccountList.remove(l, "acct-2").map { it.key })
        assertEquals(l, AccountList.parse(AccountList.format(l)))
        assertTrue(AccountList.parse("junk").isEmpty())
        assertTrue(AccountList.parse("""[{"key":"k"}]""").isEmpty())
    }

    @Test fun locateAndCallText() {
        assertEquals("The phone could not get a location: location is turned off on the phone.", FamilyText.locateStatus("failed", "location_off"))
        assertEquals("The phone could not get a location.", FamilyText.locateStatus("failed", "weird"))
        assertEquals("Location received.", FamilyText.locateStatus("done", null))
        assertEquals("Missed", FamilyText.callLabel("missed"))
        assertEquals("1m 5s", FamilyText.duration(65))
        assertEquals("—", FamilyText.duration(0))
        assertEquals("3 h ago", FamilyText.ago(0, 3 * 3_600_000L + 5))
        assertEquals("https://www.google.com/maps/search/?api=1&query=18.5,73.8", FamilyText.mapsUrl(18.5, 73.8))
    }
}

class AlertCursorTest {
    @Test fun cursorNeverRepeatsOrSkips() {
        val c = 1_000L
        org.junit.Assert.assertTrue(com.krishna.kavach.family.alerts.AlertCursor.isNew(1_001L, "a", c, setOf("x")))
        org.junit.Assert.assertFalse(com.krishna.kavach.family.alerts.AlertCursor.isNew(1_000L, "x", c, setOf("x")))
        org.junit.Assert.assertTrue(com.krishna.kavach.family.alerts.AlertCursor.isNew(1_000L, "y", c, setOf("x")))
        org.junit.Assert.assertFalse(com.krishna.kavach.family.alerts.AlertCursor.isNew(999L, "z", c, emptySet()))
    }
}
