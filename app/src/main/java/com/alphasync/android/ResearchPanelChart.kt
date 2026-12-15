package com.alphasync.android

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun ResearchPanelCard(
    repository: ResearchRepository,
    plot: ResearchPlot,
    panel: ResearchPanelLink,
    isSnapshot: Boolean,
    onFallback: () -> Unit,
) {
    var expanded by rememberSaveable(panel.path) { mutableStateOf(false) }
    OutlinedCard(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Row(
            Modifier.fillMaxWidth()
                .clickable(role = Role.Button, onClickLabel = if (expanded) "Hide panel chart" else "Show panel chart") {
                    expanded = !expanded
                }
                .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }
                .heightIn(min = 48.dp)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(panel.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Text(if (expanded) "−" else "+", Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.titleMedium)
        }
        if (expanded) {
            var attempt by remember { mutableIntStateOf(0) }
            val state by produceState<LoadState<ResearchPanelData>>(
                LoadState.Loading, repository, panel, isSnapshot, attempt,
            ) {
                value = LoadState.Loading
                value = withContext(Dispatchers.IO) {
                    repository.loadPanel(plot, panel, isSnapshot)?.let { LoadState.Ready(it) } ?: LoadState.Failed
                }
            }
            when (val result = state) {
                LoadState.Loading -> LoadingIndicator("Loading ${panel.title}")
                LoadState.Failed -> Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    RetryMessage("Panel chart unavailable") { attempt++ }
                    TextButton(onClick = onFallback) { Text(if (plot.svg != null) "View full chart" else "Open on web") }
                }
                is LoadState.Ready -> ResearchPanelViewer(panel.title, result.value)
            }
        }
    }
}

