package com.scooter1084.texts.helpers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoReplyRulesTest {
    private fun at(hour: Int, minute: Int = 0) = hour * 60 + minute

    @Test
    fun daytimeHours() {
        val start = at(9)
        val end = at(17)
        assertFalse(AutoReply.isWithinHours(at(8, 59), start, end))
        assertTrue(AutoReply.isWithinHours(at(9), start, end))
        assertTrue(AutoReply.isWithinHours(at(16, 59), start, end))
        assertFalse(AutoReply.isWithinHours(at(17), start, end))
    }

    @Test
    fun overnightHours() {
        val start = at(22)
        val end = at(7)
        assertTrue(AutoReply.isWithinHours(at(23, 30), start, end))
        assertTrue(AutoReply.isWithinHours(at(0), start, end))
        assertTrue(AutoReply.isWithinHours(at(6, 59), start, end))
        assertFalse(AutoReply.isWithinHours(at(7), start, end))
        assertFalse(AutoReply.isWithinHours(at(12), start, end))
    }

    @Test
    fun dateRangeIncludesTheWholeLastDay() {
        val day = 24 * 60 * 60 * 1000L
        val from = 100 * day
        val until = 102 * day
        assertFalse(AutoReply.isWithinDays(from - 1, from, until))
        assertTrue(AutoReply.isWithinDays(from, from, until))
        assertTrue(AutoReply.isWithinDays(until + day - 1, from, until))
        assertFalse(AutoReply.isWithinDays(until + day, from, until))
        assertFalse(AutoReply.isWithinDays(from, 0, 0))
    }

    @Test
    fun phoneNumbersCompareByTheirLastTenDigits() {
        assertEquals("5550100123", AutoReply.digits("+1 (555) 010-0123"))
        assertEquals(AutoReply.digits("15550100123"), AutoReply.digits("555-010-0123"))
    }
}
