package com.krishna.kavach.update

import org.json.JSONArray
import org.json.JSONObject

/** One published version (Settings → Updates → Other versions). */
data class ReleaseInfo(val version: String, val tag: String, val publishedAt: String?)

/** One app's update as listed in latest.json. */
data class AppUpdate(val version: String, val url: String, val sha256: String)

/**
 * latest.json, published by the release workflow. The Kavach repo is public, so the
 * apps read updates from its own GitHub Releases. Every release claude-v<x.y.z> carries
 * the app files and its own latest.json; the workflow also copies the newest latest.json
 * to the fixed release "claude-feed", which is what "Check for updates" reads (a fixed
 * address, so the parallel v* releases in the same repo can never displace it):
 * { "version": "1.10.0", "android": { "KavachKid": { "url": "...", "sha256": "..." }, ... }, "windows": { ... } }
 */
object UpdateManifest {

    const val REPO = "krishnabhunia/kavach-android-windows-app"
    const val FEED_TAG = "claude-feed"

    /** Downloads are only accepted from the Kavach repo's own release assets. */
    const val ASSET_PREFIX = "https://github.com/$REPO/releases/download/"

    const val FEED_URL = "$ASSET_PREFIX$FEED_TAG/latest.json"

    /** Every published version; unauthenticated GitHub API (60 calls an hour is plenty). */
    const val RELEASES_API = "https://api.github.com/repos/$REPO/releases?per_page=100"

    /** The releases list names every file of up to 100 releases, so it is far larger than one feed. */
    const val MAX_LIST_BYTES = 4 * 1024 * 1024

    private val SHA256 = Regex("^[0-9a-fA-F]{64}$")
    private val TAG_RE = Regex("^claude-v(\\d+\\.\\d+(?:\\.\\d+)?)$")
    private val SEGMENT = Regex("^[A-Za-z0-9._-]+$")

    /** latest.json of one release (each release carries its own feed). */
    fun tagFeedUrl(tag: String): String = ASSET_PREFIX + tag + "/latest.json"

    /**
     * (tag, file name) when [url] is a release asset of the Kavach repo
     * (https://github.com/<repo>/releases/download/<tag>/<name>), else null.
     * Owner and repo compare without case (GitHub does the same). Exactly two plain
     * path segments are allowed after the prefix, so "..", an encoded slash, a query
     * or a fragment can never point the download elsewhere.
     */
    fun assetParts(url: String): Pair<String, String>? {
        if (url.length <= ASSET_PREFIX.length || !url.startsWith(ASSET_PREFIX, ignoreCase = true)) return null
        val parts = url.substring(ASSET_PREFIX.length).split("/")
        if (parts.size != 2) return null
        if (parts.any { !SEGMENT.matches(it) || it == "." || it == ".." }) return null
        return parts[0] to parts[1]
    }

    /**
     * GitHub releases list -> published claude-v<x.y[.z]> versions, newest first.
     * Only releases that carry their own latest.json count: releases up to 1.19.0
     * hold only the zip and cannot be installed from inside the app, so they are
     * not offered.
     */
    fun parseReleases(json: String): List<ReleaseInfo> = try {
        val arr = JSONArray(json)
        (0 until arr.length()).mapNotNull { i ->
            val r = arr.optJSONObject(i) ?: return@mapNotNull null
            if (r.optBoolean("draft")) return@mapNotNull null
            val tag = r.optString("tag_name")
            val m = TAG_RE.matchEntire(tag) ?: return@mapNotNull null
            val assets = r.optJSONArray("assets") ?: return@mapNotNull null
            val hasFeed = (0 until assets.length()).any { assets.optJSONObject(it)?.optString("name") == "latest.json" }
            if (!hasFeed) return@mapNotNull null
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
        val asset = assetParts(url)
        // The file must be an APK in this version's own release, never in another tag of the repo.
        if (app == null || Versions.parse(version) == null || asset == null || !SHA256.matches(sha) ||
            asset.first != "claude-v$version" || !asset.second.endsWith(".apk")
        ) null
        else AppUpdate(version, url, sha.lowercase())
    } catch (e: Exception) {
        null
    }
}
