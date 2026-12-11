package com.alphasync.android

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
internal fun ResearchHeading(
    title: String,
    showBrand: Boolean = true,
    controls: @Composable () -> Unit = {},
) {
    Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
        if (showBrand) {
            Text("AlphaSync", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        Text(
            title,
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.SemiBold,
        )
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
                if (summary.isNotEmpty()) Text(summary, style = MaterialTheme.typography.labelLarge)
            }
            if (hasEquityCurve) InterfaceIcon(InterfaceGlyph.Chart)
        }
    }
}

@Composable
internal fun ResearchMetricTable(values: List<Pair<String, String?>>) {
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
