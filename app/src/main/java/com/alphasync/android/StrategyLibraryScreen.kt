package com.alphasync.android

import android.util.Base64
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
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

@Composable
fun StrategyLibraryApp(repository: StrategyLibraryRepository) {
    var tabName by rememberSaveable { mutableStateOf(LibraryTab.DAILY.name) }
    val tab = LibraryTab.valueOf(tabName)
    val savedTabs = rememberSaveableStateHolder()

    Scaffold(containerColor = MaterialTheme.colorScheme.background) { insets ->
        savedTabs.SaveableStateProvider(tabName) {
            LibraryTabScreen(
                modifier = Modifier.padding(insets),
                tab = tab,
                repository = repository,
                changeTab = { tabName = it.name },
            )
        }
    }
}

@Composable
private fun LibraryTabScreen(
    modifier: Modifier,
    tab: LibraryTab,
    repository: StrategyLibraryRepository,
    changeTab: (LibraryTab) -> Unit,
) {
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var attempt by remember { mutableIntStateOf(0) }
    val listState = rememberLazyListState()
    val libraryState = key(attempt) {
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

    BackHandler(enabled = selectedId != null) { selectedId = null }
    Column(modifier.fillMaxSize()) {
        val library = (libraryState as? LoadState.Ready)?.value
        val entry = library?.entries?.find { it.id == selectedId && it.chartPath != null }
        if (library != null && entry != null) {
            StrategyDetail(tab, library, entry, repository, onBack = { selectedId = null })
        } else {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                Text(
                    "AlphaSync",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    "Strategy Library",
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
                LoadState.Failed -> RetryMessage("Strategy library could not be loaded") { attempt++ }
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
                        if (data.isSnapshot && !BuildConfig.FIXTURE_ONLY) {
                            TextButton(onClick = { attempt++ }) { Text("Check for updates") }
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
                            StrategyCard(row, onOpen = { selectedId = row.id })
                        }
                    }
                }
            }
        }
    }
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
            entry.signal?.takeUnless { it.equals("na", ignoreCase = true) }
                ?.replaceFirstChar { it.titlecase() },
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
    onBack: () -> Unit,
) {
    TextButton(onClick = onBack, modifier = Modifier.padding(horizontal = 12.dp)) {
        Text("‹  Strategy Library")
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "${tab.label} · Highlighted #${entry.highlightRank}",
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
                Text(sourceLabel(library), style = MaterialTheme.typography.bodySmall)
            }
        }
        item {
            SectionTitle("Equity curve")
            Text(
                "Historical simulation",
                Modifier.padding(bottom = 8.dp),
                style = MaterialTheme.typography.bodySmall,
            )
            entry.chartPath?.let { Chart(it, library.isSnapshot, entry.name, repository) }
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
private fun Chart(path: String, isSnapshot: Boolean, name: String, repository: StrategyLibraryRepository) {
    var attempt by remember(path) { mutableIntStateOf(0) }
    val chartState = key(path, isSnapshot, attempt) {
        val state by produceState<LoadState<String>>(LoadState.Loading, repository) {
            value = withContext(Dispatchers.IO) {
                try {
                    val bytes = repository.loadChart(path, isSnapshot)
                    if (!bytes.decodeToString(endIndex = minOf(1024, bytes.size)).contains("<svg")) {
                        throw IOException("Invalid chart")
                    }
                    LoadState.Ready(Base64.encodeToString(bytes, Base64.NO_WRAP))
                } catch (_: IOException) {
                    LoadState.Failed
                }
            }
        }
        state
    }
    when (chartState) {
        LoadState.Loading -> LoadingIndicator("Loading equity curve")
        LoadState.Failed -> RetryMessage("Equity curve could not be loaded") { attempt++ }
        is LoadState.Ready -> key(chartState.value) {
            AndroidView(
                factory = { context ->
                    WebView(context).apply {
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        settings.blockNetworkLoads = true
                        // Display the original SVG in an image context, with the chart fully visible.
                        val html = """
                            <!DOCTYPE html>
                            <meta name="viewport" content="width=device-width,initial-scale=1">
                            <meta http-equiv="Content-Security-Policy" content="default-src 'none'; img-src data:; style-src 'unsafe-inline'">
                            <style>html,body{margin:0;width:100%;height:100%;background:white}img{width:100%;height:100%;display:block;object-fit:contain}</style>
                            <img alt="Equity curve" src="data:image/svg+xml;base64,${chartState.value}">
                        """.trimIndent()
                        loadDataWithBaseURL(
                            "https://appassets.androidplatform.net/", html, "text/html", "UTF-8", null,
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth().aspectRatio(648f / 378f)
                    .clip(MaterialTheme.shapes.medium)
                    .semantics { contentDescription = "$name equity curve" },
                onRelease = { it.destroy() },
            )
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
