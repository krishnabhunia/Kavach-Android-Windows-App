package com.krishna.kavach.family.data

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** One SMS row as the parent sees it. ts is epoch millis, null while the server time is pending. */
data class SmsItem(
    val id: String,
    val address: String,
    val body: String,
    val type: String,
    val ts: Long?
)

/** Pure formatting helpers for the SMS list (unit-tested, no Android types). */
object SmsFormat {

    /** "in" -> received, "out" -> sent; anything else is shown as-is. */
    fun direction(type: String): String = when (type) {
        "in" -> "Received from"
        "out" -> "Sent to"
        else -> "SMS ($type)"
    }

    fun counterpart(address: String): String =
        address.ifBlank { "Unknown number" }

    /** "11 Dec, 14:05" in the given zone; "Just now" while the server timestamp is still pending. */
    fun time(ts: Long?, zone: TimeZone = TimeZone.getDefault(), locale: Locale = Locale.getDefault()): String {
        if (ts == null) return "Just now"
        val fmt = SimpleDateFormat("d MMM, HH:mm", locale)
        fmt.timeZone = zone
        return fmt.format(Date(ts))
    }

    /** Day separator in a conversation: "11 Dec 2026"; "Today" while the server timestamp is pending. */
    fun day(ts: Long?, zone: TimeZone = TimeZone.getDefault(), locale: Locale = Locale.getDefault()): String {
        if (ts == null) return "Today"
        val fmt = SimpleDateFormat("d MMM yyyy", locale)
        fmt.timeZone = zone
        return fmt.format(Date(ts))
    }
}
