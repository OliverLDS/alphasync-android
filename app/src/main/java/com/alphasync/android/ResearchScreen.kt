package com.alphasync.android

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.caverock.androidsvg.SVGParseException
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun ResearchScreen(
    repository: ResearchRepository,
    saved: SavedItems = remember { SavedItems() },
) {
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    var savedOnly by rememberSaveable { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val libraryState by rememberCatalogState(repository.catalog, attempt)
    val library = (libraryState as? LoadState.Ready)?.value
    var openCatalog by remember { mutableStateOf<ResearchLibrary?>(null) }
    val detail = openCatalog ?: library
    val plot = detail?.entries?.firstOrNull { it.id == selectedId }
    val close = {
        selectedId = null
        openCatalog = null
    }
    BackHandler(selectedId != null, onBack = close)
    if (detail != null && plot != null) {
        key(plot.id) { ResearchPlotDetail(repository, plot, detail.isSnapshot, saved, onBack = close) }
        return
    }

    Column(Modifier.fillMaxSize()) {
        ResearchHeading("Research Library", showBrand = false) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SavedFilter(savedOnly) { savedOnly = !savedOnly }
                if (library?.isSnapshot == false) {
                    TextButton(onClick = { attempt++ }) { Text("Refresh") }
                }
            }
        }
        when (val result = libraryState) {
            LoadState.Loading -> LoadingIndicator("Loading Research Library")
            LoadState.Failed -> RetryMessage("Research Library could not be loaded") { attempt++ }
            is LoadState.Ready -> {
                val data = result.value
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (data.isSnapshot) item {
                        SnapshotNotice(onRefresh = { attempt++ })
                    }
                    val shown = data.entries.filter { !savedOnly || saved.contains(researchBookmarkId(it.id)) }
                    if (shown.isEmpty()) item {
                        Text(if (savedOnly) "No bookmarked plots yet" else "No research plots available")
                    }
                    items(shown, key = { it.id }) { entry ->
                        val change = researchChange(repository, saved, entry, data.isSnapshot)
                        ResearchEntryCard(
                            title = entry.title,
                            badge = null,
                            subtitle = entry.dataAsOf?.let { date ->
                                "Coverage · ${LocalDate.parse(date).format(coverageDateFormat)}"
                            }.orEmpty(),
                            summary = change.orEmpty(),
                            thumbnail = { ResearchThumbnail(repository, entry, data.isSnapshot) },
                            onOpen = {
                                openCatalog = data
                                selectedId = entry.id
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun researchChange(
    repository: ResearchRepository,
    saved: SavedItems,
    plot: ResearchPlot,
    isSnapshot: Boolean,
): String? {
    val bookmarkId = researchBookmarkId(plot.id)
    if (isSnapshot || !saved.contains(bookmarkId)) return null
    if (plot.brief == null) {
        return "Coverage advanced".takeIf { saved.dateAdvanced(bookmarkId, plot.savedMark(null)) }
    }
    val latest by produceState<ResearchBrief?>(null, repository, plot) {
        value = withContext(Dispatchers.IO) { repository.loadBrief(plot, isSnapshot = false) }
    }
    return "New observation".takeIf { saved.dateAdvanced(bookmarkId, plot.savedMark(latest)) }
}

private fun researchBookmarkId(id: String): String = "research/$id"

private fun ResearchPlot.savedMark(brief: ResearchBrief?): SavedMark =
    if (this.brief == null) SavedMark(dataAsOf, "coverage")
    else SavedMark(brief?.lastObservation, "observation")

private val coverageDateFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SnapshotNotice(onRefresh: () -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Bundled snapshot", style = MaterialTheme.typography.bodySmall)
        if (!BuildConfig.FIXTURE_ONLY) {
            TextButton(onClick = onRefresh) { Text("Check for updates") }
        }
    }
}

@Composable
private fun ResearchThumbnail(repository: ResearchRepository, plot: ResearchPlot, isSnapshot: Boolean) {
    if (plot.thumbnail == null) return
    val image by produceState<Bitmap?>(null, repository, plot.thumbnail, isSnapshot) {
        value = withContext(Dispatchers.IO) {
            repository.loadThumbnail(plot, isSnapshot) { BitmapFactory.decodeByteArray(it, 0, it.size) }
        }
    }
    Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
        image?.let { bitmap ->
            Image(remember(bitmap) { bitmap.asImageBitmap() }, contentDescription = null)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ResearchPlotDetail(
    repository: ResearchRepository,
    plot: ResearchPlot,
    isSnapshot: Boolean,
    saved: SavedItems,
    onBack: () -> Unit,
) {
    val state = key(plot, isSnapshot) {
        val loaded by produceState<ResearchDetail<Bitmap>?>(null, repository) {
            value = withContext(Dispatchers.IO) { repository.loadDetail(plot, isSnapshot, ::decodeSvg) }
        }
        loaded
    }
    val uriHandler = LocalUriHandler.current
    var webFailed by remember { mutableStateOf(false) }
    var showSvg by rememberSaveable { mutableStateOf(false) }
    var showSummary by rememberSaveable { mutableStateOf(false) }
    val brief = (state as? ResearchDetail.Brief)?.value
    val date = brief?.dataAsOf ?: plot.dataAsOf
    val bookmarkId = researchBookmarkId(plot.id)
    val mark = plot.savedMark(brief)
    LaunchedEffect(bookmarkId, mark, isSnapshot) {
        if (!isSnapshot && mark.date != null) saved.markSeen(bookmarkId, mark)
    }
    Column(Modifier.fillMaxSize()) {
        TextButton(onClick = onBack, modifier = Modifier.padding(start = 8.dp)) {
            Text("‹ Research Library")
        }
        LazyColumn(
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(plot.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
                date?.let { Text("Shared data through $it", style = MaterialTheme.typography.bodySmall) }
                if (isSnapshot) Text("Bundled snapshot", style = MaterialTheme.typography.bodySmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (plot.summary != null) {
                        TextButton(
                            onClick = { showSummary = !showSummary },
                            modifier = Modifier.semantics {
                                stateDescription = if (showSummary) "Expanded" else "Collapsed"
                            },
                        ) { Text("About this chart") }
                    }
                    BookmarkButton(saved.contains(bookmarkId)) { saved.toggle(bookmarkId, mark) }
                    TextButton(onClick = {
                        webFailed = try {
                            uriHandler.openUri(plot.webUrl)
                            false
                        } catch (_: IllegalArgumentException) {
                            true
                        }
                    }) { Text("Open on web") }
                }
                if (webFailed) Text("Could not open a browser", style = MaterialTheme.typography.bodySmall)
            }
            if (showSummary) {
                item(key = "about") {
                    plot.summary?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                }
            }
            when (val detail = state) {
                null -> item { LoadingIndicator("Loading research") }
                ResearchDetail.Website -> item { Text("Published chart unavailable in the app") }
                is ResearchDetail.Svg -> item { PublishedSvgViewer(detail.value, plot.title, plot.title) }
                is ResearchDetail.Brief -> {
                    if (plot.svg != null) {
                        item(key = "chart-toggle") {
                            TextButton(onClick = { showSvg = !showSvg }) {
                                Text(if (showSvg) "View brief" else "View chart")
                            }
                        }
                    }
                    if (showSvg) {
                        item { ResearchFullChart(repository, plot, isSnapshot) }
                    } else {
                        for (panel in detail.value.panels) {
                            item {
                                Text(
                                    panel.title,
                                    Modifier.semantics { heading() },
                                    style = MaterialTheme.typography.titleLarge,
                                )
                            }
                            items(panel.rows) { row -> ResearchBriefRow(row) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ResearchBriefRow(row: BriefRow) {
    val format = remember {
        NumberFormat.getNumberInstance().apply { maximumFractionDigits = 8 }
    }
    fun valueText(value: Double, unit: String): String =
        listOf(format.format(value), unit).filter { it.isNotBlank() }.joinToString(" ")

    fun observationText(observation: BriefObservation?): String? {
        if (observation == null) return null
        return "${valueText(observation.value, row.unit)}\n${observation.date}"
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(row.label, style = MaterialTheme.typography.titleMedium)
        Text(row.source, style = MaterialTheme.typography.bodySmall)
        ResearchMetricTable(
            listOf(
                "Latest" to observationText(row.latest),
                "Previous" to observationText(row.previous),
                "Change" to row.change?.let { valueText(it, row.changeUnit) },
            ),
        )
    }
}

@Composable
private fun ResearchFullChart(repository: ResearchRepository, plot: ResearchPlot, isSnapshot: Boolean) {
    val state = key(plot, isSnapshot) {
        val loaded by produceState<LoadState<Bitmap>>(LoadState.Loading, repository) {
            value = withContext(Dispatchers.IO) {
                repository.loadSvg(plot, isSnapshot, ::decodeSvg)?.let { LoadState.Ready(it) } ?: LoadState.Failed
            }
        }
        loaded
    }
    when (val chart = state) {
        LoadState.Loading -> LoadingIndicator("Loading published chart")
        LoadState.Failed -> Text("Published chart unavailable in the app")
        is LoadState.Ready -> PublishedSvgViewer(chart.value, plot.title, plot.title)
    }
}

private fun decodeSvg(bytes: ByteArray): Bitmap? = try {
    renderPublishedSvg(bytes)
} catch (_: SVGParseException) {
    null
}
