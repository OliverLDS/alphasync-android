package com.alphasync.android

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.URL
import java.time.LocalDate
import javax.net.ssl.HttpsURLConnection
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

enum class LibraryTab(val label: String, val timeframe: String, val libraryId: String) {
    DAILY("Daily", "1d", "daily-deterministic-1d"),
    FOUR_HOUR("4H", "4h", "crypto-perpetual-4h"),
}

data class StrategyLibrary(
    val dataAsOf: String,
    val currency: String?,
    val entries: List<StrategyEntry>,
    val isSnapshot: Boolean,
)

data class StrategyEntry(
    val id: String,
    val name: String,
    val instrument: String,
    val family: String?,
    val signal: String?,
    val highlightRank: Int?,
    val chartPath: String?,
    val selection: SelectionMetrics?,
    val pointsPath: String? = null,
    val overviewPath: String? = null,
    val chartDataAsOf: String? = null,
    val strategySummary: String? = null,
    val instrumentDefinition: InstrumentDefinition? = null,
    val transactionHistoryPath: String? = null,
) {
    internal val signalLabel: String?
        get() = signal?.trim()?.takeUnless { it.isBlank() || it.equals("na", ignoreCase = true) }
            ?.replaceFirstChar { it.titlecase() }
}

data class InstrumentDefinition(
    val name: String?,
    val description: String?,
    val type: String?,
    val quoteCurrency: String?,
    val dataRule: String?,
)

data class SelectionMetrics(
    val seasons: List<String>,
    val sharpe: Double?,
    val sortino: Double?,
    val maxDrawdown: Double?,
    val totalReturn: Double?,
    val annualizedReturn: Double?,
    val annualizedVolatility: Double?,
    val observations: Long?,
)

fun interface AssetSource {
    fun read(path: String): ByteArray
}

class StrategyLibraryRepository(
    private val published: AssetSource,
    private val snapshot: AssetSource,
    private val fixtureOnly: Boolean = false,
    chartCacheDirectory: File? = null,
    catalogCacheDirectory: File? = null,
    private val chartTiming: (String) -> Unit = {},
) {
    internal val charts = ChartAssets(chartCacheDirectory, ::loadChart, chartTiming)
    private val catalogs = LibraryTab.entries.associateWith { tab ->
        PublishedCatalog(
            directory = catalogCacheDirectory,
            key = tab.libraryId,
            bundled = { readCatalog(tab, snapshot) },
            published = if (fixtureOnly) null else ({ readCatalog(tab, published) }),
            parse = { document, isSnapshot ->
                val valid = when (tab) {
                    LibraryTab.DAILY -> dailyReleasePath.matches(document.path)
                    LibraryTab.FOUR_HOUR -> document.path == FOUR_HOUR_PATH
                }
                if (!valid) throw JSONException("Invalid cached library path")
                parseLibrary(document.bytes.decodeToString(), tab, document.path, isSnapshot)
            },
        )
    }

    internal fun catalog(tab: LibraryTab): PublishedCatalog<StrategyLibrary> = catalogs.getValue(tab)

    fun load(tab: LibraryTab): StrategyLibrary = catalog(tab).refresh(force = true)

    fun loadChart(path: String, isSnapshot: Boolean): ByteArray =
        (if (isSnapshot) snapshot else published).read(path)

    internal suspend fun loadInitialEquitySeries(
        entry: StrategyEntry,
        tab: LibraryTab,
        isSnapshot: Boolean,
    ): InitialEquitySeries? {
        val preview = entry.overviewPath?.let { path ->
            try {
                charts.points(path, isSnapshot, entry.id, tab.timeframe)
            } catch (_: IOException) {
                null
            } catch (_: JSONException) {
                null
            }
        }
        if (preview != null) return InitialEquitySeries(preview, isOverview = true)
        return loadEquitySeries(entry, tab, isSnapshot)?.let { InitialEquitySeries(it, isOverview = false) }
    }

    internal suspend fun loadEquitySeries(entry: StrategyEntry, tab: LibraryTab, isSnapshot: Boolean): EquitySeries? =
        entry.pointsPath?.let { charts.points(it, isSnapshot, entry.id, tab.timeframe) }

    internal suspend fun warmOverview(entry: StrategyEntry, tab: LibraryTab) {
        val path = entry.overviewPath ?: return
        try {
            charts.points(path, false, entry.id, tab.timeframe)
        } catch (_: IOException) {
            // The visible chart retains its normal fallback when opened.
        } catch (_: JSONException) {
            // Invalid overviews are left to the normal on-demand fallback.
        }
    }

    internal fun reportChartFrame(tab: LibraryTab, began: Long) =
        chartTiming("scope=${tab.timeframe} tap_to_chart_ms=${(System.nanoTime() - began) / 1_000_000}")

    private fun readCatalog(tab: LibraryTab, source: AssetSource): CatalogDocument {
        val libraryPath = when (tab) {
            LibraryTab.DAILY -> dailyPath(source.read(DAILY_POINTER_PATH).decodeToString())
            LibraryTab.FOUR_HOUR -> FOUR_HOUR_PATH
        }
        return CatalogDocument(libraryPath, source.read(libraryPath))
    }
}

