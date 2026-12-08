package com.alphasync.android

import android.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EquityChartTest {
    @Test
    fun bundledChartsDrawThePublishedCurveAcrossTheBitmap() {
        val repository = StrategyLibraryRepository(
            published = AssetSource { error("Expected an offline fixture") },
            snapshot = AssetSource { path ->
                checkNotNull(javaClass.getResourceAsStream("/snapshot$path")).use { it.readBytes() }
            },
            fixtureOnly = true,
        )

        for (tab in LibraryTab.entries) {
            val library = repository.load(tab)
            val paths = library.entries.mapNotNull(StrategyEntry::chartPath)
            assertEquals(3, paths.size)
            for (path in paths) {
                val bitmap = renderPublishedSvg(repository.loadChart(path, library.isSnapshot))
                try {
                    val nearBottomRight = bitmap.getPixel(bitmap.width * 95 / 100, bitmap.height * 95 / 100)
                    assertEquals("Expected the chart background to fill $path", 255, Color.alpha(nearBottomRight))

                    val pixels = IntArray(bitmap.width * bitmap.height)
                    bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                    // AlphaSync uses a rust-red stroke for the published strategy line.
                    val curvePixels = pixels.count { pixel ->
                        Color.red(pixel) >= 145 &&
                            Color.red(pixel) - Color.green(pixel) >= 75 &&
                            Color.blue(pixel) <= 100
                    }
                    assertTrue("Expected a visible strategy curve in $path", curvePixels > 100)
                } finally {
                    bitmap.recycle()
                }
            }
        }
    }
}
