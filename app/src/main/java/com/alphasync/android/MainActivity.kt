package com.alphasync.android

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import java.io.File

class MainActivity : ComponentActivity() {
    private var resumeCount by mutableIntStateOf(0)

    override fun onResume() {
        super.onResume()
        resumeCount++
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val bundled = AssetSource { path -> readBundledAsset(path, assets::open) }
        val repository = StrategyLibraryRepository(
            published = AssetSource(::readPublishedAsset),
            snapshot = bundled,
            fixtureOnly = BuildConfig.FIXTURE_ONLY,
            chartCacheDirectory = File(cacheDir, "equity-points-v1"),
            catalogCacheDirectory = File(cacheDir, "published-catalogs"),
            chartTiming = { if (chartDiagnostics) Log.d("AlphaSyncChart", it) },
        )
        val research = ResearchRepository(
            published = AssetSource(::readPublishedAsset),
            bundled = bundled,
            fixtureOnly = BuildConfig.FIXTURE_ONLY,
            cacheDirectory = File(cacheDir, "research-assets-v1"),
        )
        val arena = ArenaRepository(
            bundled = bundled,
            published = if (BuildConfig.FIXTURE_ONLY) null else AssetSource(::readPublishedAsset),
            catalogDirectory = File(cacheDir, "published-catalogs"),
            chartDirectory = File(cacheDir, "arena-charts"),
            timing = { if (chartDiagnostics) Log.d("AlphaSyncChart", it) },
        )
        val saved = SavedItems(getSharedPreferences("saved-alpha", MODE_PRIVATE))
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors) {
                CompositionLocalProvider(LocalCatalogResume provides resumeCount) {
                    AlphaSyncApp(repository, arena, research, saved)
                }
            }
        }
    }
}

private val LightColors = lightColorScheme(
    primary = Color(0xFF006B57),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFC9F3E6),
    onPrimaryContainer = Color(0xFF00382D),
    background = Color(0xFFF3F7F6),
    onBackground = Color(0xFF101F1C),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF101F1C),
    onSurfaceVariant = Color(0xFF415652),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF83D8BF),
    onPrimary = Color(0xFF00382D),
    primaryContainer = Color(0xFF18483C),
    onPrimaryContainer = Color(0xFFD3F9ED),
    background = Color(0xFF101917),
    onBackground = Color(0xFFE0EFEB),
    surface = Color(0xFF192522),
    onSurface = Color(0xFFE0EFEB),
    onSurfaceVariant = Color(0xFFB9CCC6),
)
