package com.alphasync.android

import java.util.zip.GZIPInputStream
import org.json.JSONException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class EquitySeriesTest {
    @Test
    fun readsRealPointAssetsForBothTabs() {
        val repository = StrategyLibraryRepository(
            published = AssetSource { error("Expected an offline fixture") },
            snapshot = AssetSource { path ->
                val compressed = "/curve-points/" in path
                val asset = "/snapshot$path" + if (compressed) ".gz" else ""
                checkNotNull(javaClass.getResourceAsStream(asset)).use { stream ->
                    if (compressed) GZIPInputStream(stream).use { it.readBytes() } else stream.readBytes()
                }
            },
            fixtureOnly = true,
        )
        for (tab in LibraryTab.entries) {
            val library = repository.load(tab)
            val entry = library.entries.single { it.pointsPath != null }
            val points = repository.loadChart(checkNotNull(entry.pointsPath), library.isSnapshot)
            val curve = parseEquitySeries(points, entry.id, tab)
            assertEquals("evaluated_1", curve.lines.first().role)
            assertTrue(curve.lines.first().points.size > 2_000)
            assertTrue(curve.high > curve.low)
            assertThrows(JSONException::class.java) { parseEquitySeries(points, "wrong-entry", tab) }
            assertTrue(library.entries.any { it.chartPath != null && it.pointsPath == null })
        }
    }

    @Test
    fun preservesGapsAndSeparateTimeGrids() {
        val payload = """
            {
              "schema_version":"1.0", "entry_id":"sample", "timeframe":"4h", "scale":"equity",
              "normalization":{"initial_equity":1},
              "displayed_range":{"datetime":["2026-01-01T00:00:00Z","2026-01-01T08:00:00Z"],"value":[1,1.3]},
              "series":[
                {"role":"evaluated_1","label":"Strategy","points":[
                  {"datetime":"2026-01-01T00:00:00Z","value":1},
                  {"datetime":"2026-01-01T04:00:00Z","value":null},
                  {"datetime":"2026-01-01T08:00:00Z","value":1.3}
                ]},
                {"role":"benchmark","label":"Benchmark","points":[
                  {"datetime":"2026-01-01T00:00:00Z","value":1},
                  {"datetime":"2026-01-01T08:00:00Z","value":1.1}
                ]}
              ]
            }
        """.trimIndent().encodeToByteArray()
        val curve = parseEquitySeries(payload, "sample", LibraryTab.FOUR_HOUR)
        assertEquals(listOf(3, 2), curve.lines.map { it.points.size })
        assertNull(curve.lines.first().points[1].value)
    }

    @Test
    fun chartZoomAndPanStayInsidePublishedDateRange() {
        val zoomed = ChartWindow().transform(2f)
        assertEquals(ChartWindow(0.25f, 0.5f), zoomed)
        assertEquals(ChartWindow(0f, 0.5f), zoomed.transform(1f, pan = 1f))
        assertEquals(ChartWindow(0.5f, 0.5f), zoomed.transform(1f, pan = -1f))
        assertEquals(ChartWindow(), zoomed.transform(0.5f))
    }
}
