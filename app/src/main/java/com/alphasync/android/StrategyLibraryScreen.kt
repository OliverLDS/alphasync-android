package com.alphasync.android

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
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
    data class Ready<T>(val value: T, val lastRefreshFailed: Boolean = false) : LoadState<T>
}

internal sealed interface ChartContent {
    data class Points(val initial: InitialEquitySeries) : ChartContent
    data class Svg(val bitmap: Bitmap) : ChartContent
}

@Composable
internal fun StrategyLibraryApp(
    repository: StrategyLibraryRepository,
    saved: SavedItems = remember { SavedItems() },
) {
    var tabName by rememberSaveable { mutableStateOf(LibraryTab.DAILY.name) }
    val tab = LibraryTab.valueOf(tabName)
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    val savedLists = rememberSaveableStateHolder()
    var attempt by remember(tab) { mutableIntStateOf(0) }
    var chartBegan by remember { mutableStateOf<Long?>(null) }
    val libraryState = key(tab) {
        val state by rememberCatalogState(repository.catalog(tab), attempt)
        state
    }

    val library = (libraryState as? LoadState.Ready)?.value
    var openCatalog by remember { mutableStateOf<StrategyLibrary?>(null) }
    val detailLibrary = openCatalog ?: library
    val entry = detailLibrary?.entries?.find { it.id == selectedId }
    val close = {
        selectedId = null
        openCatalog = null
    }
    val warmEntries = library?.takeUnless { it.isSnapshot }?.entries.orEmpty()
        .filter { it.overviewPath != null && saved.contains(strategyBookmarkId(tab, it.id)) }.take(2)
    LaunchedEffect(tab, warmEntries) {
        if (selectedId == null && warmEntries.isNotEmpty()) {
            delay(500)
            for (candidate in warmEntries) repository.warmOverview(candidate, tab)
        }
    }
    BackHandler(enabled = selectedId != null, onBack = close)
    Scaffold(containerColor = MaterialTheme.colorScheme.background) { insets ->
        val modifier = Modifier.padding(insets)
        if (detailLibrary != null && entry != null) {
            Column(modifier.fillMaxSize()) {
                StrategyDetail(
                    tab, detailLibrary, entry, repository, saved, chartBegan,
                    lastRefreshFailed = (libraryState as? LoadState.Ready)?.lastRefreshFailed == true,
                    onBack = close,
                )
            }
        } else {
            savedLists.SaveableStateProvider("LIBRARY:$tabName") {
                StrategyList(
                    modifier,
                    tab,
                    libraryState,
                    saved,
                    changeTab = {
                        close()
                        tabName = it.name
                    },
                    refresh = { attempt++ },
                    openEntry = {
                        chartBegan = System.nanoTime()
                        openCatalog = library
                        selectedId = it.id
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StrategyList(
    modifier: Modifier,
    tab: LibraryTab,
    libraryState: LoadState<StrategyLibrary>,
    saved: SavedItems,
    changeTab: (LibraryTab) -> Unit,
    refresh: () -> Unit,
    openEntry: (StrategyEntry) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var savedOnly by rememberSaveable { mutableStateOf(false) }
    val listState = rememberLazyListState()
    Column(modifier.fillMaxSize()) {
        ResearchHeading("Strategy Library") {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                LibraryTab.entries.forEachIndexed { index, option ->
                    SegmentedButton(
                        selected = tab == option,
                        onClick = { changeTab(option) },
                        shape = SegmentedButtonDefaults.itemShape(index, LibraryTab.entries.size),
                        label = { Text(option.label) },
                    )
                }
            }
        }
        when (libraryState) {
            LoadState.Loading -> LoadingIndicator("Loading ${tab.label} library")
            LoadState.Failed -> RetryMessage("Strategy Library could not be loaded", refresh)
            is LoadState.Ready -> {
                val data = libraryState.value
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                    label = { Text("Search", maxLines = 1) },
                    leadingIcon = { InterfaceIcon(InterfaceGlyph.Search) },
                    singleLine = true,
                )
                FlowRow(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        sourceLabel(data, libraryState.lastRefreshFailed),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    SavedFilter(savedOnly) { savedOnly = !savedOnly }
                    if (!BuildConfig.FIXTURE_ONLY) {
                        TextButton(onClick = refresh) {
                            Text(if (data.isSnapshot) "Check for updates" else "Refresh")
                        }
                    }
                }
                val search = query.trim()
                val shown = data.entries.filter { row ->
                    (!savedOnly || saved.contains(strategyBookmarkId(tab, row.id))) &&
                        (row.name.contains(search, ignoreCase = true) || row.instrument.contains(search, ignoreCase = true))
                }
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    state = listState,
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (shown.isEmpty()) {
                        item {
                            val message = when {
                                data.entries.isEmpty() -> "This library has no entries"
                                savedOnly && search.isEmpty() -> "No bookmarked strategies yet"
                                else -> "No strategies match your search"
                            }
                            Text(message, Modifier.padding(vertical = 16.dp))
                        }
                    }
                    items(shown, key = { it.id }) { row ->
                        val changed = !data.isSnapshot && saved.signalChanged(
                            strategyBookmarkId(tab, row.id), row.savedMark(data),
                        )
                        StrategyCard(row, changed, onOpen = { openEntry(row) })
                    }
                }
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
private fun StrategyCard(entry: StrategyEntry, signalChanged: Boolean, onOpen: () -> Unit) {
    ResearchEntryCard(
        title = entry.name,
        badge = entry.highlightRank?.let { "Highlighted · #$it" },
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
private fun StrategyDetail(
    tab: LibraryTab,
    library: StrategyLibrary,
    entry: StrategyEntry,
    repository: StrategyLibraryRepository,
    saved: SavedItems,
    chartBegan: Long?,
    lastRefreshFailed: Boolean,
    onBack: () -> Unit,
) {
    val bookmarkId = strategyBookmarkId(tab, entry.id)
    val mark = entry.savedMark(library)
    LaunchedEffect(bookmarkId, mark, library.isSnapshot) {
        if (!library.isSnapshot) saved.markSeen(bookmarkId, mark)
    }
    var about by rememberSaveable(entry.id) { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            TextButton(onClick = onBack) { Text("‹  Strategy Library") }
        }
        IconButton(
            onClick = { about = true },
            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics {
                contentDescription = "About strategy and instrument"
            },
        ) { InterfaceIcon(InterfaceGlyph.Info) }
        BookmarkButton(saved.contains(bookmarkId)) { saved.toggle(bookmarkId, mark) }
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
                    entry.highlightRank?.let { "${tab.label} · Highlighted #$it" } ?: tab.label,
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
    Text(
        chartDate?.let { "Historical simulation · Chart through $it" } ?: "Historical simulation",
        Modifier.padding(bottom = 8.dp),
        style = MaterialTheme.typography.bodySmall,
    )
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

private fun sourceLabel(library: StrategyLibrary, lastRefreshFailed: Boolean = false): String {
    val date = "Data through ${library.dataAsOf}"
    return when {
        library.isSnapshot -> "Bundled snapshot · $date"
        lastRefreshFailed -> "Cached data · $date"
        else -> date
    }
}

private fun number(value: Double): String =
    NumberFormat.getNumberInstance().apply { maximumFractionDigits = 2 }.format(value)

internal fun percent(value: Double): String =
    NumberFormat.getPercentInstance().apply { maximumFractionDigits = 2 }.format(value)


private fun strategyBookmarkId(tab: LibraryTab, id: String): String = "library/${tab.timeframe}/$id"

private fun StrategyEntry.savedMark(library: StrategyLibrary): SavedMark =
    SavedMark(library.dataAsOf, signalLabel)
