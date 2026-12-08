package com.alphasync.android

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.caverock.androidsvg.SVGParseException
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException

@Composable
internal fun ArenaScreen(repository: ArenaRepository) {
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    val listState = rememberLazyListState()
    val state = key(attempt) {
        val loaded by produceState<LoadState<ArenaSnapshot>>(LoadState.Loading, repository) {
            value = try {
                LoadState.Ready(withContext(Dispatchers.IO) { repository.load() })
            } catch (_: IOException) {
                LoadState.Failed
            } catch (_: JSONException) {
                LoadState.Failed
            }
        }
        loaded
    }
    val snapshot = (state as? LoadState.Ready)?.value
    val competitor = snapshot?.competitors?.find { it.id == selectedId }
    BackHandler(selectedId != null) { selectedId = null }
    if (snapshot != null && competitor != null) {
        ArenaDetail(snapshot, competitor, repository) { selectedId = null }
    } else {
        Column(Modifier.fillMaxSize()) {
            ResearchHeading("Multi-asset Arena")
            if (snapshot != null) {
                Column(
                    Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text("${seasonLabel(snapshot)} · Paper simulation", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Bundled snapshot · Data through ${snapshot.dataAsOf}",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            when (state) {
                LoadState.Loading -> LoadingIndicator("Loading Arena standings")
                LoadState.Failed -> RetryMessage("Arena standings could not be loaded") { attempt++ }
                is LoadState.Ready -> LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (state.value.competitors.isEmpty()) {
                        item { Text("No competitors are published for this season") }
                    }
                    items(state.value.competitors, key = { it.id }) { row ->
                        ResearchEntryCard(
                            title = row.name,
                            badge = row.seasonRank?.let { "Season rank · #$it" } ?: "Unranked",
                            subtitle = row.typeLabel,
                            summary = listOfNotNull(
                                row.seasonReturn?.let { "Season return ${percent(it)}" },
                                row.maxDrawdown?.let { "Drawdown ${percent(it)}" },
                            ).joinToString(" · "),
                            onOpen = { selectedId = row.id },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ArenaDetail(
    snapshot: ArenaSnapshot,
    competitor: ArenaCompetitor,
    repository: ArenaRepository,
    back: () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        TextButton(onClick = back, modifier = Modifier.padding(horizontal = 12.dp)) {
            Text("‹  Multi-asset Arena")
        }
        LazyColumn(
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        listOfNotNull(seasonLabel(snapshot), competitor.seasonRank?.let { "Rank #$it" }).joinToString(" · "),
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.labelLarge,
                    )
                    Text(
                        competitor.name,
                        Modifier.semantics { heading() },
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(competitor.typeLabel, style = MaterialTheme.typography.titleMedium)
                    Text("Paper simulation · Season started ${snapshot.startedOn}", style = MaterialTheme.typography.bodySmall)
                    Text("Bundled snapshot · Data through ${competitor.dataAsOf}", style = MaterialTheme.typography.bodySmall)
                }
            }
            item {
                Text(
                    "Equity curve",
                    Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleLarge,
                )
                val path = competitor.chartPath
                if (path == null) {
                    Text("No equity curve is published for this competitor")
                } else {
                    ArenaChart(path, competitor, repository)
                }
            }
            item {
                Text("Season metrics", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                ResearchMetricTable(
                    listOf(
                        "Season return" to competitor.seasonReturn?.let(::percent),
                        "Maximum drawdown" to competitor.maxDrawdown?.let(::percent),
                    ),
                )
            }
        }
    }
}

@Composable
private fun ArenaChart(path: String, competitor: ArenaCompetitor, repository: ArenaRepository) {
    var attempt by remember(path) { mutableIntStateOf(0) }
    val state = key(path, competitor.pointsPath, attempt) {
        val loaded by produceState<LoadState<ChartContent>>(LoadState.Loading, repository) {
            val points = competitor.pointsPath?.let { pointsPath ->
                try {
                    val bytes = withContext(Dispatchers.IO) { repository.readChart(pointsPath) }
                    withContext(Dispatchers.Default) { parseEquitySeries(bytes, competitor.id, "1d") }
                } catch (_: IOException) {
                    null
                } catch (_: JSONException) {
                    null
                }
            }
            value = if (points != null) {
                LoadState.Ready(ChartContent.Points(InitialEquitySeries(points, isOverview = false)))
            } else try {
                val svg = withContext(Dispatchers.IO) { repository.readChart(path) }
                LoadState.Ready(ChartContent.Svg(withContext(Dispatchers.Default) { renderEquityChart(svg) }))
            } catch (_: IOException) {
                LoadState.Failed
            } catch (_: SVGParseException) {
                LoadState.Failed
            }
        }
        loaded
    }
    when (state) {
        LoadState.Loading -> LoadingIndicator("Loading Arena equity curve")
        LoadState.Failed -> RetryMessage("Equity curve could not be loaded") { attempt++ }
        is LoadState.Ready -> when (val chart = state.value) {
            is ChartContent.Points -> EquityPlot(chart.initial.series, competitor.name)
            is ChartContent.Svg -> ArenaSvgViewer(chart.bitmap, competitor.name)
        }
    }
}

@Composable
private fun ArenaSvgViewer(bitmap: Bitmap, name: String) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("Published SVG chart", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        FullscreenButton(expanded = false) { expanded = true }
    }
    PublishedSvgImage(bitmap, name)
    if (expanded) {
        Dialog(
            onDismissRequest = { expanded = false },
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
        ) {
            Surface(Modifier.fillMaxSize()) {
                var zoom by remember { mutableStateOf(1f) }
                var pan by remember { mutableStateOf(Offset.Zero) }
                Column(Modifier.safeDrawingPadding().padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                        FullscreenButton(expanded = true) { expanded = false }
                    }
                    Box(
                        Modifier.weight(1f).fillMaxWidth().clipToBounds().pointerInput(bitmap) {
                            detectTransformGestures { _, drag, scale, _ ->
                                zoom = (zoom * scale).coerceIn(1f, 5f)
                                val xLimit = size.width * (zoom - 1f) / 2
                                val yLimit = size.height * (zoom - 1f) / 2
                                pan = Offset(
                                    (pan.x + drag.x).coerceIn(-xLimit, xLimit),
                                    (pan.y + drag.y).coerceIn(-yLimit, yLimit),
                                )
                            }
                        },
                    ) {
                        Image(
                            bitmap = remember(bitmap) { bitmap.asImageBitmap() },
                            contentDescription = "$name equity curve",
                            modifier = Modifier.fillMaxSize().graphicsLayer {
                                scaleX = zoom
                                scaleY = zoom
                                translationX = pan.x
                                translationY = pan.y
                            },
                        )
                    }
                    TextButton(
                        enabled = zoom > 1f,
                        onClick = {
                            zoom = 1f
                            pan = Offset.Zero
                        },
                    ) {
                        Text("Reset zoom")
                    }
                }
            }
        }
    }
}

private fun seasonLabel(snapshot: ArenaSnapshot): String =
    snapshot.seasonId.replace('-', ' ').replaceFirstChar { it.titlecase() }
