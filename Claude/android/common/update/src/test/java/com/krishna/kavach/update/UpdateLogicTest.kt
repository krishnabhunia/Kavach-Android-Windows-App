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
        assertNull(UpdateManifest.parse(feed(url = "http://github.com/krishnabhunia/kavach-releases/releases/download/x.apk"), "KavachKid"))
        assertNull(UpdateManifest.parse(feed(hash = "abc"), "KavachKid"))
        assertNull(UpdateManifest.parse(feed(version = "latest"), "KavachKid"))
        assertNull(UpdateManifest.parse("not json", "KavachKid"))
    }

    @Test
    fun releases_onlyPublishedClaudeTags_newestFirst() {
        val json = """[
          {"tag_name":"claude-v1.10.0","published_at":"2026-12-11T10:00:00Z"},
          {"tag_name":"claude-v1.11.0","published_at":"2026-12-12T10:00:00Z"},
          {"tag_name":"claude-v1.9.0","draft":true},
          {"tag_name":"v2.0.0"},
          {"tag_name":"claude-v1.10.1"}
        ]"""
        val list = UpdateManifest.parseReleases(json)
        assertEquals(listOf("1.11.0", "1.10.1", "1.10.0"), list.map { it.version })
        assertEquals("2026-12-12T10:00:00Z", list[0].publishedAt)
        assertNull(list[1].publishedAt)
        assertTrue(UpdateManifest.parseReleases("{}").isEmpty())
        assertTrue(UpdateManifest.parseReleases("junk").isEmpty())
        assertEquals(UpdateManifest.ASSET_PREFIX + "claude-v1.10.0/latest.json", UpdateManifest.tagFeedUrl("claude-v1.10.0"))
    }
}
