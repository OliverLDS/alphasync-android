package com.alphasync.android

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal data class SimulatedTrade(
    val timestamp: String,
    val symbol: String,
    val action: String?,
    val side: String?,
    val quantity: Double?,
    val price: Double?,
    val fee: Double?,
    val rebalance: String?,
)

internal data class SimulatedTradeHistory(val scope: String, val groups: List<List<SimulatedTrade>>)

internal fun parseStrategyTrades(bytes: ByteArray, entryId: String, timeframe: String): SimulatedTradeHistory {
    val root = JSONObject(bytes.decodeToString())
    val rows = root.getJSONArray("transactions")
    val version = root.opt("schema_version")
    if (version !in setOf("1.0", "1.1") || root.opt("entry_id") != entryId ||
        root.opt("timeframe") != timeframe || root.opt("simulation") != "historical_strategy_library_research" ||
        root.optJSONObject("methodology")?.opt("live_execution") != false ||
        (root.opt("transaction_count") as? Number)?.toDouble() != rows.length().toDouble()
    ) throw JSONException("Unexpected Strategy transaction history")
    val end = root.nonBlank("evidence_through")
    tradeInstant(end)
    val trades = (0 until rows.length()).map { index ->
        val row = rows.getJSONObject(index)
        if ((row.opt("sequence") as? Number)?.toDouble() != (index + 1).toDouble() ||
            row.opt("direction_after") !in setOf("long", "short", "flat") ||
            (row.tradeNumber("quantity") ?: 0.0) <= 0 ||
            (row.tradeNumber("price") ?: 0.0) <= 0 ||
            (row.tradeNumber("notional") ?: 0.0) <= 0 ||
            (version == "1.1" && (row.tradeNumber("equity_after") ?: 0.0) <= 0) ||
            (row.tradeNumber("estimated_transaction_fee") ?: -1.0) < 0
        ) throw JSONException("Invalid Strategy transaction")
        SimulatedTrade(
            row.nonBlank("bar_time"), row.nonBlank("symbol"), row.nonBlank("action"), null,
            row.tradeNumber("quantity"), row.tradeNumber("price"),
            row.tradeNumber("estimated_transaction_fee"), row.tradeText("rebalance_id"),
        )
    }
    return SimulatedTradeHistory("Historical backtest · Through $end", groupTrades(trades))
}

internal fun parseArenaTrades(bytes: ByteArray, competitorId: String, seasonId: String): SimulatedTradeHistory {
    val rows = JSONArray(bytes.decodeToString())
    val trades = (0 until rows.length()).mapNotNull { index ->
        val row = rows.getJSONObject(index)
        if (row.opt("competitor_id") != competitorId || row.opt("status") == "superseded" ||
            row.tradeText("season_id")?.let { it != seasonId } == true
        ) return@mapNotNull null
        SimulatedTrade(
            row.nonBlank("timestamp"), row.nonBlank("symbol"),
            row.tradeText("action_label", "action"), row.tradeText("side"),
            row.tradeNumber("quantity", "qty", "ctr_qty"), row.tradeNumber("price"),
            row.tradeNumber("fee"), row.tradeText("rebalance_id"),
        )
    }
    return SimulatedTradeHistory("Arena season · $seasonId", groupTrades(trades))
}

private fun groupTrades(trades: List<SimulatedTrade>): List<List<SimulatedTrade>> =
    trades.sortedByDescending { tradeInstant(it.timestamp) }
        .withIndex()
        .groupBy({ (index, trade) -> trade.rebalance ?: index }, { it.value })
        .values.toList()

private fun tradeInstant(value: String): Instant =
    runCatching { Instant.parse(value) }.getOrNull()
        ?: runCatching { LocalDateTime.parse(value).toInstant(ZoneOffset.UTC) }.getOrNull()
        ?: runCatching { LocalDate.parse(value).atStartOfDay().toInstant(ZoneOffset.UTC) }.getOrNull()
        ?: throw JSONException("Invalid trade timestamp")

private fun JSONObject.tradeText(vararg keys: String): String? =
    keys.firstNotNullOfOrNull { key -> (opt(key) as? String)?.takeIf(String::isNotBlank) }

private fun JSONObject.tradeNumber(vararg keys: String): Double? =
    keys.firstNotNullOfOrNull { key -> (opt(key) as? Number)?.toDouble()?.takeIf(Double::isFinite) }
