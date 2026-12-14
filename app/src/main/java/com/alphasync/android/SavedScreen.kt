package com.alphasync.android

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

private const val SAVED_BACK = "‹  Saved"

private class SavedRow(
    val id: String,
    val card: @Composable (() -> Unit) -> Unit,
    val detail: @Composable (Long?, () -> Unit) -> Unit,
)

private data class SavedGroup(
    val label: String,
    val rows: List<SavedRow>,
    val loading: Boolean,
    val failed: Boolean,
    val missing: Int,
    val notice: String?,
)

@Composable
internal fun SavedScreen(
    library: StrategyLibraryRepository,
    arena: ArenaRepository,
    research: ResearchRepository,
    saved: SavedItems,
    selectedEntry: MutableState<String?> = rememberSaveable { mutableStateOf(null) },
) {
    var selectedId by selectedEntry
    var openRow by remember { mutableStateOf<SavedRow?>(null) }
    var chartBegan by remember { mutableStateOf<Long?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    val listState = rememberLazyListState()
    val keys = saved.keys

    val daily = savedGroup(keys, "library/1d/", "Daily", library.catalog(LibraryTab.DAILY), refresh,
        rows = StrategyLibrary::entries, id = StrategyEntry::id, notice = ::sourceLabel,
    ) { id, read, entry -> strategyRow(id, read, entry, LibraryTab.DAILY, library, saved) }
    val fourHour = savedGroup(keys, "library/4h/", "4H", library.catalog(LibraryTab.FOUR_HOUR), refresh,
        rows = StrategyLibrary::entries, id = StrategyEntry::id, notice = ::sourceLabel,
    ) { id, read, entry -> strategyRow(id, read, entry, LibraryTab.FOUR_HOUR, library, saved) }
    val arenaGroup = savedGroup(keys, "arena/", "AI Arena", arena.catalog, refresh,
        rows = ArenaSnapshot::aiCompetitors, id = ArenaCompetitor::id,
        notice = { data, cached -> arenaSource(data, data.dataAsOf, cached) },
    ) { id, read, entry ->
        SavedRow(id, { open -> ArenaCard(read.value, entry, saved, open) }, { began, back ->
            ArenaDetail(read.value, entry, arena, saved, began, read.lastRefreshFailed, SAVED_BACK, back)
        })
    }
    val researchGroup = savedGroup(keys, "research/", "Research", research.catalog, refresh,
        rows = ResearchLibrary::entries, id = ResearchPlot::id, notice = ::researchSource,
    ) { id, read, entry ->
        SavedRow(id, { open -> ResearchCard(research, entry, read.value, saved, open) }, { _, back ->
            ResearchPlotDetail(research, entry, read.value.isSnapshot, saved, read.lastRefreshFailed, SAVED_BACK, back)
        })
    }

    val groups = listOfNotNull(daily, fourHour, arenaGroup, researchGroup)
    val entry = selectedId?.let { id ->
        openRow?.takeIf { it.id == id } ?: groups.firstNotNullOfOrNull { group -> group.rows.find { it.id == id } }
    }
    LaunchedEffect(selectedId) {
        if (selectedId == null) {
            openRow = null
            chartBegan = null
        }
    }
    val close = { selectedId = null }
    BackHandler(selectedId != null, onBack = close)
    if (entry != null) {
        Column(Modifier.fillMaxSize()) { entry.detail(chartBegan, close) }
        return
    }
    val open: (SavedRow) -> Unit = {
        chartBegan = System.nanoTime()
        selectedId = it.id
        openRow = it
    }
    Column(Modifier.fillMaxSize()) {
        ResearchHeading("Saved", showBrand = false)
        if (groups.isEmpty()) {
            Text("No bookmarks yet", Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.bodyMedium)
        } else {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (daily != null || fourHour != null) {
                    item { SavedHeading("Strategy") }
                    daily?.let { group(it, open) { refresh++ } }
                    fourHour?.let { group(it, open) { refresh++ } }
                }
                arenaGroup?.let { group(it, open) { refresh++ } }
                researchGroup?.let { group(it, open) { refresh++ } }
            }
        }
    }
}

@Composable
private fun <T : Any, R> savedGroup(
    keys: Set<String>,
    prefix: String,
    label: String,
    catalog: PublishedCatalog<T>,
    refresh: Int,
    rows: (T) -> List<R>,
    id: (R) -> String,
    notice: (T, Boolean) -> String?,
    card: (String, LoadState.Ready<T>, R) -> SavedRow,
): SavedGroup? {
    val matching = keys.filter { it.startsWith(prefix) }.toSet()
    if (matching.isEmpty()) return null
    val state by rememberCatalogState(catalog, refresh)
    return when (val read = state) {
        LoadState.Loading -> SavedGroup(label, emptyList(), loading = true, failed = false, missing = 0, notice = null)
        LoadState.Failed -> SavedGroup(label, emptyList(), loading = false, failed = true, missing = matching.size, notice = null)
        is LoadState.Ready -> {
            val items = rows(read.value).mapNotNull { row ->
                val key = prefix + id(row)
                if (key in matching) card(key, read, row) else null
            }
            SavedGroup(label, items, loading = false, failed = false,
                missing = if (read.refreshing) 0 else matching.size - items.size,
                notice = notice(read.value, read.lastRefreshFailed))
        }
    }
}

private fun strategyRow(
    id: String,
    read: LoadState.Ready<StrategyLibrary>,
    entry: StrategyEntry,
    tab: LibraryTab,
    repository: StrategyLibraryRepository,
    saved: SavedItems,
): SavedRow = SavedRow(id, { open ->
    val changed = !read.value.isSnapshot && saved.signalChanged(id, entry.savedMark(read.value))
    StrategyCard(entry, changed, open)
}, { began, back ->
    StrategyDetail(tab, read.value, entry, repository, saved, began, read.lastRefreshFailed, SAVED_BACK, back)
})

private fun LazyListScope.group(group: SavedGroup, open: (SavedRow) -> Unit, retry: () -> Unit) {
    item { SavedHeading(group.label) }
    group.notice?.let { notice ->
        item { Text(notice, style = MaterialTheme.typography.bodySmall) }
    }
    when {
        group.loading -> item { LoadingIndicator("Loading saved ${group.label} items") }
        group.failed -> item { RetryMessage("Saved ${group.label} items could not be loaded", retry) }
    }
    if (!group.failed && group.missing > 0) {
        item { RetryMessage("Some saved ${group.label} items are unavailable", retry) }
    }
    items(group.rows, key = { it.id }) { row -> row.card { open(row) } }
}

@Composable
private fun SavedHeading(label: String) {
    Text(label, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
}
