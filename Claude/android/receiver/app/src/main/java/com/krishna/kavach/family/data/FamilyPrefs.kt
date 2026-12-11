package com.krishna.kavach.family.data

import android.content.Context

/** Kavach Family settings stored on this phone. */
object FamilyPrefs {
    private const val PREFS = "kavach_family_settings"
    const val ALERT_SMS = "alert_sms"
    const val ALERT_MISSED = "alert_missed"
    const val ALERT_BATTERY = "alert_battery"
    const val ALERT_SILENT = "alert_silent"
    private const val SMS_THREADS = "sms_threads_default"
    private const val SMS_LIMIT = "sms_limit"
    val SMS_LIMITS = listOf(100L, 200L, 500L, 1000L)

    private fun p(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun alert(c: Context, key: String): Boolean = p(c).getBoolean(key, true)
    fun setAlert(c: Context, key: String, on: Boolean) = p(c).edit().putBoolean(key, on).apply()
    fun anyAlert(c: Context): Boolean = listOf(ALERT_SMS, ALERT_MISSED, ALERT_BATTERY, ALERT_SILENT).any { alert(c, it) }

    fun threadsByDefault(c: Context): Boolean = p(c).getBoolean(SMS_THREADS, true)
    fun setThreadsByDefault(c: Context, on: Boolean) = p(c).edit().putBoolean(SMS_THREADS, on).apply()

    fun smsLimit(c: Context): Long = p(c).getLong(SMS_LIMIT, 500L).takeIf { it in SMS_LIMITS } ?: 500L
    fun setSmsLimit(c: Context, v: Long) = p(c).edit().putLong(SMS_LIMIT, v).apply()

    /** Per account+child cursors for the alert check ("what was already alerted"). */
    fun cursor(c: Context, key: String): Long = p(c).getLong("cur_$key", -1L)
    fun setCursor(c: Context, key: String, v: Long) = p(c).edit().putLong("cur_$key", v).apply()
    fun cursorIds(c: Context, key: String): Set<String> = p(c).getStringSet("ids_$key", emptySet()).orEmpty()
    fun setCursorIds(c: Context, key: String, ids: Set<String>) = p(c).edit().putStringSet("ids_$key", ids).apply()
    fun flag(c: Context, key: String): Boolean = p(c).getBoolean("flag_$key", false)
    fun setFlag(c: Context, key: String, v: Boolean) = p(c).edit().putBoolean("flag_$key", v).apply()
}
