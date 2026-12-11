package com.alphasync.android

import android.util.Log
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.io.IOException
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import org.json.JSONException

private sealed interface FullChart {
    data object Loading : FullChart
    data object Unavailable : FullChart
    data class Ready(val series: EquitySeries) : FullChart
}

@Composable
internal fun EquityPlot(
    series: EquitySeries,
    title: String,
    loadFull: (suspend () -> EquitySeries?)? = null,
    dashBenchmark: Boolean = false,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { PlotLegend(series, dashBenchmark) }
            FullscreenButton(expanded = false) { expanded = true }
        }
        PlotWithAxes(series, ChartWindow(), Modifier.fillMaxWidth().height(205.dp), dashBenchmark = dashBenchmark)
    }
    if (expanded) {
        Dialog(
            onDismissRequest = { expanded = false },
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
        ) {
            Surface(Modifier.fillMaxSize()) {
                var window by remember(series) { mutableStateOf(ChartWindow()) }
                var attempt by remember { mutableIntStateOf(0) }
                val full = if (loadFull == null) {
                    FullChart.Ready(series)
                } else {
                    val state by produceState<FullChart>(FullChart.Loading, series, attempt) {
                        value = FullChart.Loading
                        value = try {
                            loadFull()?.let { FullChart.Ready(it) } ?: FullChart.Unavailable
                        } catch (_: IOException) {
                            FullChart.Unavailable
                        } catch (_: JSONException) {
                            FullChart.Unavailable
                        }
                    }
                    state
                }
                val expandedSeries = (full as? FullChart.Ready)?.series ?: series
                Column(
                    Modifier.safeDrawingPadding().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                        FullscreenButton(expanded = true) { expanded = false }
                    }
                    PlotLegend(expandedSeries, dashBenchmark)
                    PlotWithAxes(
                        expandedSeries,
                        window,
                        Modifier.fillMaxWidth().weight(1f),
                        plotGesture = Modifier.pointerInput(series) {
                            detectTransformGestures { centroid, pan, zoom, _ ->
                                if (size.width > 0) {
                                    window = window.transform(zoom, centroid.x / size.width, pan.x / size.width)
                                }
                            }
                        },
                        dashBenchmark = dashBenchmark,
                    )
                    when (full) {
                        FullChart.Loading -> Text("Loading full detail…", style = MaterialTheme.typography.bodySmall)
                        FullChart.Unavailable -> Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Showing overview", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = { attempt++ }) { Text("Retry full detail") }
                        }
                        is FullChart.Ready -> Unit
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TextButton(
                            onClick = { window = window.transform(1.6f) },
                            enabled = window.length > ChartWindow.MIN_LENGTH,
                        ) { Text("Zoom in") }
                        TextButton(
                            onClick = { window = window.transform(1f / 1.6f) },
                            enabled = window.length < 1f,
                        ) { Text("Zoom out") }
                        TextButton(onClick = { window = ChartWindow() }, enabled = window.length < 1f) {
                            Text("Reset")
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun FullscreenButton(expanded: Boolean, onClick: () -> Unit) {
    val label = if (expanded) "Exit fullscreen" else "Expand chart"
    val color = MaterialTheme.colorScheme.primary
    IconButton(
        onClick = onClick,
        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .semantics { contentDescription = label },
    ) {
        Canvas(Modifier.size(24.dp)) {
            val outer = size.width / 6
            val inner = size.width * 5 / 12
            val corner = if (expanded) inner else outer
            val tip = if (expanded) outer else inner
            val shape = Path().apply {
                for (right in listOf(false, true)) {
                    for (bottom in listOf(false, true)) {
                        val x = if (right) size.width - corner else corner
                        val y = if (bottom) size.height - corner else corner
                        moveTo(x, if (bottom) size.height - tip else tip)
                        lineTo(x, y)
                        lineTo(if (right) size.width - tip else tip, y)
                    }
                }
            }
            drawPath(shape, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

internal data class ChartWindow(val start: Float = 0f, val length: Float = 1f) {
    fun transform(zoom: Float, focus: Float = 0.5f, pan: Float = 0f): ChartWindow {
        val newLength = (length / zoom).coerceIn(MIN_LENGTH, 1f)
        val anchor = focus.coerceIn(0f, 1f)
        val newStart = (start + (length - newLength) * anchor - pan * newLength)
            .coerceIn(0f, 1f - newLength)
        return ChartWindow(newStart, newLength)
    }

    companion object {
        const val MIN_LENGTH = 0.05f
    }
}

@Composable
private fun PlotLegend(series: EquitySeries, dashBenchmark: Boolean) {
    Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (line in series.lines) {
            val strategy = line.role == "evaluated_1"
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val color = lineColor(strategy)
                Canvas(Modifier.width(18.dp).height(3.dp)) {
                    val y = size.height / 2
                    drawLine(color, Offset(0f, y), Offset(size.width, y), 2.dp.toPx(),
                        pathEffect = if (!strategy && dashBenchmark) benchmarkDash() else null)
                }
                Text(
                    if (strategy) "Strategy" else line.label.substringAfterLast(" | "),
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
    }
}

@Composable
private fun lineColor(strategy: Boolean) = if (strategy) MaterialTheme.colorScheme.primary
else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)

@Composable
private fun PlotWithAxes(
    series: EquitySeries,
    window: ChartWindow,
    modifier: Modifier,
    plotGesture: Modifier = Modifier,
    dashBenchmark: Boolean = false,
) {
    val low = if (series.low == series.high) series.low * 0.95 else series.low
    val high = if (series.low == series.high) series.high * 1.05 else series.high
    val span = series.end - series.start
    val start = series.start + (span * window.start.toDouble()).toLong()
    val visibleSpan = span * window.length.toDouble()
    val end = start + visibleSpan
    val dateFormat = remember { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withZone(ZoneOffset.UTC) }
    val startLabel = dateFormat.format(Instant.ofEpochSecond(start))
    val endLabel = dateFormat.format(Instant.ofEpochSecond(end.toLong()))
    val labels = remember(low, high) {
        val format = NumberFormat.getNumberInstance().apply {
            maximumFractionDigits = if (high - low < 0.1) 4 else 2
        }
        List(4) { index -> format.format(high - index * (high - low) / 3) }
    }
    val strategyColor = lineColor(true)
    val benchmarkColor = lineColor(false)
    val grid = MaterialTheme.colorScheme.outlineVariant
    val shape = MaterialTheme.shapes.medium

    Column(modifier) {
        Text("Equity multiple", style = MaterialTheme.typography.labelMedium)
        Row(
            Modifier.fillMaxWidth().weight(1f).padding(vertical = 6.dp)
                .semantics { contentDescription = "Equity curve from $startLabel to $endLabel" },
        ) {
            Column(
                Modifier.fillMaxHeight().padding(end = 8.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End,
            ) {
                labels.forEach { label ->
                    Text(label, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.End)
                }
            }
            Spacer(
                Modifier.weight(1f).fillMaxHeight().clip(shape)
                    .then(plotGesture)
                    .drawWithCache {
                        val started = System.nanoTime()
                        val paths = series.lines.map { line ->
                            Path().apply {
                                var connected = false
                                forEachPlotPoint(line.points, start, end, size.width.toInt().coerceAtLeast(1)) { point ->
                                    val value = point.value
                                    if (value == null) {
                                        connected = false
                                    } else {
                                        val x = ((point.time - start) / visibleSpan * size.width).toFloat()
                                        val y = ((high - value) / (high - low) * size.height).toFloat()
                                        if (connected) lineTo(x, y) else moveTo(x, y)
                                        connected = true
                                    }
                                }
                            }
                        }
                        if (chartDiagnostics) {
                            Log.d("AlphaSyncChart", "path_prepare_ms=${(System.nanoTime() - started) / 1_000_000}")
                        }
                        val curveStroke = Stroke(2.dp.toPx())
                        val benchmarkStroke = if (dashBenchmark) Stroke(2.dp.toPx(), pathEffect = benchmarkDash()) else curveStroke
                        onDrawBehind {
                            repeat(4) { index ->
                                val y = index * size.height / 3
                                drawLine(grid, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
                            }
                            clipRect {
                                paths.asReversed().forEachIndexed { index, path ->
                                    val isStrategy = index == paths.lastIndex
                                    drawPath(path, if (isStrategy) strategyColor else benchmarkColor,
                                        style = if (isStrategy) curveStroke else benchmarkStroke)
                                }
                            }
                        }
                    },
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(startLabel, style = MaterialTheme.typography.labelSmall)
            Text(endLabel, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.End)
        }
    }
}

private fun androidx.compose.ui.unit.Density.benchmarkDash(): PathEffect =
    PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))
