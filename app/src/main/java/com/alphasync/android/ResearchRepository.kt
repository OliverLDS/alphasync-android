package com.alphasync.android

import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.time.format.DateTimeParseException
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal const val RESEARCH_LIBRARY_PATH = "/api/research-library/latest.json"

internal data class ResearchLibrary(val entries: List<ResearchPlot>, val isSnapshot: Boolean)

internal data class ResearchPlot(
    val id: String,
    val title: String,
    val summary: String?,
    val slug: String,
    val dataAsOf: String?,
    val thumbnail: String?,
    val svg: String?,
    val brief: String?,
    val description: String? = null,
    val source: String? = null,
    val sourceDetail: List<String> = emptyList(),
    val methodology: String? = null,
    val panelCharts: List<ResearchPanelLink> = emptyList(),
    val renderedThrough: LocalDate? = null,
) {
    val webUrl: String
        get() = "https://alphasync.pages.dev/plots/$slug/"
}

internal data class ResearchBrief(val dataAsOf: String, val panels: List<BriefPanel>) {
    val lastObservation: String? = panels.asSequence().flatMap { it.rows.asSequence() }
        .flatMap { sequenceOf(it.latest?.date, it.previous?.date) }.filterNotNull().maxOrNull()
    val unavailableComparisons: List<String> = panels.flatMap(BriefPanel::rows)
        .groupBy(BriefRow::comparisonLabel)
        .filter { (label, rows) -> label != null && rows.all { it.previous == null } }
        .keys.filterNotNull()
}

internal data class BriefPanel(
    val title: String,
    val rows: List<BriefRow>,
    val snapshot: ResearchSnapshotGroup? = null,
)

internal data class BriefRow(
    val label: String,
    val unit: String,
    val changeUnit: String,
    val source: String,
    val latest: BriefObservation?,
    val previous: BriefObservation?,
    val change: Double?,
    val relativeChangePct: Double? = null,
    val comparisonLabel: String? = null,
)

internal data class BriefObservation(val date: String, val value: Double)

internal sealed interface ResearchDetail<out T> {
    data class Brief(val value: ResearchBrief) : ResearchDetail<Nothing>
    data class Svg<T>(val value: T) : ResearchDetail<T>
    data object Website : ResearchDetail<Nothing>
}

