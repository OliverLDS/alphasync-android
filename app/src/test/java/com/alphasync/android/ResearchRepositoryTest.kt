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
    fun panelLoadsIndependentlyAndCachesPublishedPointsByUrl() {
        val repository = repository(::readFixture)
        val plot = repository.load().entries.first()
        assertEquals(2, plot.panelCharts.size)
        assertTrue(repository.loadDetail(plot, false, svgDecoder) is ResearchDetail.Brief)
        assertEquals(listOf(RESEARCH_LIBRARY_PATH, plot.brief), publishedReads)
        val link = plot.panelCharts.first()
        val panel = checkNotNull(repository.loadPanel(plot, link, false))
        assertEquals("%", panel.unit)
        assertEquals(listOf(4.6, null, 3.8, 3.5, 3.4), panel.series.single().points.map { it.value })
        assertEquals("2026-12-01", panel.series.single().points.last().date.toString())
        assertEquals(panel, repository.loadPanel(plot, link, false))
        val restarted = repository { throw IOException("Offline") }
        assertEquals(panel, restarted.loadPanel(plot, link, false))
        assertEquals(listOf(RESEARCH_LIBRARY_PATH, plot.brief, link.path), publishedReads)
    }

    @Test
    fun readsNewBoardsThroughTheStandardBriefAndPanelContract() {
        val boards = listOf(
            Triple("household-credit-housing", "Household Credit & Housing", "USD billions"),
            Triple("funding-liquidity", "Funding & Liquidity", "USD trillions"),
            Triple("global-credit-capital-flows", "Global Credit & Capital Flows", "EUR trillions"),
        )
        val registry = JSONObject(readFixture(RESEARCH_LIBRARY_PATH).decodeToString())
        val template = registry.getJSONArray("plots").getJSONObject(0)
        val originalBrief = checkNotNull(pilot.brief)
        val originalPanel = pilot.panelCharts.first()
        val assets = mutableMapOf<String, ByteArray>()
        val rows = JSONArray()
        for ((id, title, unit) in boards) {
            val briefPath = originalBrief.replace(pilot.id, id)
            val panelPath = originalPanel.path.replace(pilot.id, id)
            val panelLink = JSONObject().put("id", originalPanel.id).put("title", originalPanel.title).put("path", panelPath)
            rows.put(JSONObject(template.toString()).put("id", id).put("canonical_slug", id).put("title", title)
                .put("brief_table", briefPath).put("panel_charts", JSONArray().put(panelLink)))
            val brief = JSONObject(readFixture(originalBrief).decodeToString()).put("plot_id", id)
            brief.getJSONArray("panels").getJSONObject(0).getJSONArray("rows").getJSONObject(0)
                .put("unit", unit).put("change_unit", unit)
            assets[briefPath] = brief.toString().encodeToByteArray()
            assets[panelPath] = JSONObject(readFixture(originalPanel.path).decodeToString())
                .put("plot_id", id).put("unit", unit).toString().encodeToByteArray()
        }
        assets[RESEARCH_LIBRARY_PATH] = registry.put("plots", rows).toString().encodeToByteArray()
        val repository = repository { path -> assets.getValue(path) }
        val plots = repository.load().entries
        assertEquals(boards.map { it.first }, plots.map { it.id })
        for ((plot, board) in plots.zip(boards)) {
            val detail = repository.loadDetail(plot, false, svgDecoder) as ResearchDetail.Brief
            assertEquals(board.third, detail.value.panels.first().rows.first().unit)
        }
        assertFalse(publishedReads.any { "/panel-charts/" in it })
        for ((plot, board) in plots.zip(boards)) {
            assertEquals(board.third, repository.loadPanel(plot, plot.panelCharts.single(), false)?.unit)
        }
    }

    @Test
    fun panelLinksRejectWrongReleaseAndUnsafePathsWithoutBreakingTheCatalog() {
        val raw = JSONObject(readFixture(RESEARCH_LIBRARY_PATH).decodeToString())
        val row = raw.getJSONArray("plots").getJSONObject(0)
        val first = row.getJSONArray("panel_charts").getJSONObject(0)
        val second = row.getJSONArray("panel_charts").getJSONObject(1)
        first.put("path", pilot.panelCharts[0].path.replace("research-fixture", "different-release"))
        second.put("path", pilot.panelCharts[1].path.substringAfter("/research-fixture/"))
        val entries = parseResearchLibrary(raw.toString().encodeToByteArray(), false).entries
        assertEquals(listOf(pilot.panelCharts[1]), entries.first().panelCharts)
        assertTrue(entries.drop(1).all { it.panelCharts.isEmpty() })
        second.put("path", "../" + second.getString("path"))
        assertTrue(parseResearchLibrary(raw.toString().encodeToByteArray(), false).entries.first().panelCharts.isEmpty())
    }

    @Test
    fun panelValidationRejectsWrongIdentityBlankLabelsAndBadPoints() {
        val link = pilot.panelCharts.first()
        val changes: List<(JSONObject) -> Unit> = listOf(
            { it.put("plot_id", "wrong-plot") },
            { it.put("panel_id", "wrong-panel") },
            { it.put("title", "Wrong title") },
            { it.put("data_as_of", "2026-12-01") },
            { it.put("unit", " ") },
            { it.getJSONArray("series").getJSONObject(0).put("label", "") },
            { it.getJSONArray("series").getJSONObject(0).put("source", "") },
            { it.getJSONArray("series").getJSONObject(0).getJSONArray("points").getJSONObject(1).put("date", "2026-08-01") },
            { it.getJSONArray("series").getJSONObject(0).getJSONArray("points").getJSONObject(4).put("date", "2026-12-09") },
            { it.getJSONArray("series").getJSONObject(0).getJSONArray("points").getJSONObject(0).put("value", "4.6") },
            { it.getJSONArray("series").getJSONObject(0).getJSONArray("points").getJSONObject(0).remove("value") },
        )
        changes.forEach { change ->
            val repository = repository { path ->
                val json = JSONObject(readFixture(path).decodeToString())
                change(json)
                json.toString().encodeToByteArray()
            }
            assertNull(repository.loadPanel(pilot, link, false))
        }
    }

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
    fun briefParsesSnapshotGroupsAndKeepsOrdinaryPanels() {
        val plot = legacy.copy(
            dataAsOf = "2026-12-09",
            brief = "/generated/investlabr/releases/research-fixture/brief-tables/v1/fred-balance-sheet-mirror-board.json",
        )
        val repository = repository {
            checkNotNull(javaClass.getResourceAsStream("/research/grouped-balance-brief.json")).use { it.readBytes() }
        }
        val brief = checkNotNull(repository.loadBrief(plot, false))
        val group = checkNotNull(brief.panels.first().snapshot)
        assertEquals("2026-06-17", group.start)
        assertEquals("2026-12-09", group.end)
        assertEquals("\$bn", group.unit)
        assertEquals(listOf("Assets", "Liabilities and absorption factors"), group.sections.map { it.title })
        assertEquals(9, group.sections.sumOf { it.rows.size })
        assertEquals(6.683, group.sections.first().rows.first().value!!, 0.00001)
        assertEquals(2, brief.panels.drop(1).count { it.snapshot == null })
    }

    @Test
    fun briefPreservesObservationsAndNullsWithoutReadingTheChart() {
        val repository = repository(::readFixture)
        val library = repository.load()
        assertFalse(library.isSnapshot)
        val detail = repository.loadDetail(library.entries.first(), false, svgDecoder) as ResearchDetail.Brief
        assertEquals("2026-10-01", detail.value.dataAsOf)
        assertTrue(detail.value.unavailableComparisons.isEmpty())
        val inflation = detail.value.panels[0].rows.single()
        assertEquals(BriefObservation("2026-12-01", 2.5), inflation.latest)
        assertEquals(BriefObservation("2026-11-01", 2.7), inflation.previous)
        assertEquals(-0.2, inflation.change)
        assertNull(inflation.relativeChangePct)
        assertNull(inflation.comparisonLabel)
        val labor = detail.value.panels[1].rows
        assertEquals(0.0, labor.first().change)
        assertNull(labor.last().latest)
        assertNull(labor.last().change)
        assertEquals(listOf(RESEARCH_LIBRARY_PATH, pilot.brief), publishedReads)

        assertEquals("SVG", repository.loadSvg(pilot, false, svgDecoder))
        assertEquals(pilot.svg, publishedReads.last())
    }

    @Test
    fun readsRelativeChangesAndNamedReferencesWhileKeepingOlderObservations() {
        val repository = repository { path ->
            val bytes = readFixture(path)
            if (path != pilot.brief) bytes else {
                val brief = JSONObject(bytes.decodeToString())
                val rows = brief.getJSONArray("panels").getJSONObject(0).getJSONArray("rows")
                val original = rows.getJSONObject(0)
                fun copyRow() = JSONObject(original.toString())
                rows.put(copyRow().put("relative_change_pct", -7.41).put("comparison_label", " 90-day ref. "))
                rows.put(copyRow().put("relative_change_pct", 0).also { it.remove("change") })
                rows.put(copyRow().put("relative_change_pct", JSONObject.NULL).put("comparison_label", " "))
                rows.put(copyRow().put("relative_change_pct", "NaN").put("comparison_label", 4))
                rows.put(copyRow().put("previous", JSONObject.NULL).put("change", JSONObject.NULL)
                    .put("relative_change_pct", 10).put("comparison_label", "90-day ref."))
                rows.put(copyRow().put("previous", JSONObject.NULL).put("change", JSONObject.NULL)
                    .put("comparison_label", "30-day ref."))
                brief.toString().encodeToByteArray()
            }
        }
        val brief = checkNotNull(repository.loadBrief(pilot, false))
        val rows = brief.panels.first().rows
        assertNull(rows[0].relativeChangePct)
        assertEquals(-7.41, rows[1].relativeChangePct)
        assertEquals(-0.2, rows[1].change)
        assertEquals("90-day ref.", rows[1].comparisonLabel)
        assertEquals("2026-11-01", rows[1].previous?.date)
        assertEquals(0.0, rows[2].relativeChangePct)
        assertNull(rows[2].change)
        assertEquals("2026-11-01", rows[2].previous?.date)
        for (row in rows.subList(3, 5)) {
            assertNull(row.relativeChangePct)
            assertNull(row.comparisonLabel)
        }
        assertEquals(-0.2, rows[4].change)
        assertNull(rows[5].previous)
        assertNull(rows[5].relativeChangePct)
        assertEquals("90-day ref.", rows[5].comparisonLabel)
        assertEquals(listOf("30-day ref."), brief.unavailableComparisons)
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

internal fun groupedResearchBriefFixture(bytes: ByteArray): ByteArray {
    val root = JSONObject(bytes.decodeToString())
    val legacy = root.getJSONArray("panels").getJSONObject(0)
    fun group(title: String, label: String, value: Double) = JSONObject().put("title", title).put("rows",
        JSONArray().put(JSONObject()
            .put("label", label).put("source", "Example")
            .put("unit", "USD billions").put("change_unit", "USD billions")
            .put("latest", JSONObject().put("date", "2026-12-01").put("value", value))
            .put("previous", JSONObject.NULL).put("change", JSONObject.NULL)),
    )
    val snapshot = JSONObject().put("title", "Change since the anchor").put("layout", "snapshot")
        .put("anchor_date", "2026-11-01").put("observation_date", "2026-12-01")
        .put("groups", JSONArray()
            .put(group("Assets", "Total assets", 6.68))
            .put(group("Liabilities and absorption factors", "Other liabilities", -1.35)))
    return root.put("panels", JSONArray().put(snapshot).put(legacy)).toString().encodeToByteArray()
}
