package com.alphasync.android

import java.io.File
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal const val ARENA_FIXTURE_PATH = "/arena/multi-asset.json"
internal const val ARENA_PUBLISHED_PATH = "/api/arena/latest.json"

internal data class ArenaSnapshot(
    val seasonId: String,
    val startedOn: String,
    val dataAsOf: String,
    val competitors: List<ArenaCompetitor>,
    val isSnapshot: Boolean = true,
    val assets: List<ArenaAsset> = emptyList(),
    val tradeFillsPath: String? = null,
) {
    val aiCompetitors: List<ArenaCompetitor> get() = competitors.filter { it.type == "llm" }

    fun aiSeasonRank(id: String): Int? =
        aiCompetitors.filter { it.seasonRank != null }.indexOfFirst { it.id == id }
            .takeIf { it >= 0 }?.plus(1)
}

internal data class ArenaAsset(val symbol: String, val label: String, val assetClass: String)

internal data class ArenaHolding(val asset: ArenaAsset, val weight: Double)

internal data class ArenaCompetitor(
    val id: String,
    val name: String,
    val type: String,
    val seasonRank: Int?,
    val seasonReturn: Double?,
    val maxDrawdown: Double?,
    val dataAsOf: String,
    val chartPath: String?,
    val pointsPath: String?,
    val currentPositions: Map<String, Double>? = null,
) {
    val typeLabel: String
        get() = when (type) {
            "deterministic" -> "Rule-based"
            "llm" -> "LLM"
            else -> type
        }
}

internal fun ArenaSnapshot.holdingsFor(competitor: ArenaCompetitor): List<ArenaHolding>? {
    val positions = competitor.currentPositions ?: return null
    val known = assets.associateBy { it.symbol }
    return assets.map { ArenaHolding(it, positions[it.symbol] ?: 0.0) } +
        positions.filterKeys { it !in known }.map { (symbol, weight) ->
            ArenaHolding(ArenaAsset(symbol, symbol, "other"), weight)
        }
}

internal class ArenaRepository(
    private val bundled: AssetSource,
    private val published: AssetSource? = null,
    catalogDirectory: File? = null,
    chartDirectory: File? = null,
    private val timing: (String) -> Unit = {},
) {
    val catalog = PublishedCatalog(
        directory = catalogDirectory,
        key = "arena",
        bundled = { CatalogDocument(ARENA_FIXTURE_PATH, bundled.read(ARENA_FIXTURE_PATH)) },
        published = published?.let { source ->
            { CatalogDocument(ARENA_PUBLISHED_PATH, source.read(ARENA_PUBLISHED_PATH)) }
        },
        parse = { document, isSnapshot ->
            val path = if (isSnapshot) ARENA_FIXTURE_PATH else ARENA_PUBLISHED_PATH
            if (document.path != path) throw JSONException("Invalid cached Arena path")
            parseArena(document.bytes.decodeToString()).copy(isSnapshot = isSnapshot)
        },
    )

    val charts = ChartAssets(chartDirectory, { path, isSnapshot ->
        (if (isSnapshot) bundled else checkNotNull(published)).read(path)
    }, timing)

    fun load(): ArenaSnapshot = catalog.refresh(force = true)

    fun readChart(path: String): ByteArray = bundled.read(path)

    fun loadTradeHistory(snapshot: ArenaSnapshot, competitor: ArenaCompetitor): SimulatedTradeHistory {
        val path = checkNotNull(snapshot.tradeFillsPath)
        val source = if (snapshot.isSnapshot) bundled else checkNotNull(published)
        return parseArenaTrades(source.read(path), competitor.id, snapshot.seasonId)
    }

    fun reportChartFrame(began: Long) =
        timing("scope=arena tap_to_chart_ms=${(System.nanoTime() - began) / 1_000_000}")
}

