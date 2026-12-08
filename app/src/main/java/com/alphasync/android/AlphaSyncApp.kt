package com.alphasync.android

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

private enum class Destination(val label: String) {
    LIBRARY("Library"),
    ARENA("Arena"),
    RESEARCH("Research"),
}

@Composable
internal fun AlphaSyncApp(
    library: StrategyLibraryRepository,
    arena: ArenaRepository,
    research: ResearchRepository,
) {
    var destinationName by rememberSaveable { mutableStateOf(Destination.LIBRARY.name) }
    val destination = Destination.valueOf(destinationName)
    val state = rememberSaveableStateHolder()
    BackHandler(destination != Destination.LIBRARY) { destinationName = Destination.LIBRARY.name }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            Surface {
                TabRow(selectedTabIndex = destination.ordinal, modifier = Modifier.navigationBarsPadding()) {
                    for (screen in Destination.entries) {
                        Tab(
                            selected = screen == destination,
                            onClick = { destinationName = screen.name },
                            text = { Text(screen.label) },
                        )
                    }
                }
            }
        },
    ) { insets ->
        Box(Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets)) {
            state.SaveableStateProvider(destinationName) {
                when (destination) {
                    Destination.LIBRARY -> StrategyLibraryApp(library)
                    Destination.ARENA -> ArenaScreen(arena)
                    Destination.RESEARCH -> ResearchScreen(research)
                }
            }
        }
    }
}
