package com.alphasync.android

import java.time.Instant
import java.time.format.DateTimeParseException
import org.json.JSONException
import org.json.JSONObject

internal data class EquitySeries(
    val lines: List<EquityLine>,
    val start: Long,
    val end: Long,
    val low: Double,
    val high: Double,
)

internal data class EquityLine(val role: String, val label: String, val points: List<EquityPoint>)

internal data class EquityPoint(val time: Long, val value: Double?)

internal fun parseEquitySeries(bytes: ByteArray, entryId: String, tab: LibraryTab): EquitySeries {
    val root = JSONObject(bytes.decodeToString())
    if (root.getString("schema_version") != "1.0" || root.getString("entry_id") != entryId ||
        root.getString("timeframe") != tab.timeframe || root.getString("scale") != "equity" ||
        root.getJSONObject("normalization").getDouble("initial_equity") != 1.0
    ) throw JSONException("Unexpected equity curve contract")

    val range = root.getJSONObject("displayed_range")
    val times = range.getJSONArray("datetime")
    val values = range.getJSONArray("value")
    val start = timestamp(times.getString(0))
    val end = timestamp(times.getString(1))
    val low = values.getDouble(0)
    val high = values.getDouble(1)
    if (start >= end || !low.isFinite() || !high.isFinite() || low <= 0.0 || low > high) {
        throw JSONException("Invalid equity chart range")
    }

    val series = root.getJSONArray("series")
    if (series.length() !in 1..2) throw JSONException("Unexpected number of equity lines")
    val lines = List(series.length()) { index ->
        val line = series.getJSONObject(index)
        val role = line.getString("role")
        val label = line.getString("label")
        if (role != (if (index == 0) "evaluated_1" else "benchmark") || label.isBlank()) {
            throw JSONException("Invalid equity line")
        }
        val data = line.getJSONArray("points")
        var previous = Long.MIN_VALUE
        var finiteCount = 0
        val points = List(data.length()) { pointIndex ->
            val point = data.getJSONObject(pointIndex)
            val time = timestamp(point.getString("datetime"))
            if (time <= previous) throw JSONException("Unordered equity line")
            previous = time
            val raw = point.get("value")
            val value = if (raw == JSONObject.NULL) null else {
                (raw as? Number)?.toDouble() ?: throw JSONException("Invalid equity observation")
            }
            if (value != null) {
                if (!value.isFinite() || value !in low..high || time !in start..end) {
                    throw JSONException("Equity observation outside published bounds")
                }
                finiteCount++
            }
            EquityPoint(time, value)
        }
        if (finiteCount < 2) throw JSONException("Insufficient equity data")
        EquityLine(role, label, points)
    }
    return EquitySeries(lines, start, end, low, high)
}

private fun timestamp(raw: String): Long = try {
    if (!raw.endsWith('Z')) throw JSONException("Expected a UTC timestamp")
    Instant.parse(raw).epochSecond
} catch (_: DateTimeParseException) {
    throw JSONException("Invalid equity timestamp")
}
