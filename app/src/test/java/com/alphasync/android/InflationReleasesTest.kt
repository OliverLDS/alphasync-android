package com.alphasync.android

import java.io.IOException
import java.time.LocalDate
import java.time.YearMonth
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
        assertEquals(LocalDate.of(2026, 12, 14), model.asOf)
        assertEquals(12, model.byMonth.size)
        assertEquals(24, model.byMonth.values.sumOf { it.size })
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
