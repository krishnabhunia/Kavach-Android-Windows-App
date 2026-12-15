package com.krishna.kavach.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateLogicTest {

    @Test
    fun versions_compareAsNumbersNotDecimals() {
        assertTrue(Versions.isNewer("1.10.0", "1.9.0"))
        assertTrue(Versions.isNewer("1.7", "1.6.2"))
        assertTrue(Versions.isNewer("2.0.0", "1.99.9"))
        assertFalse(Versions.isNewer("1.9.0", "1.9"))
        assertFalse(Versions.isNewer("1.8.0", "1.9.0"))
        assertFalse(Versions.isNewer("junk", "1.0.0"))
        assertTrue(Versions.isNewer("1.0.0", "junk"))
        assertEquals(listOf(1, 10, 0), Versions.parse("1.10.0-beta.5"))
        assertNull(Versions.parse("1"))
        assertNull(Versions.parse("1.2.3.4"))
    }

    private val sha = "a".repeat(64)
    private fun feed(url: String = UpdateManifest.ASSET_PREFIX + "claude-v1.10.0/KavachKid_1.10.0.apk", hash: String = sha, version: String = "1.10.0") =
        """{"version":"$version","android":{"KavachKid":{"url":"$url","sha256":"$hash"}},"windows":{}}"""

    @Test
    fun manifest_parsesTheAppEntry() {
        val u = UpdateManifest.parse(feed(hash = "A".repeat(64)), "KavachKid")!!
        assertEquals("1.10.0", u.version)
        assertEquals(sha, u.sha256)
        assertNull(UpdateManifest.parse(feed(), "KavachFamily"))
    }

    @Test
    fun manifest_rejectsForeignUrlsBadHashesAndJunk() {
        assertNull(UpdateManifest.parse(feed(url = "https://evil.example/KavachKid.apk"), "KavachKid"))
        assertNull(UpdateManifest.parse(feed(url = "http://github.com/krishnabhunia/kavach-android-windows-app/releases/download/claude-v1.10.0/x.apk"), "KavachKid"))
        assertNull(UpdateManifest.parse(feed(url = "https://github.com/krishnabhunia/kavach-releases/releases/download/claude-v1.10.0/x.apk"), "KavachKid"))
        assertNull(UpdateManifest.parse(feed(hash = "abc"), "KavachKid"))
        assertNull(UpdateManifest.parse(feed(version = "latest"), "KavachKid"))
        assertNull(UpdateManifest.parse("not json", "KavachKid"))
        // Not an APK, or a file from another release of the same repo.
        assertNull(UpdateManifest.parse(feed(url = UpdateManifest.ASSET_PREFIX + "claude-v1.10.0/KavachKid_1.10.0.exe"), "KavachKid"))
        assertNull(UpdateManifest.parse(feed(url = UpdateManifest.ASSET_PREFIX + "v1.6.0/KavachKid_1.10.0.apk"), "KavachKid"))
        assertNull(UpdateManifest.parse(feed(url = UpdateManifest.ASSET_PREFIX + "claude-v1.9.0/KavachKid_1.9.0.apk"), "KavachKid"))
    }

    @Test
    fun feed_livesInThePublicKavachRepo_atAFixedAddress() {
        assertEquals("https://github.com/krishnabhunia/kavach-android-windows-app/releases/download/", UpdateManifest.ASSET_PREFIX)
        assertEquals(UpdateManifest.ASSET_PREFIX + "claude-feed/latest.json", UpdateManifest.FEED_URL)
        assertTrue(UpdateManifest.RELEASES_API.startsWith("https://api.github.com/repos/krishnabhunia/kavach-android-windows-app/releases"))
        assertEquals(UpdateManifest.ASSET_PREFIX + "claude-v1.10.0/latest.json", UpdateManifest.tagFeedUrl("claude-v1.10.0"))
    }

    @Test
    fun assetParts_acceptsOnlyTagAndNameInsideTheKavachRepo() {
        val p = UpdateManifest.ASSET_PREFIX
        assertEquals("claude-v1.10.0" to "a.apk", UpdateManifest.assetParts(p + "claude-v1.10.0/a.apk"))
        // GitHub writes the repo as Kavach-Android-Windows-App; owner and repo compare without case.
        assertEquals(
            "claude-v1.10.0" to "a.apk",
            UpdateManifest.assetParts("https://github.com/krishnabhunia/Kavach-Android-Windows-App/releases/download/claude-v1.10.0/a.apk")
        )
        listOf(
            "https://github.com/someone-else/kavach-android-windows-app/releases/download/claude-v1.10.0/a.apk",
            p + "../../../../evil/repo/releases/download/t/a.apk",
            p + "claude-v1.10.0/../a.apk",
            p + "claude-v1.10.0/a.apk?x=1",
            p + "claude-v1.10.0/a.apk#x",
            p + "claude-v1.10.0/sub/a.apk",
            p + "claude-v1.10.0/",
            p + "a.apk",
            p,
            ""
        ).forEach { assertNull(it, UpdateManifest.assetParts(it)) }
    }

    @Test
    fun releases_onlyPublishedClaudeTagsWithAFeed_newestFirst() {
        val feed = """"assets":[{"name":"Kavach_Claude.zip"},{"name":"latest.json"}]"""
        val json = """[
          {"tag_name":"claude-v1.19.1","published_at":"2026-12-15T10:00:00Z",$feed},
          {"tag_name":"claude-v1.20.0","published_at":"2026-12-16T10:00:00Z",$feed},
          {"tag_name":"claude-v1.19.0","assets":[{"name":"Kavach_Claude_1.19.0.zip"}]},
          {"tag_name":"claude-v1.18.0"},
          {"tag_name":"claude-v1.21.0","draft":true,$feed},
          {"tag_name":"claude-feed","prerelease":true,"assets":[{"name":"latest.json"}]},
          {"tag_name":"v2.0.0",$feed},
          {"tag_name":"claude-v1.19.2",$feed}
        ]"""
        val list = UpdateManifest.parseReleases(json)
        assertEquals(listOf("1.20.0", "1.19.2", "1.19.1"), list.map { it.version })
        assertEquals("2026-12-16T10:00:00Z", list[0].publishedAt)
        assertNull(list[1].publishedAt)
        assertTrue(UpdateManifest.parseReleases("{}").isEmpty())
        assertTrue(UpdateManifest.parseReleases("junk").isEmpty())
    }
}