internal class ResearchRepository(
    private val published: AssetSource,
    private val bundled: AssetSource,
    private val fixtureOnly: Boolean = false,
    cacheDirectory: File? = null,
) {
    private val cache = ImmutableAssetCache(cacheDirectory)
    private val briefs = BoundedMemoryCache<ResearchBrief>(12) { 1 }
    private val briefReads = Array(16) { Any() }
    private val panels = BoundedMemoryCache<ResearchPanelData>(60_000) { panel ->
        panel.series.sumOf { it.points.size }.coerceAtLeast(1)
    }
    private val panelReads = Array(16) { Any() }

    val inflationReleases = PublishedCatalog(
        directory = cacheDirectory,
        key = "us-inflation-releases",
        bundled = { CatalogDocument(INFLATION_RELEASES_PATH, bundled.read(INFLATION_RELEASES_PATH)) },
        published = if (fixtureOnly) null else ({
            CatalogDocument(INFLATION_RELEASES_PATH, published.read(INFLATION_RELEASES_PATH))
        }),
        parse = { document, isSnapshot ->
            if (document.path != INFLATION_RELEASES_PATH) throw JSONException("Invalid inflation release path")
            parseInflationReleases(document.bytes, isSnapshot)
        },
    )

    val regionalReleases = ReleaseRegion.entries.associateWith { region ->
        PublishedCatalog(
            directory = cacheDirectory,
            key = region.id + "-release-tracker",
            bundled = { CatalogDocument(region.path, bundled.read(region.path)) },
            published = if (fixtureOnly) null else ({
                CatalogDocument(region.path, published.read(region.path))
            }),
            parse = { document, isSnapshot ->
                if (document.path != region.path) throw JSONException("Invalid regional release path")
                parseRegionalReleases(document.bytes, region, isSnapshot)
            },
        )
    }

    val catalog = PublishedCatalog(
        directory = cacheDirectory,
        key = "research-library",
        bundled = { CatalogDocument(RESEARCH_LIBRARY_PATH, bundled.read(RESEARCH_LIBRARY_PATH)) },
        published = if (fixtureOnly) null else ({
            CatalogDocument(RESEARCH_LIBRARY_PATH, published.read(RESEARCH_LIBRARY_PATH))
        }),
        parse = { document, isSnapshot ->
            if (document.path != RESEARCH_LIBRARY_PATH) throw JSONException("Invalid cached research path")
            parseResearchLibrary(document.bytes, isSnapshot)
        },
    )

    fun load(): ResearchLibrary = catalog.refresh(force = true)

    fun <T : Any> loadDetail(
        plot: ResearchPlot,
        isSnapshot: Boolean,
        decodeSvg: (ByteArray) -> T?,
    ): ResearchDetail<T> {
        val brief = loadBrief(plot, isSnapshot)
        if (brief != null) return ResearchDetail.Brief(brief)
        val svg = loadSvg(plot, isSnapshot, decodeSvg)
        return if (svg == null) ResearchDetail.Website else ResearchDetail.Svg(svg)
    }

    fun loadBrief(plot: ResearchPlot, isSnapshot: Boolean): ResearchBrief? {
        val path = plot.brief ?: return null
        val key = "$isSnapshot:$path:${plot.id}:${plot.dataAsOf}"
        return synchronized(briefReads[(key.hashCode() and Int.MAX_VALUE) % briefReads.size]) {
            briefs.get(key) ?: readAsset(path, isSnapshot) {
                parseResearchBrief(it, plot.id, plot.dataAsOf)
            }?.also { briefs.put(key, it) }
        }
    }

    fun loadPanel(plot: ResearchPlot, panel: ResearchPanelLink, isSnapshot: Boolean): ResearchPanelData? {
        if (panel !in plot.panelCharts) return null
        val key = "$isSnapshot:${panel.path}:${plot.dataAsOf}"
        return synchronized(panelReads[(key.hashCode() and Int.MAX_VALUE) % panelReads.size]) {
            panels.get(key) ?: readAsset(panel.path, isSnapshot) {
                parseResearchPanel(it, plot, panel)
            }?.also { panels.put(key, it) }
        }
    }

    fun <T : Any> loadSvg(
        plot: ResearchPlot,
        isSnapshot: Boolean,
        decode: (ByteArray) -> T?,
    ): T? = readAsset(plot.svg, isSnapshot, decode)

    fun <T : Any> loadThumbnail(
        plot: ResearchPlot,
        isSnapshot: Boolean,
        decode: (ByteArray) -> T?,
    ): T? = readAsset(plot.thumbnail, isSnapshot, decode)

    private fun <T : Any> readAsset(
        path: String?,
        isSnapshot: Boolean,
        decode: (ByteArray) -> T?,
    ): T? {
        if (path == null) return null
        if (!isSnapshot) {
            cache.readDisk(path)?.let { cached ->
                val value = decodeSafely(cached, decode)
                if (value != null) return value
                cache.removeDisk(path)
            }
        }

        val bytes = try {
            (if (isSnapshot) bundled else published).read(path)
        } catch (_: IOException) {
            return null
        }
        val content = decodeSafely(bytes, decode) ?: return null
        if (!isSnapshot) cache.writeDisk(path, bytes)
        return content
    }

    private fun <T : Any> decodeSafely(bytes: ByteArray, decode: (ByteArray) -> T?): T? = try {
        decode(bytes)
    } catch (_: JSONException) {
        null
    } catch (_: IOException) {
        null
    }
}

private val slugPattern = Regex("[a-z0-9]+(?:-[a-z0-9]+)*")
private val releaseIdPattern = Regex("[A-Za-z0-9]+(?:-[A-Za-z0-9]+)*")

