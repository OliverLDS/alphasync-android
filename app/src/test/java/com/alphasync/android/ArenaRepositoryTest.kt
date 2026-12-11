package com.alphasync.android

import org.json.JSONException
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class ArenaRepositoryTest {
    private val assets = AssetSource { path ->
        readBundledAsset(path) { name -> checkNotNull(javaClass.getResourceAsStream("/$name")) }
    }

    @Test
    fun usesPublishedMultiAssetOrderAndMetricsAndResolvesEveryChart() {
        val repository = ArenaRepository(assets)
        val arena = repository.load()

        assertEquals("season-1", arena.seasonId)
        assertEquals("2026-09-01", arena.startedOn)
        assertEquals("2026-12-07", arena.dataAsOf)
        assertEquals(
            listOf(
                "portfolio--equal_weight_rebalance",
                "portfolio--inverse_volatility_allocation",
                "chatgpt-project--risk-aware",
                "chatgpt-project--macro-balanced",
                "portfolio--cross_asset_trend_allocation",
            ),
            arena.competitors.map { it.id },
        )
        val leader = arena.competitors.first()
        assertEquals(1, leader.seasonRank)
        assertEquals(-0.0072, checkNotNull(leader.seasonReturn), 0.0)
        assertEquals(-0.0146, checkNotNull(leader.maxDrawdown), 0.0)
        for (competitor in arena.competitors) {
            val svg = repository.readChart(checkNotNull(competitor.chartPath))
            assertTrue(svg.decodeToString().contains("<svg"))
            val points = repository.readChart(checkNotNull(competitor.pointsPath))
            val series = parseEquitySeries(points, competitor.id, "1d")
            assertEquals(listOf("evaluated_1", "benchmark"), series.lines.map { it.role })
            assertEquals(listOf(98, 98), series.lines.map { it.points.size })
        }
    }

    @Test
    fun refreshesPublishedMultiAssetDataThroughTheStablePath() {
        val reads = mutableListOf<String>()
        val source = AssetSource { path ->
            reads += path
            assets.read(ARENA_FIXTURE_PATH)
        }
        val repository = ArenaRepository(assets, published = source)
        assertTrue(repository.catalog.current().isSnapshot)
        assertEquals(emptyList<String>(), reads)
        val live = repository.catalog.refresh()
        assertFalse(live.isSnapshot)
        assertEquals(listOf(ARENA_PUBLISHED_PATH), reads)
        assertEquals(repository.catalog.current(), live)
    }

    @Test
    fun parsesTheArenaEndpointAndLeaderPointsFromTheWebsiteRelease() {
        val registry = checkNotNull(javaClass.getResourceAsStream("/arena/2026-12-09/latest.json"))
            .bufferedReader().use { it.readText() }
        val pointBytes = checkNotNull(javaClass.getResourceAsStream("/arena/2026-12-09/leader-points.json"))
            .use { it.readBytes() }
        val arena = parseArena(registry)
        assertEquals("2026-12-09", arena.dataAsOf)
        assertEquals(5, arena.competitors.size)
        val leader = arena.competitors.first()
        assertEquals("portfolio--equal_weight_rebalance", leader.id)
        assertEquals(1, leader.seasonRank)
        assertTrue(checkNotNull(leader.pointsPath).endsWith("/curve-points/v1/portfolio-equal-weight-rebalance.json"))
        assertEquals(listOf(100, 100), parseEquitySeries(pointBytes, leader.id, "1d").lines.map { it.points.size })
    }

    @Test
    fun rejectsChartLinksToADifferentRelease() {
        val payload = assets.read(ARENA_FIXTURE_PATH).decodeToString()
            .replace("/releases/arena-fixture/equity-curves/", "/releases/different/equity-curves/")
        assertThrows(JSONException::class.java) { parseArena(payload) }
    }

    @Test
    fun aiPlayersKeepTheirPublishedPassiveBenchmarkAndUseAiOnlyRanks() {
        val arena = ArenaRepository(assets).load()
        assertEquals(listOf("chatgpt-project--risk-aware", "chatgpt-project--macro-balanced"),
            arena.aiCompetitors.map { it.id })
        assertEquals(listOf(1, 2), arena.aiCompetitors.map { arena.aiSeasonRank(it.id) })
        for (player in arena.aiCompetitors) {
            val bytes = assets.read(checkNotNull(player.pointsPath))
            val benchmark = parseEquitySeries(bytes, player.id, "1d").lines.single { it.role == "benchmark" }
            assertTrue(benchmark.label.endsWith("Passive Equal-Dollar Buy-and-Hold"))
        }
    }

    @Test
    fun holdingsRetainSignedWeightsAndIncludeFlatInstrumentsFromTheSameRelease() {
        val root = JSONObject(assets.read(ARENA_FIXTURE_PATH).decodeToString())
        root.put("assets", JSONArray("""
            [
              {"symbol":"SPY","canonical_symbol":"SPY","asset_class":"equity"},
              {"symbol":"EURUSD=X","canonical_symbol":"EUR/USD","asset_class":"foreign_exchange"},
              {"symbol":"TLT","canonical_symbol":"TLT","asset_class":"fixed_income"}
            ]
        """.trimIndent()))
        val rows = root.getJSONArray("competitors")
        val player = (0 until rows.length()).map { rows.getJSONObject(it) }
            .single { it.getString("id") == "chatgpt-project--risk-aware" }
        player.put("current_positions", JSONArray("""
            [{"symbol":"SPY","weight":-0.112},{"symbol":"EURUSD=X","weight":0.054}]
        """.trimIndent()))

        val arena = parseArena(root.toString())
        assertEquals(listOf("SPY", "EUR/USD", "TLT"),
            arena.holdingsFor(arena.aiCompetitors.first())?.map { it.asset.label })
        assertEquals(listOf(-0.112, 0.054, 0.0),
            arena.holdingsFor(arena.aiCompetitors.first())?.map { it.weight })
        assertEquals(null, arena.holdingsFor(arena.aiCompetitors.last()))

        player.put("current_positions", JSONArray())
        val flat = parseArena(root.toString())
        assertEquals(listOf(0.0, 0.0, 0.0), flat.holdingsFor(flat.aiCompetitors.first())?.map { it.weight })

        player.put("current_positions", JSONArray("""[{"symbol":"SPY","weight":"0"}]"""))
        val invalid = parseArena(root.toString())
        assertEquals(null, invalid.holdingsFor(invalid.aiCompetitors.first()))
    }
}
