package com.alphasync.android

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AboutSheet(onDismiss: () -> Unit, sections: LazyListScope.() -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        LazyColumn(
            modifier = Modifier.testTag("strategy-about-content"),
            contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("About", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
                    TextButton(onClick = onDismiss) { Text("Close") }
                }
            }
            sections()
        }
    }
}

@Composable
internal fun StrategyAboutSheet(entry: StrategyEntry, onDismiss: () -> Unit) {
    AboutSheet(onDismiss) {
        item {
            AboutSection("Strategy", entry.name) {
                Text(entry.strategySummary ?: "No published strategy summary.")
            }
        }
        item {
            val definition = entry.instrumentDefinition
            AboutSection("Instrument", definition?.name ?: entry.instrument) {
                if (definition == null) {
                    Text("No published instrument details.")
                } else {
                    definition.description?.let { Text(it) }
                    definition.type?.let { Text("Type · ${it.replace('_', ' ').replaceFirstChar(Char::titlecase)}") }
                    definition.quoteCurrency?.let { Text("Quote currency · $it") }
                    definition.dataRule?.let { Text(it) }
                    if (definition.description == null && definition.type == null &&
                        definition.quoteCurrency == null && definition.dataRule == null
                    ) Text("No published instrument details.")
                }
            }
        }
    }
}

@Composable
internal fun AboutSection(title: String, name: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        if (name.isNotBlank()) Text(name, style = MaterialTheme.typography.titleMedium)
        content()
    }
}
