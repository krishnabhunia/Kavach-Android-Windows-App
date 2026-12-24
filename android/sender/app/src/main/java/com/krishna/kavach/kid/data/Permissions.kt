package com.krishna.kavach.kid.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

/** One line of Settings › Permissions check. */
data class PermItem(val key: String, val label: String, val hint: String, val ok: Boolean)

/**
 * What Kavach Kid needs to work, checked live. The main reason Locate and sync
 * fail is a missing permission or Android pausing the app to save battery.
 */
object Permissions {

    const val SMS = "sms"
    const val CALLS = "calls"
    const val CONTACTS = "contacts"
    const val LOCATION = "location"
    const val BATTERY = "battery"
    const val NOTIFICATIONS = "notifications"
    const val INSTALL = "install"

    fun granted(c: Context, p: String) = ContextCompat.checkSelfPermission(c, p) == PackageManager.PERMISSION_GRANTED

    fun foregroundLocation(c: Context) =
        granted(c, Manifest.permission.ACCESS_FINE_LOCATION) || granted(c, Manifest.permission.ACCESS_COARSE_LOCATION)

    fun backgroundLocation(c: Context) =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || granted(c, Manifest.permission.ACCESS_BACKGROUND_LOCATION)

    fun batteryUnrestricted(c: Context): Boolean =
        runCatching { c.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(c.packageName) ?: true }
            .getOrDefault(true)

    fun notificationsOn(c: Context): Boolean =
        runCatching { NotificationManagerCompat.from(c).areNotificationsEnabled() }.getOrDefault(true)

    /** "Install unknown apps" for Kavach Kid: without it Android asks for a tap on every update. */
    fun mayInstallUpdates(c: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            runCatching { c.packageManager.canRequestPackageInstalls() }.getOrDefault(true)

    fun check(c: Context): List<PermItem> = listOf(
        PermItem(SMS, "SMS", "", granted(c, Manifest.permission.RECEIVE_SMS) && granted(c, Manifest.permission.READ_SMS)),
        PermItem(CALLS, "Call log", "", granted(c, Manifest.permission.READ_CALL_LOG) && granted(c, Manifest.permission.READ_PHONE_STATE)),
        PermItem(CONTACTS, "Contacts", "Lets the parent apps show names beside numbers", granted(c, Manifest.permission.READ_CONTACTS)),
        PermItem(LOCATION, "Location", "\"Allow all the time\" is needed for Locate when the screen is off",
            foregroundLocation(c) && backgroundLocation(c)),
        PermItem(BATTERY, "Battery", "Unrestricted stops Android pausing Kavach", batteryUnrestricted(c)),
        PermItem(NOTIFICATIONS, "Notifications", "", notificationsOn(c)),
        PermItem(INSTALL, "Install updates",
            "Allow \"Install unknown apps\" for Kavach Kid. Needed once, so updates can install by themselves", mayInstallUpdates(c))
    )

    /** How many items need attention (pure, unit-tested). */
    fun needAttention(items: List<PermItem>): Int = items.count { !it.ok }
}
