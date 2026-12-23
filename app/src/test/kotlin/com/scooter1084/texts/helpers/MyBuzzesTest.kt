package com.scooter1084.texts.helpers

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MyBuzzesTest {
    @Test
    fun tapsBecomeBuzzesAndPauses() {
        val pattern = MyBuzzes.patternFrom(listOf(0L to 200L, 500L to 600L))
        assertArrayEquals(longArrayOf(0, 200, 300, 100), pattern)
    }

    @Test
    fun tinyTapsAndGapsAreMadeLongEnoughToFeel() {
        val pattern = MyBuzzes.patternFrom(listOf(0L to 5L, 10L to 20L))
        assertArrayEquals(longArrayOf(0, MyBuzzes.SHORTEST_BUZZ, MyBuzzes.SHORTEST_GAP, MyBuzzes.SHORTEST_BUZZ), pattern)
    }

    @Test
    fun noTapsMeansNoBuzz() {
        assertEquals(0, MyBuzzes.patternFrom(emptyList()).size)
    }

    @Test
    fun aBuzzNeverRunsTooLong() {
        val pattern = MyBuzzes.patternFrom(listOf(0L to 20_000L, 21_000L to 22_000L))
        assertTrue(MyBuzzes.lengthOf(pattern) <= MyBuzzes.LONGEST_MILLIS)
    }

    @Test
    fun builtInBuzzesAreNotMine() {
        assertTrue(!MyBuzzes.isMine(PersonSounds.BUZZ_SOS))
        assertTrue(MyBuzzes.isMine(MyBuzzes.FIRST_ID))
    }
}
