package com.example.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CodCashParsingTest {

    @Test
    fun parseMadToCentimes_handlesValidDecimalAndCommaFormats() {
        assertEquals(12050L, parseMadToCentimes("120.5"))
        assertEquals(12050L, parseMadToCentimes("120,50"))
        assertEquals(12050L, parseMadToCentimes("  120.50  "))
        assertEquals(0L, parseMadToCentimes("0"))
        assertEquals(0L, parseMadToCentimes("0.00"))
        assertEquals(4505L, parseMadToCentimes("45,05"))
    }

    @Test
    fun parseMadToCentimes_rejectsInvalidInputsAndExtraDecimals() {
        assertNull(parseMadToCentimes("120.505"))
        assertNull(parseMadToCentimes("abc"))
        assertNull(parseMadToCentimes(""))
        assertNull(parseMadToCentimes("   "))
        assertNull(parseMadToCentimes("-10"))
        assertNull(parseMadToCentimes("12.3.4"))
        assertNull(parseMadToCentimes(".50"))
    }

    @Test
    fun formatCentimesToMadExact_formatsWithoutFloatingPoint() {
        assertEquals("120.50 MAD", formatCentimesToMadExact(12050L))
        assertEquals("0.00 MAD", formatCentimesToMadExact(0L))
        assertEquals("-5.00 MAD", formatCentimesToMadExact(-500L))
        assertEquals("12.05 MAD", formatCentimesToMadExact(1205L))
    }
}