internal fun parseResearchLibrary(bytes: ByteArray, isSnapshot: Boolean): ResearchLibrary {
    val registry = JSONObject(bytes.decodeToString())
    val releaseId = registry.nonBlank("release_id")
    if (!releaseIdPattern.matches(releaseId)) throw JSONException("Invalid research release")
    val prefix = "/generated/investlabr/releases/$releaseId/"
    val plots = registry.getJSONArray("plots").objects().filter { it.opt("published") != false }.map { row ->
        val slug = row.nonBlank("canonical_slug")
        if (!slugPattern.matches(slug)) throw JSONException("Invalid research page slug")
        val id = row.nonBlank("id")
        val dataAsOf = row.dateOrNull("data_as_of")
        ResearchPlot(
            id = id,
            title = row.nonBlank("title"),
            summary = (row.opt("summary") as? String)?.takeIf { it.isNotBlank() },
            slug = slug,
            dataAsOf = dataAsOf,
            thumbnail = row.asset("thumbnail", prefix, "thumbnails", "png"),
            svg = row.asset("plot_image", prefix, "plots", "svg"),
            brief = row.asset("brief_table", prefix, "brief-tables/v1", "json")
                ?.takeIf { it == "${prefix}brief-tables/v1/$id.json" },
            description = row.plainProse("description_md"),
            source = (row.opt("source") as? String)?.takeIf(String::isNotBlank),
            sourceDetail = row.optJSONArray("source_detail")?.let { values ->
                (0 until values.length()).mapNotNull { index ->
                    (values.opt(index) as? String)?.takeIf(String::isNotBlank)
                }
            }.orEmpty(),
            methodology = row.plainProse("methodology"),
            panelCharts = if (dataAsOf == null) emptyList() else row.panelLinks(prefix, id),
            renderedThrough = (row.opt("rendered_at") as? String)?.let { value ->
                runCatching { LocalDate.parse(value.take(10)) }.getOrNull()
            },
        )
    }
    if (plots.distinctBy { it.id }.size != plots.size) throw JSONException("Duplicate research plots")
    return ResearchLibrary(plots, isSnapshot)
}

private fun JSONObject.panelLinks(releasePrefix: String, plotId: String): List<ResearchPanelLink> {
    if (!slugPattern.matches(plotId)) return emptyList()
    val panels = optJSONArray("panel_charts") ?: return emptyList()
    return (0 until panels.length()).mapNotNull { index ->
        val panel = panels.optJSONObject(index) ?: return@mapNotNull null
        val id = panel.opt("id") as? String ?: return@mapNotNull null
        val title = (panel.opt("title") as? String)?.takeIf(String::isNotBlank) ?: return@mapNotNull null
        if (!slugPattern.matches(id)) return@mapNotNull null
        val relative = "panel-charts/v1/$plotId/$id.json"
        val absolute = releasePrefix + relative
        val path = panel.opt("path")
        if (path != absolute && path != relative) return@mapNotNull null
        ResearchPanelLink(id, title, absolute)
    }.distinctBy { it.id }
}

private fun JSONObject.plainProse(key: String): String? =
    (opt(key) as? String)?.trim()?.takeIf { it.isNotBlank() && !nonProseMarkup.containsMatchIn(it) }

private val nonProseMarkup = Regex("<[/!A-Za-z]|\\[[^]]+]\\(|\\*\\*|(?m)^\\s{0,3}(?:#{1,6}|[-*]) ")

private fun parseResearchBrief(bytes: ByteArray, plotId: String, plotDate: String?): ResearchBrief {
    val root = JSONObject(bytes.decodeToString())
    if (root.opt("schema_version") != "1.0" || root.opt("plot_id") != plotId) {
        throw JSONException("Unexpected brief version or plot")
    }
    val date = root.dateOrNull("data_as_of") ?: throw JSONException("Missing brief data date")
    if (plotDate != null && date != plotDate) throw JSONException("Brief data date does not match its plot")
    val panels = root.getJSONArray("panels").objects().map { panel ->
        if (panel.opt("layout") == "snapshot") return@map parseSnapshotPanel(panel)
        val rows = panel.getJSONArray("rows").objects().map(::parseBriefRow)
        if (rows.isEmpty()) throw JSONException("Empty research brief panel")
        BriefPanel(panel.nonBlank("title"), rows)
    }
    if (panels.isEmpty()) throw JSONException("Empty research brief")
    return ResearchBrief(date, panels)
}

