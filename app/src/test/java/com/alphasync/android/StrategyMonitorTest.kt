package com.alphasync.android

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w393dp-h873dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StrategyMonitorTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun monitorOpensUnhighlightedDetailsAndReusesTheNativeChartForHighlights() {
        val repository = StrategyLibraryRepository(
            published = AssetSource { error("Expected the bundled snapshot") },
            snapshot = AssetSource { path ->
                readBundledAsset(path) { name ->
                    checkNotNull(javaClass.getResourceAsStream("/$name"))
                }
            },
            fixtureOnly = true,
        )
        compose.setContent { MaterialTheme { StrategyLibraryApp(repository) } }
        compose.onNodeWithText("Monitor").performClick()
        awaitText("Bundled snapshot · Data through 2026-12-04")
        compose.onNodeWithText("Strategy Monitor").assertIsDisplayed()
        compose.onNode(hasSetTextAction()).performTextInput("TLT")
        val tltRow = hasClickAction() and hasText("TLT") and hasText("Buy-and-Hold")
        compose.onNode(tltRow).performClick()
        compose.onNodeWithText("Current signal · Long").assertIsDisplayed()
        compose.onNodeWithText("No equity curve is published for this entry").assertIsDisplayed()

        compose.onNodeWithText("‹  Strategy Monitor").performClick()
        compose.onNode(tltRow).assertIsDisplayed()
        compose.onNodeWithText("4H").performClick()
        awaitText("Bundled snapshot · Data through 2026-12-06")
        compose.onNode(
            hasClickAction() and hasText("ETH/USDT-PERP") and hasText("Adaptive Momentum")
        ).performClick()
        awaitText("Expand chart")
        compose.onNodeWithText("Current signal · Flat").assertIsDisplayed()
        compose.onNodeWithText("Equity multiple").assertIsDisplayed()
    }

    private fun awaitText(text: String) {
        compose.waitUntil(timeoutMillis = 15_000) {
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
    }
}
