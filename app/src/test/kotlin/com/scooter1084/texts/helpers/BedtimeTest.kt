package com.scooter1084.texts.helpers

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BedtimeTest {
    private fun at(hour: Int, minute: Int = 0) = hour * 60 + minute

    @Test
    fun overnightQuietTimeCrossesMidnight() {
        val start = at(22)
        val end = at(7)
        assertTrue(Bedtime.inQuietTime(at(22), start, end))
        assertTrue(Bedtime.inQuietTime(at(23, 59), start, end))
        assertTrue(Bedtime.inQuietTime(at(0), start, end))
        assertTrue(Bedtime.inQuietTime(at(6, 59), start, end))
        assertFalse(Bedtime.inQuietTime(at(7), start, end))
        assertFalse(Bedtime.inQuietTime(at(12), start, end))
        assertFalse(Bedtime.inQuietTime(at(21, 59), start, end))
    }

    @Test
    fun quietTimeWithinOneDay() {
        val start = at(13)
        val end = at(15)
        assertTrue(Bedtime.inQuietTime(at(13), start, end))
        assertTrue(Bedtime.inQuietTime(at(14, 30), start, end))
        assertFalse(Bedtime.inQuietTime(at(15), start, end))
        assertFalse(Bedtime.inQuietTime(at(12, 59), start, end))
    }

    @Test
    fun theSameStartAndEndIsNeverQuiet() {
        assertFalse(Bedtime.inQuietTime(at(22), at(22), at(22)))
        assertFalse(Bedtime.inQuietTime(at(3), at(22), at(22)))
    }
}
