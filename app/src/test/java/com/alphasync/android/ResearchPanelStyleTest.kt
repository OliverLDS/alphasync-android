package com.alphasync.android

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ResearchPanelStyleTest {
    @Test
    fun keepsExistingColorsWhenReadableAndAssignsFiveDistinctPatterns() {
        val schemes = listOf(
            lightColorScheme(surface = Color.White, primary = Color(0xFF006B57), secondary = Color(0xFFFFFDFD)),
            darkColorScheme(surface = Color(0xFF192522), primary = Color(0xFF83D8BF), secondary = Color(0xFF1B2522)),
        )
        for (scheme in schemes) {
            val styles = researchPanelStyles(scheme, 5)
            assertEquals(scheme.primary, styles.first().color)
            assertEquals(ResearchPanelPattern.entries, styles.map { it.pattern })
            assertEquals(styles.take(3), researchPanelStyles(scheme, 3))
            for (style in styles) {
                val a = style.color.luminance()
                val b = scheme.surface.luminance()
                assertTrue((maxOf(a, b) + 0.05f) / (minOf(a, b) + 0.05f) >= 4.5f)
            }
        }
    }

    @Test
    fun splitsPathsAtMissingObservationsAndRetainsIsolatedPoints() {
        val start = LocalDate.of(2026, 12, 1)
        val samples = listOf(null, 2.0, 3.0, null, null, 4.0, null, 5.0, 6.0, null)
            .mapIndexed { index, value -> ResearchPanelPoint(start.plusDays(index.toLong()), value) }
        val runs = mutableListOf<List<Double?>>()
        samples.forEachPanelRun { begin, end -> runs += samples.subList(begin, end).map { it.value } }
        assertEquals(listOf(listOf(2.0, 3.0), listOf(4.0), listOf(5.0, 6.0)), runs)
    }
}
