package com.krishna.kavach.update

import android.content.Context

/** Update settings and the last update found, kept per app. */
object UpdatePrefs {

    private const val FILE = "kavach_updates"
    private const val DAILY = "daily_check"
    private const val NOTIFY = "notify"
    private const val VERSION = "found_version"
    private const val URL = "found_url"
    private const val SHA = "found_sha256"
    private const val LAST_CHECK = "last_check"
    private const val NOTIFIED = "notified_version"

    private fun p(ctx: Context) = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun isDaily(ctx: Context) = p(ctx).getBoolean(DAILY, true)
    fun setDaily(ctx: Context, on: Boolean) = p(ctx).edit().putBoolean(DAILY, on).apply()

    /** Kavach Kid turns this off in its no-notification sync mode. */
    fun mayNotify(ctx: Context) = p(ctx).getBoolean(NOTIFY, true)
    fun setMayNotify(ctx: Context, on: Boolean) = p(ctx).edit().putBoolean(NOTIFY, on).apply()

    fun lastCheck(ctx: Context) = p(ctx).getLong(LAST_CHECK, 0L)

    fun found(ctx: Context): AppUpdate? {
        val s = p(ctx)
        val v = s.getString(VERSION, null) ?: return null
        val u = s.getString(URL, null) ?: return null
        val h = s.getString(SHA, null) ?: return null
        return AppUpdate(v, u, h)
    }

    fun saveCheck(ctx: Context, update: AppUpdate?, now: Long) {
        val e = p(ctx).edit().putLong(LAST_CHECK, now)
        if (update == null) e.remove(VERSION).remove(URL).remove(SHA)
        else e.putString(VERSION, update.version).putString(URL, update.url).putString(SHA, update.sha256)
        e.apply()
    }

    fun notifiedVersion(ctx: Context): String? = p(ctx).getString(NOTIFIED, null)
    fun setNotifiedVersion(ctx: Context, v: String) = p(ctx).edit().putString(NOTIFIED, v).apply()
}
