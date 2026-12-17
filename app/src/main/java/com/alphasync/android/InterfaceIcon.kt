package com.alphasync.android

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.unit.dp

internal enum class InterfaceGlyph { Search, Chart, ExternalLink, Info, Bookmark, Refresh, Sort, Trades, Ask }

@Composable
internal fun InterfaceIcon(glyph: InterfaceGlyph, filled: Boolean = false) {
    val color = LocalContentColor.current
    Canvas(Modifier.size(24.dp)) {
        scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
            val stroke = Stroke(1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            when (glyph) {
                InterfaceGlyph.Trades -> {
                    drawPath(Path().apply {
                        moveTo(4f, 5f)
                        lineTo(17f, 5f)
                        moveTo(4f, 10f)
                        lineTo(12f, 10f)
                        moveTo(4f, 15f)
                        lineTo(9f, 15f)
                    }, color, style = stroke)
                    drawCircle(color, 5f, Offset(17f, 16f), style = stroke)
                    drawPath(Path().apply {
                        moveTo(17f, 13f)
                        lineTo(17f, 16f)
                        lineTo(19f, 17f)
                    }, color, style = stroke)
                }
                InterfaceGlyph.Ask -> drawPath(Path().apply {
                    moveTo(4f, 5f)
                    lineTo(20f, 5f)
                    lineTo(20f, 16f)
                    lineTo(10f, 16f)
                    lineTo(5f, 20f)
                    lineTo(5f, 16f)
                    lineTo(4f, 16f)
                    close()
                }, color, style = stroke)
                InterfaceGlyph.Search -> {
                    drawCircle(color, 6f, Offset(10.5f, 10.5f), style = stroke)
                    drawLine(color, Offset(15f, 15f), Offset(20f, 20f), 1.8f, StrokeCap.Round)
                }
                InterfaceGlyph.Chart -> drawPath(Path().apply {
                    moveTo(3.5f, 4f)
                    lineTo(3.5f, 20f)
                    lineTo(20.5f, 20f)
                    moveTo(7f, 15f)
                    lineTo(11f, 10f)
                    lineTo(15f, 12.5f)
                    lineTo(20f, 6f)
                }, color, style = stroke)
                InterfaceGlyph.ExternalLink -> drawPath(Path().apply {
                    moveTo(11f, 5f)
                    lineTo(5f, 5f)
                    lineTo(5f, 19f)
                    lineTo(19f, 19f)
                    lineTo(19f, 13f)
                    moveTo(14f, 4f)
                    lineTo(20f, 4f)
                    lineTo(20f, 10f)
                    moveTo(20f, 4f)
                    lineTo(11f, 13f)
                }, color, style = stroke)
                InterfaceGlyph.Info -> {
                    drawCircle(color, 9f, Offset(12f, 12f), style = stroke)
                    drawCircle(color, 1f, Offset(12f, 7.8f))
                    drawLine(color, Offset(12f, 11f), Offset(12f, 16.3f), 1.8f, StrokeCap.Round)
                }
                InterfaceGlyph.Sort -> drawPath(Path().apply {
                    moveTo(4f, 6f)
                    lineTo(13f, 6f)
                    moveTo(4f, 11f)
                    lineTo(11f, 11f)
                    moveTo(4f, 16f)
                    lineTo(8f, 16f)
                    moveTo(17f, 5f)
                    lineTo(17f, 19f)
                    moveTo(13f, 15f)
                    lineTo(17f, 19f)
                    lineTo(21f, 15f)
                }, color, style = stroke)
                InterfaceGlyph.Refresh -> {
                    drawPath(Path().apply {
                        moveTo(19.5f, 9f)
                        cubicTo(17f, 3.5f, 9f, 3f, 5.5f, 8f)
                        cubicTo(1.5f, 13.5f, 5.5f, 19.5f, 11.5f, 20f)
                        cubicTo(16f, 20f, 19f, 17f, 20f, 14f)
                        moveTo(19.5f, 4f)
                        lineTo(19.5f, 9f)
                        lineTo(14.5f, 9f)
                    }, color, style = stroke)
                }
                InterfaceGlyph.Bookmark -> {
                    val shape = Path().apply {
                        moveTo(6f, 4f)
                        lineTo(18f, 4f)
                        lineTo(18f, 20f)
                        lineTo(12f, 16f)
                        lineTo(6f, 20f)
                        close()
                    }
                    if (filled) drawPath(shape, color)
                    drawPath(shape, color, style = stroke)
                }
            }
        }
    }
}
