package com.krishna.kavach.family

import com.krishna.kavach.family.data.SmsItem
import com.krishna.kavach.family.data.SmsThreads
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import com.krishna.kavach.family.data.SmsFormat
import org.junit.Test
import java.util.Locale
import java.util.TimeZone

class SmsThreadsTest {

    private fun sms(id: String, address: String, type: String, ts: Long?, body: String = id) =
        SmsItem(id, address, body, type, ts)

    @Test
    fun key_groupsSameContactHoweverWritten() {
        assertEquals(SmsThreads.key("+91 98000 00000"), SmsThreads.key("09800000000"))
        assertEquals("n:9800000000", SmsThreads.key("+919800000000"))
        assertEquals(SmsThreads.key("VM-HDFCBK"), SmsThreads.key("AX-HDFCBK-S"))
        assertEquals("s:hdfcbk", SmsThreads.key("HDFCBK"))
        assertEquals("unknown", SmsThreads.key(""))
        assertEquals("unknown", SmsThreads.key(null))
        assertNotEquals(SmsThreads.key("12345"), SmsThreads.key("54321"))
    }

    @Test
    fun group_newestThreadFirst_messagesOldestFirst_pendingIsNewest() {
        val threads = SmsThreads.group(
            listOf(
                sms("a", "+919800000000", "in", 1000),
                sms("b", "09800000000", "out", 3000),
                sms("c", "VM-HDFCBK", "in", 2000),
                sms("d", "AX-HDFCBK", "in", null)
            )
        )
        assertEquals(2, threads.size)
        assertEquals("s:hdfcbk", threads[0].key)
        assertEquals(listOf("c", "d"), threads[0].messages.map { it.id })
        assertEquals("AX-HDFCBK", threads[0].address)
        assertEquals("n:9800000000", threads[1].key)
        assertEquals(listOf("a", "b"), threads[1].messages.map { it.id })
        assertEquals(2, threads[1].count)
        assertEquals(emptyList<Any>(), SmsThreads.group(emptyList()))
    }

    @Test
    fun snippet_collapsesWhitespace_marksSent_truncates() {
        assertEquals("a b", SmsThreads.snippet(sms("x", "1", "in", 1, "a\n b")))
        assertEquals("Sent: ok", SmsThreads.snippet(sms("x", "1", "out", 1, "ok")))
        assertEquals("xxxxxxxxx…", SmsThreads.snippet(sms("x", "1", "in", 1, "x".repeat(80)), 10))
        assertEquals("", SmsThreads.snippet(null))
    }

    @Test
    fun day_formatsDateOrToday() {
        val utc = TimeZone.getTimeZone("UTC")
        assertEquals("11 Dec 2026", SmsFormat.day(1_796_947_200_000L, utc, Locale.ENGLISH))
        assertEquals("Today", SmsFormat.day(null, utc, Locale.ENGLISH))
    }
}
