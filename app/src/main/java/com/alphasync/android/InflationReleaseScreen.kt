package com.alphasync.android

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.math.BigDecimal
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

internal const val INFLATION_TRACKER_TITLE = "U.S. Release Tracker"

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun InflationReleaseScreen(catalog: PublishedCatalog<InflationReleases>, onBack: () -> Unit) {
    var attempt by remember { mutableIntStateOf(0) }
    val state by rememberCatalogState(catalog, attempt)
    var category by rememberSaveable { mutableStateOf(ReleaseCategory.INFLATION) }
    val listStates = rememberSaveableStateHolder()
    val dateFormat = remember { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM) }
    val monthFormat = remember { DateTimeFormatter.ofPattern("LLLL yyyy") }
    Column(Modifier.fillMaxSize()) {
        TextButton(onClick = onBack, modifier = Modifier.padding(horizontal = 8.dp)) {
            Text("‹ Research Library")
        }
        ResearchHeading(INFLATION_TRACKER_TITLE, showBrand = false, action = {
            RefreshButton("U.S. Release Tracker", state) { attempt++ }
        })
        FlowRow(
            Modifier.padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (item in ReleaseCategory.entries) {
                FilterChip(selected = category == item, onClick = { category = item }, label = { Text(item.label) })
            }
        }
        when (val result = state) {
            LoadState.Loading -> LoadingIndicator("Loading U.S. releases")
            LoadState.Failed -> RetryMessage("U.S. releases could not be loaded") { attempt++ }
            is LoadState.Ready -> listStates.SaveableStateProvider(category.name) {
                LazyColumn(
                    state = rememberLazyListState(),
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val data = result.value
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Data through ${data.asOf.format(dateFormat)} ET", style = MaterialTheme.typography.bodySmall)
                            val notice = when {
                                data.isSnapshot -> "Bundled snapshot"
                                result.lastRefreshFailed -> "Cached data"
                                else -> null
                            }
                            notice?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                            if (category == ReleaseCategory.INFLATION) {
                                Text(ReleaseUnit.MONTHLY_PERCENT.context, style = MaterialTheme.typography.bodySmall)
                                Text("Forecast source · Econvitals archive", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    val unavailable = data.unavailableSeries[category].orEmpty()
                    if (unavailable.isNotEmpty()) {
                        item { Text("Unavailable · ${unavailable.joinToString()}", style = MaterialTheme.typography.bodySmall) }
                    }
                    if (data.byPeriod.values.none { entries -> entries.any { it.category == category } }) {
                        item { Text("No releases available") }
                    }
                    for ((period, releases) in data.byPeriod) {
                        val rows = releases.filter { it.category == category }
                        if (rows.isEmpty()) continue
                        item(key = period.toString()) {
                            Text(
                                period.label(dateFormat, monthFormat),
                                Modifier.semantics { heading() },
                                style = MaterialTheme.typography.titleLarge,
                            )
                        }
                        items(rows, key = { "$period:${it.series}" }) { release ->
                            InflationReleaseCard(release, dateFormat)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InflationReleaseCard(release: InflationRelease, dateFormat: DateTimeFormatter) {
    val format = remember {
        NumberFormat.getNumberInstance().apply {
            minimumFractionDigits = if (release.unit == ReleaseUnit.WEEKLY_CLAIMS) 0 else 2
            maximumFractionDigits = 4
        }
    }
    fun observation(value: Double?, date: LocalDate? = null): String? = value?.let {
        val number = formatResearchBriefValue(
            format, BigDecimal.valueOf(it), release.unit.suffix, signed = release.unit == ReleaseUnit.MONTHLY_JOBS,
        )
        if (date == null) number else "$number\n${date.format(dateFormat)}"
    }
    val official = release.officialPercent?.let { value ->
        val officialFormat = release.officialDecimals?.let { digits ->
            NumberFormat.getNumberInstance().apply {
                minimumFractionDigits = digits
                maximumFractionDigits = digits
            }
        } ?: format
        formatResearchBriefValue(officialFormat, BigDecimal.valueOf(value), "%")
    }
    val uriHandler = LocalUriHandler.current
    var openFailed by remember(release.officialUrl) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(release.measure, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        if (release.category != ReleaseCategory.INFLATION) {
            Text(release.unit.context, style = MaterialTheme.typography.bodySmall)
        }
        release.releaseDate?.let {
            val label = if (release.fromInitialVintage) "Initial vintage date" else "Release date"
            Text("$label · ${it.format(dateFormat)}", style = MaterialTheme.typography.bodySmall)
        }
        val changeUnit = if (release.unit.suffix == "%") "pp" else release.unit.suffix
        val difference = release.difference?.let {
            formatResearchBriefValue(format, BigDecimal.valueOf(it), changeUnit, signed = true)
        }
        val values = buildList {
            val initial = when (release.unit) {
                ReleaseUnit.MONTHLY_JOBS -> "Initial change (ALFRED)"
                ReleaseUnit.WEEKLY_CLAIMS -> "Initial reading (ALFRED)"
                else -> "Initial rate (ALFRED)"
            }
            add(initial to observation(release.firstPrint))
            if (official != null) add("Official print" to official)
            add("Latest revision" to observation(release.latestRevision, release.latestRevisionDate))
            if (release.category == ReleaseCategory.INFLATION || release.estimate != null) {
                add("Econvitals estimate" to observation(release.estimate, release.estimateDate))
            }
            if (difference != null) add("Initial minus estimate" to difference)
        }
        ResearchMetricTable(
            values,
            valueWeight = 1f,
            valueDescriptions = difference?.takeIf { changeUnit == "pp" }?.let {
                mapOf(values.lastIndex to "${it.removeSuffix(" pp")} percentage points")
            }.orEmpty(),
        )
        release.officialUrl?.let { url ->
            TextButton(onClick = {
                openFailed = try {
                    uriHandler.openUri(url)
                    false
                } catch (_: IllegalArgumentException) {
                    true
                }
            }) { Text("Official release") }
        }
        if (openFailed) Text("Could not open official release", style = MaterialTheme.typography.bodySmall)
    }
}
