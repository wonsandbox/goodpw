package com.goodpw

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MasterPinTest {
    @Test
    fun acceptsExactlySixAsciiDigitsIncludingLeadingZeroes() {
        assertTrue(MasterPin.isValid("012345"))
        assertTrue(MasterPin.isValid("000000"))
        assertTrue(MasterPin.isValid(charArrayOf('0', '1', '2', '3', '4', '5')))
    }

    @Test
    fun rejectsWrongLengthAndNonDigitValues() {
        assertFalse(MasterPin.isValid("12345"))
        assertFalse(MasterPin.isValid("1234567"))
        assertFalse(MasterPin.isValid("12a456"))
        assertFalse(MasterPin.isValid("１２３４５６"))
        assertFalse(MasterPin.isValid(charArrayOf('1', '2', '3', '4', '5')))
    }
}
