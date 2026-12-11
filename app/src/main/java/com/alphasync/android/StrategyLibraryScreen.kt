package com.alphasync.android

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.caverock.androidsvg.SVGParseException
import java.io.IOException
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.delay
import org.json.JSONException

internal sealed interface LoadState<out T> {
    data object Loading : LoadState<Nothing>
    data object Failed : LoadState<Nothing>
    data class Ready<T>(
        val value: T,
        val lastRefreshFailed: Boolean = false,
        val refreshing: Boolean = false,
    ) : LoadState<T>
}

internal sealed interface ChartContent {
    data class Points(val initial: InitialEquitySeries) : ChartContent
    data class Svg(val bitmap: Bitmap) : ChartContent
}

private val LibraryTab.strategyLabel: String
    get() = if (this == LibraryTab.DAILY) "1D" else label

private data class StrategyListEntry(
    val tab: LibraryTab,
    val library: StrategyLibrary,
    val entry: StrategyEntry,
) {
    val bookmarkId: String get() = strategyBookmarkId(tab, entry.id)
}

@Composable
internal fun StrategyLibraryApp(
    repository: StrategyLibraryRepository,
    saved: SavedItems = remember { SavedItems() },
) {
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var openEntry by remember { mutableStateOf<StrategyListEntry?>(null) }
    val savedLists = rememberSaveableStateHolder()
    var dailyAttempt by remember { mutableIntStateOf(0) }
    var fourHourAttempt by remember { mutableIntStateOf(0) }
    var chartBegan by remember { mutableStateOf<Long?>(null) }
    val daily by rememberCatalogState(repository.catalog(LibraryTab.DAILY), dailyAttempt)
    val fourHour by rememberCatalogState(repository.catalog(LibraryTab.FOUR_HOUR), fourHourAttempt)
    val states = mapOf(LibraryTab.DAILY to daily, LibraryTab.FOUR_HOUR to fourHour)
    val entries = remember(daily, fourHour) {
        states.flatMap { (tab, state) ->
            val library = (state as? LoadState.Ready)?.value ?: return@flatMap emptyList()
            library.entries.map { StrategyListEntry(tab, library, it) }
        }.sortedWith(
            compareBy<StrategyListEntry, String>(String.CASE_INSENSITIVE_ORDER) { it.entry.name }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.entry.instrument }
                .thenBy { it.bookmarkId },
        )
    }

    val detail = openEntry ?: entries.find { it.bookmarkId == selectedId }
    val close = {
        selectedId = null
        openEntry = null
        chartBegan = null
    }
    val warmEntries = entries.asSequence()
        .filter { !it.library.isSnapshot && it.entry.overviewPath != null && saved.contains(it.bookmarkId) }
        .take(2)
        .map { it.tab to it.entry }
        .toList()
    LaunchedEffect(repository, selectedId, warmEntries) {
        if (selectedId == null && warmEntries.isNotEmpty()) {
            delay(500)
            for ((tab, entry) in warmEntries) repository.warmOverview(entry, tab)
        }
    }
    BackHandler(enabled = selectedId != null, onBack = close)
    Scaffold(containerColor = MaterialTheme.colorScheme.background) { insets ->
        val modifier = Modifier.padding(insets)
        if (detail != null) {
            key(detail.bookmarkId) {
                Column(modifier.fillMaxSize()) {
                    StrategyDetail(
                        detail.tab, detail.library, detail.entry, repository, saved, chartBegan,
                        lastRefreshFailed = (states[detail.tab] as? LoadState.Ready)?.lastRefreshFailed == true,
                        onBack = close,
                    )
                }
            }
        } else {
            savedLists.SaveableStateProvider("strategy-list") {
                StrategyList(
                    modifier,
                    states,
                    entries,
                    saved,
                    refresh = {
                        dailyAttempt++
                        fourHourAttempt++
                    },
                    retry = { tab ->
                        when (tab) {
                            LibraryTab.DAILY -> dailyAttempt++
                            LibraryTab.FOUR_HOUR -> fourHourAttempt++
                        }
                    },
                    openEntry = {
                        chartBegan = System.nanoTime()
                        openEntry = it
                        selectedId = it.bookmarkId
                    },
                )
            }
        }
    }
}

