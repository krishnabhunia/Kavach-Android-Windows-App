package com.krishna.kavach.family

import com.krishna.kavach.family.data.PairingCode
import com.krishna.kavach.family.data.SmsFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale
import java.util.Random
import java.util.TimeZone

class FamilyLogicTest {

    @Test
    fun pairingCode_hasFixedLengthAndSafeAlphabet() {
        val rng = Random(42)
        repeat(500) {
            val code = PairingCode.generate(rng)
            assertEquals(PairingCode.LENGTH, code.length)
            assertTrue(code, PairingCode.isValid(code))
        }
    }

    @Test
    fun pairingCode_alphabetHasNoLookAlikes() {
        for (c in "0O1IL") assertFalse("$c should be excluded", c in PairingCode.ALPHABET)
        assertEquals(PairingCode.ALPHABET.uppercase(), PairingCode.ALPHABET)
    }

    @Test
    fun pairingCode_isValidRejectsBadInput() {
        assertFalse(PairingCode.isValid("ABC"))
        assertFalse(PairingCode.isValid("abcdef"))
        assertFalse(PairingCode.isValid("ABCDE0"))
        assertTrue(PairingCode.isValid("ABCDE2"))
    }

    @Test
    fun smsDirection_mapsTypes() {
        assertEquals("Received from", SmsFormat.direction("in"))
        assertEquals("Sent to", SmsFormat.direction("out"))
        assertEquals("SMS (draft)", SmsFormat.direction("draft"))
    }

    @Test
    fun smsCounterpart_fallsBackWhenBlank() {
        assertEquals("Unknown number", SmsFormat.counterpart(""))
        assertEquals("+919800000000", SmsFormat.counterpart("+919800000000"))
    }

    @Test
    fun smsTime_formatsAndHandlesPending() {
        assertEquals("Just now", SmsFormat.time(null))
        // 2026-12-11T08:35:00Z = 14:05 IST
        val ts = 1_796_978_100_000L
        assertEquals("11 Dec, 14:05", SmsFormat.time(ts, TimeZone.getTimeZone("Asia/Kolkata"), Locale.ENGLISH))
    }
}