internal fun parseArena(json: String): ArenaSnapshot {
    val root = JSONObject(json)
    val releaseId = root.getString("release_id")
    if (root.getString("schema_version") != "1.0-alphasync.6" ||
        root.getString("status") != "active" || !releaseId.matches(Regex("[A-Za-z0-9-]+"))
    ) throw JSONException("Unsupported Arena release")

    val surface = root.getJSONArray("arena_surfaces").objects().find {
        it.optString("id") == "multi-asset" && it.optString("scope") == "multi_asset"
    } ?: throw JSONException("Missing multi-asset Arena")
    val ids = surface.getJSONArray("competitor_ids").ids()
    val seasonOrder = surface.getJSONObject("ranking").getJSONObject("leaderboards").getJSONArray("season").ids()
    if (ids.toSet().size != ids.size || seasonOrder.toSet().size != seasonOrder.size ||
        !ids.containsAll(seasonOrder)
    ) throw JSONException("Invalid Arena standings")

    val releaseRoot = "/generated/tradesimr/releases/$releaseId"
    val chartPattern = Regex("$releaseRoot/equity-curves/[A-Za-z0-9-]+\\.svg")
    val rows = root.getJSONArray("competitors").objects().filter { it.optString("id") in ids }
    if (rows.size != ids.size) throw JSONException("Missing or duplicate Arena competitors")
    val entries = rows.map { row ->
        val chartPath = row.opt("equity_curve") as? String
        if (row.getString("scope") != "multi_asset" || (chartPath != null && !chartPattern.matches(chartPath))) {
            throw JSONException("Invalid Arena competitor or chart path")
        }
        val slug = chartPath?.substringAfterLast('/')?.removeSuffix(".svg")
        val pointsPath = if (slug == null) null else {
            (row.opt("equity_curve_points") as? String)
                ?.takeIf { it == "$releaseRoot/curve-points/v1/$slug.json" }
        }
        ArenaCompetitor(
            id = row.getString("id"),
            name = row.getString("name"),
            type = row.getString("competitor_type"),
            seasonRank = (row.opt("season_rank") as? Number)?.toInt(),
            seasonReturn = row.finiteNumber("season_return"),
            maxDrawdown = row.finiteNumber("max_drawdown"),
            dataAsOf = row.getString("data_as_of"),
            chartPath = chartPath,
            pointsPath = pointsPath,
            currentPositions = row.positionWeights(),
        )
    }.associateBy { it.id }

    val season = root.getJSONObject("season")
    val orderedIds = seasonOrder + ids.filterNot { it in seasonOrder }
    return ArenaSnapshot(
        seasonId = season.getString("id"),
        startedOn = season.getString("started_at").substringBefore('T'),
        dataAsOf = root.getString("data_as_of"),
        competitors = orderedIds.map { entries[it] ?: throw JSONException("Missing Arena competitor") },
        assets = root.arenaAssets(),
        tradeFillsPath = (root.opt("trade_fills") as? String)?.takeIf { it == "$releaseRoot/fills.json" },
    )
}

private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }

private fun JSONArray.ids() = (0 until length()).map { getString(it) }

private fun JSONObject.finiteNumber(key: String): Double? =
    (opt(key) as? Number)?.toDouble()?.takeIf { it.isFinite() }

private fun JSONObject.nonBlankString(key: String): String? =
    (opt(key) as? String)?.trim()?.takeIf { it.isNotEmpty() }

private fun JSONObject.positionWeights(): Map<String, Double>? {
    val positions = optJSONArray("current_positions") ?: return null
    val weights = linkedMapOf<String, Double>()
    for (index in 0 until positions.length()) {
        val row = positions.optJSONObject(index) ?: return null
        val symbol = row.nonBlankString("symbol") ?: return null
        val weight = row.finiteNumber("weight") ?: return null
        if (weights.put(symbol, weight) != null) return null
    }
    return weights
}

private fun JSONObject.arenaAssets(): List<ArenaAsset> {
    val rows = optJSONArray("assets") ?: return emptyList()
    return (0 until rows.length()).mapNotNull { index ->
        val row = rows.optJSONObject(index) ?: return@mapNotNull null
        val symbol = row.nonBlankString("symbol") ?: return@mapNotNull null
        ArenaAsset(symbol, row.nonBlankString("canonical_symbol") ?: symbol,
            row.nonBlankString("asset_class") ?: "other")
    }.distinctBy { it.symbol }
}
