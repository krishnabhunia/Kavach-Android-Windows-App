package com.krishna.kavach.update

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Blocking network calls for updates. Call from a background thread only. */
object UpdateClient {

    private const val TIMEOUT_MS = 20_000
    private const val MAX_MANIFEST_BYTES = 64 * 1024

    private fun open(url: String, userAgent: String): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = TIMEOUT_MS
        c.readTimeout = TIMEOUT_MS
        c.instanceFollowRedirects = true   // GitHub redirects release assets to its download host (https -> https)
        c.setRequestProperty("User-Agent", userAgent)
        val code = c.responseCode
        if (code !in 200..299) {
            c.disconnect()
            throw IOException(if (code == 404) "no update feed published yet" else "update server answered HTTP $code")
        }
        return c
    }

    fun fetchManifest(userAgent: String): String = fetchText(UpdateManifest.FEED_URL, userAgent, MAX_MANIFEST_BYTES)

    fun fetchText(url: String, userAgent: String, maxBytes: Int = MAX_MANIFEST_BYTES * 8): String {
        val c = open(url, userAgent)
        try {
            val out = java.io.ByteArrayOutputStream()
            c.inputStream.use { input ->
                val buf = ByteArray(8 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    if (out.size() > maxBytes) throw IOException("the server's answer is too large")
                }
            }
            return out.toString("UTF-8")
        } finally {
            c.disconnect()
        }
    }

    /** Downloads [update] to [dest]; deletes it and throws if the SHA-256 does not match. */
    fun download(update: AppUpdate, dest: File, userAgent: String) {
        dest.parentFile?.mkdirs()
        val digest = MessageDigest.getInstance("SHA-256")
        val c = open(update.url, userAgent)
        try {
            c.inputStream.use { input ->
                dest.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        digest.update(buf, 0, n)
                        out.write(buf, 0, n)
                    }
                }
            }
        } finally {
            c.disconnect()
        }
        val got = digest.digest().joinToString("") { "%02x".format(it) }
        if (got != update.sha256) {
            dest.delete()
            throw IOException("downloaded file failed its checksum - try again")
        }
    }
}
