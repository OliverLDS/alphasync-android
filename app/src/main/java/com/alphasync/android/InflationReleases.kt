package com.alphasync.android

import java.net.URI
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal const val INFLATION_RELEASES_PATH = "/us-inflation-releases/releases.json"

internal data class InflationReleases(
    val asOf: LocalDate,
    val isSnapshot: Boolean,
    val byPeriod: Map<ReleasePeriod, List<InflationRelease>>,
    val unavailableSeries: Map<ReleaseCategory, List<String>>,
)

internal enum class ReleaseCategory(val label: String) {
    INFLATION("Inflation"), JOBS("Jobs"), GROWTH("Growth & Spending"),
}

internal enum class ReleaseFrequency(val id: String) {
    WEEKLY("weekly"), MONTHLY("monthly"), QUARTERLY("quarterly"),
}

internal data class ReleasePeriod(val frequency: ReleaseFrequency, val date: LocalDate) {
    fun label(dayFormat: DateTimeFormatter, monthFormat: DateTimeFormatter): String = when (frequency) {
        ReleaseFrequency.WEEKLY -> "Week ending ${date.format(dayFormat)}"
        ReleaseFrequency.MONTHLY -> date.format(monthFormat)
        ReleaseFrequency.QUARTERLY -> "Q${(date.monthValue - 1) / 3 + 1} ${date.year}"
    }
}

internal enum class ReleaseUnit(
    val id: String,
    val category: ReleaseCategory,
    val context: String,
    val suffix: String,
    val frequency: ReleaseFrequency = ReleaseFrequency.MONTHLY,
) {
    MONTHLY_PERCENT("percent_mom_sa", ReleaseCategory.INFLATION, "Month over month, seasonally adjusted", "%"),
    MONTHLY_JOBS("thousands_jobs_mom_sa", ReleaseCategory.JOBS, "Monthly change, seasonally adjusted", "k jobs"),
    PERCENT_LEVEL("percent_level_sa", ReleaseCategory.JOBS, "Rate, seasonally adjusted", "%"),
    ANNUALIZED_QUARTERLY(
        "percent_qoq_annualized_sa", ReleaseCategory.GROWTH,
        "Quarter over quarter, annualized and seasonally adjusted", "%", ReleaseFrequency.QUARTERLY,
    ),
    WEEKLY_CLAIMS(
        "thousands_claims_sa", ReleaseCategory.JOBS,
        "Seasonally adjusted", "k claims", ReleaseFrequency.WEEKLY,
    ),
}

private val releaseCategories = mapOf(
    "CPI" to ReleaseCategory.INFLATION,
    "PCE" to ReleaseCategory.INFLATION,
    "CPI_HEADLINE" to ReleaseCategory.INFLATION,
    "PCE_HEADLINE" to ReleaseCategory.INFLATION,
    "PAYEMS" to ReleaseCategory.JOBS,
    "UNRATE" to ReleaseCategory.JOBS,
    "AHE" to ReleaseCategory.JOBS,
    "INITIAL_CLAIMS" to ReleaseCategory.JOBS,
    "CLAIMS_4W_AVG" to ReleaseCategory.JOBS,
    "GDPC1" to ReleaseCategory.GROWTH,
    "REAL_PCE" to ReleaseCategory.GROWTH,
)

internal data class InflationRelease(
    val series: String,
    val measure: String,
    val unit: ReleaseUnit,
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
    val category: ReleaseCategory get() = releaseCategories[series] ?: unit.category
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
        val date = row.releaseDate("observation_period") ?: throw JSONException("Missing observation period")
        val unit = ReleaseUnit.entries.find { it.id == row.opt("units") }
            ?: throw JSONException("Unsupported release tracker units")
        val frequency = if (row.isNull("frequency")) unit.frequency else {
            ReleaseFrequency.entries.find { it.id == row.opt("frequency") }
                ?: throw JSONException("Unsupported release tracker frequency")
        }
        val periodDate = when (frequency) {
            ReleaseFrequency.WEEKLY -> date
            ReleaseFrequency.MONTHLY -> date.withDayOfMonth(1)
            ReleaseFrequency.QUARTERLY -> date.withDayOfMonth(1).withMonth((date.monthValue - 1) / 3 * 3 + 1)
        }
        val firstPrint = row.availableNumber("first_print", "first_print_status")
        val revision = row.availableNumber("latest_revision", "latest_revision_status")
        val estimate = row.availableNumber("econvitals_estimate", "econvitals_estimate_status")
        ReleasePeriod(frequency, periodDate) to InflationRelease(
            series = row.nonBlank("series"),
            measure = row.nonBlank("measure"),
            unit = unit,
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
    }.sortedByDescending { it.first.date }
    if (releases.distinctBy { (period, row) -> period to row.series }.size != releases.size) {
        throw JSONException("Duplicate inflation releases")
    }
    val coverage = when (val value = root.opt("series_coverage")) {
        is JSONArray -> (0 until value.length()).mapNotNull(value::optJSONObject)
        is JSONObject -> value.keys().asSequence().mapNotNull(value::optJSONObject).toList()
        else -> emptyList()
    }
    val unavailable = coverage.mapNotNull { item ->
        if (item.opt("status") != "unavailable") return@mapNotNull null
        val series = item.opt("series") as? String ?: return@mapNotNull null
        val category = releaseCategories[series] ?: return@mapNotNull null
        val label = (item.opt("measure") as? String)?.takeIf(String::isNotBlank) ?: return@mapNotNull null
        category to label
    }.groupBy({ it.first }, { it.second })
    return InflationReleases(asOf, isSnapshot, releases.groupBy({ it.first }, { it.second }), unavailable)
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
