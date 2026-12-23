package com.scooter1084.texts.helpers

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LateScheduledTextTest {
    private val due = 1_800_000_000_000L
    private val minute = 60_000L

    @Test
    fun onTimeOrALittleLateStillSends() {
        assertFalse(LateScheduledText.isTooLate(due, due))
        assertFalse(LateScheduledText.isTooLate(due, due + 5 * minute))
        assertFalse(LateScheduledText.isTooLate(due, due + 15 * minute))
    }

    @Test
    fun badlyLateIsHeld() {
        assertTrue(LateScheduledText.isTooLate(due, due + 16 * minute))
        assertTrue(LateScheduledText.isTooLate(due, due + 3 * 24 * 60 * minute))
    }
}
