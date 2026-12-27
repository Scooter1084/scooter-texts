package com.scooter1084.texts.helpers

import org.junit.Assert.assertEquals
import org.junit.Test

class GroupNamesTest {
    @Test
    fun leavesOutTitles() {
        assertEquals("Jane", GroupNames.firstName("Dr. Jane Smith"))
        assertEquals("Bob", GroupNames.firstName("Mr Bob Jones"))
        assertEquals("Ann", GroupNames.firstName("Mrs. Ann Lee"))
        assertEquals("Mike", GroupNames.firstName("Coach Mike"))
        assertEquals("Smith", GroupNames.firstName("Dr. Smith"))
        assertEquals("Jo", GroupNames.firstName("Prof. Dr. Jo Bauer"))
    }

    @Test
    fun keepsFamilyWordsWithTheName() {
        assertEquals("Aunt Sue", GroupNames.firstName("Aunt Sue Miller"))
        assertEquals("Grandma Jo", GroupNames.firstName("Grandma Jo"))
    }

    @Test
    fun keepsWhatIsNotAName() {
        assertEquals("+1 555-010-0123", GroupNames.firstName("+1 555-010-0123"))
        assertEquals("Mom", GroupNames.firstName("Mom"))
        assertEquals("Mom", GroupNames.firstName("Mom ❤️"))
        assertEquals("Coach", GroupNames.firstName("Coach"))
        assertEquals("Jane", GroupNames.firstName("Smith, Jane"))
    }

    @Test
    fun tellsApartPeopleWithTheSameFirstName() {
        assertEquals(
            listOf("Sam J.", "Sam L.", "Pat"),
            GroupNames.firstNames(listOf("Sam Jones Jr.", "Dr. Sam Lee", "Pat Kim")),
        )
        assertEquals("Jane, Bob, Aunt Sue", GroupNames.label(listOf("Dr. Jane Smith", "Mr. Bob Jones", "Aunt Sue Miller")))
    }
}