private fun parseSnapshotPanel(panel: JSONObject): BriefPanel {
    val title = panel.nonBlank("title")
    val anchor = panel.dateOrNull("anchor_date")
    val end = panel.dateOrNull("observation_date")
    if ((anchor == null) != (end == null) || (anchor != null && end != null && anchor >= end)) {
        throw JSONException("Invalid snapshot window")
    }
    val rows = mutableListOf<BriefRow>()
    val sections = panel.getJSONArray("groups").objects().map { group ->
        val entries = group.getJSONArray("rows").objects().map(::parseBriefRow)
        if (entries.isEmpty() || entries.any { row ->
                row.unit != "USD billions" || row.previous != null || row.change != null ||
                    (row.latest != null && row.latest.date != end)
            }
        ) throw JSONException("Invalid snapshot values")
        rows.addAll(entries)
        ResearchSnapshotSection(group.nonBlank("title"), entries.map { ResearchSnapshotValue(it.label, it.latest?.value) })
    }
    if (sections.isEmpty()) throw JSONException("Empty snapshot")
    return BriefPanel(title, rows, ResearchSnapshotGroup(title, anchor, end, "\$bn", sections))
}

private fun parseBriefRow(row: JSONObject): BriefRow {
    val latest = row.observation("latest")
    val previous = row.observation("previous")
    val change = if (row.has("change")) row.optionalNumber("change") else null
    if ((latest != null && previous != null && previous.date >= latest.date) ||
        (change != null && (latest == null || previous == null))
    ) {
        throw JSONException("Invalid brief comparison")
    }
    return BriefRow(
        label = row.nonBlank("label"),
        unit = row.nonBlank("unit"),
        changeUnit = row.nonBlank("change_unit"),
        source = row.nonBlank("source"),
        latest = latest,
        previous = previous,
        change = change,
        relativeChangePct = if (latest != null && previous != null) {
            (row.opt("relative_change_pct") as? Number)?.toDouble()?.takeIf { it.isFinite() }
        } else null,
        comparisonLabel = (row.opt("comparison_label") as? String)?.trim()?.takeIf(String::isNotEmpty),
    )
}

private fun JSONObject.asset(key: String, releasePrefix: String, directory: String, extension: String): String? {
    val path = opt(key) as? String ?: return null
    val prefix = "$releasePrefix$directory/"
    if (!path.startsWith(prefix)) return null
    val relative = path.removePrefix(prefix)
    val allowed = Regex("(?:[A-Za-z0-9_-]+/)*[A-Za-z0-9_-]+\\.$extension")
    return path.takeIf { allowed.matches(relative) }
}

internal fun JSONObject.nonBlank(key: String): String =
    (opt(key) as? String)?.takeIf { it.isNotBlank() } ?: throw JSONException("Missing $key")

internal fun JSONObject.dateOrNull(key: String): String? {
    val raw = opt(key) ?: return null
    if (raw == JSONObject.NULL) return null
    if (raw !is String || !raw.matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}"))) {
        throw JSONException("Invalid research date")
    }
    return try {
        LocalDate.parse(raw).toString()
    } catch (_: DateTimeParseException) {
        throw JSONException("Invalid research date")
    }
}

private fun JSONObject.observation(key: String): BriefObservation? {
    val raw = get(key)
    if (raw == JSONObject.NULL) return null
    val item = raw as? JSONObject ?: throw JSONException("Invalid observation")
    val date = item.dateOrNull("date") ?: throw JSONException("Missing observation date")
    val value = item.optionalNumber("value") ?: throw JSONException("Missing observation value")
    return BriefObservation(date, value)
}

internal fun JSONObject.optionalNumber(key: String): Double? {
    val raw = get(key)
    if (raw == JSONObject.NULL) return null
    return (raw as? Number)?.toDouble()?.takeIf { it.isFinite() }
        ?: throw JSONException("Invalid $key")
}

private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }
