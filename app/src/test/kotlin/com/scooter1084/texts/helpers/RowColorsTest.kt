package com.scooter1084.texts.helpers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A chat's own color must never make its row hard to read, in a light or a dark app. */
class RowColorsTest {
    private val backgrounds = listOf(
        0xFFFFFFFF.toInt(), // white
        0xFFFAFAFA.toInt(), // light
        0xFF121212.toInt(), // dark
        0xFF000000.toInt(), // black
        0xFF1C1B1F.toInt(), // dark gray
    )
    private val usualTexts = listOf(0xFF000000.toInt(), 0xFF333333.toInt(), 0xFFFFFFFF.toInt(), 0xFFE0E0E0.toInt())
    private val extraColors = listOf(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0xFF808080.toInt(), 0xFFFFFF00.toInt(), 0xFF0000FF.toInt())

    @Test
    fun wordsAndNamesStayReadableOnEveryColor() {
        for (background in backgrounds) for (color in RowColors.CHOICES + extraColors) for (unread in listOf(false, true)) {
            val fill = RowColors.fill(background, color, unread)
            for (usual in usualTexts) {
                val words = RowColors.words(fill, usual)
                assertTrue("words on ${hex(fill)}", RowColors.contrast(words, fill) >= 4.5)
            }
            val name = RowColors.name(fill, color)
            assertTrue("name ${hex(name)} on ${hex(fill)}", RowColors.contrast(name, fill) >= 3.0)
        }
    }

    @Test
    fun aFadeOfTwoColorsStaysReadableOnBothEnds() {
        for (background in backgrounds) for (first in RowColors.CHOICES) for (second in RowColors.CHOICES) {
            val fills = listOf(RowColors.fill(background, first, false), RowColors.fill(background, second, false))
            for (usual in usualTexts) {
                val words = RowColors.words(fills, usual)
                for (fill in fills) assertTrue("words ${hex(words)} on ${hex(fill)}", RowColors.contrast(words, fill) >= 4.5)
            }
            val name = RowColors.name(fills, first)
            for (fill in fills) assertTrue("name ${hex(name)} on ${hex(fill)}", RowColors.contrast(name, fill) >= 3.0)
        }
    }

    @Test
    fun theUsualTextColorStaysWhenItReadsWell() {
        val fill = RowColors.fill(0xFFFFFFFF.toInt(), 0xFF29B6F6.toInt(), unread = false)
        assertEquals(0xFF000000.toInt(), RowColors.words(fill, 0xFF000000.toInt()))
    }

    @Test
    fun mixingGoesFromOneColorToTheOther() {
        assertEquals(0xFF000000.toInt(), RowColors.mix(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0f))
        assertEquals(0xFFFFFFFF.toInt(), RowColors.mix(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 1f))
        assertEquals(0xFF808080.toInt(), RowColors.mix(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0.5f))
    }

    @Test
    fun blackAndWhiteAreFarthestApart() {
        assertEquals(21.0, RowColors.contrast(0xFF000000.toInt(), 0xFFFFFFFF.toInt()), 0.01)
    }

    private fun hex(color: Int) = String.format("#%08X", color)
}
