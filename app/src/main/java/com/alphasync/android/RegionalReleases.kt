package com.alphasync.android

import java.net.URI
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeParseException
import org.json.JSONException
import org.json.JSONObject

internal enum class ReleaseRegion(val id: String, val title: String, val path: String, val sourceHosts: Set<String>) {
    EUROPE(
        "europe", "Europe Release Tracker", "/europe-release-tracker/releases.json",
        setOf("ec.europa.eu", "ons.gov.uk", "www.ons.gov.uk"),
    ),
    ASIA_PACIFIC(
        "asia_pacific", "Asia-Pacific Release Tracker", "/asia-pacific-release-tracker/releases.json",
        setOf("e-stat.go.jp", "www.e-stat.go.jp", "stats.gov.cn", "www.stats.gov.cn"),
    ),
}

internal data class RegionalReleases(
    val asOf: Instant,
    val isSnapshot: Boolean,
    val unavailableEconomies: List<String>,
    val groups: List<RegionalReleaseGroup>,
)

internal data class RegionalReleaseGroup(
    val economy: String,
    val seriesId: String,
    val name: String,
    val period: ReleasePeriod,
    val convention: String,
    val seasonalAdjustment: String,
    val events: List<RegionalReleaseEvent>,
)

internal data class RegionalReleaseEvent(
    val stage: String,
    val verifiedFirstRelease: Boolean,
    val publicationDate: LocalDate?,
    val publicationAt: Instant?,
    val publicationTimezone: String?,
    val publicationPrecision: String,
    val retrievedAt: Instant?,
    val value: Double?,
    val sourceUrl: String?,
) {
    val stageLabel: String get() = when (stage) {
        "flash" -> "Flash estimate"
        "regular" -> "Regular release"
        "initial" -> "Initial release"
        "revision", "revised" -> "Revision"
        "first_seen" -> "First seen"
        else -> stage.replace('_', ' ').replaceFirstChar(Char::titlecase)
    }
}

internal fun parseRegionalReleases(bytes: ByteArray, region: ReleaseRegion, isSnapshot: Boolean): RegionalReleases {
    val root = JSONObject(bytes.decodeToString())
    if (root.opt("schema_version") != "1.0" || root.opt("kind") != "regional_release_tracker" ||
        root.opt("region") != region.id || root.opt("scope") != "headline_inflation_yoy"
    ) throw JSONException("Unexpected regional release tracker")
    val cutoff = root.instant("as_of") ?: throw JSONException("Missing regional cutoff")
    val coverage = root.getJSONArray("economy_coverage")
    val economies = (0 until coverage.length()).map { coverage.getJSONObject(it) }
        .associateBy { it.nonBlank("economy") }
    val rows = root.getJSONArray("rows")
    data class GroupKey(val economy: String, val series: String, val period: ReleasePeriod)
    val groups = (0 until rows.length()).map { rows.getJSONObject(it) }.groupBy { row ->
        if (row.opt("units") != "percent" || row.opt("comparison_basis") != "year_over_year") {
            throw JSONException("Unsupported regional measurement")
        }
        val date = row.dateOrNull("observation_period")?.let(LocalDate::parse)
            ?: throw JSONException("Missing regional observation period")
        val frequency = when (row.opt("frequency")) {
            "M" -> ReleaseFrequency.MONTHLY
            "W" -> ReleaseFrequency.WEEKLY
            "Q" -> ReleaseFrequency.QUARTERLY
            else -> throw JSONException("Unsupported regional frequency")
        }
        GroupKey(row.nonBlank("economy"), row.nonBlank("series_id"), ReleasePeriod(frequency, date))
    }.map { (key, entries) ->
        val economy = economies[key.economy] ?: throw JSONException("Unknown economy")
        val convention = entries.first().nonBlank("measurement_convention")
        val adjustment = entries.first().nonBlank("seasonal_adjustment")
        val events = entries.map { row ->
            if (row.opt("measurement_convention") != convention || row.opt("seasonal_adjustment") != adjustment) {
                throw JSONException("Inconsistent measurement convention")
            }
            RegionalReleaseEvent(
                stage = row.nonBlank("release_stage"),
                verifiedFirstRelease = row.optBoolean("first_release_verified"),
                publicationDate = row.dateOrNull("publication_date")?.let(LocalDate::parse),
                publicationAt = row.instant("publication_at"),
                publicationTimezone = (row.opt("publication_timezone") as? String)?.takeIf(String::isNotBlank),
                publicationPrecision = row.nonBlank("publication_precision"),
                retrievedAt = row.instant("retrieved_at"),
                value = if (row.has("value")) row.optionalNumber("value") else null,
                sourceUrl = (row.opt("source_url") as? String)?.takeIf { officialSource(it, region) },
            )
        }
        RegionalReleaseGroup(
            key.economy, key.series, economy.nonBlank("name"), key.period, convention, adjustment,
            events.sortedWith(compareBy({ it.publicationDate ?: LocalDate.MAX }, { it.publicationAt ?: it.retrievedAt })),
        )
    }.sortedByDescending { it.period.date }
    val unavailable = economies.values.filter { it.opt("status") == "unavailable" }.map { it.nonBlank("name") }
    return RegionalReleases(cutoff, isSnapshot, unavailable, groups)
}

private fun JSONObject.instant(key: String): Instant? {
    if (isNull(key)) return null
    return try {
        Instant.parse(nonBlank(key))
    } catch (_: DateTimeParseException) {
        throw JSONException("Invalid regional timestamp")
    }
}

private fun officialSource(value: String, region: ReleaseRegion): Boolean = runCatching {
    val uri = URI(value)
    uri.scheme.equals("https", ignoreCase = true) && uri.userInfo == null &&
        uri.port in listOf(-1, 443) && uri.host?.lowercase() in region.sourceHosts
}.getOrDefault(false)
