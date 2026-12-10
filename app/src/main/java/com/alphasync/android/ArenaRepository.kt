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
)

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
) {
    val typeLabel: String
        get() = when (type) {
            "deterministic" -> "Rule-based"
            "llm" -> "LLM"
            else -> type
        }
}

internal class ArenaRepository(
    private val bundled: AssetSource,
    published: AssetSource? = null,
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
        )
    }.associateBy { it.id }

    val season = root.getJSONObject("season")
    val orderedIds = seasonOrder + ids.filterNot { it in seasonOrder }
    return ArenaSnapshot(
        seasonId = season.getString("id"),
        startedOn = season.getString("started_at").substringBefore('T'),
        dataAsOf = root.getString("data_as_of"),
        competitors = orderedIds.map { entries[it] ?: throw JSONException("Missing Arena competitor") },
    )
}

private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }

private fun JSONArray.ids() = (0 until length()).map { getString(it) }

private fun JSONObject.finiteNumber(key: String): Double? =
    (opt(key) as? Number)?.toDouble()?.takeIf { it.isFinite() }