internal const val DAILY_POINTER_PATH = "/api/strategy-library/latest.json"
private const val FOUR_HOUR_ROOT = "/generated/strategy-library/crypto-perpetual-4h"
internal const val FOUR_HOUR_PATH = "$FOUR_HOUR_ROOT/strategy-library-4h.json"

private val dailyReleasePath = Regex("/generated/tradesimr/releases/[A-Za-z0-9-]+/strategy-library\\.json")
private val svgName = Regex("[A-Za-z0-9-]+\\.svg")
private const val HASHED_JSON_SUFFIX = "-[a-f0-9]{20}\\.json"

internal fun dailyPath(json: String): String {
    val pointer = JSONObject(json)
    if (pointer.opt("schema_version") != 1) throw JSONException("Unsupported Daily pointer version")
    val path = pointer.getString("daily")
    if (!dailyReleasePath.matches(path)) throw JSONException("Invalid Daily release path")
    return path
}

internal fun parseLibrary(
    json: String,
    tab: LibraryTab,
    libraryPath: String,
    isSnapshot: Boolean,
): StrategyLibrary {
    val root = JSONObject(json)
    val versions = when (tab) {
        LibraryTab.DAILY -> setOf("1.0", "1.1", "1.2")
        LibraryTab.FOUR_HOUR -> setOf("1.0", "1.1")
    }
    if (root.getString("library_id") != tab.libraryId ||
        root.getString("timeframe") != tab.timeframe ||
        root.getString("schema_version") !in versions
    ) throw JSONException("Unexpected library or schema version")

    val chartFolder = when (tab) {
        LibraryTab.DAILY -> libraryPath.removeSuffix(".json") + "/equity-curves/"
        LibraryTab.FOUR_HOUR -> "$FOUR_HOUR_ROOT/equity-curves/"
    }
    val supportsPoints = root.optString("curve_points_schema_version") == "1.0"
    val definitions = root.definitions("strategy_definitions", "id")
    val instruments = root.definitions("asset_definitions", "instrument_id", "id")
    val rankedIds = root.getJSONObject("ranking").getJSONArray("highlighted_entry_ids").strings()
    val ranks = rankedIds.withIndex().associate { (index, id) -> id to index + 1 }
    val entries = root.getJSONArray("entries").objects().map { row ->
        val id = row.getString("id")
        val strategyId = row.getString("strategy_id")
        val definition = definitions[strategyId]
        val benchmarkNote = if (tab == LibraryTab.DAILY && row.opt("passive_benchmark_equivalent") == true) {
            row.stringOrNull("passive_benchmark_note")
        } else null
        val multiAsset = row.optString("scope") == "multi_asset"
        val instrument = if (multiAsset) null else row.stringOrNull("instrument_id")?.let(instruments::get)
        val rank = ranks[id]
        val curve = row.stringOrNull("equity_curve")
        if (row.getString("timeframe") != tab.timeframe ||
            row.getBoolean("highlighted") != (rank != null) ||
            (rank == null && curve != null) ||
            (rank != null && (curve == null || !curve.startsWith(chartFolder) ||
                !svgName.matches(curve.removePrefix(chartFolder))))
        ) throw JSONException("Invalid entry or equity chart path")
        val metrics = when (tab) {
            LibraryTab.DAILY -> row.optJSONObject("selection") ?: row.optJSONObject("aggregate")
            LibraryTab.FOUR_HOUR -> row.optJSONObject("aggregate")
        }
        val chartSlug = curve?.substringAfterLast('/')?.removeSuffix(".svg")
        val chartRoot = curve?.substringBeforeLast("/equity-curves/")
        val pointsPath = if (supportsPoints && chartSlug != null && chartRoot != null) {
            val ending = if (tab == LibraryTab.DAILY) "\\.json" else HASHED_JSON_SUFFIX
            val stem = Regex.escape("$chartRoot/curve-points/v1/$chartSlug")
            row.stringOrNull("equity_curve_points")?.takeIf { Regex(stem + ending).matches(it) }
        } else null
        val overviewPath = if (tab == LibraryTab.FOUR_HOUR && pointsPath != null) {
            val stem = Regex.escape("$chartRoot/curve-overviews/v1/$chartSlug")
            row.stringOrNull("equity_curve_overview")
                ?.takeIf { Regex(stem + HASHED_JSON_SUFFIX).matches(it) }
        } else null
        val historyPath = if (rank != null && row.opt("transaction_history_status") == "available") {
            val folder = when (tab) {
                LibraryTab.DAILY -> libraryPath.removeSuffix(".json")
                LibraryTab.FOUR_HOUR -> FOUR_HOUR_ROOT
            }
            val prefix = "$folder/transaction-history/"
            row.stringOrNull("transaction_history")?.takeIf {
                it.startsWith(prefix) && Regex("[a-z0-9-]+\\.json").matches(it.removePrefix(prefix))
            }
        } else null
        StrategyEntry(
            id = id,
            name = row.stringOrNull("display_name") ?: definition?.stringOrNull("display_name") ?: strategyId,
            instrument = if (multiAsset) "Multi-asset portfolio"
                else row.getString("canonical_symbol"),
            family = row.stringOrNull("strategy_family"),
            signal = row.stringOrNull("current_signal"),
            highlightRank = rank,
            chartPath = curve,
            pointsPath = pointsPath,
            overviewPath = overviewPath,
            chartDataAsOf = row.stringOrNull("chart_data_as_of")?.let {
                runCatching { LocalDate.parse(it).toString() }.getOrNull()
            },
            transactionHistoryPath = historyPath,
            strategySummary = benchmarkNote ?: definition?.stringOrNull("summary"),
            instrumentDefinition = instrument?.let {
                InstrumentDefinition(
                    name = it.stringOrNull("display_name"),
                    description = it.stringOrNull("description"),
                    type = it.stringOrNull("instrument_type"),
                    quoteCurrency = it.stringOrNull("quote_currency"),
                    dataRule = it.stringOrNull("data_rule") ?: it.stringOrNull("price_data_rule"),
                )
            },
            selection = metrics?.takeIf { it.optBoolean("available") }?.let {
                val seasons = it.optJSONArray("completed_season_ids") ?: row.optJSONArray("ranking_seasons")
                SelectionMetrics(
                    seasons = seasons?.strings().orEmpty(),
                    sharpe = it.numberOrNull("sharpe_zero_rate")?.toDouble(),
                    sortino = it.numberOrNull("sortino_zero_rate")?.toDouble(),
                    maxDrawdown = it.numberOrNull(
                        if (tab == LibraryTab.DAILY) "maximum_drawdown" else "max_drawdown"
                    )?.toDouble(),
                    totalReturn = it.numberOrNull("return")?.toDouble(),
                    annualizedReturn = it.numberOrNull("annualized_return")?.toDouble(),
                    annualizedVolatility = it.numberOrNull("annualized_volatility")?.toDouble(),
                    observations = it.numberOrNull("observation_count")?.toLong(),
                )
            },
        )
    }
    val entryIds = entries.mapTo(mutableSetOf()) { it.id }
    if (entryIds.size != entries.size || ranks.size != rankedIds.size || !entryIds.containsAll(ranks.keys)) {
        throw JSONException("Duplicate or missing library entries")
    }
    return StrategyLibrary(
        dataAsOf = root.getString("data_as_of"),
        currency = root.optJSONObject("methodology")?.stringOrNull("currency"),
        entries = entries.sortedBy { it.highlightRank ?: Int.MAX_VALUE },
        isSnapshot = isSnapshot,
    )
}

