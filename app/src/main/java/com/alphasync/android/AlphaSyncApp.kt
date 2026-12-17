package com.alphasync.android

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.IconButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private enum class Destination(val label: String) {
    LIBRARY("Strategy"),
    ARENA("AI Arena"),
    RESEARCH("Research"),
    ASK("Ask"),
}

@Composable
internal fun AlphaSyncApp(
    library: StrategyLibraryRepository,
    arena: ArenaRepository,
    research: ResearchRepository,
    saved: SavedItems = remember { SavedItems() },
) {
    var destinationName by rememberSaveable { mutableStateOf(Destination.LIBRARY.name) }
    val selectedStrategy = rememberSaveable { mutableStateOf<String?>(null) }
    val selectedArena = rememberSaveable { mutableStateOf<String?>(null) }
    val selectedResearch = rememberSaveable { mutableStateOf<String?>(null) }
    val selectedSaved = rememberSaveable { mutableStateOf<String?>(null) }
    var showingSaved by rememberSaveable { mutableStateOf(destinationName == "SAVED") }
    val destination = Destination.entries.find { it.name == destinationName } ?: Destination.LIBRARY
    val state = rememberSaveableStateHolder()
    BackHandler(showingSaved || destination != Destination.LIBRARY) {
        if (showingSaved) showingSaved = false else destinationName = Destination.LIBRARY.name
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                if (showingSaved) {
                    TextButton(onClick = { showingSaved = false }) { Text("Close Saved") }
                } else {
                    IconButton(
                        onClick = {
                            selectedSaved.value = null
                            showingSaved = true
                        },
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                            .semantics { contentDescription = "Saved" },
                    ) { InterfaceIcon(InterfaceGlyph.Bookmark, filled = true) }
                }
            }
        },
        bottomBar = {
            NavigationBar {
                for (screen in Destination.entries) {
                    val weight = when (screen) {
                        Destination.RESEARCH -> 1.17f
                        Destination.LIBRARY, Destination.ARENA -> 1.05f
                        Destination.ASK -> 0.73f
                    }
                    Row(Modifier.weight(weight)) {
                        NavigationBarItem(
                            selected = !showingSaved && screen == destination,
                            onClick = {
                                if (!showingSaved && screen == destination) {
                                    val selection = when (screen) {
                                        Destination.LIBRARY -> selectedStrategy
                                        Destination.ARENA -> selectedArena
                                        Destination.RESEARCH -> selectedResearch
                                        Destination.ASK -> null
                                    }
                                    selection?.value = null
                                } else {
                                    showingSaved = false
                                    destinationName = screen.name
                                }
                            },
                            icon = { DestinationIcon(screen) },
                            label = {
                                Text(
                                    screen.label,
                                    style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 0.sp),
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                        )
                    }
                }
            }
        },
    ) { insets ->
        Box(Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets)) {
            state.SaveableStateProvider(if (showingSaved) "SAVED" else destination.name) {
                if (showingSaved) {
                    SavedScreen(library, arena, research, saved, selectedSaved)
                } else {
                    when (destination) {
                        Destination.LIBRARY -> StrategyLibraryApp(library, saved, selectedStrategy)
                        Destination.ARENA -> ArenaScreen(arena, saved, selectedArena)
                        Destination.RESEARCH -> ResearchScreen(research, saved, selectedResearch)
                        Destination.ASK -> AskScreen()
                    }
                }
            }
        }
    }
}

@Composable
private fun DestinationIcon(destination: Destination) {
    val color = LocalContentColor.current
    val shape = when (destination) {
        Destination.LIBRARY -> Path().apply {
            for ((y, control) in listOf(5f to 8f, 12f to 16f, 19f to 10f)) {
                moveTo(3f, y)
                lineTo(control - 2f, y)
                moveTo(control + 2f, y)
                lineTo(21f, y)
                addOval(androidx.compose.ui.geometry.Rect(control - 2f, y - 2f, control + 2f, y + 2f))
            }
        }
        Destination.ARENA -> Path().apply {
            moveTo(7f, 4f)
            lineTo(17f, 4f)
            lineTo(17f, 10f)
            cubicTo(17f, 17f, 7f, 17f, 7f, 10f)
            close()
            moveTo(7f, 6f)
            lineTo(3f, 6f)
            lineTo(3f, 8f)
            cubicTo(3f, 10.5f, 5f, 12f, 7.4f, 12f)
            moveTo(17f, 6f)
            lineTo(21f, 6f)
            lineTo(21f, 8f)
            cubicTo(21f, 10.5f, 19f, 12f, 16.6f, 12f)
            moveTo(12f, 15.5f)
            lineTo(12f, 20f)
            moveTo(8f, 20f)
            lineTo(16f, 20f)
        }
        Destination.RESEARCH -> {
            InterfaceIcon(InterfaceGlyph.Chart)
            return
        }
        Destination.ASK -> {
            InterfaceIcon(InterfaceGlyph.Ask)
            return
        }
    }
    Canvas(Modifier.size(24.dp)) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            drawPath(shape, color, style = Stroke(1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

@Composable
private fun AskScreen() {
    var draft by remember { mutableStateOf("") }
    var submitted by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val submit: () -> Unit = {
        if (draft.isNotBlank()) {
            draft = ""
            submitted = true
            focus.clearFocus()
        }
    }

    Column(
        Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            "Ask AlphaSync · Under construction",
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.headlineSmall,
        )
        Text("Ask AlphaSync will answer questions using AlphaSync data and research.", style = MaterialTheme.typography.bodyMedium)
        OutlinedTextField(
            value = draft,
            onValueChange = { draft = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Question") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { submit() }),
        )
        Button(
            onClick = submit,
            enabled = draft.isNotBlank(),
            modifier = Modifier.align(Alignment.End),
        ) { Text("Send") }
        if (submitted) {
            Text(
                "Ask AlphaSync is under construction. In the meantime, explore Strategy, AI Arena, and Research.",
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}
