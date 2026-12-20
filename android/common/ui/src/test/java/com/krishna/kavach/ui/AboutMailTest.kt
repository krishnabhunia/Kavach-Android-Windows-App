package com.krishna.kavach.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Date
import java.util.TimeZone

class AboutMailTest {
    @Test fun subjectUsesTypeOrFeedback() {
        assertEquals("[Kavach Kid 1.11.0] Bug", AboutMail.subject("Kavach Kid", "1.11.0", "Bug"))
        assertEquals("[Kavach Kid 1.11.0] Feedback", AboutMail.subject("Kavach Kid", "1.11.0", "Other"))
    }

    @Test fun bodyHasContextBlockAndNoPersonalData() {
        val b = AboutMail.body("Kavach Family", "1.11.0", 1011000, "Error", "12-Dec-2026 10:00 Asia/Kolkata", "Google Pixel 7", "14 (API 34)", "en-IN")
        assertTrue(b.startsWith("\n\n\n-----"))
        assertTrue(b.contains("Version: 1.11.0 (1011000)"))
        assertTrue(b.contains("Report type: Error"))
        assertTrue(b.contains("Device: Google Pixel 7"))
        assertTrue(!b.contains("@"))
    }

    @Test fun whenTextFormat() {
        val utc = TimeZone.getTimeZone("UTC")
        assertEquals("12-Dec-2026 06:30 UTC", AboutMail.whenText(Date(1797057000000L), utc))
    }
}
