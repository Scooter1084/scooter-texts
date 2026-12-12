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
    fun ignoresOrdinaryTexts() {
        assertNull(VerificationCodes.find("See you at 5 for dinner"))
        assertNull(VerificationCodes.find("Call me at 555 0100"))
    }
}
