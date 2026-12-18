package com.alphasync.android

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
    selectedEntry: MutableState<String?> = rememberSaveable { mutableStateOf(null) },
) {
    var selectedId by selectedEntry
    var attempt by remember { mutableIntStateOf(0) }
    val listState = rememberLazyListState()
    val libraryState by rememberCatalogState(repository.catalog, attempt)
    val library = (libraryState as? LoadState.Ready)?.value
    var openCatalog by remember { mutableStateOf<ResearchLibrary?>(null) }
    val detail = openCatalog ?: library
    val plot = detail?.entries?.firstOrNull { it.id == selectedId }
    LaunchedEffect(selectedId) { if (selectedId == null) openCatalog = null }
    val close = { selectedId = null }
    BackHandler(selectedId != null, onBack = close)
    if (selectedId == INFLATION_RELEASES_PATH) {
        InflationReleaseScreen(repository.inflationReleases, onBack = close)
        return
    }
    val region = ReleaseRegion.entries.find { it.path == selectedId }
    if (region != null) {
        key(region) {
            RegionalReleaseScreen(region, repository.regionalReleases.getValue(region), close)
        }
        return
    }
    if (detail != null && plot != null) {
        key(plot.id) {
            ResearchPlotDetail(repository, plot, detail.isSnapshot, saved,
                lastRefreshFailed = (libraryState as? LoadState.Ready)?.lastRefreshFailed == true, onBack = close)
        }
        return
    }

    Column(Modifier.fillMaxSize()) {
        ResearchHeading("Research Library", showBrand = false, action = {
            RefreshButton("Research", libraryState) { attempt++ }
        })
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = INFLATION_RELEASES_PATH) {
                ResearchEntryCard(INFLATION_TRACKER_TITLE, badge = null, subtitle = "Inflation, jobs, growth & spending") {
                    selectedId = INFLATION_RELEASES_PATH
                }
            }
            for (region in ReleaseRegion.entries) {
                item(key = region.path) {
                    ResearchEntryCard(region.title, badge = null, subtitle = "Headline inflation · Year over year") {
                        selectedId = region.path
                    }
                }
            }
            when (val result = libraryState) {
                LoadState.Loading -> item { LoadingIndicator("Loading Research Library") }
                LoadState.Failed -> item { RetryMessage("Research Library could not be loaded") { attempt++ } }
                is LoadState.Ready -> {
                    val data = result.value
                    researchSource(data, result.lastRefreshFailed)?.let { notice ->
                        item { Text(notice, style = MaterialTheme.typography.bodySmall) }
                    }
                    if (data.entries.isEmpty()) item { Text("No research plots available") }
                    items(data.entries, key = { it.id }) { entry ->
                        ResearchCard(repository, entry, data, saved) {
                            openCatalog = data
                            selectedId = entry.id
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ResearchCard(
    repository: ResearchRepository,
    entry: ResearchPlot,
    data: ResearchLibrary,
    saved: SavedItems,
    onOpen: () -> Unit,
) {
    ResearchEntryCard(
        title = entry.title,
        badge = null,
        subtitle = entry.dataAsOf?.let { date ->
            "Coverage · ${LocalDate.parse(date).format(coverageDateFormat)}"
        }.orEmpty(),
        summary = researchChange(repository, saved, entry, data.isSnapshot).orEmpty(),
        thumbnail = { ResearchThumbnail(repository, entry, data.isSnapshot) },
        onOpen = onOpen,
    )
}

internal fun researchSource(library: ResearchLibrary, lastRefreshFailed: Boolean): String? =
    when {
        library.isSnapshot -> "Bundled snapshot"
        lastRefreshFailed -> "Cached data"
        else -> null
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

internal fun researchBookmarkId(id: String): String = "research/$id"

private fun ResearchPlot.savedMark(brief: ResearchBrief?): SavedMark =
    if (this.brief == null) SavedMark(dataAsOf, "coverage")
    else SavedMark(brief?.lastObservation, "observation")

private val coverageDateFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)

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

@Composable
internal fun ResearchPlotDetail(
    repository: ResearchRepository,
    plot: ResearchPlot,
    isSnapshot: Boolean,
    saved: SavedItems,
    lastRefreshFailed: Boolean = false,
    backLabel: String = "‹ Research Library",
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
    var fullChart by rememberSaveable { mutableStateOf(false) }
    var about by rememberSaveable(plot.id) { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val openWeb: () -> Unit = {
        webFailed = try {
            uriHandler.openUri(plot.webUrl)
            false
        } catch (_: IllegalArgumentException) {
            true
        }
    }
    val brief = (state as? ResearchDetail.Brief)?.value
    val date = brief?.dataAsOf ?: plot.dataAsOf
    val bookmarkId = researchBookmarkId(plot.id)
    val mark = plot.savedMark(brief)
    LaunchedEffect(bookmarkId, mark, isSnapshot) {
        if (!isSnapshot && mark.date != null) saved.markSeen(bookmarkId, mark)
    }
    Column(Modifier.fillMaxSize()) {
        DetailActions(backLabel, "About research plot", saved.contains(bookmarkId), onBack, { about = true }) {
            saved.toggle(bookmarkId, mark)
        }
        if (about) AboutSheet({ about = false }) {
            item {
                AboutSection("Research plot", plot.title) {
                    Text(plot.summary ?: plot.description ?: "No published plot summary.")
                    date?.let { Text("Shared data through $it") }
                    brief?.lastObservation?.let { Text("Latest observation · $it") }
                }
            }
            if (plot.source != null || plot.sourceDetail.isNotEmpty()) {
                item {
                    AboutSection("Sources", plot.source.orEmpty()) {
                        if (plot.sourceDetail.isNotEmpty()) Text(plot.sourceDetail.joinToString(", "))
                    }
                }
            }
            plot.methodology?.let { methodology ->
                item { AboutSection("Methodology", "") { Text(methodology) } }
            }
        }
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text(plot.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
                date?.let { Text("Shared data through $it", style = MaterialTheme.typography.bodySmall) }
                val notice = if (isSnapshot) "Bundled snapshot" else "Cached data".takeIf { lastRefreshFailed }
                notice?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    ResearchDetailIcon("Open on web", InterfaceGlyph.ExternalLink, openWeb)
                    if (plot.svg != null) {
                        ResearchDetailIcon("View full chart", InterfaceGlyph.Chart) { fullChart = true }
                    }
                }
                if (webFailed) Text("Could not open a browser", style = MaterialTheme.typography.bodySmall)
            }
            if (plot.panelCharts.isNotEmpty()) {
                item {
                    Text("Panel charts", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                }
                items(plot.panelCharts, key = { panel -> "panel-chart:${panel.id}" }) { panel ->
                    ResearchPanelCard(repository, plot, panel, isSnapshot) {
                        if (plot.svg != null) fullChart = true else openWeb()
                    }
                }
            }
            when (val detail = state) {
                null -> item { LoadingIndicator("Loading research") }
                ResearchDetail.Website -> item { Text("Published chart unavailable in the app") }
                is ResearchDetail.Svg -> item {
                    Text("Published SVG chart", style = MaterialTheme.typography.bodySmall)
                    PublishedSvgImage(detail.value, plot.title)
                }
                is ResearchDetail.Brief -> {
                    items(detail.value.unavailableComparisons) { label ->
                        val reference = if (label.endsWith(" ref.", ignoreCase = true)) {
                            "${label.dropLast(5)} reference"
                        } else label
                        Text(
                            "$reference unavailable",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    for (panel in detail.value.panels) {
                        if (panel.snapshot != null) {
                            item { ResearchSnapshotTable(panel.snapshot) }
                            continue
                        }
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
    if (fullChart) ResearchFullChart(repository, plot, isSnapshot, (state as? ResearchDetail.Svg)?.value) {
        fullChart = false
    }
}

@Composable
internal fun ResearchBriefRow(row: BriefRow) {
    val format = remember {
        NumberFormat.getNumberInstance().apply {
            minimumFractionDigits = 2
            maximumFractionDigits = 2
        }
    }

    val display = remember(row, format) { formatResearchBriefRow(row, format) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val spokenTitle = display.spokenTitle
        Text(
            display.title,
            if (spokenTitle == null) Modifier else Modifier.clearAndSetSemantics { contentDescription = spokenTitle },
            style = MaterialTheme.typography.titleMedium,
        )
        Text(row.source, style = MaterialTheme.typography.bodySmall)
        if (row.previous == null) {
            Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium) {
                Text(
                    display.latest?.replace("\n", " · ") ?: "Unavailable",
                    Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        } else {
            ResearchMetricTable(
                listOf(
                    "Latest" to display.latest,
                    (row.comparisonLabel ?: "Previous") to display.previous,
                    "Change" to display.change,
                ),
                valueWeight = 1.4f,
                valueDescriptions = display.spokenChange?.let { mapOf(2 to it) }.orEmpty(),
            )
        }
    }
}

@Composable
private fun ResearchDetailIcon(label: String, glyph: InterfaceGlyph, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .semantics { contentDescription = label },
    ) { InterfaceIcon(glyph) }
}

@Composable
private fun ResearchFullChart(
    repository: ResearchRepository,
    plot: ResearchPlot,
    isSnapshot: Boolean,
    inlineSvg: Bitmap?,
    onClose: () -> Unit,
) {
    val state by produceState<LoadState<Bitmap>>(LoadState.Loading, repository, plot, isSnapshot, inlineSvg) {
        value = withContext(Dispatchers.IO) {
            (inlineSvg ?: repository.loadSvg(plot, isSnapshot, ::decodeSvg))?.let { LoadState.Ready(it) }
                ?: LoadState.Failed
        }
    }
    when (val chart = state) {
        is LoadState.Ready -> PublishedSvgDialog(chart.value, plot.title, plot.title, onClose)
        else -> AlertDialog(
            onDismissRequest = onClose,
            text = {
                if (chart is LoadState.Failed) Text("Published chart unavailable in the app")
                else LoadingIndicator("Loading published chart")
            },
            confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
        )
    }
}

private fun decodeSvg(bytes: ByteArray): Bitmap? = try {
    renderPublishedSvg(bytes)
} catch (_: SVGParseException) {
    null
}