@Composable
private fun StrategyList(
    modifier: Modifier,
    states: Map<LibraryTab, LoadState<StrategyLibrary>>,
    entries: List<StrategyListEntry>,
    saved: SavedItems,
    refresh: () -> Unit,
    retry: (LibraryTab) -> Unit,
    openEntry: (StrategyListEntry) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()
    val refreshState = when {
        states.values.all { it is LoadState.Failed } -> LoadState.Failed
        states.values.any { it is LoadState.Loading } -> LoadState.Loading
        else -> LoadState.Ready(Unit, refreshing = states.values.any { it is LoadState.Ready && it.refreshing })
    }
    val terms = query.trim().split(Regex("\\s+")).filter(String::isNotEmpty)
    val shown = entries.filter { (tab, _, entry) ->
        val searchable = "${entry.name} ${entry.instrument} ${tab.strategyLabel}"
        terms.all { searchable.contains(it, ignoreCase = true) }
    }
    Column(modifier.fillMaxSize()) {
        ResearchHeading("Strategy", action = { RefreshButton("Strategy", refreshState, refresh) })
        OutlinedTextField(
            value = query,
            onValueChange = {
                query = it
                listState.requestScrollToItem(0)
            },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            label = { Text("Search", maxLines = 1) },
            leadingIcon = { InterfaceIcon(InterfaceGlyph.Search) },
            singleLine = true,
        )
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            state = listState,
            contentPadding = PaddingValues(start = 20.dp, top = 8.dp, end = 20.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item("sources") {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    for ((tab, state) in states) {
                        when (state) {
                            LoadState.Loading -> LoadingIndicator("Loading ${tab.strategyLabel} strategies")
                            LoadState.Failed -> RetryMessage("${tab.strategyLabel} strategies unavailable") { retry(tab) }
                            is LoadState.Ready -> Text(
                                "${tab.strategyLabel} · ${sourceLabel(state.value, state.lastRefreshFailed)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            if (shown.isEmpty() && states.values.any { it is LoadState.Ready } &&
                states.values.none { it is LoadState.Loading || (it is LoadState.Ready && it.refreshing) }
            ) {
                item {
                    Text(
                        if (terms.isEmpty()) "No strategies are published" else "No strategies match your search",
                        Modifier.padding(vertical = 16.dp),
                    )
                }
            }
            items(shown, key = { it.bookmarkId }) { row ->
                val changed = !row.library.isSnapshot && saved.signalChanged(
                    row.bookmarkId, row.entry.savedMark(row.library),
                )
                StrategyCard(row.entry, changed, row.tab.strategyLabel) { openEntry(row) }
            }
        }
    }
}

@Composable
private fun PublishedSignal(entry: StrategyEntry) {
    val signal = entry.signalLabel
    Text(
        signal?.let { "Current signal · $it" } ?: "Current signal unavailable",
        color = if (signal == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.labelLarge,
    )
}

@Composable
internal fun StrategyCard(entry: StrategyEntry, signalChanged: Boolean, onOpen: () -> Unit) =
    StrategyCard(entry, signalChanged, timeframeLabel = null, onOpen = onOpen)

@Composable
private fun StrategyCard(
    entry: StrategyEntry,
    signalChanged: Boolean,
    timeframeLabel: String?,
    onOpen: () -> Unit,
) {
    ResearchEntryCard(
        title = entry.name,
        badge = timeframeLabel,
        subtitle = listOfNotNull(entry.instrument, entry.family?.replace('_', ' ')).joinToString(" · "),
        summary = listOfNotNull(
            if (signalChanged) "Signal changed: ${entry.signalLabel}" else entry.signalLabel,
            entry.selection?.sharpe?.let { "Sharpe ${number(it)}" },
        ).joinToString(" · "),
        hasEquityCurve = entry.chartPath != null,
        onOpen = onOpen,
    )
}

@Composable
internal fun StrategyDetail(
    tab: LibraryTab,
    library: StrategyLibrary,
    entry: StrategyEntry,
    repository: StrategyLibraryRepository,
    saved: SavedItems,
    chartBegan: Long?,
    lastRefreshFailed: Boolean,
    backLabel: String = "‹  Strategy",
    onBack: () -> Unit,
) {
    val bookmarkId = strategyBookmarkId(tab, entry.id)
    val mark = entry.savedMark(library)
    LaunchedEffect(bookmarkId, mark, library.isSnapshot) {
        if (!library.isSnapshot) saved.markSeen(bookmarkId, mark)
    }
    var about by rememberSaveable(entry.id) { mutableStateOf(false) }
    DetailActions(backLabel, "About strategy and instrument", saved.contains(bookmarkId), onBack, { about = true }) {
        saved.toggle(bookmarkId, mark)
    }
    if (about) StrategyAboutSheet(entry) { about = false }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "${tab.strategyLabel} · Backtested",
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelLarge,
                )
                Text(
                    entry.name,
                    Modifier.semantics { heading() },
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(entry.instrument, style = MaterialTheme.typography.titleMedium)
                PublishedSignal(entry)
                Text(sourceLabel(library, lastRefreshFailed), style = MaterialTheme.typography.bodySmall)
            }
        }
        val chartPath = entry.chartPath
        if (chartPath != null) {
            item {
                SectionTitle("Equity curve")
                Chart(chartPath, entry, tab, library.isSnapshot, repository, chartBegan)
            }
        } else {
            item { Text("No equity curve is published for this entry", style = MaterialTheme.typography.bodyMedium) }
        }
        item {
            SectionTitle("Selection metrics")
            val metrics = entry.selection
            if (metrics == null) {
                Text("Selection metrics are unavailable")
            } else {
                MetricTable(metrics)
            }
        }
    }
}

@Composable
private fun SectionTitle(title: String) {
    Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
}

@Composable
private fun MetricTable(metrics: SelectionMetrics) {
    if (metrics.seasons.isNotEmpty()) {
        Text(
            "Completed selection seasons · ${metrics.seasons.joinToString(", ")}",
            Modifier.padding(top = 4.dp, bottom = 8.dp),
            style = MaterialTheme.typography.bodySmall,
        )
    }
    val values = listOf(
        "Zero-rate Sharpe" to metrics.sharpe?.let(::number),
        "Zero-rate Sortino" to metrics.sortino?.let(::number),
        "Maximum drawdown" to metrics.maxDrawdown?.let(::percent),
        "Total return" to metrics.totalReturn?.let(::percent),
        "Annualized return" to metrics.annualizedReturn?.let(::percent),
        "Annualized volatility" to metrics.annualizedVolatility?.let(::percent),
        "Observations" to metrics.observations?.let { NumberFormat.getIntegerInstance().format(it) },
    )
    ResearchMetricTable(values)
}

@Composable
private fun Chart(
    path: String,
    entry: StrategyEntry,
    tab: LibraryTab,
    isSnapshot: Boolean,
    repository: StrategyLibraryRepository,
    began: Long?,
) {
    val frame = firstChartFrame(began) { repository.reportChartFrame(tab, it) }
    var attempt by remember(path) { mutableIntStateOf(0) }
    val chartState = key(path, entry.pointsPath, entry.overviewPath, isSnapshot, attempt) {
        val state by produceState<LoadState<ChartContent>>(LoadState.Loading, repository) {
            val series = try {
                repository.loadInitialEquitySeries(entry, tab, isSnapshot)
            } catch (_: IOException) {
                null
            } catch (_: JSONException) {
                null
            }
            value = if (series != null) {
                LoadState.Ready(ChartContent.Points(series))
            } else try {
                LoadState.Ready(ChartContent.Svg(repository.charts.svg(path, isSnapshot)))
            } catch (_: IOException) {
                LoadState.Failed
            } catch (_: SVGParseException) {
                LoadState.Failed
            }
        }
        state
    }
    val points = (chartState as? LoadState.Ready)?.value as? ChartContent.Points
    val chartDate = points?.initial?.series?.end?.let { end ->
        Instant.ofEpochSecond(end).atOffset(ZoneOffset.UTC).toLocalDate().toString()
    } ?: entry.chartDataAsOf
    if (chartDate != null) {
        Text("Chart · $chartDate", Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.bodySmall)
    }
    when (chartState) {
        LoadState.Loading -> LoadingIndicator("Loading equity curve")
        LoadState.Failed -> RetryMessage("Equity curve could not be loaded") { attempt++ }
        is LoadState.Ready -> Box(frame) {
            when (val content = chartState.value) {
                is ChartContent.Points -> {
                    val loadFull: (suspend () -> EquitySeries?)? = if (content.initial.isOverview) {
                        { repository.loadEquitySeries(entry, tab, isSnapshot) }
                    } else null
                    EquityPlot(content.initial.series, entry.name, loadFull)
                }
                is ChartContent.Svg -> PublishedSvgImage(content.bitmap, "${entry.name} equity curve")
            }
        }
    }
}

@Composable
internal fun LoadingIndicator(label: String) {
    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(Modifier.semantics { contentDescription = label })
    }
}

@Composable
internal fun RetryMessage(message: String, onRetry: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(message, Modifier.weight(1f))
        TextButton(onClick = onRetry) { Text("Retry") }
    }
}

internal fun sourceLabel(library: StrategyLibrary, lastRefreshFailed: Boolean = false): String {
    val date = library.dataAsOf
    return when {
        library.isSnapshot -> "Bundled snapshot · $date"
        lastRefreshFailed -> "Cached data · $date"
        else -> "Data · $date"
    }
}

private fun number(value: Double): String =
    NumberFormat.getNumberInstance().apply { maximumFractionDigits = 2 }.format(value)

internal fun percent(value: Double): String =
    NumberFormat.getPercentInstance().apply { maximumFractionDigits = 2 }.format(value)


internal fun strategyBookmarkId(tab: LibraryTab, id: String): String = "library/${tab.timeframe}/$id"

internal fun StrategyEntry.savedMark(library: StrategyLibrary): SavedMark =
    SavedMark(library.dataAsOf, signalLabel)