private fun JSONObject.definitions(key: String, idField: String, legacyId: String? = null): Map<String, JSONObject> {
    val rows = optJSONArray(key) ?: return emptyMap()
    return buildMap {
        for (index in 0 until rows.length()) {
            val row = rows.optJSONObject(index) ?: continue
            val id = row.stringOrNull(idField) ?: legacyId?.let(row::stringOrNull) ?: continue
            put(id, row)
        }
    }
}

private fun JSONObject.stringOrNull(key: String): String? =
    (opt(key) as? String)?.takeIf(String::isNotBlank)

private fun JSONObject.numberOrNull(key: String): Number? =
    (opt(key) as? Number)?.takeIf { it.toDouble().isFinite() }

private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }

private fun JSONArray.strings() = (0 until length()).map { get(it).toString() }

internal fun readPublishedAsset(path: String): ByteArray {
    val connection = URL("https://alphasync.pages.dev$path").openConnection() as HttpsURLConnection
    try {
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 5_000
        connection.readTimeout = 8_000
        if (connection.responseCode != 200) throw IOException("HTTP ${connection.responseCode}")
        val contentType = connection.contentType?.substringBefore(';')?.trim()
        val expectedType = when {
            path.endsWith(".svg") -> "image/svg+xml"
            path.endsWith(".png") -> "image/png"
            else -> "application/json"
        }
        if (!expectedType.equals(contentType, ignoreCase = true)) throw IOException("Unexpected asset type")
        return connection.inputStream.use { it.readBounded() }
    } finally {
        connection.disconnect()
    }
}

internal const val MAX_ASSET_BYTES = 4 * 1024 * 1024

private fun InputStream.readBounded(): ByteArray {
    val output = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val count = read(buffer)
        if (count == -1) return output.toByteArray()
        if (output.size() + count > MAX_ASSET_BYTES) throw IOException("Asset exceeds 4 MiB")
        output.write(buffer, 0, count)
    }
}
