package com.alphasync.android

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.io.IOException
import java.text.NumberFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException

@Composable
internal fun SimulatedTradesAction(open: () -> Unit) {
    TextButton(
        onClick = open,
        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp),
        contentPadding = PaddingValues(horizontal = 8.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            InterfaceIcon(InterfaceGlyph.Trades)
            Text("Simulated trades")
        }
    }
}

@Composable
internal fun SimulatedTradesDialog(load: (() -> SimulatedTradeHistory)?, close: () -> Unit) {
    Dialog(close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().padding(horizontal = 16.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Simulated trades", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = close) { Text("Close") }
                }
                if (load == null) {
                    Text("Trade history unavailable")
                } else {
                    var attempt by remember { mutableIntStateOf(0) }
                    val state by produceState<LoadState<SimulatedTradeHistory>>(LoadState.Loading, attempt) {
                        value = LoadState.Loading
                        value = withContext(Dispatchers.IO) {
                            try {
                                LoadState.Ready(load())
                            } catch (_: IOException) {
                                LoadState.Failed
                            } catch (_: JSONException) {
                                LoadState.Failed
                            }
                        }
                    }
                    when (val result = state) {
                        LoadState.Loading -> LoadingIndicator("Loading simulated trades")
                        LoadState.Failed -> RetryMessage("Trade history unavailable") { attempt++ }
                        is LoadState.Ready -> TradeList(result.value)
                    }
                }
            }
        }
    }
}

@Composable
private fun TradeList(history: SimulatedTradeHistory) {
    val format = remember { NumberFormat.getNumberInstance().apply { maximumFractionDigits = 8 } }
    LazyColumn(contentPadding = PaddingValues(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Text(history.scope, style = MaterialTheme.typography.bodySmall) }
        if (history.groups.isEmpty()) item { Text("No simulated trades in this history") }
        history.groups.forEach { trades ->
            val first = trades.first()
            first.rebalance?.let { rebalance ->
                item { Text("Rebalance · $rebalance", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium) }
            }
            items(trades.size) { index ->
                val trade = trades[index]
                Column(Modifier.padding(vertical = 4.dp)) {
                    Text(listOfNotNull(trade.symbol, trade.action, trade.side).distinct().joinToString(" · "),
                        style = MaterialTheme.typography.titleMedium)
                    Text(trade.timestamp, style = MaterialTheme.typography.bodySmall)
                    val details = listOfNotNull(
                        trade.quantity?.let { "Quantity ${format.format(it)}" },
                        trade.price?.let { "Price ${format.format(it)}" },
                        trade.fee?.let { "Fee ${format.format(it)}" },
                    )
                    if (details.isNotEmpty()) Text(details.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
