package com.alphasync.android

import java.io.IOException
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EquityOverviewTest {
    @Test
    fun firstOpenReadsOnlyTheOverviewAndExpandLoadsFullDetailByItsOwnUrl() = runBlocking {
        val fixture = ChartFixture()
        val entry = fixture.entry()
        val initial = checkNotNull(fixture.repository.loadInitialEquitySeries(entry, LibraryTab.FOUR_HOUR, false))

        assertTrue(initial.isOverview)
        assertEquals(listOf(fixture.overviewPath), fixture.requests)
        assertTrue(initial.series.lines.first().points.size in 100..800)

        val full = checkNotNull(fixture.repository.loadEquitySeries(entry, LibraryTab.FOUR_HOUR, false))
        assertTrue(full.lines.first().points.size > 2_000)
        assertEquals(listOf(fixture.overviewPath, entry.pointsPath), fixture.requests)

        assertEquals(initial, fixture.repository.loadInitialEquitySeries(entry, LibraryTab.FOUR_HOUR, false))
        assertEquals(full, fixture.repository.loadEquitySeries(entry, LibraryTab.FOUR_HOUR, false))
        assertEquals(2, fixture.requests.size)
    }

    @Test
    fun missingOrInvalidOverviewUsesPublishedFullDetail() = runBlocking {
        for (missing in listOf(true, false)) {
            val fixture = ChartFixture(overviewBytes = if (missing) { _ -> null } else { _ -> "{}".encodeToByteArray() })
            val entry = fixture.entry()
            val initial = checkNotNull(fixture.repository.loadInitialEquitySeries(entry, LibraryTab.FOUR_HOUR, false))

            assertFalse(initial.isOverview)
            assertTrue(initial.series.lines.first().points.size > 2_000)
            assertEquals(listOf(fixture.overviewPath, entry.pointsPath), fixture.requests)
        }
    }

    @Test
    fun oldLibrariesAndUnsafeOverviewLinksUseFullDetailByDefault() = runBlocking {
        val invalidLinks: List<(String) -> String?> = listOf(
            { null },
            { "https://example.org/overview.json" },
            { it.replace("adaptive-momentum", "other") },
            { it.substringBeforeLast('-') + "-abcdef.json" },
        )
        for (link in invalidLinks) {
            val fixture = ChartFixture(overviewLink = link)
            val entry = fixture.entry()
            assertNull(entry.overviewPath)
            val initial = checkNotNull(fixture.repository.loadInitialEquitySeries(entry, LibraryTab.FOUR_HOUR, false))

            assertFalse(initial.isOverview)
            assertEquals(listOf(entry.pointsPath), fixture.requests)
        }
    }

    private class ChartFixture(
        private val overviewLink: (String) -> String? = { it },
        private val overviewBytes: (ByteArray) -> ByteArray? = { it },
    ) {
        val requests = mutableListOf<String>()
        private val library = JSONObject(readAsset(FOUR_HOUR_PATH).decodeToString())
        private val row = library.getJSONArray("entries").let { rows ->
            (0 until rows.length()).map(rows::getJSONObject).single { it.getString("id") == "adaptive_momentum--crypto.perpetual.eth-usdt" }
        }
        private val fullPath = row.getString("equity_curve_points")
        val overviewPath = row.getString("equity_curve_overview")
        private val fullBytes = readAsset(fullPath)
        val repository = StrategyLibraryRepository(
            published = AssetSource { path ->
                if (path == FOUR_HOUR_PATH) {
                    library.toString().encodeToByteArray()
                } else {
                    requests += path
                    when (path) {
                        fullPath -> fullBytes
                        overviewPath -> overviewBytes(readAsset(overviewPath)) ?: throw IOException("Missing overview")
                        else -> throw IOException("Unexpected fixture URL")
                    }
                }
            },
            snapshot = AssetSource { error("Expected the published fixture") },
        )

        init {
            val link = overviewLink(overviewPath)
            if (link == null) row.remove("equity_curve_overview") else row.put("equity_curve_overview", link)
        }

        fun entry(): StrategyEntry = repository.load(LibraryTab.FOUR_HOUR).entries.single { it.id == row.getString("id") }

        private fun readAsset(path: String): ByteArray {
            val gzip = "/curve-points/" in path || "/curve-overviews/" in path
            val fileName = "/snapshot$path" + if (gzip) ".gz" else ""
            return checkNotNull(javaClass.getResourceAsStream(fileName)).use { stream ->
                if (gzip) GZIPInputStream(stream).use { it.readBytes() } else stream.readBytes()
            }
        }

    }

}
