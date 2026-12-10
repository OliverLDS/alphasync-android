package com.alphasync.android

import java.io.IOException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

class LivePublishedAssetsTest {
    private val live = AssetSource(::readPublishedAsset)
    private val noFallback = AssetSource { path -> throw AssertionError("Live check fell back for $path") }

    @Before
    fun requireOptIn() {
        assumeTrue("Live site smoke is opt-in", System.getProperty("alphasync.liveSmoke") == "true")
    }

    @Test
    fun dailyAndFourHourHighlightsUsePublishedPointsAndSvgFallbacks() {
        val repository = StrategyLibraryRepository(published = live, snapshot = noFallback)
        for (tab in LibraryTab.entries) {
            val catalog = repository.load(tab)
            assertFalse(catalog.isSnapshot)
            val highlights = catalog.entries.filter { it.highlightRank != null }
            assertTrue("Expected published ${tab.label} highlights", highlights.isNotEmpty())
            highlights.forEach { entry ->
                verifyCurve(entry.id, tab.timeframe, entry.chartPath, entry.pointsPath)
                if (tab == LibraryTab.FOUR_HOUR) verifyPoints(entry.overviewPath, entry.id, tab.timeframe)
            }
        }
    }

    @Test
    fun arenaCompetitorsUseSameReleasePointsAndSvgFallbacks() {
        val arena = ArenaRepository(bundled = noFallback, published = live).load()
        assertFalse(arena.isSnapshot)
        assertTrue("Expected published Arena competitors", arena.competitors.isNotEmpty())
        arena.competitors.forEach { verifyCurve(it.id, "1d", it.chartPath, it.pointsPath) }
    }

    @Test
    fun researchCatalogLoadsThePilotBriefAndRepresentativePlotAssets() {
        val repository = ResearchRepository(live, noFallback)
        val catalog = repository.load()
        assertFalse(catalog.isSnapshot)
        val pilot = catalog.entries.single { it.id == "fred-inflation-labor-dashboard" }
        assertNotNull("Expected a valid published pilot brief", repository.loadBrief(pilot, isSnapshot = false))
        val svgOnly = catalog.entries.firstOrNull { it.brief == null && it.svg != null }
        for (plot in listOfNotNull(pilot, svgOnly)) {
            verifySvg(plot.svg)
            val png = read(requireNotNull(plot.thumbnail) { "Missing ${plot.id} thumbnail" })
            assertTrue("Expected PNG for ${plot.id}", png.take(8).toByteArray().contentEquals(PNG_SIGNATURE))
        }
    }

    private fun verifyCurve(id: String, timeframe: String, svg: String?, points: String?) {
        verifySvg(svg)
        verifyPoints(points, id, timeframe)
    }

    private fun verifySvg(path: String?) {
        val url = requireNotNull(path) { "Expected a published SVG fallback" }
        val content = read(url)
        assertTrue("Expected SVG content at $url", "<svg" in content.take(4096).toByteArray().decodeToString())
    }

    private fun verifyPoints(path: String?, id: String, timeframe: String) {
        val url = requireNotNull(path) { "Missing or rejected $timeframe point link for $id" }
        parseEquitySeries(read(url), id, timeframe)
    }

    private fun read(path: String): ByteArray = try {
        live.read(path)
    } catch (error: IOException) {
        throw AssertionError("Could not fetch $path from AlphaSync", error)
    }

    private companion object {
        val PNG_SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a)
    }
}
