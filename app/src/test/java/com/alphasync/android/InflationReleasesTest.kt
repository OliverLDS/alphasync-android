package com.alphasync.android

import java.io.IOException
import java.time.LocalDate
import java.time.YearMonth
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class InflationReleasesTest {
    @get:Rule val cache = TemporaryFolder()

    @Test
    fun publishedSnapshotPreservesVerifiedDerivedAndUnavailableValues() {
        val model = parseInflationReleases(fixture(INFLATION_RELEASES_PATH), isSnapshot = false)
        assertEquals(LocalDate.of(2026, 12, 15), model.asOf)
        assertEquals(12, model.byMonth.size)
        assertEquals(48, model.byMonth.values.sumOf { it.size })
        assertEquals(listOf("Unemployment rate"), model.unavailableSeries[ReleaseCategory.JOBS])
        assertEquals(YearMonth.of(2026, 10), model.byMonth.keys.first())
        val matched = model.byMonth.values.first().first { it.series == "CPI" }
        assertFalse(matched.fromInitialVintage)
        assertEquals(0.3, matched.officialPercent)
        assertTrue(matched.officialUrl!!.startsWith("https://www.bls.gov/"))
        assertEquals(0.0853, matched.difference)
        assertNull(matched.latestRevision)
        val derived = model.byMonth.getValue(YearMonth.of(2026, 9)).first { it.series == "PCE" }
        assertTrue(derived.fromInitialVintage)
        assertEquals(LocalDate.of(2026, 10, 29), derived.releaseDate)
        assertEquals(0.3249, derived.latestRevision)
        assertEquals(0.324, derived.estimate)
        assertNull(derived.officialUrl)
        assertNull(derived.officialPercent)
        val unavailable = model.byMonth.getValue(YearMonth.of(2025, 11)).first { it.series == "CPI" }
        assertNull(unavailable.firstPrint)
        assertNull(unavailable.latestRevision)
        assertNull(unavailable.estimate)
        assertNull(unavailable.difference)
    }

    @Test
    fun extendedTrackerParsesHeadlineInflationJobsAndQuarterlyGrowth() {
        val model = parseInflationReleases(extendedReleaseTrackerFixture(fixture(INFLATION_RELEASES_PATH)), false)
        val october = model.byMonth.getValue(YearMonth.of(2026, 10)).associateBy { it.series }
        assertEquals(ReleaseCategory.INFLATION, october.getValue("CPI_HEADLINE").unit.category)
        assertEquals(ReleaseCategory.INFLATION, october.getValue("PCE_HEADLINE").unit.category)
        val payroll = october.getValue("PAYEMS")
        assertEquals("k jobs", payroll.unit.suffix)
        assertEquals(-45.0, payroll.firstPrint)
        assertEquals(ReleaseUnit.PERCENT_LEVEL, october.getValue("UNRATE").unit)
        val gdp = model.byMonth.getValue(YearMonth.of(2026, 7)).single { it.series == "GDPC1" }
        assertEquals(ReleaseUnit.ANNUALIZED_QUARTERLY, gdp.unit)
        assertEquals(2.1, gdp.firstPrint)
        val unavailable = JSONObject(extendedReleaseTrackerFixture(fixture(INFLATION_RELEASES_PATH)).decodeToString())
        unavailable.put("series_coverage", JSONArray().put(
            JSONObject().put("series", "GDPC1").put("measure", "Real GDP").put("status", "unavailable"),
        ))
        assertEquals(
            listOf("Real GDP"),
            parseInflationReleases(unavailable.toString().encodeToByteArray(), false).unavailableSeries[ReleaseCategory.GROWTH],
        )
    }

    @Test
    fun trackerRequestsOnlyOnOpenAndReusesCachedDataOffline() {
        val paths = mutableListOf<String>()
        val bundled = AssetSource(::fixture)
        val published = AssetSource { path ->
            paths.add(path)
            fixture(path)
        }
        val repository = ResearchRepository(published, bundled, cacheDirectory = cache.root)
        repository.load()
        assertEquals(listOf(RESEARCH_LIBRARY_PATH), paths)
        val loaded = repository.inflationReleases.refresh()
        assertEquals(loaded, repository.inflationReleases.refresh())
        assertEquals(listOf(RESEARCH_LIBRARY_PATH, INFLATION_RELEASES_PATH), paths)
        val offline = ResearchRepository(AssetSource { throw IOException("Offline") }, bundled, cacheDirectory = cache.root)
        assertEquals(loaded, offline.inflationReleases.refresh())
        assertTrue(offline.inflationReleases.lastRefreshFailed)
        val fresh = ResearchRepository(AssetSource { throw IOException("Offline") }, bundled)
        assertTrue(fresh.inflationReleases.refresh().isSnapshot)
    }

    @Test
    fun officialLinksAreLimitedToReleaseAgencies() {
        val json = JSONObject(fixture(INFLATION_RELEASES_PATH).decodeToString())
        val row = json.getJSONArray("rows").getJSONObject(0)
        row.put("official_release_url", "https://www.bea.gov.unrelated.example/release")
        val result = parseInflationReleases(json.toString().encodeToByteArray(), false)
        assertNull(result.byMonth.values.first().first().officialUrl)
    }

    private fun fixture(path: String): ByteArray = readBundledAsset(path) { name ->
        checkNotNull(javaClass.getResourceAsStream("/$name"))
    }
}

internal fun extendedReleaseTrackerFixture(bytes: ByteArray): ByteArray {
    val root = JSONObject(bytes.decodeToString())
    val original = root.getJSONArray("rows")
    val rows = JSONArray()
    for (index in 0 until original.length()) {
        val row = original.getJSONObject(index)
        if (row.opt("series") in setOf("CPI", "PCE")) rows.put(row)
    }
    fun row(series: String, label: String, unit: ReleaseUnit, value: Double, period: String = "2026-10-01") =
        JSONObject().put("series", series).put("measure", label).put("units", unit.id)
            .put("observation_period", period).put("release_date", "2026-11-21")
            .put("first_print", value).put("first_print_status", "available")
            .put("first_print_check", "derived_initial_vintage")
    rows.put(row("CPI_HEADLINE", "Headline CPI", ReleaseUnit.MONTHLY_PERCENT, 0.4))
    rows.put(row("PCE_HEADLINE", "Headline PCE", ReleaseUnit.MONTHLY_PERCENT, 0.2))
    rows.put(row("PAYEMS", "Payroll change", ReleaseUnit.MONTHLY_JOBS, -45.0))
    rows.put(row("UNRATE", "Unemployment rate", ReleaseUnit.PERCENT_LEVEL, 4.5))
    rows.put(row("GDPC1", "Real GDP", ReleaseUnit.ANNUALIZED_QUARTERLY, 2.1, "2026-07-01"))
    root.remove("series_coverage")
    return root.put("rows", rows).put("scope", "us_macro_release_tracker_v1").toString().encodeToByteArray()
}
