package com.alphasync.android

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp

internal enum class ResearchPanelPattern(val description: String, private vararg val intervals: Int) {
    SOLID("Solid line"),
    LONG_DASH("Long dashes", 13, 6),
    SHORT_DASH("Short dashes", 4, 5),
    DASH_DOT("Dash and dot", 11, 4, 1, 4),
    DOUBLE_DASH_DOT("Two dashes and a dot", 9, 3, 9, 3, 1, 5);

    fun stroke(density: Density): Stroke = with(density) {
        val effect = if (intervals.isEmpty()) null else {
            PathEffect.dashPathEffect(FloatArray(intervals.size) { intervals[it].dp.toPx() })
        }
        Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = effect)
    }
}

internal data class ResearchPanelStyle(val color: Color, val pattern: ResearchPanelPattern)

internal fun researchPanelStyles(scheme: ColorScheme, count: Int): List<ResearchPanelStyle> {
    val background = scheme.surface
    val foreground = listOf(scheme.onSurface, Color.Black, Color.White).maxBy { contrast(it, background) }
    val colors = listOf(scheme.primary, scheme.tertiary, scheme.secondary, scheme.error).map { color ->
        if (contrast(color, background) >= 4.5f) color else {
            var low = 0f
            var high = 1f
            repeat(10) {
                val mix = (low + high) / 2
                if (contrast(lerp(color, foreground, mix), background) >= 4.5f) high = mix else low = mix
            }
            lerp(color, foreground, high)
        }
    }
    return List(count) { index ->
        ResearchPanelStyle(colors[index % colors.size], ResearchPanelPattern.entries[index % ResearchPanelPattern.entries.size])
    }
}

private fun contrast(first: Color, second: Color): Float {
    val a = first.luminance()
    val b = second.luminance()
    return (maxOf(a, b) + 0.05f) / (minOf(a, b) + 0.05f)
}

internal inline fun List<ResearchPanelPoint>.forEachPanelRun(draw: (Int, Int) -> Unit) {
    var start = 0
    for (index in indices) {
        if (this[index].value == null) {
            if (index > start) draw(start, index)
            start = index + 1
        }
    }
    if (size > start) draw(start, size)
}
