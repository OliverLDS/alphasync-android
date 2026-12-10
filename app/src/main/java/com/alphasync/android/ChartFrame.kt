package com.alphasync.android

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent

@Composable
internal fun firstChartFrame(began: Long?, report: (Long) -> Unit): Modifier {
    if (!BuildConfig.DEBUG || began == null) return Modifier
    return remember(began) {
        var reported = false
        Modifier.drawWithContent {
            drawContent()
            if (!reported) {
                reported = true
                report(began)
            }
        }
    }
}
