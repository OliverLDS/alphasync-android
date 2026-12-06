package com.alphasync.android

import java.io.IOException
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.runBlocking
import org.json.JSONException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EquitySeriesTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun everyBundledHighlightedEntryLoadsNativeChartData() = runBlocking {
        val repository = StrategyLibraryRepository(
            published = AssetSource { error("Expected an offline fixture") },
            snapshot = AssetSource(::readFixture),
            fixtureOnly = true,
        )
        for (tab in LibraryTab.entries) {
            val library = repository.load(tab)
            val highlighted = library.entries.filter { it.chartPath != null }
            assertEquals(3, highlighted.size)
            for (entry in highlighted) {
                val points = repository.loadChart(checkNotNull(entry.pointsPath), library.isSnapshot)
                val curve = parseEquitySeries(points, entry.id, tab)
                val initial = checkNotNull(repository.loadInitialEquitySeries(entry, tab, library.isSnapshot))
                assertEquals(tab == LibraryTab.FOUR_HOUR, initial.isOverview)
                assertEquals("evaluated_1", curve.lines.first().role)
                assertTrue(curve.lines.first().points.size > 2_000)
                assertTrue(curve.high > curve.low)
                assertThrows(JSONException::class.java) { parseEquitySeries(points, "wrong-entry", tab) }
            }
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

    @Test
    fun immutablePointAssetsAreReusedAndCorruptCacheIsRefetched() = runBlocking {
        val folder = temporaryFolder.newFolder()
        var downloads = 0
        fun repository() = StrategyLibraryRepository(
            published = AssetSource { path ->
                downloads++
                readFixture(path)
            },
            snapshot = AssetSource(::readFixture),
            fixtureOnly = true,
            chartCacheDirectory = folder,
        )
        val tab = LibraryTab.FOUR_HOUR
        val first = repository()
        val entry = first.load(tab).entries.first { it.pointsPath != null }
        val downloaded = first.loadEquitySeries(entry, tab, isSnapshot = false)
        assertTrue(downloaded != null)
        assertEquals(downloaded, first.loadEquitySeries(entry, tab, isSnapshot = false))
        assertEquals(downloaded, repository().loadEquitySeries(entry, tab, isSnapshot = false))
        assertEquals(1, downloads)

        val next = entry.copy(pointsPath = entry.pointsPath + ".new")
        assertThrows(IOException::class.java) {
            runBlocking { repository().loadEquitySeries(next, tab, isSnapshot = false) }
        }
        assertEquals(2, downloads)

        checkNotNull(folder.listFiles()).single().writeText("bad data")
        assertEquals(downloaded, repository().loadEquitySeries(entry, tab, isSnapshot = false))
        assertEquals(3, downloads)
    }

    @Test
    fun screenColumnsKeepExtremesAndDoNotJoinAcrossGaps() {
        val points = listOf(1.0, 3.0, 2.0, 0.5, 0.9, null, 2.0, 2.5)
            .mapIndexed { time, value -> EquityPoint(time.toLong(), value) }
        val drawn = buildList {
            forEachPlotPoint(points, 0, 20.0, 1) { add(it) }
        }
        assertEquals(listOf(0L, 1L, 3L, 4L, 5L, 6L, 7L), drawn.map { it.time })
        assertNull(drawn[4].value)
    }

    private fun readFixture(path: String): ByteArray {
        val compressed = "/curve-points/" in path || "/curve-overviews/" in path
        val asset = "/snapshot$path" + if (compressed) ".gz" else ""
        val stream = javaClass.getResourceAsStream(asset) ?: throw IOException("Missing fixture $path")
        return stream.use {
            if (compressed) GZIPInputStream(it).use { gzip -> gzip.readBytes() } else it.readBytes()
        }
    }
}
