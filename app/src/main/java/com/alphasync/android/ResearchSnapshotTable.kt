package com.alphasync.android

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.math.BigDecimal
import java.text.NumberFormat

internal data class ResearchSnapshotGroup(
    val title: String,
    val start: String?,
    val end: String?,
    val unit: String,
    val sections: List<ResearchSnapshotSection>,
)

internal data class ResearchSnapshotSection(val title: String, val rows: List<ResearchSnapshotValue>)
internal data class ResearchSnapshotValue(val label: String, val value: Double?)

@Composable
internal fun ResearchSnapshotTable(group: ResearchSnapshotGroup) {
    val format = remember {
        NumberFormat.getNumberInstance().apply {
            minimumFractionDigits = 2
            maximumFractionDigits = 2
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(group.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        val period = if (group.start == null) "Anchor dates unavailable" else "${group.start} – ${group.end}"
        Text("$period · ${group.unit}", style = MaterialTheme.typography.bodySmall)
        Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 6.dp)) {
                SnapshotTableRow("Item", "Value", isHeader = true)
                for (section in group.sections) {
                    HorizontalDivider()
                    Text(
                        section.title,
                        Modifier.padding(vertical = 8.dp).semantics { heading() },
                        style = MaterialTheme.typography.titleSmall,
                    )
                    for (row in section.rows) {
                        val value = row.value?.let {
                            formatResearchBriefValue(format, BigDecimal.valueOf(it), "", signed = true)
                        }
                        SnapshotTableRow(row.label, value ?: "Unavailable")
                    }
                }
            }
        }
    }
}

@Composable
private fun SnapshotTableRow(label: String, value: String, isHeader: Boolean = false) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val style = if (isHeader) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodyMedium
        Text(label, Modifier.weight(2f), style = style)
        Text(value, Modifier.weight(1f), style = style, textAlign = TextAlign.End)
    }
}
