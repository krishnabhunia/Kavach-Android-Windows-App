package com.krishna.kavach.family

import com.krishna.kavach.family.data.FamilyText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** How Kavach Family words the exact Kavach Kid version of a child's phone. */
class KidVersionTextTest {

    @Test
    fun onlyTheVersionWithItsBetaName() {
        assertEquals("Kavach Kid 1.23.0", FamilyText.kidVersion("1.23.0", "1.23.0", "release"))
        assertEquals("Kavach Kid 1.23.0", FamilyText.kidVersion(" 1.23.0 ", null, null))   // Kid 1.20.0 - 1.22.0
        assertEquals("Kavach Kid 1.24.0-beta.412", FamilyText.kidVersion("1.24.0", "1.24.0-beta.412", "beta"))
        assertEquals("Kavach Kid 1.24.0-beta.412", FamilyText.kidVersion("1.24.0", "1.24.0-beta.412", null))
        assertEquals("Kavach Kid older than 1.20.0", FamilyText.kidVersion(null, null, null))
        assertEquals("Kavach Kid older than 1.20.0", FamilyText.kidVersion("latest", "x", "release"))
        // No word for the channel any more: red alone says that a Kid is not the latest.
        assertFalse(FamilyText.kidVersion("1.23.0", "1.23.0", "release").contains("Release"))
        assertFalse(FamilyText.kidVersion("1.24.0", "1.24.0-beta.412", "beta").contains("· Beta"))
    }

    @Test
    fun aStrangeBuildLabelIsNotShown() {
        assertEquals("Kavach Kid 1.24.0", FamilyText.kidVersion("1.24.0", "<b>1.24.0-beta</b>", "beta"))
        assertEquals("Kavach Kid 1.24.0", FamilyText.kidVersion("1.24.0", "9.9.9-beta.1", "beta"))
        assertEquals("Kavach Kid 1.24.0", FamilyText.kidVersion("1.24.0", "1.24.0-beta." + "9".repeat(60), "beta"))
    }

    @Test
    fun redOnlyWhenTheKidIsNotTheLatest() {
        assertFalse(FamilyText.kidBehind("1.23.0", "1.23.0", "release", "1.23.0"))
        assertFalse(FamilyText.kidBehind("1.24.0", null, null, "1.23.0"))
        assertTrue(FamilyText.kidBehind("1.21.0", null, null, "1.23.0"))
        assertTrue(FamilyText.kidBehind("1.9.0", null, null, "1.10.0"))   // numbers, not decimals
        assertFalse(FamilyText.kidBehind("1.23.0", null, null, null))     // nothing known to compare with
        // A beta: default colour only when its number is above the newest full release.
        assertFalse(FamilyText.kidBehind("1.24.0", "1.24.0-beta.412", "beta", "1.23.0"))
        assertTrue(FamilyText.kidBehind("1.24.0", "1.24.0-beta.412", "beta", "1.24.0"))   // its release is out
        assertTrue(FamilyText.kidBehind("1.22.0", "1.22.0-beta.88", "beta", "1.23.0"))
        assertFalse(FamilyText.kidBehind("1.24.0", "1.24.0-beta.412", "beta", null))
        // A Kid too old to report a version is never the latest.
        assertTrue(FamilyText.kidBehind(null, null, null, "1.23.0"))
        assertTrue(FamilyText.kidBehind(null, null, null, null))
    }

    @Test
    fun newestKnownIsTheNewerOfOwnAndSeen() {
        assertEquals("1.24.0", FamilyText.newestKnown("1.23.0", "1.24.0"))
        assertEquals("1.23.0", FamilyText.newestKnown("1.23.0", "1.22.0"))
        assertEquals("1.23.0", FamilyText.newestKnown("1.23.0", null))
        assertEquals("1.24.0", FamilyText.newestKnown(null, "1.24.0"))
        assertNull(FamilyText.newestKnown(null, "junk"))
    }

    @Test
    fun detailShowsOnlyWhatTheKidSent() {
        assertEquals("Build 1023000 · built 24-Dec-2026 · updated itself on 24-Dec-2026, 03:12",
            FamilyText.kidDetail(1023000L, "24-Dec-2026", "24-Dec-2026, 03:12"))
        assertEquals("Build 1023000", FamilyText.kidDetail(1023000L, null, null))
        assertEquals("", FamilyText.kidDetail(null, " ", null))
        assertEquals("", FamilyText.kidDetail(0L, "x".repeat(30), ""))
        // A Kid that is behind names the newest release at the end.
        assertEquals("Build 1021000 · built 20-Dec-2026 · newest release is 1.23.0",
            FamilyText.kidDetail(1021000L, "20-Dec-2026", null, "1.23.0"))
        assertEquals("newest release is 1.23.0", FamilyText.kidDetail(null, null, null, " 1.23.0 "))
        assertEquals("Build 1021000", FamilyText.kidDetail(1021000L, null, null, "junk"))
    }

    @Test
    fun shortFormForTheHomeScreen() {
        assertEquals("Kid 1.23.0", FamilyText.kidShort("1.23.0"))
        assertEquals("Kid 1.24.0-beta.412", FamilyText.kidShort("1.24.0", "1.24.0-beta.412", "beta"))
        assertEquals("Kid 1.24.0", FamilyText.kidShort("1.24.0", "9.9.9-beta.1", "beta"))
        assertEquals("", FamilyText.kidShort(null))
        assertTrue(FamilyText.kidIsBeta("1.24.0-beta.1", null))
        assertFalse(FamilyText.kidIsBeta("1.24.0", "release"))
    }
}
