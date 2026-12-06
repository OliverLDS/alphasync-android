package com.alphasync.android

import java.io.IOException
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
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
        assertEquals(listOf(OVERVIEW), fixture.requests)
        assertTrue(initial.series.lines.first().points.size in 2..4)

        val full = checkNotNull(fixture.repository.loadEquitySeries(entry, LibraryTab.FOUR_HOUR, false))
        assertTrue(full.lines.first().points.size > 2_000)
        assertEquals(listOf(OVERVIEW, entry.pointsPath), fixture.requests)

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
            assertEquals(listOf(OVERVIEW, entry.pointsPath), fixture.requests)
        }
    }

    @Test
    fun oldLibrariesAndUnsafeOverviewLinksUseFullDetailByDefault() = runBlocking {
        val invalidLinks = listOf(
            null,
            "https://example.org/overview.json",
            OVERVIEW.replace("adaptive-momentum", "other"),
            OVERVIEW.replace("0123456789abcdef0123", "abcdef"),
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
        private val overviewLink: String? = OVERVIEW,
        private val overviewBytes: (ByteArray) -> ByteArray? = ::sparseOverview,
    ) {
        val requests = mutableListOf<String>()
        private val library = JSONObject(readAsset(FOUR_HOUR_PATH).decodeToString())
        private val row = library.getJSONArray("entries").let { rows ->
            (0 until rows.length()).map(rows::getJSONObject).single { it.has("equity_curve_points") }
        }
        private val fullPath = row.getString("equity_curve_points")
        private val fullBytes = readAsset(fullPath)
        val repository = StrategyLibraryRepository(
            published = AssetSource { path ->
                if (path == FOUR_HOUR_PATH) {
                    library.toString().encodeToByteArray()
                } else {
                    requests += path
                    when (path) {
                        fullPath -> fullBytes
                        OVERVIEW -> overviewBytes(fullBytes) ?: throw IOException("Missing overview")
                        else -> throw IOException("Unexpected fixture URL")
                    }
                }
            },
            snapshot = AssetSource { error("Expected the published fixture") },
        )

        init {
            if (overviewLink != null) row.put("equity_curve_overview", overviewLink)
        }

        fun entry(): StrategyEntry = repository.load(LibraryTab.FOUR_HOUR).entries.single { it.id == row.getString("id") }

        private fun readAsset(path: String): ByteArray {
            val gzip = "/curve-points/" in path
            val fileName = "/snapshot$path" + if (gzip) ".gz" else ""
            return checkNotNull(javaClass.getResourceAsStream(fileName)).use { stream ->
                if (gzip) GZIPInputStream(stream).use { it.readBytes() } else stream.readBytes()
            }
        }

    }

    private companion object {
        const val OVERVIEW = "/generated/strategy-library/crypto-perpetual-4h/curve-overviews/v1/" +
            "adaptive-momentum-crypto-perpetual-eth-usdt-0123456789abcdef0123.json"

        fun sparseOverview(full: ByteArray): ByteArray {
            val json = JSONObject(full.decodeToString())
            val series = json.getJSONArray("series")
            for (i in 0 until series.length()) {
                val line = series.getJSONObject(i)
                val points = line.getJSONArray("points")
                val indices = 0 until points.length()
                val low = indices.minBy { points.getJSONObject(it).getDouble("value") }
                val high = indices.maxBy { points.getJSONObject(it).getDouble("value") }
                val kept = JSONArray()
                sortedSetOf(0, low, high, indices.last).forEach { kept.put(points.getJSONObject(it)) }
                line.put("points", kept)
            }
            return json.toString().encodeToByteArray()
        }
    }
}
