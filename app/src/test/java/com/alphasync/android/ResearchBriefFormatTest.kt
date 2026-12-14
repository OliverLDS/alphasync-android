package com.alphasync.android

import java.text.NumberFormat
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

class ResearchBriefFormatTest {
    private val format = NumberFormat.getNumberInstance(Locale.US).apply {
        minimumFractionDigits = 2
        maximumFractionDigits = 2
    }

    @Test
    fun formatsObservationMagnitudesAndUnits() {
        assertEquals("3.73%", formatResearchBriefValue(format, 3.73291, "%"))
        assertEquals("-3.73%", formatResearchBriefValue(format, -3.73291, "%"))
        assertEquals("1,903.00 billion USD", formatResearchBriefValue(format, 1903.0, "billion USD"))
    }

    @Test
    fun signsNonzeroChangesAndNormalizesRoundedZero() {
        assertEquals("+0.12 pp", formatResearchBriefValue(format, 0.122, "pp", signed = true))
        assertEquals("-0.12 pp", formatResearchBriefValue(format, -0.122, "pp", signed = true))
        assertEquals("+0.12%", formatResearchBriefValue(format, 0.122, "%", signed = true))
        assertEquals("0.00 pp", formatResearchBriefValue(format, -0.004, "pp", signed = true))
        assertEquals("0.00 pp", formatResearchBriefValue(format, 0.004, "pp", signed = true))
        assertEquals("0.00%", formatResearchBriefValue(format, -0.0, "%"))
    }
}
