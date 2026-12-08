package com.alphasync.android

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.URL
import java.time.LocalDate
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
) {
    internal val signalLabel: String?
        get() = signal?.trim()?.takeUnless { it.isBlank() || it.equals("na", ignoreCase = true) }
            ?.replaceFirstChar { it.titlecase() }
}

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
    private val chartTiming: (String) -> Unit = {},
) {
    private val chartCache = EquitySeriesCache()
    private val chartFiles = ImmutableAssetCache(chartCacheDirectory)
    // Call from an I/O dispatcher. A fallback keeps the JSON and all its charts on the same source.
    fun load(tab: LibraryTab): StrategyLibrary {
        if (!fixtureOnly) {
            try {
                return loadFrom(tab, published, isSnapshot = false)
            } catch (_: IOException) {
                // The publisher may be offline or the Daily pointer may not be published yet.
            } catch (_: JSONException) {
                // A malformed payload or an unsupported version cannot be shown as current.
            }
        }
        return loadFrom(tab, snapshot, isSnapshot = true)
    }

    fun loadChart(path: String, isSnapshot: Boolean): ByteArray =
        (if (isSnapshot) snapshot else published).read(path)

    internal suspend fun loadInitialEquitySeries(
        entry: StrategyEntry,
        tab: LibraryTab,
        isSnapshot: Boolean,
    ): InitialEquitySeries? {
        val preview = entry.overviewPath?.let { path ->
            try {
                loadEquitySeriesAt(path, entry, tab, isSnapshot)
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
        entry.pointsPath?.let { loadEquitySeriesAt(it, entry, tab, isSnapshot) }

    private suspend fun loadEquitySeriesAt(
        path: String,
        entry: StrategyEntry,
        tab: LibraryTab,
        isSnapshot: Boolean,
    ): EquitySeries {
        val key = "${if (isSnapshot) "snapshot" else "published"}:${tab.timeframe}:${entry.id}:$path"
        chartCache.readMemory(key)?.let {
            chartTiming("source=memory")
            return it
        }

        if (!isSnapshot) {
            val cached = withContext(Dispatchers.IO) { chartFiles.readDisk(path) }
            if (cached != null) {
                try {
                    val series = decodePoints(cached, entry, tab, "disk")
                    chartCache.remember(key, series)
                    return series
                } catch (_: JSONException) {
                    withContext(Dispatchers.IO) { chartFiles.removeDisk(path) }
                }
            }
        }

        val source = if (isSnapshot) "snapshot" else "network"
        val started = System.nanoTime()
        val bytes = try {
            withContext(Dispatchers.IO) { loadChart(path, isSnapshot) }
        } catch (error: IOException) {
            chartTiming("source=$source read_failed_ms=${(System.nanoTime() - started) / 1_000_000}")
            throw error
        }
        chartTiming("source=$source read_ms=${(System.nanoTime() - started) / 1_000_000} decoded_bytes=${bytes.size}")
        val series = decodePoints(bytes, entry, tab, source)
        chartCache.remember(key, series)
        if (!isSnapshot) withContext(Dispatchers.IO) { chartFiles.writeDisk(path, bytes) }
        return series
    }

    private suspend fun decodePoints(
        bytes: ByteArray,
        entry: StrategyEntry,
        tab: LibraryTab,
        source: String,
    ): EquitySeries = withContext(Dispatchers.Default) {
        val started = System.nanoTime()
        val series = parseEquitySeries(bytes, entry.id, tab.timeframe)
        chartTiming("source=$source parse_ms=${(System.nanoTime() - started) / 1_000_000}")
        series
    }

    private fun loadFrom(tab: LibraryTab, source: AssetSource, isSnapshot: Boolean): StrategyLibrary {
        val libraryPath = when (tab) {
            LibraryTab.DAILY -> dailyPath(source.read(DAILY_POINTER_PATH).decodeToString())
            LibraryTab.FOUR_HOUR -> FOUR_HOUR_PATH
        }
        return parseLibrary(source.read(libraryPath).decodeToString(), tab, libraryPath, isSnapshot)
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
    val names = root.getJSONArray("strategy_definitions").objects().associate { definition ->
        definition.getString("id") to definition.stringOrNull("display_name")
    }
    val rankedIds = root.getJSONObject("ranking").getJSONArray("highlighted_entry_ids").strings()
    val ranks = rankedIds.withIndex().associate { (index, id) -> id to index + 1 }
    val entries = root.getJSONArray("entries").objects().map { row ->
        val id = row.getString("id")
        val strategyId = row.getString("strategy_id")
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
        StrategyEntry(
            id = id,
            name = row.stringOrNull("display_name") ?: names[strategyId] ?: strategyId,
            instrument = if (row.optString("scope") == "multi_asset") "Multi-asset portfolio"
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
