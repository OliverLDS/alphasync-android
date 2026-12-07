package com.alphasync.android

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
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
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.caverock.androidsvg.SVGParseException
import java.io.IOException
import java.text.NumberFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException

private sealed interface LoadState<out T> {
    data object Loading : LoadState<Nothing>
    data object Failed : LoadState<Nothing>
    data class Ready<T>(val value: T) : LoadState<T>
}

private sealed interface ChartContent {
    data class Points(val initial: InitialEquitySeries) : ChartContent
    data class Svg(val bitmap: Bitmap) : ChartContent
}

private enum class StrategySection(val label: String, val title: String) {
    LIBRARY("Library", "Strategy Library"),
    MONITOR("Monitor", "Strategy Monitor"),
}

@Composable
fun StrategyLibraryApp(repository: StrategyLibraryRepository) {
    var tabName by rememberSaveable { mutableStateOf(LibraryTab.DAILY.name) }
    val tab = LibraryTab.valueOf(tabName)
    var sectionName by rememberSaveable { mutableStateOf(StrategySection.LIBRARY.name) }
    val section = StrategySection.valueOf(sectionName)
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    val savedLists = rememberSaveableStateHolder()
    var attempt by remember { mutableIntStateOf(0) }
    val libraryState = key(tab, attempt) {
        val state by produceState<LoadState<StrategyLibrary>>(LoadState.Loading, repository, tab) {
            value = withContext(Dispatchers.IO) {
                try {
                    LoadState.Ready(repository.load(tab))
                } catch (_: IOException) {
                    LoadState.Failed
                } catch (_: JSONException) {
                    LoadState.Failed
                }
            }
        }
        state
    }

    val library = (libraryState as? LoadState.Ready)?.value
    val entry = library?.entries?.find { it.id == selectedId }
    BackHandler(enabled = selectedId != null) { selectedId = null }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            if (entry == null) {
                Surface {
                    TabRow(selectedTabIndex = section.ordinal, modifier = Modifier.navigationBarsPadding()) {
                        for (destination in StrategySection.entries) {
                            Tab(
                                selected = destination == section,
                                onClick = {
                                    selectedId = null
                                    sectionName = destination.name
                                },
                                text = { Text(destination.label) },
                            )
                        }
                    }
                }
            }
        },
    ) { insets ->
        val modifier = Modifier.padding(insets)
        if (library != null && entry != null) {
            Column(modifier.fillMaxSize()) {
                StrategyDetail(tab, library, entry, repository, section.title, onBack = { selectedId = null })
            }
        } else {
            savedLists.SaveableStateProvider("${section.name}:$tabName") {
                StrategyList(
                    modifier,
                    section,
                    tab,
                    libraryState,
                    changeTab = {
                        selectedId = null
                        tabName = it.name
                    },
                    refresh = { attempt++ },
                    openEntry = { selectedId = it.id },
                )
            }
        }
    }
}

