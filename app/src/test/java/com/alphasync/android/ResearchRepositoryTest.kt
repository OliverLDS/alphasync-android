package com.alphasync.android

import java.io.IOException
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ResearchRepositoryTest {
    @get:Rule val cache = TemporaryFolder()

    private val publishedReads = mutableListOf<String>()
    private val fixture = AssetSource(::readFixture)
    private val bundled = ResearchRepository(fixture, fixture, fixtureOnly = true).load()
    private val pilot = bundled.entries.first()
    private val legacy = bundled.entries.first { it.brief == null }
    private val svgDecoder = { bytes: ByteArray -> "SVG".takeIf { "<svg" in bytes.decodeToString() } }

    @Test
    fun aboutReadsPublishedSourcesAndPlainMethodologyWhenAvailable() {
        assertNull(pilot.source)
        assertTrue(pilot.sourceDetail.isEmpty())
        assertNull(pilot.methodology)
        val json = JSONObject(readFixture(RESEARCH_LIBRARY_PATH).decodeToString())
        val plot = json.getJSONArray("plots").getJSONObject(0)
        plot.put("description_md", "A published plain-text description.")
        plot.put("source", "FRED")
        plot.put("source_detail", JSONArray().put("CPIAUCSL").put("UNRATE"))
        plot.put("methodology", "Uses the published observations.")
        fun read() = parseResearchLibrary(json.toString().encodeToByteArray(), false).entries.first()
        assertEquals("A published plain-text description.", read().description)
        assertEquals("FRED", read().source)
        assertEquals(listOf("CPIAUCSL", "UNRATE"), read().sourceDetail)
        assertEquals("Uses the published observations.", read().methodology)
        plot.put("description_md", "<div>Web-only content</div>")
        plot.put("methodology", JSONObject().put("url", "/methods/"))
        assertNull(read().description)
        assertNull(read().methodology)
    }

    @Test
    fun briefPreservesObservationsAndNullsWithoutReadingTheChart() {
        val repository = repository(::readFixture)
        val library = repository.load()
        assertFalse(library.isSnapshot)
        val detail = repository.loadDetail(library.entries.first(), false, svgDecoder) as ResearchDetail.Brief
        assertEquals("2026-10-01", detail.value.dataAsOf)
        val inflation = detail.value.panels[0].rows.single()
        assertEquals(BriefObservation("2026-12-01", 2.5), inflation.latest)
        assertEquals(BriefObservation("2026-11-01", 2.7), inflation.previous)
        assertEquals(-0.2, inflation.change)
        val labor = detail.value.panels[1].rows
        assertEquals(0.0, labor.first().change)
        assertNull(labor.last().latest)
        assertNull(labor.last().change)
        assertEquals(listOf(RESEARCH_LIBRARY_PATH, pilot.brief), publishedReads)

        assertEquals("SVG", repository.loadSvg(pilot, false, svgDecoder))
        assertEquals(pilot.svg, publishedReads.last())
    }

    @Test
    fun legacyAndUnavailableBriefUseTheMatchingSvg() {
        val repository = repository { path ->
            if (path == pilot.brief) throw IOException("Brief missing")
            readFixture(path)
        }
        assertEquals(ResearchDetail.Svg("SVG"), repository.loadDetail(legacy, false, svgDecoder))
        assertEquals(listOf(legacy.svg), publishedReads)
        publishedReads.clear()
        assertEquals(ResearchDetail.Svg("SVG"), repository.loadDetail(pilot, false, svgDecoder))
        assertEquals(listOf(pilot.brief, pilot.svg), publishedReads)
    }

    @Test
    fun invalidBriefAndUnavailableSvgRetainTheCanonicalWebPage() {
        val repository = repository { path ->
            if (path == pilot.brief) {
                JSONObject(readFixture(path).decodeToString()).put("plot_id", legacy.id).toString().encodeToByteArray()
            } else {
                throw IOException("SVG missing")
            }
        }
        assertEquals(ResearchDetail.Website, repository.loadDetail(pilot, false, svgDecoder))
        assertEquals(listOf(pilot.brief, pilot.svg), publishedReads)
        assertEquals("https://alphasync.pages.dev/plots/${pilot.slug}/", pilot.webUrl)
    }

    @Test
    fun briefWithSharedDataDateDifferentFromTheCatalogUsesThePublishedSvg() {
        val repository = repository { path ->
            val bytes = readFixture(path)
            if (path == pilot.brief) {
                JSONObject(bytes.decodeToString()).put("data_as_of", "2026-12-01").toString().encodeToByteArray()
            } else {
                bytes
            }
        }
        assertEquals(ResearchDetail.Svg("SVG"), repository.loadDetail(pilot, false, svgDecoder))
        assertEquals(listOf(pilot.brief, pilot.svg), publishedReads)
    }

    @Test
    fun assetLinksOutsideTheRegistryReleaseOrAllowedDirectoriesAreNeverFetched() {
        val repository = repository { path ->
            assertEquals(RESEARCH_LIBRARY_PATH, path)
            val registry = JSONObject(readFixture(path).decodeToString())
            val row = registry.getJSONArray("plots").getJSONObject(0)
            row.put("brief_table", pilot.brief!!.replace("/research-fixture/", "/another-release/"))
            row.put("plot_image", pilot.svg!!.replace("/plots/", "/other/"))
            row.put("thumbnail", pilot.thumbnail!! + "?unexpected=1")
            registry.toString().encodeToByteArray()
        }
        val plot = repository.load().entries.first()
        assertNull(plot.brief)
        assertNull(plot.svg)
        assertNull(plot.thumbnail)
        assertEquals(ResearchDetail.Website, repository.loadDetail(plot, false, svgDecoder))
        assertEquals(listOf(RESEARCH_LIBRARY_PATH), publishedReads)
    }

    @Test
    fun verifiedAssetsCacheByUrlWhileDiscoveryIsRefetched() {
        val repository = repository(::readFixture)
        repository.load()
        repository.loadDetail(pilot, false, svgDecoder)
        val oldThumbnail = repository.loadThumbnail(pilot, false) { it.size }
        assertTrue(oldThumbnail!! > 0)

        val freshRepository = repository { path ->
            if (path == RESEARCH_LIBRARY_PATH) readFixture(path) else error("Expected a cache hit for $path")
        }
        freshRepository.load()
        assertTrue(freshRepository.loadDetail(pilot, false, svgDecoder) is ResearchDetail.Brief)
        assertEquals(oldThumbnail, freshRepository.loadThumbnail(pilot, false) { it.size })
        assertEquals(listOf(RESEARCH_LIBRARY_PATH, pilot.brief, pilot.thumbnail, RESEARCH_LIBRARY_PATH), publishedReads)

        val oldUrl = requireNotNull(pilot.brief)
        val nextUrl = oldUrl.replace("/research-fixture/", "/new-release/")
        val nextRelease = repository { path ->
            when (path) {
                RESEARCH_LIBRARY_PATH -> readFixture(path).decodeToString()
                    .replace("research-fixture", "new-release").encodeToByteArray()
                nextUrl -> readFixture(oldUrl)
                else -> error("Unexpected request for $path")
            }
        }
        assertTrue(nextRelease.loadDetail(nextRelease.load().entries.first(), false, svgDecoder) is ResearchDetail.Brief)
        assertEquals(nextUrl, publishedReads.last())
    }

    @Test
    fun discoveryFailureUsesOnlyBundledAssets() {
        val repository = repository { throw IOException("Discovery unavailable") }
        val library = repository.load()
        assertTrue(library.isSnapshot)
        assertTrue(repository.loadDetail(library.entries.first(), true, svgDecoder) is ResearchDetail.Brief)
        assertEquals(listOf(RESEARCH_LIBRARY_PATH), publishedReads)
    }

    private fun repository(read: (String) -> ByteArray) = ResearchRepository(
        published = AssetSource { path ->
            publishedReads.add(path)
            read(path)
        },
        bundled = fixture,
        cacheDirectory = cache.root,
    )

    private fun readFixture(path: String): ByteArray = readBundledAsset(path) { name ->
        checkNotNull(javaClass.getResourceAsStream("/$name"))
    }
}
