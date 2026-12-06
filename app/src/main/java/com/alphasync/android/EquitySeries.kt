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

internal data class InitialEquitySeries(val series: EquitySeries, val isOverview: Boolean)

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

/** Emits first, last, minimum and maximum per screen column in timestamp order. */
internal fun forEachPlotPoint(
    points: List<EquityPoint>,
    start: Long,
    end: Double,
    columns: Int,
    emit: (EquityPoint) -> Unit,
) {
    val left = points.binarySearchBy(start) { it.time }
    val from = (if (left < 0) -left - 2 else left - 1).coerceAtLeast(0)
    var first = -1
    var last = -1
    var min = -1
    var max = -1
    var bucket = 0

    fun flush() {
        if (first < 0) return
        emit(points[first])
        val earlier = minOf(min, max)
        val later = maxOf(min, max)
        if (earlier > first && earlier < last) emit(points[earlier])
        if (later > earlier && later < last) emit(points[later])
        if (last > first) emit(points[last])
        first = -1
    }

    for (index in from until points.size) {
        val point = points[index]
        val value = point.value
        if (value == null) {
            flush()
            emit(point)
        } else {
            val column = ((point.time - start) / (end - start) * columns).toInt()
            if (column != bucket) flush()
            if (first < 0) {
                first = index
                min = index
                max = index
                bucket = column
            } else {
                if (value < checkNotNull(points[min].value)) min = index
                if (value > checkNotNull(points[max].value)) max = index
            }
            last = index
        }
        if (point.time > end) break
    }
    flush()
}
