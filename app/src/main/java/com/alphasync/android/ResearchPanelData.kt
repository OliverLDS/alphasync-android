package com.alphasync.android

import java.time.LocalDate
import org.json.JSONException
import org.json.JSONObject

internal data class ResearchPanelLink(val id: String, val title: String, val path: String)

internal data class ResearchPanelData(val unit: String, val series: List<ResearchPanelSeries>)

internal data class ResearchPanelSeries(val label: String, val source: String, val points: List<ResearchPanelPoint>)

internal data class ResearchPanelPoint(val date: LocalDate, val value: Double?)

internal fun parseResearchPanel(bytes: ByteArray, plot: ResearchPlot, link: ResearchPanelLink): ResearchPanelData {
    val root = JSONObject(bytes.decodeToString())
    val date = root.dateOrNull("data_as_of")
    if (root.opt("schema_version") != "1.0" || root.opt("plot_id") != plot.id ||
        root.opt("panel_id") != link.id || root.opt("title") != link.title ||
        date == null || date != plot.dataAsOf
    ) throw JSONException("Research panel does not match its catalog entry")

    val lines = root.getJSONArray("series")
    if (lines.length() == 0) throw JSONException("Empty research panel")
    val series = (0 until lines.length()).map { index ->
        val line = lines.getJSONObject(index)
        val points = line.getJSONArray("points")
        var previous: LocalDate? = null
        val samples = (0 until points.length()).map { pointIndex ->
            val point = points.getJSONObject(pointIndex)
            val day = point.dateOrNull("date")?.let(LocalDate::parse)
                ?: throw JSONException("Missing research observation date")
            if (previous?.let { day <= it } == true || plot.renderedThrough?.let { day > it } == true) {
                throw JSONException("Invalid research observation order or date")
            }
            previous = day
            ResearchPanelPoint(day, point.optionalNumber("value"))
        }
        ResearchPanelSeries(line.nonBlank("label"), line.nonBlank("source"), samples)
    }
    return ResearchPanelData(root.nonBlank("unit"), series)
}