@Composable
private fun StrategyList(
    modifier: Modifier,
    section: StrategySection,
    tab: LibraryTab,
    libraryState: LoadState<StrategyLibrary>,
    changeTab: (LibraryTab) -> Unit,
    refresh: () -> Unit,
    openEntry: (StrategyEntry) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()
    Column(modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
            Text(
                "AlphaSync",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                section.title,
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.SemiBold,
            )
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
            LoadState.Failed -> RetryMessage("${section.title} could not be loaded", refresh)
            is LoadState.Ready -> {
                val data = libraryState.value
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                    label = { Text("Search strategies or instruments") },
                    singleLine = true,
                )
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        sourceLabel(data),
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (!BuildConfig.FIXTURE_ONLY && (data.isSnapshot || section == StrategySection.MONITOR)) {
                        TextButton(onClick = refresh) {
                            Text(if (data.isSnapshot) "Check for updates" else "Refresh")
                        }
                    }
                }
                val search = query.trim()
                val shown = remember(data, search) {
                    data.entries.filter { row ->
                        row.name.contains(search, ignoreCase = true) ||
                            row.instrument.contains(search, ignoreCase = true)
                    }
                }
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    state = listState,
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (shown.isEmpty()) {
                        item {
                            val message = if (data.entries.isEmpty()) "This library has no entries"
                                else "No strategies match your search"
                            Text(message, Modifier.padding(vertical = 16.dp))
                        }
                    }
                    items(shown, key = { it.id }) { row ->
                        if (section == StrategySection.MONITOR) {
                            SignalCard(row, onOpen = { openEntry(row) })
                        } else {
                            StrategyCard(row, onOpen = { openEntry(row) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SignalCard(entry: StrategyEntry, onOpen: () -> Unit) {
    Card(
        onClick = onOpen,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(entry.instrument, style = MaterialTheme.typography.titleMedium)
            Text(entry.name, style = MaterialTheme.typography.bodyMedium)
            PublishedSignal(entry)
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
private fun StrategyCard(entry: StrategyEntry, onOpen: () -> Unit) {
    val colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    if (entry.chartPath == null) {
        Card(Modifier.fillMaxWidth(), colors = colors) { StrategyCardContent(entry) }
    } else {
        Card(onClick = onOpen, modifier = Modifier.fillMaxWidth(), colors = colors) {
            StrategyCardContent(entry)
        }
    }
}

@Composable
private fun StrategyCardContent(entry: StrategyEntry) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        entry.highlightRank?.let { rank ->
            Text(
                "Highlighted · #$rank",
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelMedium,
            )
        }
        Text(entry.name, style = MaterialTheme.typography.titleMedium)
        Text(
            listOfNotNull(entry.instrument, entry.family?.replace('_', ' ')).joinToString(" · "),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
        val status = listOfNotNull(
            entry.signalLabel,
            entry.selection?.sharpe?.let { "Sharpe ${number(it)}" },
            if (entry.chartPath == null) null else "View evidence →",
        )
        if (status.isNotEmpty()) {
            Text(status.joinToString(" · "), style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun StrategyDetail(
    tab: LibraryTab,
    library: StrategyLibrary,
    entry: StrategyEntry,
    repository: StrategyLibraryRepository,
    returnTitle: String,
    onBack: () -> Unit,
) {
    TextButton(onClick = onBack, modifier = Modifier.padding(horizontal = 12.dp)) {
        Text("‹  $returnTitle")
    }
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
                Text(sourceLabel(library), style = MaterialTheme.typography.bodySmall)
            }
        }
        val chartPath = entry.chartPath
        if (chartPath != null) {
            item {
                SectionTitle("Equity curve")
                Text(
                    "Historical simulation",
                    Modifier.padding(bottom = 8.dp),
                    style = MaterialTheme.typography.bodySmall,
                )
                Chart(chartPath, entry, tab, library.isSnapshot, repository)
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
                MetricTable(metrics, library.currency)
            }
        }
    }
}

@Composable
private fun SectionTitle(title: String) {
    Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
}

@Composable
private fun MetricTable(metrics: SelectionMetrics, currency: String?) {
    if (metrics.seasons.isNotEmpty()) {
        Text(
            "Completed seasons · ${metrics.seasons.joinToString(", ")}",
            Modifier.padding(top = 4.dp, bottom = 8.dp),
            style = MaterialTheme.typography.bodySmall,
        )
    }
    val equityLabel = currency?.let { "Final equity ($it)" } ?: "Final equity"
    val values = listOf(
        "Zero-rate Sharpe" to metrics.sharpe?.let(::number),
        "Maximum drawdown" to metrics.maxDrawdown?.let(::percent),
        "Total return" to metrics.totalReturn?.let(::percent),
        "Annualized return" to metrics.annualizedReturn?.let(::percent),
        "Annualized volatility" to metrics.annualizedVolatility?.let(::percent),
        equityLabel to metrics.finalEquity?.let(::number),
        "Observations" to metrics.observations?.let { NumberFormat.getIntegerInstance().format(it) },
    )
    Surface(shape = MaterialTheme.shapes.medium) {
        Column(Modifier.padding(horizontal = 14.dp)) {
            values.forEachIndexed { index, (label, value) ->
                if (index > 0) HorizontalDivider()
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 11.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Text(value ?: "Unavailable", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun Chart(
    path: String,
    entry: StrategyEntry,
    tab: LibraryTab,
    isSnapshot: Boolean,
    repository: StrategyLibraryRepository,
) {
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
                val bytes = withContext(Dispatchers.IO) { repository.loadChart(path, isSnapshot) }
                val bitmap = withContext(Dispatchers.Default) { renderEquityChart(bytes) }
                LoadState.Ready(ChartContent.Svg(bitmap))
            } catch (_: IOException) {
                LoadState.Failed
            } catch (_: SVGParseException) {
                LoadState.Failed
            }
        }
        state
    }
    when (chartState) {
        LoadState.Loading -> LoadingIndicator("Loading equity curve")
        LoadState.Failed -> RetryMessage("Equity curve could not be loaded") { attempt++ }
        is LoadState.Ready -> when (val content = chartState.value) {
            is ChartContent.Points -> {
                val loadFull: (suspend () -> EquitySeries?)? = if (content.initial.isOverview) {
                    { repository.loadEquitySeries(entry, tab, isSnapshot) }
                } else null
                EquityPlot(content.initial.series, entry.name, loadFull)
            }
            is ChartContent.Svg -> {
                val bitmap = content.bitmap
                Image(
                    bitmap = remember(bitmap) { bitmap.asImageBitmap() },
                    contentDescription = "${entry.name} equity curve",
                    modifier = Modifier.fillMaxWidth()
                        .aspectRatio(bitmap.width.toFloat() / bitmap.height)
                        .clip(MaterialTheme.shapes.medium),
                )
            }
        }
    }
}

@Composable
private fun LoadingIndicator(label: String) {
    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(Modifier.semantics { contentDescription = label })
    }
}

@Composable
private fun RetryMessage(message: String, onRetry: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(message, Modifier.weight(1f))
        TextButton(onClick = onRetry) { Text("Retry") }
    }
}

private fun sourceLabel(library: StrategyLibrary): String {
    val source = if (library.isSnapshot) "Bundled snapshot" else "Published library"
    return "$source · Data through ${library.dataAsOf}"
}

private fun number(value: Double): String =
    NumberFormat.getNumberInstance().apply { maximumFractionDigits = 2 }.format(value)

private fun percent(value: Double): String =
    NumberFormat.getPercentInstance().apply { maximumFractionDigits = 2 }.format(value)