@Composable
private fun ResearchPanelViewer(title: String, panel: ResearchPanelData) {
    var fullscreen by rememberSaveable { mutableStateOf(false) }
    val scheme = MaterialTheme.colorScheme
    val styles = remember(scheme, panel.series.size) { researchPanelStyles(scheme, panel.series.size) }
    Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            FullscreenButton(expanded = false) { fullscreen = true }
        }
        PanelLineChart(panel, styles)
    }
    if (fullscreen) {
        Dialog(
            onDismissRequest = { fullscreen = false },
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
        ) {
            Surface(Modifier.fillMaxSize(), color = scheme.surface) {
                Column(
                    Modifier.safeDrawingPadding().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                        FullscreenButton(expanded = true) { fullscreen = false }
                    }
                    BoxWithConstraints(Modifier.weight(1f)) {
                        PanelLineChart(
                            panel,
                            styles,
                            Modifier.verticalScroll(rememberScrollState()),
                            plotHeight = (maxHeight * 0.63f).coerceAtLeast(180.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PanelLineChart(
    panel: ResearchPanelData,
    styles: List<ResearchPanelStyle>,
    modifier: Modifier = Modifier,
    plotHeight: Dp = 180.dp,
) {
    val domain = remember(panel) {
        val points = panel.series.asSequence().flatMap { it.points.asSequence() }
        val values = points.mapNotNull { it.value }
        val low = values.minOrNull()
        val high = values.maxOrNull()
        if (low != null && high != null) {
            PanelDomain(low, high, points.minOf { it.date }.toString(), points.maxOf { it.date }.toString(),
                points.minOf { it.date.toEpochDay() }, points.maxOf { it.date.toEpochDay() })
        } else null
    }
    if (domain == null) {
        Text("No observations to plot", modifier, style = MaterialTheme.typography.bodyMedium)
        return
    }
    val grid = MaterialTheme.colorScheme.outlineVariant
    val axis = remember(domain.low, domain.high, panel.unit) {
        formatResearchPanelAxis(domain.low, domain.high, panel.unit)
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "Unit · ${axis.unit}",
            if (axis.unit == axis.spokenUnit) Modifier else Modifier.clearAndSetSemantics {
                contentDescription = "Unit, ${axis.spokenUnit}"
            },
            style = MaterialTheme.typography.bodySmall,
        )
        if (axis.baseline != null || axis.exponent != 0) {
            val multiplier = "×10^${axis.exponent}"
            val spokenMultiplier = "times ten to the power of ${axis.exponent}"
            val baseline = axis.baseline
            Text(
                if (baseline == null) multiplier else "Relative to $baseline · $multiplier",
                Modifier.clearAndSetSemantics {
                    contentDescription = if (baseline == null) spokenMultiplier else
                        "Relative to $baseline, $spokenMultiplier"
                },
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Row(Modifier.fillMaxWidth().height(plotHeight), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(
                Modifier.widthIn(max = 76.dp).fillMaxHeight(),
                verticalArrangement = if (axis.low == null) Arrangement.Center else Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End,
            ) {
                Text(axis.high, maxLines = 1, style = MaterialTheme.typography.labelSmall)
                axis.low?.let { Text(it, maxLines = 1, style = MaterialTheme.typography.labelSmall) }
            }
            Canvas(
                Modifier.weight(1f).fillMaxHeight().clipToBounds()
                    .semantics {
                        contentDescription = "Line chart, ${axis.spokenUnit}, ${domain.firstDate} to ${domain.lastDate}"
                    }
                    .drawWithCache {
                        val margin = 3.dp.toPx()
                        val lineWidth = 2.dp.toPx()
                        val strokes = styles.map { it.pattern.stroke(this) }
                        val paths = panel.series.map { series ->
                            val path = Path()
                            val isolated = mutableListOf<Offset>()
                            series.points.forEachPanelRun { start, end ->
                                for (index in start until end) {
                                    val point = series.points[index]
                                    val number = checkNotNull(point.value)
                                    val x = margin + domain.x(point.date.toEpochDay()) * (size.width - 2 * margin)
                                    val y = margin + (1 - axis.position(domain.y(number))) * (size.height - 2 * margin)
                                    if (index == start) {
                                        path.moveTo(x, y)
                                        if (start + 1 == end) isolated += Offset(x, y)
                                    } else {
                                        path.lineTo(x, y)
                                    }
                                }
                            }
                            path to isolated
                        }
                        onDrawBehind {
                            if (axis.low == null) {
                                val y = size.height / 2
                                drawLine(grid, Offset(0f, y), Offset(size.width, y))
                            } else {
                                repeat(4) { index ->
                                    val y = margin + index * (size.height - 2 * margin) / 3
                                    drawLine(grid, Offset(0f, y), Offset(size.width, y))
                                }
                            }
                            paths.forEachIndexed { index, (line, isolated) ->
                                val color = styles[index].color
                                drawPath(line, color, style = strokes[index])
                                isolated.forEach { point -> drawCircle(color, lineWidth, point) }
                            }
                        }
                    },
            ) {}
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(domain.firstDate, style = MaterialTheme.typography.labelSmall)
            if (domain.firstDate != domain.lastDate) Text(domain.lastDate, style = MaterialTheme.typography.labelSmall)
        }
        panel.series.forEachIndexed { index, line ->
            val style = styles[index]
            Row(
                Modifier.semantics(mergeDescendants = true) { stateDescription = style.pattern.description },
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Canvas(Modifier.size(width = 60.dp, height = 16.dp)) {
                    val path = Path().apply {
                        moveTo(2.dp.toPx(), size.height / 2)
                        lineTo(size.width - 2.dp.toPx(), size.height / 2)
                    }
                    drawPath(path, style.color, style = style.pattern.stroke(this))
                }
                Text("${line.label} · ${line.source}", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

private data class PanelDomain(
    val low: Double,
    val high: Double,
    val firstDate: String,
    val lastDate: String,
    val firstDay: Long,
    val lastDay: Long,
) {
    fun x(day: Long): Float =
        if (firstDay == lastDay) 0.5f else ((day - firstDay).toDouble() / (lastDay - firstDay)).toFloat()

    fun y(value: Double): Float {
        if (low == high) return 0.5f
        val span = high - low
        if (span.isFinite()) return ((value - low) / span).toFloat()
        val scale = maxOf(abs(low), abs(high))
        return ((value / scale - low / scale) / (high / scale - low / scale)).toFloat()
    }
}
