package com.krishna.kavach.update

import android.content.Context

/** Update settings and what the last check / install did, kept per app. */
object UpdatePrefs {

    private const val FILE = "kavach_updates"
    private const val AUTO = "auto_update"
    private const val NOTIFY = "notify"
    private const val VERSION = "found_version"
    private const val URL = "found_url"
    private const val SHA = "found_sha256"
    private const val LAST_CHECK = "last_check"
    private const val NOTIFIED = "notified_version"
    private const val LATEST = "latest_version"
    private const val SEEN = "seen_version"
    private const val LAST_FROM = "last_update_from"
    private const val LAST_TO = "last_update_to"
    private const val LAST_AT = "last_update_at"
    private const val NEEDS_TAP = "needs_tap_version"
    private const val NOTE = "auto_note"

    private fun p(ctx: Context) = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /**
     * "Update automatically" (Settings › Updates). Ticked from the first start:
     * one check of GitHub a day, and a new full release installs by itself.
     * Unticked: nothing is checked or installed unless the user asks.
     */
    fun isAuto(ctx: Context) = p(ctx).getBoolean(AUTO, true)
    fun setAuto(ctx: Context, on: Boolean) = p(ctx).edit().putBoolean(AUTO, on).apply()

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

    /** [latest] is the newest full release the feed named, whether or not it is newer than this install. */
    fun saveCheck(ctx: Context, update: AppUpdate?, now: Long, latest: String? = null) {
        val e = p(ctx).edit().putLong(LAST_CHECK, now)
        if (update == null) e.remove(VERSION).remove(URL).remove(SHA)
        else e.putString(VERSION, update.version).putString(URL, update.url).putString(SHA, update.sha256)
        if (latest != null) e.putString(LATEST, latest)
        e.apply()
    }

    /** The newest full release seen in the feed, or null before the first successful check. */
    fun latestVersion(ctx: Context): String? = p(ctx).getString(LATEST, null)

    fun notifiedVersion(ctx: Context): String? = p(ctx).getString(NOTIFIED, null)
    fun setNotifiedVersion(ctx: Context, v: String) = p(ctx).edit().putString(NOTIFIED, v).apply()

    /**
     * Call whenever the app runs: when the installed version differs from the
     * one seen last time, the change is remembered as the last update.
     * Returns true when a change was recorded now.
     */
    fun noteInstalled(ctx: Context, current: String, now: Long): Boolean {
        val s = p(ctx)
        val seen = s.getString(SEEN, null)
        if (seen == current) return false
        val e = s.edit().putString(SEEN, current).remove(NEEDS_TAP).remove(NOTE)
        if (seen != null) e.putString(LAST_FROM, seen).putString(LAST_TO, current).putLong(LAST_AT, now)
        e.apply()
        return seen != null
    }

    /** (from, to, when) of the last version change on this phone, or null. */
    fun lastUpdate(ctx: Context): Triple<String, String, Long>? {
        val s = p(ctx)
        val from = s.getString(LAST_FROM, null) ?: return null
        val to = s.getString(LAST_TO, null) ?: return null
        return Triple(from, to, s.getLong(LAST_AT, 0L))
    }

    /** A version that is ready but needs one tap, because Android would not install it silently. */
    fun needsTap(ctx: Context): String? = p(ctx).getString(NEEDS_TAP, null)
    fun setNeedsTap(ctx: Context, version: String?) {
        val e = p(ctx).edit()
        if (version == null) e.remove(NEEDS_TAP) else e.putString(NEEDS_TAP, version)
        e.apply()
    }

    /** What the last automatic attempt wants the user to know (a failure), or null. */
    fun note(ctx: Context): String? = p(ctx).getString(NOTE, null)
    fun setNote(ctx: Context, text: String?) {
        val e = p(ctx).edit()
        if (text == null) e.remove(NOTE) else e.putString(NOTE, text)
        e.apply()
    }
}
