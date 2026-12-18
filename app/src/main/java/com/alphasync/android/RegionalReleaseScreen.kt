package com.alphasync.android

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.math.BigDecimal
import java.text.NumberFormat
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun RegionalReleaseScreen(
    region: ReleaseRegion,
    catalog: PublishedCatalog<RegionalReleases>,
    onBack: () -> Unit,
) {
    var attempt by remember { mutableIntStateOf(0) }
    val state by rememberCatalogState(catalog, attempt)
    val listState = rememberLazyListState()
    val dayFormat = remember { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM) }
    val monthFormat = remember { DateTimeFormatter.ofPattern("LLLL yyyy") }
    Column(Modifier.fillMaxSize()) {
        TextButton(onClick = onBack, modifier = Modifier.padding(horizontal = 8.dp)) {
            Text("‹ Research Library")
        }
        ResearchHeading(region.title, showBrand = false, action = {
            RefreshButton(region.title, state) { attempt++ }
        })
        when (val result = state) {
            LoadState.Loading -> LoadingIndicator("Loading regional releases")
            LoadState.Failed -> RetryMessage("Regional releases could not be loaded") { attempt++ }
            is LoadState.Ready -> LazyColumn(
                state = listState,
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val data = result.value
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Data through ${data.asOf.atOffset(ZoneOffset.UTC).format(DateTimeFormatter.ofPattern("MMM d, yyyy · HH:mm:ss"))} UTC",
                            style = MaterialTheme.typography.bodySmall)
                        if (data.isSnapshot) Text("Bundled snapshot", style = MaterialTheme.typography.bodySmall)
                        else if (result.lastRefreshFailed) Text("Cached data", style = MaterialTheme.typography.bodySmall)
                        Text("Headline inflation · Year over year", style = MaterialTheme.typography.bodySmall)
                        if (data.unavailableEconomies.isNotEmpty()) {
                            Text("Unavailable · ${data.unavailableEconomies.joinToString()}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                if (data.groups.isEmpty()) item { Text("No releases available") }
                for ((period, groups) in data.groups.groupBy { it.period }) {
                    item(key = period.toString()) {
                        Text(period.label(dayFormat, monthFormat),
                            Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                    }
                    for (group in groups) {
                        item(key = "$period:${group.economy}:${group.seriesId}") {
                            RegionalReleaseCard(group, dayFormat)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RegionalReleaseCard(group: RegionalReleaseGroup, dateFormat: DateTimeFormatter) {
    val format = remember {
        NumberFormat.getNumberInstance().apply {
            minimumFractionDigits = 1
            maximumFractionDigits = 16
        }
    }
    val uriHandler = LocalUriHandler.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(group.name, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        Text(group.convention, style = MaterialTheme.typography.bodySmall)
        Text(
            group.seasonalAdjustment.replace('_', ' ').replaceFirstChar(Char::titlecase),
            style = MaterialTheme.typography.bodySmall,
        )
        for (event in group.events) {
            val value = event.value?.let { formatResearchBriefValue(format, BigDecimal.valueOf(it), "%") }
            ResearchMetricTable(listOf(event.stageLabel to value), valueWeight = 1f)
            if (event.verifiedFirstRelease) Text("Verified first release", style = MaterialTheme.typography.bodySmall)
            event.publicationDate?.let { date ->
                Text("Published · ${date.format(dateFormat)}", style = MaterialTheme.typography.bodySmall)
            }
            if (event.publicationPrecision == "timestamp") {
                event.publicationAt?.let { timestamp ->
                    val zone = runCatching { ZoneId.of(event.publicationTimezone ?: "UTC") }.getOrDefault(ZoneOffset.UTC)
                    val local = timestamp.atZone(zone)
                    Text("${local.format(DateTimeFormatter.ofPattern("HH:mm:ss"))} · ${zone.id}",
                        style = MaterialTheme.typography.bodySmall)
                }
            }
            if (event.stage == "first_seen" || event.publicationDate == null) {
                event.retrievedAt?.let {
                    Text("Retrieved · ${it.atOffset(ZoneOffset.UTC).format(DateTimeFormatter.ofPattern("MMM d, yyyy · HH:mm:ss"))} UTC",
                        style = MaterialTheme.typography.bodySmall)
                }
            }
            event.sourceUrl?.let { url ->
                var failed by remember(url) { mutableStateOf(false) }
                TextButton(onClick = {
                    failed = try {
                        uriHandler.openUri(url)
                        false
                    } catch (_: IllegalArgumentException) {
                        true
                    }
                }) { Text("Source · ${event.stageLabel}") }
                if (failed) Text("Could not open source", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
