package com.alphasync.android

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
    selectedEntry: MutableState<String?> = rememberSaveable { mutableStateOf(null) },
) {
    var selectedId by selectedEntry
    var attempt by remember { mutableIntStateOf(0) }
    var chartBegan by remember { mutableStateOf<Long?>(null) }
    val listState = rememberLazyListState()
    val state by rememberCatalogState(repository.catalog, attempt)
    val snapshot = (state as? LoadState.Ready)?.value
    var openCatalog by remember { mutableStateOf<ArenaSnapshot?>(null) }
    val detail = openCatalog ?: snapshot
    val competitor = detail?.aiCompetitors?.find { it.id == selectedId }
    LaunchedEffect(selectedId) {
        if (selectedId == null) {
            openCatalog = null
            chartBegan = null
        }
    }
    val close = { selectedId = null }
    BackHandler(selectedId != null, onBack = close)
    if (detail != null && competitor != null) {
        ArenaDetail(detail, competitor, repository, saved, chartBegan,
            lastRefreshFailed = (state as? LoadState.Ready)?.lastRefreshFailed == true, back = close)
    } else {
        Column(Modifier.fillMaxSize()) {
            ResearchHeading("AI Arena", action = {
                RefreshButton("AI Arena", state) { attempt++ }
            })
            if (snapshot != null) {
                Column(
                    Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text("${seasonLabel(snapshot)} · Paper simulation", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        arenaSource(snapshot, snapshot.dataAsOf, (state as? LoadState.Ready)?.lastRefreshFailed == true),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )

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
                    if (data.aiCompetitors.isEmpty()) item { Text("No AI players are published for this season") }
                    items(data.aiCompetitors, key = { it.id }) { row ->
                        ArenaCard(data, row, saved) {
                            chartBegan = System.nanoTime()
                            openCatalog = data
                            selectedId = row.id
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ArenaCard(snapshot: ArenaSnapshot, row: ArenaCompetitor, saved: SavedItems, onOpen: () -> Unit) {
    val mark = snapshot.savedMark(row)
    val bookmarkId = arenaBookmarkId(row.id)
    val change = when {
        snapshot.isSnapshot -> null
        saved.signalChanged(bookmarkId, mark) -> "New season"
        saved.dateAdvanced(bookmarkId, mark) -> "Standings updated"
        else -> null
    }
    ResearchEntryCard(
        title = row.name,
        badge = snapshot.aiSeasonRank(row.id)?.let { "Season rank · #$it" } ?: "Unranked",
        subtitle = "",
        summary = listOfNotNull(
            row.seasonReturn?.let { "Season return ${percent(it)}" },
            row.maxDrawdown?.let { "Drawdown ${percent(it)}" },
            change,
        ).joinToString(" · "),
        hasEquityCurve = row.chartPath != null,
        onOpen = onOpen,
    )
}

@Composable
internal fun ArenaDetail(
    snapshot: ArenaSnapshot,
    competitor: ArenaCompetitor,
    repository: ArenaRepository,
    saved: SavedItems,
    chartBegan: Long?,
    lastRefreshFailed: Boolean = false,
    backLabel: String = "‹  AI Arena",
    back: () -> Unit,
) {
    val bookmarkId = arenaBookmarkId(competitor.id)
    val mark = snapshot.savedMark(competitor)
    LaunchedEffect(bookmarkId, mark, snapshot.isSnapshot) {
        if (!snapshot.isSnapshot) saved.markSeen(bookmarkId, mark)
    }
    var about by rememberSaveable(competitor.id) { mutableStateOf(false) }
    var showTrades by rememberSaveable(competitor.id) { mutableStateOf(false) }
    val openTrades = { showTrades = true }
    if (showTrades) {
        val history = snapshot.tradeFillsPath?.let { { repository.loadTradeHistory(snapshot, competitor) } }
        SimulatedTradesDialog(history) { showTrades = false }
    }
    Column(Modifier.fillMaxSize()) {
        DetailActions(backLabel, "About Arena competitor", saved.contains(bookmarkId), back, { about = true }) {
            saved.toggle(bookmarkId, mark)
        }
        if (about) AboutSheet({ about = false }) {
            item {
                AboutSection("Competitor", competitor.name) { Text(competitor.typeLabel) }
            }
            item {
                AboutSection("AI Arena", seasonLabel(snapshot)) {
                    Text("Paper simulation")
                    Text("Start · ${snapshot.startedOn}")
                    Text(arenaSource(snapshot, competitor.dataAsOf, lastRefreshFailed, concise = true))
                    Text("Benchmark: passive equal-dollar buy-and-hold.")
                }
            }
        }
        LazyColumn(
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        listOfNotNull(seasonLabel(snapshot), snapshot.aiSeasonRank(competitor.id)?.let { "Rank #$it" }).joinToString(" · "),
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
                    Text("Paper simulation · Start · ${snapshot.startedOn}", style = MaterialTheme.typography.bodySmall)
                    Text(
                        arenaSource(snapshot, competitor.dataAsOf, lastRefreshFailed, concise = true),
                        style = MaterialTheme.typography.bodySmall,
                    )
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
                    SimulatedTradesAction(openTrades)
                } else {
                    ArenaChart(path, competitor, snapshot.isSnapshot, repository, chartBegan, openTrades)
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
            item { ArenaPositions(snapshot, competitor) }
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
    openTrades: () -> Unit,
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
    if (state !is LoadState.Ready) SimulatedTradesAction(openTrades)
    when (state) {
        LoadState.Loading -> LoadingIndicator("Loading Arena equity curve")
        LoadState.Failed -> RetryMessage("Equity curve could not be loaded") { attempt++ }
        is LoadState.Ready -> Column(frame) {
            when (val chart = state.value) {
                is ChartContent.Points -> EquityPlot(chart.initial.series, competitor.name) {
                    SimulatedTradesAction(openTrades)
                }
                is ChartContent.Svg -> PublishedSvgViewer(chart.bitmap, competitor.name, "${competitor.name} equity curve") {
                    SimulatedTradesAction(openTrades)
                }
            }
        }
    }
}

@Composable
private fun ArenaPositions(snapshot: ArenaSnapshot, competitor: ArenaCompetitor) {
    val holdings = snapshot.holdingsFor(competitor)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Current positions", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        if (holdings == null) {
            Text("Positions unavailable for this release.")
        } else {
            Text("As of ${competitor.dataAsOf} · % of equity", style = MaterialTheme.typography.bodySmall)
            if (holdings.isEmpty()) Text("No open positions.")
            for ((assetClass, rows) in holdings.groupBy { it.asset.assetClass }) {
                Text(assetClassLabel(assetClass), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
                ResearchMetricTable(rows.map { it.asset.label to positionLabel(it.weight) })
            }
        }
    }
}

private fun assetClassLabel(value: String): String = when (value) {
    "equity" -> "Equities"
    "fixed_income" -> "Fixed income"
    "commodity" -> "Commodities"
    "foreign_exchange" -> "Foreign exchange"
    "cryptocurrency" -> "Crypto"
    else -> value.replace('_', ' ').replaceFirstChar(Char::titlecase)
}

private fun positionLabel(weight: Double): String = when {
    weight > 0 -> "Long +${percent(weight)}"
    weight < 0 -> "Short ${percent(weight)}"
    else -> "Flat ${percent(0.0)}"
}

private fun seasonLabel(snapshot: ArenaSnapshot): String =
    snapshot.seasonId.replace('-', ' ').replaceFirstChar { it.titlecase() }


internal fun arenaSource(
    snapshot: ArenaSnapshot,
    date: String,
    lastRefreshFailed: Boolean = false,
    concise: Boolean = false,
): String {
    val data = if (concise) "Data · $date" else "Data through $date"
    return when {
        snapshot.isSnapshot -> "Bundled snapshot · $data"
        lastRefreshFailed -> "Cached data · $data"
        else -> data
    }
}


internal fun arenaBookmarkId(id: String): String = "arena/$id"

private fun ArenaSnapshot.savedMark(competitor: ArenaCompetitor): SavedMark =
    SavedMark(maxOf(dataAsOf, competitor.dataAsOf), seasonId)
