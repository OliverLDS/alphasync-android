package com.alphasync.android

import java.math.BigDecimal
import java.text.NumberFormat
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ResearchBriefFormatTest {
    private val format = NumberFormat.getNumberInstance(Locale.US).apply {
        minimumFractionDigits = 2
        maximumFractionDigits = 2
    }

    @Test
    fun formatsObservationMagnitudesAndUnits() {
        assertEquals("3.73%", value(3.73291, "%"))
        assertEquals("-3.73%", value(-3.73291, "%"))
        assertEquals("1,903.00 billion USD", value(1903.0, "billion USD"))
    }

    @Test
    fun signsNonzeroChangesAndNormalizesRoundedZero() {
        assertEquals("+0.12 pp", value(0.122, "pp", signed = true))
        assertEquals("-0.12 pp", value(-0.122, "pp", signed = true))
        assertEquals("+0.12%", value(0.122, "%", signed = true))
        assertEquals("0.00 pp", value(-0.004, "pp", signed = true))
        assertEquals("0.00 pp", value(0.004, "pp", signed = true))
        assertEquals("0.00%", value(-0.0, "%"))
    }

    @Test
    fun usesOneUsdScaleForBothObservationsAndChange() {
        val row = brief("USD trillions", 0.006683, 0.001349, 0.005334)
        val display = formatResearchBriefRow(row, format)
        assertEquals("WALCL (\$bn)", display.title)
        assertEquals("WALCL, billions of U.S. dollars", display.spokenTitle)
        assertEquals("6.68\n2026-12-01", display.latest)
        assertEquals("1.35\n2026-11-01", display.previous)
        assertEquals("+5.33", display.change)
        assertEquals(0.005334, row.change!!, 0.0)
        assertEquals("WALCL (\$tn)", formatResearchBriefRow(brief("USD trillions", 0.9, -2.0, 2.9), format).title)
        val millions = formatResearchBriefRow(brief("USD trillions", 0.000091, null, null), format)
        assertEquals("WALCL (\$mn)", millions.title)
        assertEquals("91.00\n2026-12-01", millions.latest)
        assertNull(millions.previous)
        assertNull(millions.change)
    }

    @Test
    fun preservesBasisPointsIndexBetaAndUnknownUnits() {
        val cases = listOf(
            Triple("basis points", "bp", "basis points"),
            Triple("thousands", "k", "thousands"),
            Triple("index (base 100)", "base 100", "index with base 100"),
            Triple("standardized beta", "beta", "standardized beta"),
            Triple("z-score average", "z-score average", null),
        )
        for ((raw, compact, spoken) in cases) {
            val display = formatResearchBriefRow(brief(raw, 2.0, 1.0, 1.0), format)
            assertEquals("WALCL ($compact)", display.title)
            assertEquals(spoken?.let { "WALCL, $it" }, display.spokenTitle)
            assertEquals("+1.00", display.change)
        }
        val percent = formatResearchBriefRow(brief("%", 3.732, 3.61, 0.122).copy(changeUnit = "percentage points"), format)
        assertEquals("3.73%\n2026-12-01", percent.latest)
        assertEquals("+0.12 pp", percent.change)
        assertEquals("+0.12 percentage points", percent.spokenChange)
        val differentUnits = formatResearchBriefRow(
            brief("z-score average", 2.0, 1.0, 1.0).copy(changeUnit = "z-score points"), format,
        )
        assertEquals("+1.00 z-score points", differentUnits.change)
    }

    @Test
    fun currencyUnitsStayDistinctAcrossBriefsAndCharts() {
        val housing = formatResearchBriefRow(brief("USD billions", 246.7, 100.0, 146.7), format)
        assertEquals("WALCL (\$bn)", housing.title)
        assertEquals("246.70\n2026-12-01", housing.latest)
        val flows = formatResearchBriefRow(brief("EUR trillions", 0.45, 0.32, 0.13), format)
        assertEquals("WALCL (€bn)", flows.title)
        assertEquals("WALCL, billions of euros", flows.spokenTitle)
        assertEquals("450.00\n2026-12-01", flows.latest)
        assertEquals("+130.00", flows.change)
        assertEquals("€bn", formatResearchPanelAxis(0.32, 0.45, "EUR trillions").unit)
        assertEquals("\$tn", formatResearchPanelAxis(1100.0, 2400.0, "USD billions").unit)
        assertEquals("index pts", formatResearchPanelAxis(100.0, 170.0, "index points").unit)
    }

    @Test
    fun prefersAReportedRelativeChangeInPercentUnits() {
        val row = brief("USD trillions", 0.006683, 0.001349, 0.005334)
        assertEquals("+12.34%", formatResearchBriefRow(row.copy(relativeChangePct = 12.34), format).change)
        val negative = row.copy(relativeChangePct = -7.41, change = null)
        assertEquals("-7.41%", formatResearchBriefRow(negative, format).change)
        assertEquals("0.00%", formatResearchBriefRow(row.copy(relativeChangePct = 0.0), format).change)
        assertEquals("+5.33", formatResearchBriefRow(row, format).change)
    }

    @Test
    fun keepsAxisEndpointsCompactAndDistinctAtDifferentMagnitudes() {
        val dollars = formatResearchPanelAxis(-0.154822, 0.171927, "USD trillions")
        assertEquals("\$bn", dollars.unit)
        assertEquals("-155", dollars.low)
        assertEquals("172", dollars.high)
        val assets = formatResearchPanelAxis(-0.096208, 0.114967, "USD trillions")
        assertEquals("-97", assets.low)
        assertEquals("115", assets.high)
        assertEquals(0.792f / 212f, assets.position(0f), 0.00001f)
        assertEquals(211.967f / 212f, assets.position(1f), 0.00001f)
        val close = formatResearchPanelAxis(1.00000001, 1.00000002, "%")
        assertEquals("1.00000001", close.baseline)
        assertEquals(-8, close.exponent)
        assertEquals("0", close.low)
        assertEquals("1", close.high)
        val tiny = formatResearchPanelAxis(-2e-30, 4e-30, "%")
        assertEquals(-30, tiny.exponent)
        assertEquals("-2", tiny.low)
        assertEquals("4", tiny.high)
        val constant = formatResearchPanelAxis(0.0, 0.0, "index (base 100)")
        assertEquals("0", constant.high)
        assertNull(constant.low)
        assertEquals(0.5f, constant.position(0.5f), 0f)
        val narrowFlat = formatResearchPanelAxis(2.71828, 2.71828, "%")
        assertEquals("2.718", narrowFlat.low)
        assertEquals("2.719", narrowFlat.high)
        assertEquals(0.28f, narrowFlat.position(0.5f), 0.00001f)
        val extreme = formatResearchPanelAxis(-Double.MAX_VALUE, Double.MAX_VALUE, "unknown")
        assertNotEquals(extreme.high, extreme.low)
        assertTrue(extreme.high.length <= 8)
        assertTrue(extreme.low!!.length <= 8)
    }

    private fun value(value: Double, unit: String, signed: Boolean = false): String =
        formatResearchBriefValue(format, BigDecimal.valueOf(value), unit, signed)

    private fun brief(unit: String, latest: Double?, previous: Double?, change: Double?) = BriefRow(
        "WALCL",
        unit,
        unit,
        "Example",
        latest?.let { BriefObservation("2026-12-01", it) },
        previous?.let { BriefObservation("2026-11-01", it) },
        change,
    )
}
