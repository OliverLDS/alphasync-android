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
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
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

private enum class StrategyOrder(val label: String, val comparator: Comparator<StrategyListEntry>) {
    Name("Strategy name", compareBy(String.CASE_INSENSITIVE_ORDER) { it.entry.name }),
    Sharpe("Sharpe (highest first)", compareByDescending { it.entry.selection?.sharpe }),
    Instrument("Instrument (A–Z)", compareBy(String.CASE_INSENSITIVE_ORDER) { it.entry.instrument }),
}

private val strategyTieOrder = StrategyOrder.Name.comparator
    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.entry.instrument }
    .thenBy { it.bookmarkId }

@Composable
internal fun StrategyLibraryApp(
    repository: StrategyLibraryRepository,
    saved: SavedItems = remember { SavedItems() },
    selectedEntry: MutableState<String?> = rememberSaveable { mutableStateOf(null) },
) {
    var selectedId by selectedEntry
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
        }
    }

    val detail = selectedId?.let { id ->
        openEntry?.takeIf { it.bookmarkId == id } ?: entries.find { it.bookmarkId == id }
    }
    val close = { selectedId = null }
    val warmEntries = entries.asSequence()
        .filter { !it.library.isSnapshot && it.entry.overviewPath != null && saved.contains(it.bookmarkId) }
        .take(2)
        .map { it.tab to it.entry }
        .toList()
    LaunchedEffect(repository, selectedId, warmEntries) {
        if (selectedId == null) {
            openEntry = null
            chartBegan = null
            if (warmEntries.isNotEmpty()) {
                delay(500)
                for ((tab, entry) in warmEntries) repository.warmOverview(entry, tab)
            }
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
    var order by rememberSaveable { mutableStateOf(StrategyOrder.Name) }
    val listState = rememberLazyListState()
    val refreshState = when {
        states.values.all { it is LoadState.Failed } -> LoadState.Failed
        states.values.any { it is LoadState.Loading } -> LoadState.Loading
        else -> LoadState.Ready(Unit, refreshing = states.values.any { it is LoadState.Ready && it.refreshing })
    }
    val terms = remember(query) { query.trim().split(Regex("\\s+")).filter(String::isNotEmpty) }
    val shown = remember(entries, terms, order) {
        entries.filter { (tab, _, entry) ->
            val searchable = "${entry.name} ${entry.instrument} ${tab.strategyLabel}"
            terms.all { searchable.contains(it, ignoreCase = true) }
        }.sortedWith(order.comparator.then(strategyTieOrder))
    }
    val notices = states.entries.mapNotNull { (tab, state) ->
        when {
            state !is LoadState.Ready -> null
            state.value.isSnapshot -> "Bundled snapshot" to tab.strategyLabel
            state.lastRefreshFailed -> "Cached data" to tab.strategyLabel
            else -> null
        }
    }.groupBy({ it.first }, { it.second })
    Column(modifier.fillMaxSize()) {
        ResearchHeading("Strategy", action = { RefreshButton("Strategy", refreshState, refresh) })
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = {
                    query = it
                    listState.requestScrollToItem(0)
                },
                modifier = Modifier.weight(1f),
                label = { Text("Search", maxLines = 1) },
                leadingIcon = { InterfaceIcon(InterfaceGlyph.Search) },
                singleLine = true,
            )
            StrategySortMenu(order) {
                order = it
                listState.requestScrollToItem(0)
            }
        }
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            state = listState,
            contentPadding = PaddingValues(start = 20.dp, top = 8.dp, end = 20.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            for ((tab, state) in states) {
                when (state) {
                    LoadState.Loading -> item(tab) { LoadingIndicator("Loading ${tab.strategyLabel} strategies") }
                    LoadState.Failed -> item(tab) {
                        RetryMessage("${tab.strategyLabel} strategies unavailable") { retry(tab) }
                    }
                    is LoadState.Ready -> Unit
                }
            }
            for ((notice, labels) in notices) {
                item(notice) {
                    Text(
                        "${labels.joinToString(", ")} · $notice",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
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
private fun StrategySortMenu(order: StrategyOrder, onChange: (StrategyOrder) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(
            onClick = { expanded = true },
            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics {
                contentDescription = "Sort strategies"
                stateDescription = order.label
            },
        ) { InterfaceIcon(InterfaceGlyph.Sort) }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            for (option in StrategyOrder.entries) {
                DropdownMenuItem(
                    text = { Text(option.label) },
                    leadingIcon = { RadioButton(selected = order == option, onClick = null) },
                    modifier = Modifier.semantics { selected = order == option },
                    onClick = {
                        expanded = false
                        onChange(option)
                    },
                )
            }
        }
    }
}

@Composable
private fun signalColor(signal: String?): Color {
    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.luminance() < 0.5f
    return when {
        signal.equals("Long", ignoreCase = true) -> if (dark) Color(0xFF8DE0BE) else Color(0xFF176244)
        signal.equals("Short", ignoreCase = true) -> if (dark) Color(0xFFFFB4A9) else Color(0xFF9E2920)
        else -> colors.onSurfaceVariant
    }
}

@Composable
private fun PublishedSignal(entry: StrategyEntry) {
    val signal = entry.signalLabel
    Text(
        signal?.let { "Current signal · $it" } ?: "Current signal unavailable",
        color = signalColor(signal),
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
    val signal = entry.signalLabel
    val sharpe = entry.selection?.sharpe
    val color = signalColor(signal)
    ResearchEntryCard(
        title = entry.name,
        badge = timeframeLabel,
        subtitle = listOfNotNull(entry.instrument, entry.family?.replace('_', ' ')).joinToString(" · "),
        summaryContent = {
            if (signal != null || sharpe != null) {
                Text(
                    buildAnnotatedString {
                        if (signal != null) {
                            withStyle(SpanStyle(color = color, fontWeight = FontWeight.SemiBold)) {
                                append(if (signalChanged) "Signal changed: $signal" else signal)
                            }
                        }
                        if (sharpe != null) {
                            if (signal != null) append(" · ")
                            append("Sharpe ${number(sharpe)}")
                        }
                    },
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        },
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
    var showTrades by rememberSaveable(entry.id) { mutableStateOf(false) }
    val openTrades = { showTrades = true }
    if (showTrades) {
        val history = entry.transactionHistoryPath?.let { path ->
            { parseStrategyTrades(repository.loadChart(path, library.isSnapshot), entry.id, tab.timeframe) }
        }
        SimulatedTradesDialog(history) { showTrades = false }
    }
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
                Chart(chartPath, entry, tab, library.isSnapshot, repository, chartBegan, openTrades)
            }
        } else {
            item {
                Text("No equity curve is published for this entry", style = MaterialTheme.typography.bodyMedium)
                SimulatedTradesAction(openTrades)
            }
        }
        item {
            SectionTitle("Metrics")
            val metrics = entry.selection
            if (metrics == null) {
                Text("Metrics unavailable")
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
            "Seasons · ${metrics.seasons.joinToString(", ")}",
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
    openTrades: () -> Unit,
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
    if (points == null) SimulatedTradesAction(openTrades)
    when (chartState) {
        LoadState.Loading -> LoadingIndicator("Loading equity curve")
        LoadState.Failed -> RetryMessage("Equity curve could not be loaded") { attempt++ }
        is LoadState.Ready -> Box(frame) {
            when (val content = chartState.value) {
                is ChartContent.Points -> {
                    val loadFull: (suspend () -> EquitySeries?)? = if (content.initial.isOverview) {
                        { repository.loadEquitySeries(entry, tab, isSnapshot) }
                    } else null
                    EquityPlot(content.initial.series, entry.name, loadFull) { SimulatedTradesAction(openTrades) }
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
