package com.krishna.kavach.update

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The rules of "Update automatically" (pure, unit-tested; no Android classes).
 *
 * Only a full release is ever installed by itself: a version with any suffix
 * (1.24.0-beta.7) is refused here even if a feed were to name it.
 */
object AutoUpdate {

    /** Android 12: the first release that lets an app update itself without a confirmation. */
    const val SILENT_FROM_SDK = 31

    /** A downloaded APK older than this belongs to no running attempt and may be cleared away. */
    const val STALE_APK_MS = 6 * 60 * 60 * 1000L

    /**
     * Every download gets a file of its own ([token] is unique per attempt), so two
     * attempts running at the same time - the daily job, "Check now", a tap on
     * "Update to x.y.z" - can never write to, or delete, each other's file.
     */
    fun apkFileName(appKey: String, version: String, token: String): String = "${appKey}_${version}_$token.apk"

    /** True for a left-over download that no attempt can still be using. A clock set back never makes a file stale. */
    fun isStaleApk(lastModified: Long, now: Long): Boolean = now - lastModified > STALE_APK_MS

    enum class Step {
        /** Nothing to do: the box is unticked, or there is no newer full release. */
        NOTHING,
        /** Download and install now, with no screen. */
        INSTALL_SILENTLY,
        /** Android on this phone asks for a confirmation: show "Update to x.y.z" and wait for a tap. */
        NEEDS_TAP,
        /** The app is on screen and must not be closed under the user: try again later. */
        WAIT
    }

    private val RELEASE = Regex("^\\d+\\.\\d+(\\.\\d+)?$")

    /** true for x.y or x.y.z only. */
    fun isRelease(version: String?): Boolean = version != null && RELEASE.matches(version.trim())

    /**
     * The target API level Android [sdk] demands of an app that updates itself
     * without a confirmation (PackageInstaller.SessionParams.setRequireUserAction),
     * or null when that Android always asks.
     */
    fun requiredTarget(sdk: Int): Int? = when {
        sdk < SILENT_FROM_SDK -> null
        sdk <= 32 -> 29
        sdk == 33 -> 30
        sdk == 34 -> 31
        sdk == 35 -> 33
        sdk == 36 -> 34
        else -> 35
    }

    fun canInstallSilently(sdk: Int, targetSdk: Int, mayInstallPackages: Boolean): Boolean {
        val need = requiredTarget(sdk) ?: return false
        return mayInstallPackages && targetSdk >= need
    }

    fun decide(
        auto: Boolean,
        found: String?,
        current: String,
        sdk: Int,
        targetSdk: Int,
        mayInstallPackages: Boolean,
        onScreen: Boolean,
        waitWhileOnScreen: Boolean
    ): Step = when {
        !auto -> Step.NOTHING
        !isRelease(found) || !Versions.isNewer(found, current) -> Step.NOTHING
        !canInstallSilently(sdk, targetSdk, mayInstallPackages) -> Step.NEEDS_TAP
        onScreen && waitWhileOnScreen -> Step.WAIT
        else -> Step.INSTALL_SILENTLY
    }

    /** "Release", or "Beta" for a build label such as 1.24.0-beta.412. */
    fun channel(buildLabel: String?): String =
        if (buildLabel != null && buildLabel.contains("-beta", ignoreCase = true)) "Beta" else "Release"

    /** The label to show for this build: the beta label when there is one, else the version. */
    fun shownVersion(version: String, buildLabel: String?): String {
        val label = buildLabel?.trim().orEmpty()
        return if (label.startsWith(version) && channel(label) == "Beta") label else version
    }
}

/** Dates as the Updates section shows them (pure, unit-tested). */
object UpdateText {

    private val STAMP = DateTimeFormatter.ofPattern("dd-MMM-yyyy, HH:mm", Locale.ENGLISH)
    private val TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH)

    /** 24-Dec-2026, 03:12 */
    fun stamp(ms: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        STAMP.format(Instant.ofEpochMilli(ms).atZone(zone))

    /** "today, 14:10" on the same day, else the full stamp. */
    fun lastChecked(ms: Long, now: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val then = Instant.ofEpochMilli(ms).atZone(zone)
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        return if (then.toLocalDate() == today) "today, " + TIME.format(then) else STAMP.format(then)
    }
}
