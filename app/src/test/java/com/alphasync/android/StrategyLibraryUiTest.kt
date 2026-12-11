package com.alphasync.android

import android.content.Context
import androidx.activity.ComponentActivity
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
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import java.io.IOException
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
    fun libraryShowsSignalsAndSeparatesChartCoverageFromSelectionSeasons() {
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
        compose.setContent { MaterialTheme { StrategyLibraryApp(repository) } }
        awaitText("Bundled snapshot · Data through 2026-12-04")
        compose.onNodeWithText("Strategy Library").assertIsDisplayed()
        compose.onNodeWithText("Monitor").assertDoesNotExist()
        compose.onNode(hasSetTextAction()).performTextInput("TLT")
        val tltRow = hasClickAction() and hasText("TLT", substring = true) and hasText("Buy-and-Hold")
        compose.onNode(tltRow).performClick()
        compose.onNodeWithText("Current signal · Long").assertIsDisplayed()
        compose.onNodeWithText("No equity curve is published for this entry").assertIsDisplayed()

        compose.onNodeWithText("‹  Strategy Library").performClick()
        compose.onNode(tltRow).assertIsDisplayed()
        val search = compose.onNode(hasSetTextAction())
        search.performTextClearance()
        search.performTextInput("GLD")
        compose.onNode(hasClickAction() and hasText("GLD", substring = true) and hasText("Buy-and-Hold")).performClick()
        awaitText("Historical simulation · Chart through 2025-12-31")
        assertSelectionMetrics()

        compose.onNodeWithText("‹  Strategy Library").performClick()
        compose.onNodeWithText("4H").performClick()
        awaitText("Bundled snapshot · Data through 2026-12-06")
        compose.onNode(
            hasClickAction() and hasText("ETH/USDT-PERP", substring = true) and hasText("Adaptive Momentum")
        ).performClick()
        compose.waitUntil(timeoutMillis = 15_000) {
            compose.onAllNodesWithContentDescription("Expand chart").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Current signal · Flat").assertIsDisplayed()
        compose.onNodeWithText("Equity multiple").assertIsDisplayed()
        compose.onNodeWithText("Historical simulation · Chart through 2026-12-06").assertIsDisplayed()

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
        assertSelectionMetrics()
    }

    @Test
    fun reopensARecentlyViewedPublishedChartAfterNetworkGoesOffline() {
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
        compose.onNodeWithText("4H").performClick()
        val publishedDate = "Data through 2026-12-06"
        awaitText(publishedDate)
        val chart = hasClickAction() and hasText("ETH/USDT-PERP", substring = true) and hasText("Adaptive Momentum")
        compose.onNode(chart).performClick()
        awaitText("Equity multiple")
        assertEquals(1, reads.count { "/curve-overviews/" in it })

        offline.set(true)
        compose.onNodeWithText("‹  Strategy Library").performClick()
        val retained = repository.catalog(LibraryTab.FOUR_HOUR).refresh(force = true)
        assertFalse(retained.isSnapshot)
        assertEquals(listOf(FOUR_HOUR_PATH), offlineReads.toList())
        compose.onNodeWithText(publishedDate).assertIsDisplayed()
        compose.onNode(chart).performClick()
        awaitText("Equity multiple")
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
        compose.onNodeWithText("Arena").performClick()
        awaitText("Equal Weight")
        compose.onNodeWithText("Multi-asset Arena").assertIsDisplayed()
        compose.onNodeWithText("Bundled snapshot · Data through 2026-12-07").assertIsDisplayed()
        compose.onNode(hasClickAction() and hasText("Season rank · #1") and hasText("Equal Weight")).performClick()
        awaitText("Equity multiple")
        compose.onNodeWithText("Published SVG chart").assertDoesNotExist()
        compose.onNodeWithContentDescription("Expand chart").performClick()
        compose.onNodeWithContentDescription("Exit fullscreen").assertIsDisplayed().performClick()
        compose.onNodeWithText("‹  Multi-asset Arena").performClick()
        compose.onNodeWithText("Equal Weight").assertIsDisplayed()
        compose.onNodeWithText("Library").performClick()
        compose.onNodeWithText("Strategy Library").assertIsDisplayed()
    }

    @Test
    fun arenaFallsBackToPublishedSvgWhenThePointFileCannotBeRead() {
        val repository = ArenaRepository(AssetSource { path ->
            if ("/curve-points/" in path) throw IOException("Point file unavailable")
            readFixture(path)
        })
        compose.setContent { MaterialTheme { ArenaScreen(repository) } }
        awaitText("Equal Weight")
        compose.onNodeWithText("Equal Weight").performClick()
        awaitText("Published SVG chart")
        compose.onNodeWithContentDescription("Equal Weight equity curve").assertIsDisplayed()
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

        compose.onNodeWithText("Library").assertIsSelected()
        for (label in listOf("Library", "Arena", "Research", "Saved")) {
            compose.onNodeWithText(label).assertIsDisplayed().assertHasClickAction()
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(label, useUnmergedTree = true)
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
        awaitText(pilot.title)
        compose.onNodeWithText("Research Library").assertIsDisplayed()
        compose.onAllNodesWithText("Bundled snapshot").assertCountEquals(1)
        compose.onNode(hasText(pilot.title) and hasText("Coverage", substring = true)).assertIsDisplayed()
        compose.onNodeWithText(summary).assertDoesNotExist()
        compose.onNodeWithText(pilot.title).performClick()
        awaitText("Example core inflation")
        compose.onNodeWithText("Shared data through 2026-10-01").assertIsDisplayed()
        compose.onNodeWithText("2026-12-01", substring = true).assertIsDisplayed()
        compose.onNodeWithText("2026-11-01", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Open on web").assertHasClickAction()
        compose.onNodeWithText("Published SVG chart").assertDoesNotExist()
        assertFalse(reads.any { "/plots/" in it })

        compose.onNodeWithText(summary).assertDoesNotExist()
        compose.onNodeWithContentDescription("About research plot").assertHasClickAction().performClick()
        compose.onNodeWithText(summary).assertIsDisplayed()
        compose.onNodeWithText("Close").performClick()
        compose.onNodeWithText(summary).assertDoesNotExist()

        compose.onNode(hasScrollAction()).performScrollToNode(hasText("View chart"))
        compose.onNodeWithText("View chart").performClick()
        awaitText("Published SVG chart")
        compose.onNodeWithText("View brief").performClick()
        awaitText("Example core inflation")
        compose.onNodeWithText("Published SVG chart").assertDoesNotExist()
        compose.onNodeWithText("‹ Research Library").performClick()
        val legacyTitle = "Federal Reserve Balance-Sheet Mirror Board"
        compose.onNodeWithText(legacyTitle).performClick()
        awaitText("Published SVG chart")
        compose.onNodeWithContentDescription("Expand chart").performClick()
        compose.onNodeWithContentDescription("Exit fullscreen").assertIsDisplayed().performClick()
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
        compose.onNodeWithText("Saved").performClick()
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
        seeded.toggle(arenaBookmarkId(arena.load().competitors.first().id), SavedMark("2026-12-07"))
        seeded.toggle(researchBookmarkId(research.load().entries.first().id), SavedMark("2026-10-01"))
        compose.setContent { MaterialTheme { AlphaSyncApp(library, arena, research, SavedItems(preferences)) } }

        compose.onNodeWithText("Saved").performClick()
        val heading = SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)
        compose.onNode(hasText("Library") and heading).assertIsDisplayed()
        compose.onNode(hasText("Daily") and heading).assertExists()
        compose.onNode(hasText("4H") and heading).assertExists()
        val list = compose.onNode(hasScrollAction())
        list.performScrollToNode(hasText("Equal Weight"))
        compose.onNode(hasText("Equal Weight") and hasClickAction()).performClick()
        awaitText("‹  Saved")
        compose.onNodeWithContentDescription("About Arena competitor").assertHasClickAction().performClick()
        compose.onNode(hasText("Competitor") and heading).assertIsDisplayed()
        compose.onNodeWithText("Close").performClick()
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        awaitText("Equal Weight")
        list.performScrollToNode(hasText("Inflation and Labor Dashboard"))
        compose.onNode(hasText("Research") and heading).assertExists()
        compose.onNodeWithText("Inflation and Labor Dashboard").assertIsDisplayed()
    }

    @Test
    fun sharedRefreshIconsAreLabeledAndHave48DpTargets() {
        val bundled = AssetSource(::readFixture)
        val library = StrategyLibraryRepository(bundled, bundled, fixtureOnly = true)
        val research = ResearchRepository(bundled, bundled, fixtureOnly = true)
        compose.setContent { MaterialTheme { AlphaSyncApp(library, ArenaRepository(bundled), research) } }
        for (name in listOf("Library", "Arena", "Research")) {
            if (name != "Library") compose.onNodeWithText(name).performClick()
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
        awaitText("Bundled snapshot · Data through 2026-12-04")
        compose.onNodeWithText("Search").assertIsDisplayed()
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
        val heading = SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)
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

    private fun readFixture(path: String): ByteArray = readBundledAsset(path) { name ->
        checkNotNull(javaClass.getResourceAsStream("/$name"))
    }

    private fun assertSelectionMetrics() {
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Observations"))
        compose.onNodeWithText("Completed selection seasons · 2023, 2024, 2025").assertExists()
        compose.onNodeWithText("Zero-rate Sortino").assertExists()
        compose.onAllNodesWithText("Final equity", substring = true).assertCountEquals(0)
    }

    private fun awaitText(text: String) {
        compose.waitUntil(timeoutMillis = 15_000) {
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
    }
}
