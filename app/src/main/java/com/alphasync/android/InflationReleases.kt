package com.alphasync.android

import java.net.URI
import java.time.LocalDate
import java.time.YearMonth
import org.json.JSONException
import org.json.JSONObject

internal const val INFLATION_RELEASES_PATH = "/us-inflation-releases/releases.json"

internal data class InflationReleases(
    val asOf: LocalDate,
    val isSnapshot: Boolean,
    val byMonth: Map<YearMonth, List<InflationRelease>>,
)

internal data class InflationRelease(
    val series: String,
    val measure: String,
    val releaseDate: LocalDate?,
    val firstPrint: Double?,
    val firstPrintCheck: String?,
    val officialUrl: String?,
    val officialPercent: Double?,
    val officialDecimals: Int?,
    val latestRevision: Double?,
    val latestRevisionDate: LocalDate?,
    val estimate: Double?,
    val estimateDate: LocalDate?,
    val difference: Double?,
) {
    val fromInitialVintage: Boolean get() = firstPrintCheck == "derived_initial_vintage"
}

internal fun parseInflationReleases(bytes: ByteArray, isSnapshot: Boolean): InflationReleases {
    val root = JSONObject(bytes.decodeToString())
    if (root.opt("schema_version") != "1.0" || root.opt("kind") != "inflation_release_preview") {
        throw JSONException("Unsupported inflation release catalog")
    }
    val asOf = root.releaseDate("as_of") ?: throw JSONException("Missing inflation catalog cutoff")
    val rows = root.getJSONArray("rows")
    val releases = (0 until rows.length()).map { index ->
        val row = rows.getJSONObject(index)
        val month = row.releaseDate("observation_period") ?: throw JSONException("Missing observation period")
        if (row.opt("units") != "percent_mom_sa") throw JSONException("Unsupported inflation units")
        val firstPrint = row.availableNumber("first_print", "first_print_status")
        val revision = row.availableNumber("latest_revision", "latest_revision_status")
        val estimate = row.availableNumber("econvitals_estimate", "econvitals_estimate_status")
        YearMonth.from(month) to InflationRelease(
            series = row.nonBlank("series"),
            measure = row.nonBlank("measure"),
            releaseDate = row.releaseDate("release_date"),
            firstPrint = firstPrint,
            firstPrintCheck = row.opt("first_print_check") as? String,
            officialUrl = (row.opt("official_release_url") as? String)?.takeIf(::isOfficialReleaseUrl),
            officialPercent = row.readNumber("official_reported_percent"),
            officialDecimals = (row.opt("official_reported_decimals") as? Number)?.toInt()?.takeIf { it in 0..6 },
            latestRevision = revision,
            latestRevisionDate = if (revision == null) null else row.releaseDate("latest_revision_date"),
            estimate = estimate,
            estimateDate = if (estimate == null) null else row.releaseDate("econvitals_estimate_date"),
            difference = if (firstPrint == null || estimate == null) null else row.readNumber("first_print_minus_econvitals"),
        )
    }.sortedByDescending { it.first }
    if (releases.distinctBy { (month, row) -> month to row.series }.size != releases.size) {
        throw JSONException("Duplicate inflation releases")
    }
    return InflationReleases(asOf, isSnapshot, releases.groupBy({ it.first }, { it.second }))
}

private fun JSONObject.readNumber(key: String): Double? = if (has(key)) optionalNumber(key) else null

private fun JSONObject.availableNumber(key: String, status: String): Double? =
    if (opt(status) == "available") readNumber(key) else null

private fun JSONObject.releaseDate(key: String): LocalDate? = dateOrNull(key)?.let(LocalDate::parse)

private fun isOfficialReleaseUrl(value: String): Boolean = runCatching {
    val uri = URI(value)
    uri.scheme.equals("https", ignoreCase = true) && uri.userInfo == null && uri.port in listOf(-1, 443) &&
        uri.host?.lowercase() in setOf("bls.gov", "www.bls.gov", "bea.gov", "www.bea.gov")
}.getOrDefault(false)
