package io.github.uni404x64.synthkit404.data

import org.junit.Assert.assertEquals
import org.junit.Test

class KeyScaleTest {
    @Test fun parsesCommonSpellings() {
        assertEquals("A" to true, KeyScale.parse("A minor"))
        assertEquals("A" to true, KeyScale.parse("Am"))
        assertEquals("F#" to true, KeyScale.parse("F#m"))
        assertEquals("C" to false, KeyScale.parse("C major"))
        assertEquals("Eb" to false, KeyScale.parse("eb Major"))
        assertEquals("C#" to false, KeyScale.parse("Db major"))
        assertEquals("Bb" to true, KeyScale.parse("A# min"))
    }

    @Test fun blankOrJunkIsAuto() {
        assertEquals(null to false, KeyScale.parse(""))
        assertEquals(null to false, KeyScale.parse("auto"))
        assertEquals(null to false, KeyScale.parse("  "))
    }

    @Test fun meterLabels() {
        assertEquals("3/4", KeyScale.meterLabel("3"))
        assertEquals("4/4", KeyScale.meterLabel("4/4"))
        assertEquals(null, KeyScale.meterLabel(""))
        assertEquals("5 beats", KeyScale.meterLabel("5"))
    }

    @Test fun requestNumbersUseADot() {
        val old = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale.GERMANY)
            assertEquals("3.0", KeyScale.f1(3f))
            assertEquals("0.85", KeyScale.f2(0.85f))
        } finally {
            java.util.Locale.setDefault(old)
        }
    }
}
