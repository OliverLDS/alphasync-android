package com.alphasync.android

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.caverock.androidsvg.SVGParseException
import java.io.IOException
import org.json.JSONException

@Composable
internal fun ArenaScreen(
    repository: ArenaRepository,
    saved: SavedItems = remember { SavedItems() },
) {
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    var savedOnly by rememberSaveable { mutableStateOf(false) }
    var chartBegan by remember { mutableStateOf<Long?>(null) }
    val listState = rememberLazyListState()
    val state by rememberCatalogState(repository.catalog, attempt)
    val snapshot = (state as? LoadState.Ready)?.value
    var openCatalog by remember { mutableStateOf<ArenaSnapshot?>(null) }
    val detail = openCatalog ?: snapshot
    val competitor = detail?.competitors?.find { it.id == selectedId }
    val close = {
        selectedId = null
        openCatalog = null
    }
    BackHandler(selectedId != null, onBack = close)
    if (detail != null && competitor != null) {
        ArenaDetail(detail, competitor, repository, saved, chartBegan, back = close)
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
                        arenaSource(snapshot, snapshot.dataAsOf),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SavedFilter(savedOnly) { savedOnly = !savedOnly }
                        if (!BuildConfig.FIXTURE_ONLY) {
                            TextButton(onClick = { attempt++ }) { Text("Refresh") }
                        }
                    }
                }
            }
            when (val result = state) {
                LoadState.Loading -> LoadingIndicator("Loading Arena standings")
                LoadState.Failed -> RetryMessage("Arena standings could not be loaded") { attempt++ }
                is LoadState.Ready -> LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val data = result.value
                    val shown = data.competitors.filter { !savedOnly || saved.contains(arenaBookmarkId(it.id)) }
                    if (shown.isEmpty()) {
                        item {
                            Text(if (savedOnly) "No bookmarked competitors in this season"
                                else "No competitors are published for this season")
                        }
                    }
                    items(shown, key = { it.id }) { row ->
                        val mark = data.savedMark(row)
                        val bookmarkId = arenaBookmarkId(row.id)
                        val change = when {
                            data.isSnapshot -> null
                            saved.signalChanged(bookmarkId, mark) -> "New season"
                            saved.dateAdvanced(bookmarkId, mark) -> "Standings updated"
                            else -> null
                        }
                        ResearchEntryCard(
                            title = row.name,
                            badge = row.seasonRank?.let { "Season rank · #$it" } ?: "Unranked",
                            subtitle = row.typeLabel,
                            summary = listOfNotNull(
                                row.seasonReturn?.let { "Season return ${percent(it)}" },
                                row.maxDrawdown?.let { "Drawdown ${percent(it)}" },
                                change,
                            ).joinToString(" · "),
                            hasEquityCurve = row.chartPath != null,
                            onOpen = {
                                chartBegan = System.nanoTime()
                                openCatalog = data
                                selectedId = row.id
                            },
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
    saved: SavedItems,
    chartBegan: Long?,
    back: () -> Unit,
) {
    val bookmarkId = arenaBookmarkId(competitor.id)
    val mark = snapshot.savedMark(competitor)
    LaunchedEffect(bookmarkId, mark, snapshot.isSnapshot) {
        if (!snapshot.isSnapshot) saved.markSeen(bookmarkId, mark)
    }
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
                    Text(arenaSource(snapshot, competitor.dataAsOf), style = MaterialTheme.typography.bodySmall)
                    BookmarkButton(saved.contains(bookmarkId)) { saved.toggle(bookmarkId, mark) }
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
                    ArenaChart(path, competitor, snapshot.isSnapshot, repository, chartBegan)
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
private fun ArenaChart(
    path: String,
    competitor: ArenaCompetitor,
    isSnapshot: Boolean,
    repository: ArenaRepository,
    began: Long?,
) {
    val frame = firstChartFrame(began, repository::reportChartFrame)
    var attempt by remember(path) { mutableIntStateOf(0) }
    val state = key(path, competitor.pointsPath, isSnapshot, attempt) {
        val loaded by produceState<LoadState<ChartContent>>(LoadState.Loading, repository) {
            val points = competitor.pointsPath?.let { pointsPath ->
                try {
                    repository.charts.points(pointsPath, isSnapshot, competitor.id, "1d")
                } catch (_: IOException) {
                    null
                } catch (_: JSONException) {
                    null
                }
            }
            value = if (points != null) {
                LoadState.Ready(ChartContent.Points(InitialEquitySeries(points, isOverview = false)))
            } else try {
                LoadState.Ready(ChartContent.Svg(repository.charts.svg(path, isSnapshot)))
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
        is LoadState.Ready -> Column(frame) {
            when (val chart = state.value) {
                is ChartContent.Points -> EquityPlot(chart.initial.series, competitor.name)
                is ChartContent.Svg -> PublishedSvgViewer(chart.bitmap, competitor.name, "${competitor.name} equity curve")
            }
        }
    }
}


private fun seasonLabel(snapshot: ArenaSnapshot): String =
    snapshot.seasonId.replace('-', ' ').replaceFirstChar { it.titlecase() }


private fun arenaSource(snapshot: ArenaSnapshot, date: String): String =
    if (snapshot.isSnapshot) "Bundled snapshot · Data through $date" else "Data through $date"


private fun arenaBookmarkId(id: String): String = "arena/$id"

private fun ArenaSnapshot.savedMark(competitor: ArenaCompetitor): SavedMark =
    SavedMark(maxOf(dataAsOf, competitor.dataAsOf), seasonId)
