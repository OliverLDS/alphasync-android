package com.alphasync.android

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

@Composable
internal fun ResearchHeading(
    title: String,
    showBrand: Boolean = true,
    action: @Composable () -> Unit = {},
    controls: @Composable () -> Unit = {},
) {
    Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
        if (showBrand) {
            Text("AlphaSync", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                title,
                Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.SemiBold,
            )
            action()
        }
        controls()
    }
}

@Composable
internal fun ResearchEntryCard(
    title: String,
    badge: String?,
    subtitle: String,
    summary: String = "",
    thumbnail: (@Composable () -> Unit)? = null,
    hasEquityCurve: Boolean = false,
    summaryContent: (@Composable () -> Unit)? = null,
    onOpen: () -> Unit,
) {
    Card(
        onClick = onOpen,
        modifier = Modifier.fillMaxWidth().then(
            if (hasEquityCurve) Modifier.semantics { stateDescription = "Equity curve available" } else Modifier
        ),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            thumbnail?.invoke()
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                badge?.let {
                    Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
                }
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (subtitle.isNotEmpty()) {
                    Text(
                        subtitle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (summaryContent != null) summaryContent()
                else if (summary.isNotEmpty()) Text(summary, style = MaterialTheme.typography.labelLarge)
            }
            if (hasEquityCurve) InterfaceIcon(InterfaceGlyph.Chart)
        }
    }
}

@Composable
internal fun ResearchMetricTable(
    values: List<Pair<String, String?>>,
    valueWeight: Float? = null,
    valueDescriptions: Map<String, String> = emptyMap(),
) {
    Surface(shape = MaterialTheme.shapes.medium) {
        Column(Modifier.padding(horizontal = 14.dp)) {
            values.forEachIndexed { index, (label, value) ->
                if (index > 0) HorizontalDivider()
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 11.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    val valueColumn = valueWeight?.let { Modifier.weight(it) } ?: Modifier
                    val description = valueDescriptions[label]
                    Text(
                        value ?: "Unavailable",
                        if (description == null) valueColumn else valueColumn.clearAndSetSemantics {
                            contentDescription = description
                        },
                        style = MaterialTheme.typography.labelLarge,
                        textAlign = if (valueWeight == null) TextAlign.Start else TextAlign.End,
                    )
                }
            }
        }
    }
}


@Composable
internal fun RefreshButton(name: String, state: LoadState<*>, refresh: () -> Unit) {
    if (BuildConfig.FIXTURE_ONLY || state is LoadState.Failed) return
    val loading = state is LoadState.Loading || (state as? LoadState.Ready)?.refreshing == true
    IconButton(
        onClick = refresh,
        enabled = !loading,
        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics {
            contentDescription = if (loading) "Refreshing $name" else "Refresh $name"
        },
    ) {
        if (loading) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
        else InterfaceIcon(InterfaceGlyph.Refresh)
    }
}

@Composable
internal fun DetailActions(
    backLabel: String,
    aboutLabel: String,
    saved: Boolean,
    back: () -> Unit,
    about: () -> Unit,
    toggleBookmark: () -> Unit,
) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { TextButton(onClick = back) { Text(backLabel) } }
        IconButton(
            onClick = about,
            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).semantics {
                contentDescription = aboutLabel
            },
        ) { InterfaceIcon(InterfaceGlyph.Info) }
        BookmarkButton(saved, toggleBookmark)
    }
}
