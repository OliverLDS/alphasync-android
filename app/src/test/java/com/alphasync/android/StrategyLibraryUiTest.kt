package com.alphasync.android

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import java.io.IOException
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w393dp-h873dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StrategyLibraryUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun strategySearchCombinesTimeframesAndKeepsChartCoverageSeparateFromSelectionSeasons() {
        val reads = ConcurrentLinkedQueue<String>()
        val repository = StrategyLibraryRepository(
            published = AssetSource { error("Expected the bundled snapshot") },
            snapshot = AssetSource { path ->
                reads.add(path)
                readBundledAsset(path) { name ->
                    checkNotNull(javaClass.getResourceAsStream("/$name"))
                }
            },
            fixtureOnly = true,
        )
        val saved = SavedItems()
        compose.setContent { MaterialTheme { StrategyLibraryApp(repository, saved) } }
        awaitText("1D, 4H · Bundled snapshot")
        compose.onNodeWithText("2026-12-04", substring = true).assertDoesNotExist()
        compose.onNodeWithText("2026-12-06", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Strategy").assertIsDisplayed()
        compose.onNodeWithText("Monitor").assertDoesNotExist()
        compose.onNodeWithText("Highlighted", substring = true).assertDoesNotExist()
        val search = compose.onNode(hasSetTextAction())
        val list = compose.onNode(hasScrollAction())
        val tltRow = hasClickAction() and hasText("TLT", substring = true) and
            hasText("Buy-and-Hold") and hasText("1D")
        val solRow = hasClickAction() and hasText("SOL/USDT-PERP", substring = true) and
            hasText("Constant Exposure") and hasText("4H")
        search.performTextInput("SOL 4H")
        list.performScrollToNode(solRow)
        compose.onNode(solRow).assertIsDisplayed()
        search.performTextClearance()
        search.performTextInput("Buy-and-Hold")
        list.performScrollToNode(tltRow)
        compose.onNode(tltRow).performClick()
        compose.onNodeWithText("1D · Backtested").assertIsDisplayed()
        compose.onNodeWithText("Current signal · Long").assertIsDisplayed()
        compose.onNodeWithText("No equity curve is published for this entry").assertIsDisplayed()
        compose.onNodeWithContentDescription("Bookmark").assertIsOff().performClick()

        compose.onNodeWithText("‹  Strategy").performClick()
        compose.onNode(tltRow).assertIsDisplayed()
        search.performTextClearance()
        search.performTextInput("multi-asset portfolio")
        val portfolio = hasClickAction() and hasText("Equal Weight Rebalance") and hasText("1D")
        list.performScrollToNode(portfolio)
        compose.onNode(portfolio).assertIsDisplayed()
        search.performTextClearance()
        search.performTextInput("GLD")
        compose.onNode(hasClickAction() and hasText("GLD", substring = true) and hasText("Buy-and-Hold")).performClick()
        awaitText("Chart · 2025-12-31")
        compose.onNodeWithText("Historical simulation", substring = true).assertDoesNotExist()
        assertSelectionMetrics()

        compose.onNodeWithText("‹  Strategy").performClick()
        search.performTextClearance()
        search.performTextInput("ETH 4H")
        compose.onNode(
            hasClickAction() and hasText("ETH/USDT-PERP", substring = true) and
                hasText("Adaptive Momentum") and hasText("4H")
        ).performClick()
        compose.waitUntil(timeoutMillis = 15_000) {
            compose.onAllNodesWithContentDescription("Expand chart").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("4H · Backtested").assertIsDisplayed()
        compose.onNodeWithText("Current signal · Flat").assertIsDisplayed()
        compose.onNodeWithText("Equity multiple").assertIsDisplayed()
        compose.onNodeWithText("Chart · 2026-12-06").assertIsDisplayed()

        fun fetchedFullChart() = reads.any {
            "/curve-points/v1/adaptive-momentum-crypto-perpetual-eth-usdt-" in it
        }

        assertFalse(fetchedFullChart())
        compose.onNodeWithText("Expand chart").assertDoesNotExist()
        compose.onNodeWithContentDescription("Expand chart").assertHasClickAction().performClick()
        awaitText("Zoom in")
        compose.waitUntil(timeoutMillis = 15_000) { fetchedFullChart() }
        compose.onNodeWithContentDescription("Exit fullscreen").assertHasClickAction().performClick()
        compose.onNodeWithText("Zoom in").assertDoesNotExist()
        val trades = compose.onNodeWithContentDescription("Simulated trades").assertHasClickAction()
        val tradeBounds = trades.getUnclippedBoundsInRoot()
        assertTrue(tradeBounds.right - tradeBounds.left >= 48.dp && tradeBounds.bottom - tradeBounds.top >= 48.dp)
        compose.onNodeWithText("Simulated trades").assertDoesNotExist()
        trades.performClick()
        compose.onNode(hasText("Simulated trades") and heading).assertIsDisplayed()
        compose.onNodeWithText("Close").performClick()
        compose.onNodeWithContentDescription("Bookmark").assertIsOff().performClick()
        compose.runOnIdle {
            assertEquals(
                setOf("library/1d/buy_hold--tlt", "library/4h/adaptive_momentum--crypto.perpetual.eth-usdt"),
                saved.keys,
            )
        }
        assertSelectionMetrics()
    }

    @Test
    fun fourHourSearchAndDetailStayAvailableWhenDailyCannotLoad() {
        val reads = ConcurrentLinkedQueue<String>()
        val dailyUnavailable = AtomicBoolean(true)
        val repository = StrategyLibraryRepository(
            published = AssetSource { path ->
                reads.add(path)
                if (path == DAILY_POINTER_PATH && dailyUnavailable.get()) throw IOException("Daily unavailable")
                readFixture(path)
            },
            snapshot = AssetSource { path ->
                if (path == DAILY_POINTER_PATH) throw IOException("No Daily snapshot")
                readFixture(path)
            },
        )
        compose.setContent { MaterialTheme { StrategyLibraryApp(repository) } }
        awaitText("1D strategies unavailable")
        compose.onNode(hasSetTextAction()).performTextInput("ETH 4H")
        val fourHourRow = hasClickAction() and hasText("ETH/USDT-PERP", substring = true) and hasText("Adaptive Momentum")
        compose.waitUntil(timeoutMillis = 15_000) { compose.onAllNodes(fourHourRow).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(fourHourRow).performClick()
        awaitText("Chart · 2026-12-06")
        compose.onNodeWithText("Data · 2026-12-06").assertIsDisplayed()
        compose.onNodeWithText("‹  Strategy").performClick()
        dailyUnavailable.set(false)
        compose.onNodeWithText("Retry").performClick()
        compose.onNode(hasSetTextAction()).performTextClearance()
        compose.onNode(hasSetTextAction()).performTextInput("GLD")
        val dailyRow = hasClickAction() and hasText("GLD", substring = true) and hasText("Buy-and-Hold")
        compose.waitUntil(timeoutMillis = 15_000) { compose.onAllNodes(dailyRow).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(dailyRow).performClick()
        compose.onNodeWithText("Data · 2026-12-04").assertIsDisplayed()
        assertEquals(2, reads.count { it == DAILY_POINTER_PATH })
        assertEquals(1, reads.count { it == FOUR_HOUR_PATH })
    }

    @Test
    fun reopensARecentlyViewedPublishedChartAfterNetworkGoesOffline() {
        assumeFalse(BuildConfig.FIXTURE_ONLY)
        val offline = AtomicBoolean()
        val reads = ConcurrentLinkedQueue<String>()
        val offlineReads = ConcurrentLinkedQueue<String>()
        val published = AssetSource { path ->
            reads.add(path)
            if (offline.get()) {
                offlineReads.add(path)
                throw IOException("Simulated airplane mode")
            }
            readFixture(path)
        }
        val repository = StrategyLibraryRepository(published = published, snapshot = AssetSource(::readFixture))
        compose.setContent { MaterialTheme { StrategyLibraryApp(repository) } }
        val refreshReady = hasContentDescription("Refresh Strategy")
        compose.waitUntil(timeoutMillis = 15_000) { compose.onAllNodes(refreshReady).fetchSemanticsNodes().isNotEmpty() }
        val chart = hasClickAction() and hasText("ETH/USDT-PERP", substring = true) and hasText("Adaptive Momentum")
        compose.onNode(chart).performClick()
        awaitText("Equity multiple")
        assertEquals(1, reads.count { "/curve-overviews/" in it })

        offline.set(true)
        compose.onNodeWithText("‹  Strategy").performClick()
        compose.onNodeWithContentDescription("Refresh Strategy").performClick()
        awaitText("1D, 4H · Cached data")
        assertEquals(setOf(DAILY_POINTER_PATH, FOUR_HOUR_PATH), offlineReads.toSet())
        compose.onNode(chart).performClick()
        awaitText("Equity multiple")
        compose.onNodeWithText("Cached data · 2026-12-06").assertIsDisplayed()
        assertEquals(1, reads.count { "/curve-overviews/" in it })
        assertFalse(offlineReads.any { "/curve-" in it || "/equity-curves/" in it })
    }

    @Test
    fun arenaOpensTheNativeChartFromPublishedSeasonPoints() {
        val bundled = AssetSource(::readFixture)
        val library = StrategyLibraryRepository(
            published = AssetSource { error("Expected the bundled snapshot") },
            snapshot = bundled,
            fixtureOnly = true,
        )
        val research = ResearchRepository(bundled, bundled, fixtureOnly = true)
        compose.setContent { MaterialTheme { AlphaSyncApp(library, ArenaRepository(bundled), research) } }
        compose.onNode(hasText("AI Arena") and hasClickAction()).performClick()
        awaitText("ChatGPT Risk Aware")
        compose.onNode(hasText("AI Arena") and heading).assertIsDisplayed()
        compose.onNodeWithText("Bundled snapshot · Data through 2026-12-07").assertIsDisplayed()
        compose.onNodeWithText("Equal Weight").assertDoesNotExist()
        compose.onNode(hasClickAction() and hasText("Season rank · #1") and hasText("ChatGPT Risk Aware")).performClick()
        compose.onNodeWithText("Season started", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Paper simulation · Start · 2026-09-01").assertIsDisplayed()
        awaitText("Bundled snapshot · Data · 2026-12-07")
        awaitText("Equity multiple")
        compose.onNodeWithText("Published SVG chart").assertDoesNotExist()
        compose.onNodeWithContentDescription("Expand chart").performClick()
        compose.onNodeWithContentDescription("Exit fullscreen").assertIsDisplayed().performClick()
        compose.onNode(hasText("Strategy") and hasClickAction()).performClick()
        val arenaTab = compose.onNode(hasText("AI Arena") and hasClickAction())
        arenaTab.performClick()
        awaitText("‹  AI Arena")
        arenaTab.performClick()
        compose.onNode(hasText("AI Arena") and heading).assertIsDisplayed()
        arenaTab.performClick()
        compose.onNodeWithText("ChatGPT Risk Aware").assertIsDisplayed()
        compose.onNode(hasText("Strategy") and hasClickAction()).performClick()
        compose.onNode(hasText("Strategy") and heading).assertIsDisplayed()
    }

    @Test
    fun arenaTradesLoadOnlyOnTapAndKeepTheSelectedCompetitor() {
        val reads = ConcurrentLinkedQueue<String>()
        val bundled = AssetSource { path ->
            reads.add(path)
            when {
                path == ARENA_FIXTURE_PATH -> JSONObject(readFixture(path).decodeToString()).also { registry ->
                    registry.put("trade_fills", "/generated/tradesimr/releases/${registry.getString("release_id")}/fills.json")
                }.toString().encodeToByteArray()
                path.endsWith("/fills.json") -> {
                    val competitor = parseArena(readFixture(ARENA_FIXTURE_PATH).decodeToString())
                        .aiCompetitors.first { it.name == "ChatGPT Risk Aware" }.id
                    """[
                      {"competitor_id":"$competitor","timestamp":"2026-12-01","symbol":"SPY","rebalance_id":"RB1"},
                      {"competitor_id":"unrelated","timestamp":"2026-12-01","symbol":"OTHER"}
                    ]""".encodeToByteArray()
                }
                else -> readFixture(path)
            }
        }
        compose.setContent { MaterialTheme { ArenaScreen(ArenaRepository(bundled)) } }
        awaitText("ChatGPT Risk Aware")
        compose.onNodeWithText("ChatGPT Risk Aware").performClick()
        awaitText("Equity multiple")
        assertFalse(reads.any { it.endsWith("/fills.json") })
        val trades = compose.onNodeWithContentDescription("Simulated trades").assertHasClickAction()
        val bounds = trades.getUnclippedBoundsInRoot()
        assertTrue(bounds.right - bounds.left >= 48.dp && bounds.bottom - bounds.top >= 48.dp)
        compose.onNodeWithText("Simulated trades").assertDoesNotExist()
        trades.performClick()
        awaitText("Rebalance · RB1")
        compose.onNode(hasText("Simulated trades") and heading).assertIsDisplayed()
        compose.onNodeWithText("SPY").assertIsDisplayed()
        compose.onNodeWithText("OTHER").assertDoesNotExist()
        assertEquals(1, reads.count { it.endsWith("/fills.json") })
    }

    @Test
    fun arenaFallsBackToPublishedSvgWhenThePointFileCannotBeRead() {
        val repository = ArenaRepository(AssetSource { path ->
            if ("/curve-points/" in path) throw IOException("Point file unavailable")
            readFixture(path)
        })
        compose.setContent { MaterialTheme { ArenaScreen(repository) } }
        awaitText("ChatGPT Risk Aware")
        compose.onNodeWithText("ChatGPT Risk Aware").performClick()
        awaitText("Published SVG chart")
        compose.onNodeWithContentDescription("ChatGPT Risk Aware equity curve").assertIsDisplayed()
        compose.onNodeWithText("Equity multiple").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w320dp-h720dp")
    fun bottomNavigationKeepsAllLabelsReadableWithLargerText() {
        val bundled = AssetSource(::readFixture)
        val library = StrategyLibraryRepository(bundled, bundled, fixtureOnly = true)
        val research = ResearchRepository(bundled, bundled, fixtureOnly = true)
        compose.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, fontScale = 1.5f)) {
                MaterialTheme { AlphaSyncApp(library, ArenaRepository(bundled), research) }
            }
        }

        compose.onNode(hasText("Strategy") and hasClickAction()).assertIsSelected()
        for (label in listOf("Strategy", "AI Arena", "Research", "Ask")) {
            compose.onNode(hasText(label) and hasClickAction()).assertIsDisplayed()
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNode(hasText(label) and !heading, useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val layout = layouts.single()
            assertEquals(label, 1, layout.lineCount)
            assertFalse(label, layout.isLineEllipsized(0))
        }
    }

    @Test
    fun researchShowsTheBriefFirstAndKeepsTheLegacySvgZoomable() {
        val reads = ConcurrentLinkedQueue<String>()
        val bundled = AssetSource { path ->
            reads.add(path)
            readFixture(path)
        }
        val research = ResearchRepository(bundled, bundled, fixtureOnly = true)
        val library = StrategyLibraryRepository(bundled, bundled, fixtureOnly = true)
        val pilot = research.load().entries.first()
        val summary = checkNotNull(pilot.summary)
        compose.setContent { MaterialTheme { AlphaSyncApp(library, ArenaRepository(bundled), research) } }
        compose.onNodeWithText("Research").performClick().assertIsSelected()
        awaitText("Bundled snapshot")
        compose.onNode(hasScrollAction()).performScrollToNode(hasText(pilot.title))
        compose.onNodeWithText("Research Library").assertIsDisplayed()
        compose.onAllNodesWithText("Bundled snapshot").assertCountEquals(1)
        compose.onNode(hasText(pilot.title) and hasText("Coverage", substring = true)).assertIsDisplayed()
        compose.onNodeWithText(summary).assertDoesNotExist()
        compose.onNodeWithText(pilot.title).performClick()
        awaitText("Example core inflation")
        compose.onNodeWithText("Shared data through 2026-10-01").assertIsDisplayed()
        compose.onNodeWithText("2026-12-01", substring = true).assertIsDisplayed()
        compose.onNodeWithText("2026-11-01", substring = true).assertIsDisplayed()
        val openWeb = compose.onNodeWithContentDescription("Open on web").assertHasClickAction()
        val fullChart = compose.onNodeWithContentDescription("View full chart").assertHasClickAction()
        val webBounds = openWeb.getUnclippedBoundsInRoot()
        val chartBounds = fullChart.getUnclippedBoundsInRoot()
        assertEquals(webBounds.top, chartBounds.top)
        assertTrue(webBounds.right <= chartBounds.left)
        assertTrue(webBounds.right - webBounds.left >= 48.dp && chartBounds.right - chartBounds.left >= 48.dp)
        val panel = compose.onNodeWithText("Inflation history example")
        panel.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed"))
        assertTrue(panel.getUnclippedBoundsInRoot().top < compose.onNodeWithText("Example core inflation").getUnclippedBoundsInRoot().top)
        compose.onNodeWithText("Published SVG chart").assertDoesNotExist()
        compose.onNodeWithText("90-day reference unavailable").assertDoesNotExist()
        assertFalse(reads.any { "/plots/" in it })

        compose.onNodeWithText(summary).assertDoesNotExist()
        compose.onNodeWithContentDescription("About research plot").assertHasClickAction().performClick()
        compose.onNodeWithText(summary).assertIsDisplayed()
        compose.onNodeWithText("Close").performClick()
        compose.onNodeWithText(summary).assertDoesNotExist()

        fullChart.performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithContentDescription("Exit fullscreen").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription("Exit fullscreen").performClick()
        awaitText("Example core inflation")
        compose.onNodeWithText("Published SVG chart").assertDoesNotExist()
        compose.onNode(hasText("Strategy") and hasClickAction()).performClick()
        val researchTab = compose.onNode(hasText("Research") and hasClickAction())
        researchTab.performClick()
        awaitText("‹ Research Library")
        researchTab.performClick()
        compose.onNode(hasText("Research Library") and heading).assertIsDisplayed()
        researchTab.performClick()
        val legacyTitle = "Federal Reserve Balance-Sheet Mirror Board"
        compose.onNode(hasScrollAction()).performScrollToNode(hasText(legacyTitle))
        compose.onNodeWithText(legacyTitle).performClick()
        awaitText("Published SVG chart")
        compose.onNodeWithContentDescription("View full chart").performClick()
        compose.waitUntil(5_000) {
            compose.onAllNodesWithContentDescription("Exit fullscreen").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription("Exit fullscreen").performClick()
    }

    @Test
    fun bookmarkedResearchOpensFromSavedAndCanBeRemoved() {
        val bundled = AssetSource(::readFixture)
        val repository = ResearchRepository(bundled, bundled, fixtureOnly = true)
        val library = StrategyLibraryRepository(bundled, bundled, fixtureOnly = true)
        compose.setContent { MaterialTheme { AlphaSyncApp(library, ArenaRepository(bundled), repository) } }
        compose.onNodeWithText("Research").performClick()
        val pilot = "Inflation and Labor Dashboard"
        val other = "Federal Reserve Balance-Sheet Mirror Board"
        awaitText(pilot)
        compose.onNodeWithText(pilot).performClick()
        compose.onNodeWithContentDescription("Bookmark").assertIsOff().performClick()
        compose.onNodeWithContentDescription("Remove bookmark").assertIsOn().assert(
            SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Saved"),
        )
        compose.onNodeWithText("‹ Research Library").performClick()
        compose.onNodeWithContentDescription("Saved").performClick()
        compose.onNodeWithText(pilot).assertIsDisplayed()
        compose.onNodeWithText(other).assertDoesNotExist()

        compose.onNodeWithText(pilot).performClick()
        compose.onNodeWithContentDescription("Remove bookmark").assertIsOn().performClick()
        compose.onNodeWithText("‹  Saved").performClick()
        compose.onNodeWithText("No bookmarks yet").assertIsDisplayed()
    }

    @Test
    fun savedGroupsReappearFromPreferencesAndSystemBackReturnsToSaved() {
        val preferences = RuntimeEnvironment.getApplication().getSharedPreferences("saved-route-test", Context.MODE_PRIVATE)
        val seeded = SavedItems(preferences)
        val bundled = AssetSource(::readFixture)
        val library = StrategyLibraryRepository(bundled, bundled, fixtureOnly = true)
        val arena = ArenaRepository(bundled)
        val research = ResearchRepository(bundled, bundled, fixtureOnly = true)
        for (tab in LibraryTab.entries) {
            val first = library.load(tab).entries.first()
            seeded.toggle(strategyBookmarkId(tab, first.id), SavedMark("2026-12-06"))
        }
        seeded.toggle(arenaBookmarkId(arena.load().aiCompetitors.first().id), SavedMark("2026-12-07"))
        seeded.toggle(researchBookmarkId(research.load().entries.first().id), SavedMark("2026-10-01"))
        compose.setContent { MaterialTheme { AlphaSyncApp(library, arena, research, SavedItems(preferences)) } }

        compose.onNodeWithContentDescription("Saved").performClick()
        compose.onNode(hasText("Strategy") and heading).assertIsDisplayed()
        compose.onNode(hasText("Daily") and heading).assertExists()
        compose.onNode(hasText("4H") and heading).assertExists()
        val list = compose.onNode(hasScrollAction())
        list.performScrollToNode(hasText("AI Arena") and heading)
        compose.onNode(hasText("AI Arena") and heading).assertIsDisplayed()
        list.performScrollToNode(hasText("ChatGPT Risk Aware"))
        compose.onNode(hasText("ChatGPT Risk Aware") and hasClickAction()).performClick()
        awaitText("‹  Saved")
        compose.onNodeWithContentDescription("About Arena competitor").assertHasClickAction().performClick()
        compose.onNode(hasText("Competitor") and heading).assertIsDisplayed()
        compose.onNodeWithText("Close").performClick()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        awaitText("ChatGPT Risk Aware")
        list.performScrollToNode(hasText("Inflation and Labor Dashboard"))
        compose.onNode(hasText("Research") and heading).assertExists()
        val dashboard = compose.onNodeWithText("Inflation and Labor Dashboard")
        val position = dashboard.assertIsDisplayed().getUnclippedBoundsInRoot().top
        dashboard.performClick()
        awaitText("‹  Saved")
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        assertEquals(position, dashboard.assertIsDisplayed().getUnclippedBoundsInRoot().top)
        compose.onNodeWithText("Close Saved").performClick()
        compose.onNodeWithContentDescription("Saved").performClick()
        awaitText("Inflation and Labor Dashboard")
        dashboard.assertIsDisplayed()
        compose.onNodeWithText("Close Saved").performClick()
        compose.onNode(hasText("Strategy") and heading).assertIsDisplayed()
    }

    @Test
    fun sharedRefreshIconsAreLabeledAndHave48DpTargets() {
        assumeFalse(BuildConfig.FIXTURE_ONLY)
        val bundled = AssetSource(::readFixture)
        val library = StrategyLibraryRepository(bundled, bundled, fixtureOnly = true)
        val research = ResearchRepository(bundled, bundled, fixtureOnly = true)
        compose.setContent { MaterialTheme { AlphaSyncApp(library, ArenaRepository(bundled), research) } }
        for (name in listOf("Strategy", "AI Arena", "Research")) {
            if (name != "Strategy") compose.onNode(hasText(name) and hasClickAction()).performClick()
            val label = "Refresh $name"
            compose.waitUntil(timeoutMillis = 15_000) {
                compose.onAllNodesWithContentDescription(label).fetchSemanticsNodes().isNotEmpty()
            }
            val bounds = compose.onNodeWithContentDescription(label).assertHasClickAction().getUnclippedBoundsInRoot()
            assertTrue(bounds.right - bounds.left >= 48.dp && bounds.bottom - bounds.top >= 48.dp)
        }
    }

    @Test
    @Config(qualifiers = "w320dp-h873dp")
    fun compactSearchAndAboutRemainAccessibleAtLargerText() {
        val bundled = AssetSource(::readFixture)
        val repository = StrategyLibraryRepository(bundled, bundled, fixtureOnly = true)
        compose.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, fontScale = 1.5f)) {
                MaterialTheme { StrategyLibraryApp(repository) }
            }
        }
        awaitText("1D, 4H · Bundled snapshot")
        compose.onNodeWithText("Search").assertIsDisplayed()
        val sortBounds = compose.onNodeWithContentDescription("Sort strategies")
            .assertHasClickAction().getUnclippedBoundsInRoot()
        assertTrue(sortBounds.right - sortBounds.left >= 48.dp && sortBounds.bottom - sortBounds.top >= 48.dp)
        compose.onNode(hasSetTextAction()).performTextInput("GLD")
        val row = hasClickAction() and hasText("GLD", substring = true) and hasText("Buy-and-Hold")
        val evidence = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Equity curve available")
        compose.onAllNodes(hasClickAction() and hasAnyAncestor(evidence), useUnmergedTree = true).assertCountEquals(0)
        compose.onNode(row).assert(evidence).performClick()
        compose.onNodeWithText("GLD").assertIsDisplayed()
        val about = compose.onNodeWithContentDescription("About strategy and instrument")
        val bookmark = compose.onNodeWithContentDescription("Bookmark").assertIsOff()
        for (control in listOf(about, bookmark)) {
            val bounds = control.assertHasClickAction().getUnclippedBoundsInRoot()
            assertTrue(bounds.right - bounds.left >= 48.dp && bounds.bottom - bounds.top >= 48.dp)
        }
        about.performClick()
        awaitText("About")
        val sheet = compose.onNodeWithTag("strategy-about-content")
        compose.onNode(hasText("Strategy") and heading).assertExists()
        compose.onNodeWithText("No published strategy summary.").assertExists()
        sheet.performScrollToNode(hasText("No published instrument details."))
        compose.onNode(hasText("Instrument") and heading).assertExists()
        compose.onNodeWithText("No published instrument details.").assertIsDisplayed()
        sheet.performScrollToNode(hasText("Close"))
        compose.onNodeWithText("Close").performClick()
        about.assertIsDisplayed()
    }

    @Test
    fun strategyRetapReturnsToTheSearchedAndSortedListWhileATabSwitchRestoresDetail() {
        val bundled = AssetSource(::readFixture)
        val repository = StrategyLibraryRepository(bundled, bundled, fixtureOnly = true)
        val research = ResearchRepository(bundled, bundled, fixtureOnly = true)
        compose.setContent { MaterialTheme { AlphaSyncApp(repository, ArenaRepository(bundled), research) } }
        awaitText("1D, 4H · Bundled snapshot")
        compose.onNode(hasSetTextAction()).performTextInput("4H")
        val eth = compose.onNode(
            hasClickAction() and hasText("Adaptive Momentum") and hasText("ETH/USDT-PERP", substring = true),
        )
        val bnb = compose.onNode(
            hasClickAction() and hasText("Constant Exposure") and hasText("BNB/USDT-PERP", substring = true),
        )
        val sol = compose.onNode(
            hasClickAction() and hasText("Constant Exposure") and hasText("SOL/USDT-PERP", substring = true),
        )
        val sort = compose.onNodeWithContentDescription("Sort strategies")
        sort.performClick()
        compose.onNodeWithText("Strategy name").assertIsSelected()
        compose.onNodeWithText("Instrument (A–Z)").performClick()
        assertTrue(bnb.getUnclippedBoundsInRoot().top < eth.getUnclippedBoundsInRoot().top)
        sort.performClick()
        compose.onNodeWithText("Sharpe (highest first)").performClick()
        assertTrue(eth.getUnclippedBoundsInRoot().top < sol.getUnclippedBoundsInRoot().top)
        eth.performClick()
        compose.onNodeWithText("‹  Strategy").assertIsDisplayed()
        compose.onNode(hasText("Ask") and hasClickAction()).performClick()
        compose.onNodeWithText("Ask AlphaSync · Under construction").assertIsDisplayed()
        compose.onNode(hasSetTextAction() and hasText("Question")).assertIsDisplayed()
        val strategyTab = compose.onNode(hasText("Strategy") and hasClickAction())
        strategyTab.performClick()
        awaitText("‹  Strategy")
        strategyTab.performClick()
        sort.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Sharpe (highest first)"))
        compose.onNode(hasSetTextAction() and hasText("4H")).assertExists()
        assertTrue(eth.getUnclippedBoundsInRoot().top < sol.getUnclippedBoundsInRoot().top)
        strategyTab.performClick()
        sort.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Sharpe (highest first)"))
        compose.onNode(hasSetTextAction() and hasText("4H")).assertExists()
    }

    @Test
    @Config(qualifiers = "w320dp-h520dp")
    fun askComposerHandlesBlankButtonAndKeyboardSubmissionInACompactLayout() {
        val bundled = AssetSource(::readFixture)
        val library = StrategyLibraryRepository(bundled, bundled, fixtureOnly = true)
        val research = ResearchRepository(bundled, bundled, fixtureOnly = true)
        compose.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, fontScale = 1.5f)) {
                MaterialTheme { AlphaSyncApp(library, ArenaRepository(bundled), research) }
            }
        }
        val ask = compose.onNode(hasText("Ask") and hasClickAction())
        ask.performClick()
        val field = compose.onNode(hasSetTextAction() and hasText("Question"))
        val send = compose.onNodeWithText("Send")
        val responseText = "Ask AlphaSync is under construction. In the meantime, explore Strategy, AI Arena, and Research."
        val response = compose.onNodeWithText(responseText)
        send.performScrollTo().assertIsNotEnabled()
        field.performTextInput("   ")
        send.assertIsNotEnabled()
        field.performImeAction()
        response.assertDoesNotExist()
        field.performTextClearance()
        field.performTextInput("First private question")
        send.performScrollTo().performClick()
        response.performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("First private question", substring = true).assertDoesNotExist()
        send.assertIsNotEnabled()
        field.performScrollTo().performTextInput("Second private question")
        field.performImeAction()
        response.performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Second private question", substring = true).assertDoesNotExist()
        field.performScrollTo().performTextInput("Unsent draft")
        compose.onNode(hasText("Strategy") and hasClickAction()).performClick()
        ask.performClick()
        send.performScrollTo().assertIsNotEnabled()
        compose.onNodeWithText("Unsent draft", substring = true).assertDoesNotExist()
        response.assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w320dp-h720dp")
    fun researchBriefValuesWrapAt320DpAndDescribePercentagePoints() {
        val longLabel = "Commercial bank reserve balances at the Federal Reserve"
        val bundled = AssetSource { path ->
            val bytes = readFixture(path)
            if ("/brief-tables/" !in path) bytes else {
                val brief = JSONObject(bytes.decodeToString())
                val panel = brief.getJSONArray("panels").getJSONObject(0)
                val inflation = panel.getJSONArray("rows").getJSONObject(0)
                inflation.getJSONObject("latest").put("value", 3.73291)
                inflation.put("change_unit", "percentage points").put("change", 0.122)
                val reference = JSONObject(inflation.toString())
                    .put("label", "Daily funding versus 90-day reference")
                    .put("relative_change_pct", -7.41).put("comparison_label", "90-day ref.")
                reference.getJSONObject("previous").put("date", "2026-09-02")
                val balances = JSONObject()
                    .put("label", longLabel).put("source", "Example values")
                    .put("unit", "billions of U.S. dollars").put("change_unit", "billions of U.S. dollars")
                    .put("latest", JSONObject().put("date", "2026-10-01").put("value", 3001.0))
                    .put("previous", JSONObject.NULL).put("change", JSONObject.NULL)
                panel.put("rows", JSONArray().put(inflation).put(reference).put(balances))
                brief.put("panels", JSONArray().put(panel)).toString().encodeToByteArray()
            }
        }
        val repository = ResearchRepository(bundled, bundled, fixtureOnly = true)
        compose.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, fontScale = 1.5f)) {
                MaterialTheme { ResearchScreen(repository) }
            }
        }
        awaitText("Bundled snapshot")
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Inflation and Labor Dashboard"))
        compose.onNodeWithText("Inflation and Labor Dashboard").performClick()
        awaitText("Example core inflation")
        val list = compose.onNode(hasScrollAction())
        list.performScrollToNode(hasText("3.73%\n2026-12-01"))
        compose.onNodeWithText("2.70%\n2026-11-01").assertExists()
        compose.onNodeWithContentDescription("+0.12 percentage points").assertExists()
        list.performScrollToNode(hasText("90-day ref."))
        compose.onNodeWithText("90-day ref.").assertIsDisplayed()
        compose.onNodeWithText("2.70%\n2026-09-02").assertExists()
        compose.onNodeWithText("-7.41%").assertExists()

        val longValue = "3,001.00 · 2026-10-01"
        val labelWithUnit = "$longLabel (billions of U.S. dollars)"
        for (text in listOf(labelWithUnit, longValue)) {
            list.performScrollToNode(hasText(text))
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(text).assertIsDisplayed()
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            if (text == labelWithUnit) assertTrue(text, layouts.single().lineCount > 1)
            assertFalse(text, layouts.single().hasVisualOverflow)
        }
        compose.onAllNodesWithText("Unavailable").assertCountEquals(0)
    }

    @Test
    @Config(qualifiers = "w320dp-h720dp")
    fun shockAndHeatmapSnapshotsShowJustValuesAndDatesAndKeepMissingExplicit() {
        val shock = BriefRow(
            "Positive shock: 10th percentile", "basis points", "basis points", "DGS10 simulation calibration as of date",
            BriefObservation("2026-12-10", -19.029929958688584), null, null,
        )
        val heatmap = BriefRow(
            "AAPL | S&P 500 return", "standardized beta", "standardized beta", "Yahoo AAPL; FRED SP500",
            BriefObservation("2026-12-11", 0.5499049449763599), null, null,
        )
        compose.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, fontScale = 1.5f)) {
                MaterialTheme {
                    Column {
                        ResearchBriefRow(shock)
                        ResearchBriefRow(heatmap)
                        ResearchBriefRow(heatmap.copy(label = "Missing beta", latest = null))
                    }
                }
            }
        }
        compose.onNodeWithContentDescription("Positive shock: 10th percentile, basis points").assertIsDisplayed()
        compose.onNodeWithContentDescription("AAPL | S&P 500 return, standardized beta").assertIsDisplayed()
        compose.onNodeWithText("-19.03 · 2026-12-10").assertIsDisplayed()
        compose.onNodeWithText("0.55 · 2026-12-11").assertIsDisplayed()
        compose.onAllNodesWithText("Unavailable").assertCountEquals(1)
        for (label in listOf("Latest", "Previous", "Change")) {
            compose.onNodeWithText(label).assertDoesNotExist()
        }
    }

    @Test
    @Config(qualifiers = "w320dp-h720dp")
    fun unseededBriefShowsOneMissingReferenceNoteAcrossPanels() {
        val bundled = AssetSource { path ->
            val bytes = readFixture(path)
            if ("/brief-tables/" !in path) bytes else {
                val brief = JSONObject(bytes.decodeToString())
                fun panel(title: String, label: String, beta: Double): JSONObject {
                    val row = JSONObject()
                        .put("label", label).put("unit", "standardized beta")
                        .put("change_unit", "standardized beta").put("source", "Example series")
                        .put("latest", JSONObject().put("date", "2026-12-11").put("value", beta))
                        .put("previous", JSONObject.NULL).put("change", JSONObject.NULL)
                        .put("comparison_label", "90-day ref.")
                    return JSONObject().put("title", title).put("rows", JSONArray().put(row))
                }
                brief.put("panels", JSONArray()
                    .put(panel("Market controls", "AAPL | S&P 500 return", 0.5499049449763599))
                    .put(panel("Thematic exposures", "MSTR | BTC return", 0.6439149244807952)))
                    .toString().encodeToByteArray()
            }
        }
        val repository = ResearchRepository(bundled, bundled, fixtureOnly = true)
        compose.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, fontScale = 1.5f)) {
                MaterialTheme { ResearchScreen(repository) }
            }
        }
        awaitText("Bundled snapshot")
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Inflation and Labor Dashboard"))
        compose.onNodeWithText("Inflation and Labor Dashboard").performClick()
        awaitText("90-day reference unavailable")
        compose.onNodeWithText("90-day reference unavailable").assertIsDisplayed()
        compose.onAllNodesWithText("90-day reference unavailable").assertCountEquals(1)
        val list = compose.onNode(hasScrollAction())
        list.performScrollToNode(hasText("0.55 · 2026-12-11"))
        compose.onNodeWithText("0.55 · 2026-12-11").assertIsDisplayed()
        list.performScrollToNode(hasText("0.64 · 2026-12-11"))
        compose.onNodeWithText("0.64 · 2026-12-11").assertIsDisplayed()
        compose.onNodeWithText("90-day ref.").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w320dp-h720dp")
    fun researchTrackerLoadsOnTapAndShowsRevisionAndInitialVintage() {
        val reads = ConcurrentLinkedQueue<String>()
        val bundled = AssetSource { path ->
            reads.add(path)
            readFixture(path)
        }
        val repository = ResearchRepository(bundled, bundled, fixtureOnly = true)
        compose.setContent { MaterialTheme { ResearchScreen(repository) } }
        awaitText(INFLATION_TRACKER_TITLE)
        assertFalse(reads.contains(INFLATION_RELEASES_PATH))
        compose.onNodeWithText(INFLATION_TRACKER_TITLE).performClick()
        awaitText("October 2026")
        compose.onNodeWithText("Forecast source · Econvitals archive").assertIsDisplayed()
        val list = compose.onNode(hasScrollAction())
        list.performScrollToNode(hasText("Official print"))
        compose.onAllNodesWithText("Official release").fetchSemanticsNodes().isNotEmpty().let(::assertTrue)
        list.performScrollToNode(hasText("September 2026"))
        list.performScrollToNode(hasText("Initial vintage date", substring = true))
        list.performScrollToNode(hasText("0.3249%", substring = true))
        assertEquals(1, reads.count { it == INFLATION_RELEASES_PATH })
        compose.onNodeWithText("‹ Research Library").performClick()
        compose.onNodeWithText(INFLATION_TRACKER_TITLE).assertHasClickAction()
    }

    @Test
    @Config(qualifiers = "w320dp-h720dp")
    fun releaseTrackerShowsJobsAndGrowthInTheirPublishedUnits() {
        val bundled = AssetSource { path ->
            val bytes = readFixture(path)
            if (path == INFLATION_RELEASES_PATH) extendedReleaseTrackerFixture(bytes) else bytes
        }
        val repository = ResearchRepository(bundled, bundled, fixtureOnly = true)
        compose.setContent { MaterialTheme { ResearchScreen(repository) } }
        compose.onNodeWithText(INFLATION_TRACKER_TITLE).performClick()
        awaitText("October 2026")
        val list = compose.onNode(hasScrollAction())
        list.performScrollToNode(hasText("Headline CPI"))
        compose.onNodeWithText("Headline CPI").assertIsDisplayed()
        compose.onNodeWithText("Jobs").performClick().assertIsSelected()
        awaitText("Payroll change")
        list.performScrollToNode(hasText("-45.00 k jobs"))
        compose.onNodeWithText("-45.00 k jobs").assertIsDisplayed()
        list.performScrollToNode(hasText("4.50%"))
        compose.onNodeWithText("4.50%").assertIsDisplayed()
        compose.onNodeWithText("Growth & Spending").performClick().assertIsSelected()
        awaitText("Q3 2026")
        compose.onNodeWithText("2.10%").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w320dp-h720dp")
    fun researchSnapshotUsesOneDatedTableWithItemAndValueColumns() {
        val bundled = AssetSource { path ->
            val bytes = readFixture(path)
            if ("/brief-tables/" in path) groupedResearchBriefFixture(bytes) else bytes
        }
        val repository = ResearchRepository(bundled, bundled, fixtureOnly = true)
        compose.setContent { MaterialTheme { ResearchScreen(repository) } }
        awaitText("Bundled snapshot")
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Inflation and Labor Dashboard"))
        compose.onNodeWithText("Inflation and Labor Dashboard").performClick()
        awaitText("Change since the anchor")
        val list = compose.onNode(hasScrollAction())
        list.performScrollToNode(hasText("Change since the anchor"))
        compose.onNodeWithText("2026-11-01 – 2026-12-01 · \$bn").assertExists()
        compose.onAllNodesWithText("Item").assertCountEquals(1)
        compose.onAllNodesWithText("Value").assertCountEquals(1)
        compose.onNodeWithText("Assets").assertExists()
        compose.onNodeWithText("Liabilities and absorption factors").assertExists()
        compose.onNodeWithText("+6.68").assertExists()
        compose.onNodeWithText("-1.35").assertExists()
        list.performScrollToNode(hasText("Example core inflation"))
        compose.onNodeWithText("Example core inflation").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w320dp-h720dp")
    fun trackerSeparatesClaimsWeeksAndMonthlyGrowth() {
        val bundled = AssetSource { path ->
            if (path == INFLATION_RELEASES_PATH) trackerFixture("tracker-new-series-synthetic.json") else readFixture(path)
        }
        val repository = ResearchRepository(bundled, bundled, fixtureOnly = true)
        compose.setContent { MaterialTheme { ResearchScreen(repository) } }
        compose.onNodeWithText(INFLATION_TRACKER_TITLE).performClick()
        compose.onNodeWithText("Jobs").performClick()
        awaitText("Week ending Dec 19, 2026")
        val list = compose.onNode(hasScrollAction())
        list.performScrollToNode(hasText("Week ending Dec 12, 2026"))
        list.performScrollToNode(hasText("206.15 k claims", substring = true))
        compose.onNodeWithText("Initial claims, 4-week average").assertExists()
        compose.onNodeWithText("204.25 k claims").assertExists()
        compose.onNodeWithText("206.15 k claims\nDec 20, 2026").assertExists()
        list.performScrollToNode(hasText("Average hourly earnings growth"))
        compose.onNodeWithText("Average hourly earnings growth").assertIsDisplayed()
        compose.onNodeWithText("Growth & Spending").performClick()
        awaitText("September 2026")
        list.performScrollToNode(hasText("Real PCE growth"))
        compose.onNodeWithText("Real PCE growth").assertIsDisplayed()
        compose.onNodeWithText("Q3 2026").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w320dp-h720dp")
    fun regionalTrackersOpenFromResearchWithTheirPublishedStages() {
        val reads = ConcurrentLinkedQueue<String>()
        val bundled = AssetSource { path -> reads.add(path); readFixture(path) }
        val repository = ResearchRepository(bundled, bundled, fixtureOnly = true)
        compose.setContent { MaterialTheme { ResearchScreen(repository) } }
        compose.onNodeWithText("Europe Release Tracker").performClick()
        awaitText("November 2026")
        var list = compose.onNode(hasScrollAction())
        list.performScrollToNode(hasText("Flash estimate"))
        compose.onNodeWithText("Flash estimate").assertExists()
        list.performScrollToNode(hasText("Regular release"))
        compose.onNodeWithText("Regular release").assertExists()
        assertTrue(compose.onAllNodesWithText("3.7%").fetchSemanticsNodes().isNotEmpty())
        compose.onNodeWithText("Published · Dec 17, 2026").assertExists()
        compose.onNodeWithText("‹ Research Library").performClick()
        compose.onNodeWithText("Asia-Pacific Release Tracker").performClick()
        awaitText("November 2026")
        list = compose.onNode(hasScrollAction())
        list.performScrollToNode(hasText("Initial release"))
        compose.onNodeWithText("0.6%").assertIsDisplayed()
        list.performScrollToNode(hasText("09:30:00 · Asia/Shanghai"))
        compose.onNodeWithText("09:30:00 · Asia/Shanghai").assertIsDisplayed()
        assertEquals(listOf(ReleaseRegion.EUROPE.path, ReleaseRegion.ASIA_PACIFIC.path),
            reads.filter { it in ReleaseRegion.entries.map(ReleaseRegion::path) })
    }

    @Test
    fun fiveResearchTracesKeepTheirLegendPatternsInFullscreenWithoutReloading() {
        val fixture = AssetSource(::readFixture)
        val plot = ResearchRepository(fixture, fixture, fixtureOnly = true).load().entries.first()
        val link = plot.panelCharts.first()
        val reads = ConcurrentLinkedQueue<String>()
        val bundled = AssetSource { path ->
            reads.add(path)
            val asset = JSONObject(readFixture(path).decodeToString())
            val sample = asset.getJSONArray("series").getJSONObject(0)
            val lines = JSONArray()
            repeat(5) { index ->
                lines.put(JSONObject(sample.toString()).put("label", "Series ${index + 1}").put("source", "Fixture"))
            }
            asset.put("series", lines).toString().encodeToByteArray()
        }
        val repository = ResearchRepository(bundled, bundled, fixtureOnly = true)
        compose.setContent { MaterialTheme { ResearchPanelCard(repository, plot, link, true) {} } }
        compose.onNodeWithText(link.title).performClick()
        awaitText("Series 5 · Fixture")
        val dialog = hasAnyAncestor(isDialog())
        val patterns = listOf("Solid line", "Long dashes", "Short dashes", "Dash and dot", "Two dashes and a dot")
        fun assertLegend(fullscreen: Boolean) {
            patterns.forEachIndexed { index, pattern ->
                val chart = if (fullscreen) dialog else !dialog
                compose.onNode(hasText("Series ${index + 1} · Fixture") and chart)
                    .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, pattern))
            }
        }
        assertLegend(fullscreen = false)
        compose.onNodeWithContentDescription("Expand chart").performClick()
        compose.onNode(isDialog()).assertExists()
        assertLegend(fullscreen = true)
        compose.onNodeWithContentDescription("Exit fullscreen").performClick()
        compose.onNode(isDialog()).assertDoesNotExist()
        assertLegend(fullscreen = false)
        assertEquals(listOf(link.path), reads.toList())
    }

    @Test
    fun researchPanelChartsStartCollapsedAndLoadOnlyTheTappedPanel() {
        val reads = ConcurrentLinkedQueue<String>()
        val bundled = AssetSource { path -> reads.add(path); readFixture(path) }
        val repository = ResearchRepository(bundled, bundled, fixtureOnly = true)
        compose.setContent { MaterialTheme { ResearchScreen(repository) } }
        awaitText("Bundled snapshot")
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Inflation and Labor Dashboard"))
        compose.onNodeWithText("Inflation and Labor Dashboard").performClick()
        awaitText("Example core inflation")
        assertFalse(reads.any { "/panel-charts/" in it })
        val list = compose.onNode(hasScrollAction())
        list.performScrollToNode(hasText("Inflation history example"))
        val card = compose.onNodeWithText("Inflation history example")
        card.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed"))
        card.performClick()
        awaitText("Unit · %")
        list.performScrollToNode(hasText("Unit · %"))
        awaitText("Example inflation · Synthetic example")
        assertEquals(1, reads.count { "/panel-charts/" in it })
        assertFalse(reads.any { it.endsWith("/labor-example.json") || it.endsWith(".svg") })
        list.performScrollToNode(hasText("Inflation history example"))
        card.performClick()
        card.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed")).performClick()
        awaitText("Unit · %")
        list.performScrollToNode(hasText("Unit · %"))
        assertEquals(1, reads.count { "/panel-charts/" in it })
    }

    private fun readFixture(path: String): ByteArray = readBundledAsset(path) { name ->
        checkNotNull(javaClass.getResourceAsStream("/$name"))
    }

    private val heading = SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)

    private fun assertSelectionMetrics() {
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Observations"))
        compose.onNodeWithText("Metrics").assertExists()
        compose.onNodeWithText("Seasons · 2023, 2024, 2025").assertExists()
        compose.onNodeWithText("Zero-rate Sortino").assertExists()
        compose.onAllNodesWithText("Final equity", substring = true).assertCountEquals(0)
    }

    private fun awaitText(text: String) {
        compose.waitUntil(timeoutMillis = 15_000) {
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
    }
}
