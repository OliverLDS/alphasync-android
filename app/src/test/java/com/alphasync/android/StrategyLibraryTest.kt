package com.alphasync.android

import java.io.IOException
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class StrategyLibraryTest {
    private val snapshot = AssetSource { path ->
        checkNotNull(javaClass.getResourceAsStream("/snapshot$path")) { "Missing fixture: $path" }
            .use { it.readBytes() }
    }

    @Test
    fun dailySnapshotShowsPublishedRankAndSelectionMetrics() {
        val repository = fixtureRepository()
        val library = repository.load(LibraryTab.DAILY)
        val first = library.entries.first()
        val metrics = checkNotNull(first.selection)

        assertTrue(library.isSnapshot)
        assertEquals("2026-12-04", library.dataAsOf)
        assertEquals("USD", library.currency)
        assertEquals("GLD", first.instrument)
        assertEquals(1, first.highlightRank)
        assertEquals(1.9917, checkNotNull(metrics.sharpe), 0.0)
        assertEquals(listOf("2023", "2024", "2025"), metrics.seasons)
        assertTrue(library.entries.any { it.instrument == "Multi-asset portfolio" })
        assertNull(library.entries.last().chartPath)
        assertSvgCharts(repository, library)
    }

    @Test
    fun joinsAboutContentByPublishedIdsAndKeepsLegacyEntriesUsable() {
        for (tab in LibraryTab.entries) {
            val path = if (tab == LibraryTab.DAILY) SNAPSHOT_DAILY_PATH else FOUR_HOUR_PATH
            val json = JSONObject(snapshot.read(path).decodeToString())
            val entries = json.getJSONArray("entries")
            val row = (0 until entries.length()).map(entries::getJSONObject)
                .first { it.optString("scope") != "multi_asset" }
            val id = row.getString("id")
            row.put("instrument_id", "example.asset")
            val strategies = json.getJSONArray("strategy_definitions")
            (0 until strategies.length()).map(strategies::getJSONObject)
                .single { it.getString("id") == row.getString("strategy_id") }
                .put("summary", "Published strategy summary")
            val definition = JSONObject()
                .put(if (tab == LibraryTab.DAILY) "id" else "instrument_id", "example.asset")
                .put("display_name", "Published instrument name")
                .put("instrument_type", "example_type")
                .put("quote_currency", "USD")
                .put(if (tab == LibraryTab.DAILY) "price_data_rule" else "data_rule", "Completed bars only")
            if (tab == LibraryTab.DAILY) definition.put("description", "Published instrument description")
            json.put("asset_definitions", JSONArray().put(definition))
            fun library() = parseLibrary(json.toString(), tab, path, true)
            val entry = library().entries.single { it.id == id }
            assertEquals("Published strategy summary", entry.strategySummary)
            assertEquals(
                InstrumentDefinition("Published instrument name",
                    if (tab == LibraryTab.DAILY) "Published instrument description" else null,
                    "example_type", "USD", "Completed bars only"),
                entry.instrumentDefinition,
            )
            library().entries.filter { it.instrument == "Multi-asset portfolio" }
                .forEach { assertNull(it.instrumentDefinition) }
            json.remove("strategy_definitions")
            json.remove("asset_definitions")
            assertNull(library().entries.single { it.id == id }.strategySummary)
            assertNull(library().entries.single { it.id == id }.instrumentDefinition)
        }
    }

    @Test
    fun dailyBenchmarkEquivalentUsesItsPublishedNoteWhenAvailable() {
        val json = JSONObject(snapshot.read(SNAPSHOT_DAILY_PATH).decodeToString())
        val entries = json.getJSONArray("entries")
        val row = (0 until entries.length()).map(entries::getJSONObject)
            .single { it.getString("id") == "buy_hold--gld" }
        val definitions = json.getJSONArray("strategy_definitions")
        (0 until definitions.length()).map(definitions::getJSONObject)
            .single { it.getString("id") == row.getString("strategy_id") }
            .put("summary", "Published Constant Exposure summary")
        row.put("passive_benchmark_equivalent", true)
        fun summary() = parseLibrary(json.toString(), LibraryTab.DAILY, SNAPSHOT_DAILY_PATH, true)
            .entries.single { it.id == row.getString("id") }.strategySummary
        assertEquals("Published Constant Exposure summary", summary())
        row.put("passive_benchmark_note", "Published benchmark equivalence note")
        assertEquals("Published benchmark equivalence note", summary())
        row.put("passive_benchmark_equivalent", false)
        assertEquals("Published Constant Exposure summary", summary())
    }

    @Test
    fun chartDateIsOptionalAndIndependentOfLibraryDate() {
        val payload = JSONObject(snapshot.read(SNAPSHOT_DAILY_PATH).decodeToString())
        val entries = payload.getJSONArray("entries")
        val row = (0 until entries.length()).map(entries::getJSONObject)
            .single { it.getString("id") == "buy_hold--gld" }
        assertNull(fixtureRepository().load(LibraryTab.DAILY).entries.first().chartDataAsOf)

        row.put("chart_data_as_of", "2025-12-31")
        val library = parseLibrary(payload.toString(), LibraryTab.DAILY, SNAPSHOT_DAILY_PATH, true)
        assertEquals("2025-12-31", library.entries.first().chartDataAsOf)
        assertEquals("2026-12-04", library.dataAsOf)
    }

    @Test
    fun readsOptionalPublishedSortinoForBothTimeframes() {
        for (tab in LibraryTab.entries) {
            val path = if (tab == LibraryTab.DAILY) SNAPSHOT_DAILY_PATH else FOUR_HOUR_PATH
            val payload = JSONObject(snapshot.read(path).decodeToString())
            val ranked = payload.getJSONObject("ranking").getJSONArray("highlighted_entry_ids").getString(0)
            val rows = payload.getJSONArray("entries")
            val entry = (0 until rows.length()).map(rows::getJSONObject).single { it.getString("id") == ranked }
            val metrics = entry.getJSONObject(if (tab == LibraryTab.DAILY) "selection" else "aggregate")

            fun selection() = checkNotNull(parseLibrary(payload.toString(), tab, path, true).entries.first().selection)

            assertNull(selection().sortino)
            metrics.put("sortino_zero_rate", -0.75)
            assertEquals(-0.75, checkNotNull(selection().sortino), 0.0)
            metrics.put("sortino_zero_rate", JSONObject.NULL)
            assertNull(selection().sortino)
            metrics.put("sortino_zero_rate", "1.25")
            assertNull(selection().sortino)
        }
    }

    @Test
    fun dailyUsesLegacyAggregateOnlyWhenSelectionIsAbsent() {
        val payload = JSONObject(snapshot.read(SNAPSHOT_DAILY_PATH).decodeToString())
        val rows = payload.getJSONArray("entries")
        val entry = (0 until rows.length()).map(rows::getJSONObject)
            .single { it.getString("id") == "buy_hold--gld" }
        entry.getJSONObject("aggregate").put("sortino_zero_rate", 2.5)
        entry.getJSONObject("selection").put("sortino_zero_rate", JSONObject.NULL)

        fun selection() =
            checkNotNull(parseLibrary(payload.toString(), LibraryTab.DAILY, SNAPSHOT_DAILY_PATH, true).entries.first().selection)

        assertNull(selection().sortino)
        entry.remove("selection")
        assertEquals(2.5, checkNotNull(selection().sortino), 0.0)
        assertEquals(listOf("2023", "2024", "2025"), selection().seasons)
    }

    @Test
    fun fourHourSnapshotUsesAggregateAndDefinitionName() {
        val repository = fixtureRepository()
        val library = repository.load(LibraryTab.FOUR_HOUR)
        val first = library.entries.first()
        val metrics = checkNotNull(first.selection)

        assertTrue(library.isSnapshot)
        assertEquals("USDT", library.currency)
        assertEquals("ETH/USDT-PERP", first.instrument)
        assertEquals("Adaptive Momentum", first.name)
        assertEquals(1.315, checkNotNull(metrics.sharpe), 0.0)
        assertTrue(checkNotNull(metrics.maxDrawdown) > 0)
        assertEquals(listOf("2023", "2024", "2025"), metrics.seasons)
        assertSvgCharts(repository, library)
    }

    @Test
    fun dailyDiscoversReleaseAndLoadsChartsFromThatRelease() {
        val calls = mutableListOf<String>()
        val releasedJson = snapshot.read(SNAPSHOT_DAILY_PATH).decodeToString()
        val repository = StrategyLibraryRepository(
            published = AssetSource { path ->
                calls += path
                when (path) {
                    DAILY_POINTER_PATH -> """{"schema_version":1,"daily":"$NEW_DAILY_PATH"}""".encodeToByteArray()
                    NEW_DAILY_PATH -> releasedJson.replace("/releases/fixture/", "/releases/new-release/")
                        .encodeToByteArray()
                    else -> snapshot.read(path.replace("/releases/new-release/", "/releases/fixture/"))
                }
            },
            snapshot = AssetSource { error("Published assets should stay on the published source") },
        )

        val library = repository.load(LibraryTab.DAILY)
        val chart = checkNotNull(library.entries.first().chartPath)
        assertFalse(library.isSnapshot)
        assertTrue(chart.startsWith(NEW_DAILY_PATH.removeSuffix(".json")))
        assertTrue(repository.loadChart(chart, library.isSnapshot).decodeToString().contains("<svg"))
        assertEquals(listOf(DAILY_POINTER_PATH, NEW_DAILY_PATH, chart), calls)
    }

    @Test
    fun fourHourLoadsItsStableUrlWithoutDailyDiscovery() {
        val calls = mutableListOf<String>()
        val repository = StrategyLibraryRepository(
            published = AssetSource { path ->
                calls += path
                snapshot.read(path)
            },
            snapshot = AssetSource { error("4H should load directly") },
        )
        assertFalse(repository.load(LibraryTab.FOUR_HOUR).isSnapshot)
        assertEquals(listOf(FOUR_HOUR_PATH), calls)
    }

    @Test
    fun missingDailyPointerFallsBackToBundledJsonAndChart() {
        val repository = StrategyLibraryRepository(
            published = AssetSource { path ->
                assertEquals(DAILY_POINTER_PATH, path)
                throw IOException("HTTP 404")
            },
            snapshot = snapshot,
        )
        val library = repository.load(LibraryTab.DAILY)
        assertTrue(library.isSnapshot)
        assertSvgCharts(repository, library)
    }

    @Test
    fun rejectsAbsoluteReleasePathAndCrossReleaseChart() {
        assertThrows(JSONException::class.java) {
            dailyPath("""{"schema_version":1,"daily":"https://example.com/strategy-library.json"}""")
        }
        val wrongRelease = snapshot.read(SNAPSHOT_DAILY_PATH).decodeToString()
            .replace("/releases/fixture/strategy-library/equity-curves/",
                "/releases/different/strategy-library/equity-curves/")
        assertThrows(JSONException::class.java) {
            parseLibrary(wrongRelease, LibraryTab.DAILY, SNAPSHOT_DAILY_PATH, isSnapshot = true)
        }
    }

    private fun fixtureRepository() = StrategyLibraryRepository(
        published = AssetSource { error("Fixture mode should be offline") },
        snapshot = snapshot,
        fixtureOnly = true,
    )

    private fun assertSvgCharts(repository: StrategyLibraryRepository, library: StrategyLibrary) {
        val charts = library.entries.mapNotNull(StrategyEntry::chartPath)
        assertEquals(3, charts.size)
        charts.forEach {
            assertTrue(repository.loadChart(it, library.isSnapshot).decodeToString().contains("<svg"))
        }
    }

    companion object {
        private const val SNAPSHOT_DAILY_PATH = "/generated/tradesimr/releases/fixture/strategy-library.json"
        private const val NEW_DAILY_PATH = "/generated/tradesimr/releases/new-release/strategy-library.json"
    }
}
