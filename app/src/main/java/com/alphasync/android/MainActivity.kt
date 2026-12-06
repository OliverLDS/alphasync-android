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
import androidx.compose.ui.graphics.Color
import java.io.File
import java.util.zip.GZIPInputStream

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val repository = StrategyLibraryRepository(
            published = AssetSource(::readPublishedAsset),
            snapshot = AssetSource { path ->
                if ("/curve-points/" in path || "/curve-overviews/" in path) {
                    assets.open("snapshot$path.gz").use { asset ->
                        GZIPInputStream(asset).use { it.readBytes() }
                    }
                } else {
                    assets.open("snapshot$path").use { it.readBytes() }
                }
            },
            fixtureOnly = BuildConfig.FIXTURE_ONLY,
            chartCacheDirectory = File(cacheDir, "equity-points-v1"),
            chartTiming = { if (BuildConfig.DEBUG) Log.d("AlphaSyncChart", it) },
        )
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors) {
                StrategyLibraryApp(repository)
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
