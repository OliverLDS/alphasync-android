package com.alphasync.android

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

@Composable
internal fun PublishedSvgViewer(
    bitmap: Bitmap,
    title: String,
    description: String,
    actions: @Composable () -> Unit = {},
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text("Published SVG chart", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        actions()
        FullscreenButton(expanded = false) { expanded = true }
    }
    PublishedSvgImage(bitmap, description)
    if (expanded) {
        PublishedSvgDialog(bitmap, title, description) { expanded = false }
    }
}

@Composable
internal fun PublishedSvgDialog(bitmap: Bitmap, title: String, description: String, onClose: () -> Unit) {
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(Modifier.fillMaxSize()) {
            var zoom by remember { mutableStateOf(1f) }
            var pan by remember { mutableStateOf(Offset.Zero) }
            Column(Modifier.safeDrawingPadding().padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    FullscreenButton(expanded = true, onClick = onClose)
                }
                Box(
                    Modifier.weight(1f).fillMaxWidth().clipToBounds().pointerInput(bitmap) {
                        detectTransformGestures { _, drag, scale, _ ->
                            zoom = (zoom * scale).coerceIn(1f, 5f)
                            val xLimit = size.width * (zoom - 1f) / 2
                            val yLimit = size.height * (zoom - 1f) / 2
                            pan = Offset(
                                (pan.x + drag.x).coerceIn(-xLimit, xLimit),
                                (pan.y + drag.y).coerceIn(-yLimit, yLimit),
                            )
                        }
                    },
                ) {
                    Image(
                        bitmap = remember(bitmap) { bitmap.asImageBitmap() },
                        contentDescription = description,
                        modifier = Modifier.fillMaxSize().graphicsLayer {
                            scaleX = zoom
                            scaleY = zoom
                            translationX = pan.x
                            translationY = pan.y
                        },
                    )
                }
                TextButton(
                    enabled = zoom > 1f,
                    onClick = {
                        zoom = 1f
                        pan = Offset.Zero
                    },
                ) {
                    Text("Reset zoom")
                }
            }
        }
    }
}

