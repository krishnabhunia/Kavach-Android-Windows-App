package com.krishna.kavach.update

import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rules of "Update automatically": full releases only, silent where Android allows it. */
class AutoUpdateTest {

    private fun step(
        auto: Boolean = true, found: String? = "1.24.0", current: String = "1.23.0", sdk: Int = 34, target: Int = 34,
        mayInstall: Boolean = true, onScreen: Boolean = false, wait: Boolean = false
    ) = AutoUpdate.decide(auto, found, current, sdk, target, mayInstall, onScreen, wait)

    @Test
    fun onlyAFullReleaseCounts() {
        assertTrue(AutoUpdate.isRelease("1.24.0"))
        assertTrue(AutoUpdate.isRelease("1.24"))
        assertFalse(AutoUpdate.isRelease("1.24.0-beta.7"))
        assertFalse(AutoUpdate.isRelease("1.24.0-beta007"))
        assertFalse(AutoUpdate.isRelease("1.24.0 beta"))
        assertFalse(AutoUpdate.isRelease("v1.24.0"))
        assertFalse(AutoUpdate.isRelease(""))
        assertFalse(AutoUpdate.isRelease(null))
    }

    @Test
    fun aBetaIsNeverInstalledEvenIfAFeedNamesIt() {
        // Versions.isNewer ignores the suffix, so this guard is what keeps a beta out.
        assertTrue(Versions.isNewer("1.24.0-beta.7", "1.23.0"))
        assertEquals(AutoUpdate.Step.NOTHING, step(found = "1.24.0-beta.7"))
        assertEquals(AutoUpdate.Step.INSTALL_SILENTLY, step(found = "1.24.0"))
    }

    @Test
    fun untickedDoesNothingByItself() {
        assertEquals(AutoUpdate.Step.NOTHING, step(auto = false))
        assertEquals(AutoUpdate.Step.NOTHING, step(auto = false, sdk = 30))
    }

    @Test
    fun nothingWhenThereIsNoNewerVersion() {
        assertEquals(AutoUpdate.Step.NOTHING, step(found = null))
        assertEquals(AutoUpdate.Step.NOTHING, step(found = "1.23.0"))
        assertEquals(AutoUpdate.Step.NOTHING, step(found = "1.22.0"))
        assertEquals(AutoUpdate.Step.NOTHING, step(found = "junk"))
    }

    @Test
    fun beforeAndroid12OrWithoutThePermissionItNeedsOneTap() {
        assertEquals(AutoUpdate.Step.NEEDS_TAP, step(sdk = 30))
        assertEquals(AutoUpdate.Step.NEEDS_TAP, step(sdk = 26))
        assertEquals(AutoUpdate.Step.NEEDS_TAP, step(mayInstall = false))
        assertEquals(AutoUpdate.Step.INSTALL_SILENTLY, step(sdk = 31))
    }

    @Test
    fun theTargetLevelAndroidDemandsRisesWithEachRelease() {
        assertNull(AutoUpdate.requiredTarget(30))
        assertEquals(29, AutoUpdate.requiredTarget(31))
        assertEquals(29, AutoUpdate.requiredTarget(32))
        assertEquals(30, AutoUpdate.requiredTarget(33))
        assertEquals(31, AutoUpdate.requiredTarget(34))
        assertEquals(33, AutoUpdate.requiredTarget(35))
        assertEquals(34, AutoUpdate.requiredTarget(36))
        assertEquals(35, AutoUpdate.requiredTarget(37))
        // Kavach targets 34: silent up to Android 16, one tap on Android 17 until the target is raised.
        assertTrue(AutoUpdate.canInstallSilently(36, 34, true))
        assertFalse(AutoUpdate.canInstallSilently(37, 34, true))
        assertEquals(AutoUpdate.Step.NEEDS_TAP, step(sdk = 37, target = 34))
    }

    @Test
    fun familyWaitsWhileItIsOnScreen_kidDoesNot() {
        assertEquals(AutoUpdate.Step.WAIT, step(onScreen = true, wait = true))
        assertEquals(AutoUpdate.Step.INSTALL_SILENTLY, step(onScreen = false, wait = true))
        assertEquals(AutoUpdate.Step.INSTALL_SILENTLY, step(onScreen = true, wait = false))
        // A phone that needs a tap says so at once; waiting would change nothing.
        assertEquals(AutoUpdate.Step.NEEDS_TAP, step(sdk = 30, onScreen = true, wait = true))
    }

    @Test
    fun buildLabelsNameTheChannel() {
        assertEquals("Release", AutoUpdate.channel("1.23.0"))
        assertEquals("Release", AutoUpdate.channel(null))
        assertEquals("Beta", AutoUpdate.channel("1.24.0-beta.412"))
        assertEquals("1.24.0-beta.412", AutoUpdate.shownVersion("1.24.0", "1.24.0-beta.412"))
        assertEquals("1.23.0", AutoUpdate.shownVersion("1.23.0", "1.23.0"))
        assertEquals("1.23.0", AutoUpdate.shownVersion("1.23.0", null))
        // A label of another version is not shown.
        assertEquals("1.23.0", AutoUpdate.shownVersion("1.23.0", "9.9.9-beta.1"))
    }

    @Test
    fun datesReadAsInTheDesign() {
        val kolkata = ZoneId.of("Asia/Kolkata")
        val at = 1798148520000L   // 24-Dec-2026 21:42:00 UTC = 25-Dec-2026 03:12 IST
        assertEquals("25-Dec-2026, 03:12", UpdateText.stamp(at, kolkata))
        assertEquals("today, 03:12", UpdateText.lastChecked(at, at + 3_600_000L, kolkata))
        assertEquals("25-Dec-2026, 03:12", UpdateText.lastChecked(at, at + 2 * 86_400_000L, kolkata))
    }

    @Test
    fun everyDownloadGetsAFileOfItsOwn() {
        val a = AutoUpdate.apkFileName("KavachKid", "1.24.0", "a1")
        val b = AutoUpdate.apkFileName("KavachKid", "1.24.0", "b2")
        assertEquals("KavachKid_1.24.0_a1.apk", a)
        assertTrue(a != b)   // the daily job and "Check now" never share a file
    }

    @Test
    fun onlyOldLeftOversAreClearedAway() {
        val now = 1_800_000_000_000L
        assertFalse(AutoUpdate.isStaleApk(now, now))                                    // being written right now
        assertFalse(AutoUpdate.isStaleApk(now - AutoUpdate.STALE_APK_MS, now))          // exactly at the limit: kept
        assertTrue(AutoUpdate.isStaleApk(now - AutoUpdate.STALE_APK_MS - 1, now))
        assertFalse(AutoUpdate.isStaleApk(now + 60_000L, now))                          // clock set back: kept
    }
}
