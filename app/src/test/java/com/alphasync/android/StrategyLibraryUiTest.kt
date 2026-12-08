package com.alphasync.android

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import java.util.concurrent.ConcurrentLinkedQueue
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w393dp-h873dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StrategyLibraryUiTest {
    @get:Rule
    val compose = createComposeRule()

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
    fun arenaShowsPublishedStandingsAndOpensTheCompetitorChart() {
        val bundled = AssetSource { path ->
            readBundledAsset(path) { name -> checkNotNull(javaClass.getResourceAsStream("/$name")) }
        }
        val library = StrategyLibraryRepository(
            published = AssetSource { error("Expected the bundled snapshot") },
            snapshot = bundled,
            fixtureOnly = true,
        )
        compose.setContent { MaterialTheme { AlphaSyncApp(library, ArenaRepository(bundled)) } }
        compose.onNodeWithText("Arena").performClick()
        awaitText("Inverse Volatility")
        compose.onNodeWithText("Multi-asset Arena").assertIsDisplayed()
        compose.onNodeWithText("Season 1 · Paper simulation").assertIsDisplayed()
        compose.onNode(hasClickAction() and hasText("#1") and hasText("Inverse Volatility")).performClick()
        compose.waitUntil(timeoutMillis = 15_000) {
            compose.onAllNodesWithContentDescription("Inverse Volatility equity curve")
                .fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription("Expand chart").performClick()
        compose.onNodeWithContentDescription("Exit fullscreen").assertIsDisplayed().performClick()
        compose.onNodeWithText("‹  Multi-asset Arena").performClick()
        compose.onNodeWithText("Inverse Volatility").assertIsDisplayed()
        compose.onNodeWithText("Library").performClick()
        compose.onNodeWithText("Strategy Library").assertIsDisplayed()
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
