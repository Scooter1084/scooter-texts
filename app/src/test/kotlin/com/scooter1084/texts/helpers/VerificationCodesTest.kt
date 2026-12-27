package com.scooter1084.texts.helpers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VerificationCodesTest {
    @Test
    fun findsCommonSignInCodes() {
        assertEquals("771204", VerificationCodes.find("Your verification code is 771204"))
        assertEquals("4821", VerificationCodes.find("4821 is your login code. Don't share it."))
    }

    @Test
    fun picksTheCodeNotOtherNumbers() {
        assertEquals("839201", VerificationCodes.find("Card ending in 4321: your verification code is 839201"))
        assertEquals("839201", VerificationCodes.find("Your code is 839201 for the card ending 4321"))
        assertEquals("482913", VerificationCodes.find("Order #55821. Your security code: 482913"))
        assertEquals("123456", VerificationCodes.find("Your code is 123-456"))
    }

    @Test
    fun findsCodesWithALetterPrefix() {
        assertEquals("582914", VerificationCodes.find("G-582914 is your Google verification code."))
    }

    @Test
    fun ignoresPhoneNumbersWithDashes() {
        assertNull(VerificationCodes.find("Your pin reset line is 555-0100"))
    }

    @Test
    fun ignoresOrdinaryTexts() {
        assertNull(VerificationCodes.find("See you at 5 for dinner"))
        assertNull(VerificationCodes.find("Call me at 555 0100"))
    }
}
