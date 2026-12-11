package com.krishna.kavach.update

import org.json.JSONObject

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

    private val SHA256 = Regex("^[0-9a-fA-F]{64}$")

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
