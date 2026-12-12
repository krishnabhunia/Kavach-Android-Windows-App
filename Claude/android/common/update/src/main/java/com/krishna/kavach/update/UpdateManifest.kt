package com.krishna.kavach.update

import org.json.JSONArray
import org.json.JSONObject

/** One published version (Settings → Updates → Other versions). */
data class ReleaseInfo(val version: String, val tag: String, val publishedAt: String?)

/** One app's update as listed in latest.json. */
data class AppUpdate(val version: String, val url: String, val sha256: String)

/**
 * latest.json, published by the release workflow to the public kavach-releases repo:
 * { "version": "1.10.0", "android": { "KavachKid": { "url": "...", "sha256": "..." }, ... }, "windows": { ... } }
 */
object UpdateManifest {

    const val FEED_URL =
        "https://github.com/krishnabhunia/kavach-releases/releases/latest/download/latest.json"

    /** Downloads are only accepted from the kavach-releases repo's own release assets. */
    const val ASSET_PREFIX = "https://github.com/krishnabhunia/kavach-releases/releases/download/"

    /** Every published version; unauthenticated GitHub API (60 calls an hour is plenty). */
    const val RELEASES_API = "https://api.github.com/repos/krishnabhunia/kavach-releases/releases?per_page=30"

    private val SHA256 = Regex("^[0-9a-fA-F]{64}$")
    private val TAG_RE = Regex("^claude-v(\\d+\\.\\d+(?:\\.\\d+)?)$")

    /** latest.json of one release (each release carries its own feed). */
    fun tagFeedUrl(tag: String): String = ASSET_PREFIX + tag + "/latest.json"

    /** GitHub releases list -> published claude-v<x.y[.z]> versions, newest first. */
    fun parseReleases(json: String): List<ReleaseInfo> = try {
        val arr = JSONArray(json)
        (0 until arr.length()).mapNotNull { i ->
            val r = arr.optJSONObject(i) ?: return@mapNotNull null
            if (r.optBoolean("draft")) return@mapNotNull null
            val tag = r.optString("tag_name")
            val m = TAG_RE.matchEntire(tag) ?: return@mapNotNull null
            ReleaseInfo(m.groupValues[1], tag, r.optString("published_at").takeIf { it.isNotBlank() })
        }.sortedWith { a, b -> Versions.compare(b.version, a.version) }
    } catch (e: Exception) {
        emptyList()
    }

    /** The update for [appKey] ("KavachKid" / "KavachFamily"), or null if missing or malformed. */
    fun parse(json: String, appKey: String): AppUpdate? = try {
        val root = JSONObject(json)
        val version = root.optString("version")
        val app = root.optJSONObject("android")?.optJSONObject(appKey)
        val url = app?.optString("url").orEmpty()
        val sha = app?.optString("sha256").orEmpty()
        if (app == null || Versions.parse(version) == null || !url.startsWith(ASSET_PREFIX) || !SHA256.matches(sha)) null
        else AppUpdate(version, url, sha.lowercase())
    } catch (e: Exception) {
        null
    }
}
