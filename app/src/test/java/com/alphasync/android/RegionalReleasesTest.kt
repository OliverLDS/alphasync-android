package com.alphasync.android

import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import org.json.JSONException
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RegionalReleasesTest {
    @get:Rule val cache = TemporaryFolder()

    @Test
    fun europeKeepsFlashAndRegularEventsWithTheSamePublishedValue() {
        val data = parseRegionalReleases(fixture(ReleaseRegion.EUROPE.path), ReleaseRegion.EUROPE, true)
        assertEquals(9, data.groups.sumOf { it.events.size })
        val november = data.groups.first { it.economy == "euro_area" }
        assertEquals(LocalDate.of(2026, 11, 1), november.period.date)
        assertEquals("HICP all items; euro area EA21", november.convention)
        assertEquals(listOf("flash", "regular"), november.events.map { it.stage })
        assertEquals(listOf(3.7, 3.7), november.events.map { it.value })
        assertEquals(listOf(true, false), november.events.map { it.verifiedFirstRelease })
        assertEquals(listOf(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 17)), november.events.map { it.publicationDate })
        assertEquals("Regular release", november.events.last().stageLabel)
    }

    @Test
    fun asiaPacificKeepsCountryConventionsAndPublicationPrecision() {
        val data = parseRegionalReleases(fixture(ReleaseRegion.ASIA_PACIFIC.path), ReleaseRegion.ASIA_PACIFIC, false)
        assertEquals(5, data.groups.sumOf { it.events.size })
        val china = data.groups.first { it.economy == "china" }
        val japan = data.groups.first { it.economy == "japan" }
        assertEquals(LocalDate.of(2026, 11, 1), china.period.date)
        assertEquals(LocalDate.of(2026, 10, 1), japan.period.date)
        assertEquals("CPI all items; national Japan; 2025 base", japan.convention)
        assertEquals(0.6, china.events.single().value)
        assertEquals(Instant.parse("2026-12-09T01:30:00Z"), china.events.single().publicationAt)
        assertEquals("timestamp", china.events.single().publicationPrecision)
        assertEquals("initial", china.events.single().stage)
        assertEquals(2.3, japan.events.single().value)
        assertEquals("date", japan.events.single().publicationPrecision)
    }

    @Test(expected = JSONException::class)
    fun rejectsCatalogForAnotherRegion() {
        parseRegionalReleases(fixture(ReleaseRegion.EUROPE.path), ReleaseRegion.ASIA_PACIFIC, false)
    }

    @Test
    fun revisionAndFirstSeenRetainTheirStageAndVerification() {
        val root = JSONObject(fixture(ReleaseRegion.EUROPE.path).decodeToString())
        val rows = root.getJSONArray("rows")
        val original = rows.getJSONObject(0)
        rows.put(JSONObject(original.toString()).put("release_stage", "revision")
            .put("publication_date", "2026-12-18").put("first_release_verified", false).put("value", 3.8))
        rows.put(JSONObject(original.toString()).put("release_stage", "first_seen")
            .put("publication_date", JSONObject.NULL).put("publication_precision", "retrieval")
            .put("first_release_verified", false))
        val group = parseRegionalReleases(root.toString().encodeToByteArray(), ReleaseRegion.EUROPE, false)
            .groups.first { it.economy == "euro_area" }
        assertEquals(listOf("flash", "regular", "revision", "first_seen"), group.events.map { it.stage })
        assertFalse(group.events.last().verifiedFirstRelease)
        assertEquals(3.8, group.events[2].value)
        assertTrue(group.events.last().retrievedAt != null)
    }

    @Test
    fun eachRegionalCatalogIsOnDemandAndHasAnIndependentOfflineCache() {
        val reads = mutableListOf<String>()
        val bundled = AssetSource(::fixture)
        val live = AssetSource { path -> reads.add(path); fixture(path) }
        val repository = ResearchRepository(live, bundled, cacheDirectory = cache.root)
        assertTrue(reads.isEmpty())
        val europe = repository.regionalReleases.getValue(ReleaseRegion.EUROPE).refresh()
        val asia = repository.regionalReleases.getValue(ReleaseRegion.ASIA_PACIFIC).refresh()
        assertEquals(ReleaseRegion.entries.map { it.path }, reads)
        val offline = ResearchRepository(AssetSource { throw IOException("Offline") }, bundled, cacheDirectory = cache.root)
        assertEquals(europe, offline.regionalReleases.getValue(ReleaseRegion.EUROPE).refresh())
        assertEquals(asia, offline.regionalReleases.getValue(ReleaseRegion.ASIA_PACIFIC).refresh())
    }

    private fun fixture(path: String): ByteArray = readBundledAsset(path) { name ->
        checkNotNull(javaClass.getResourceAsStream("/$name"))
    }
}
