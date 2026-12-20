package com.krishna.kavach.kid.capture

import org.junit.Assert.assertEquals
import org.junit.Test

class CaptureMapperTest {

    @Test
    fun callTypesMapToLabels() {
        assertEquals("in", CallMapper.type(1))
        assertEquals("out", CallMapper.type(2))
        assertEquals("missed", CallMapper.type(3))
        assertEquals("voicemail", CallMapper.type(4))
        assertEquals("rejected", CallMapper.type(5))
        assertEquals("blocked", CallMapper.type(6))
    }

    @Test
    fun unknownCallTypeIsOther() {
        assertEquals("other", CallMapper.type(0))
        assertEquals("other", CallMapper.type(99))
    }

    @Test
    fun batteryPercentComputesFromLevelAndScale() {
        assertEquals(82, BatteryReader.percent(82, 100))
        assertEquals(50, BatteryReader.percent(500, 1000))
        assertEquals(0, BatteryReader.percent(0, 100))
    }

    @Test
    fun batteryPercentGuardsBadValues() {
        assertEquals(-1, BatteryReader.percent(-1, 100))
        assertEquals(-1, BatteryReader.percent(50, 0))
        assertEquals(-1, BatteryReader.percent(50, -1))
    }
}
