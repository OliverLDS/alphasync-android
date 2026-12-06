package com.alphasync.android

import android.graphics.Bitmap
import android.graphics.Canvas
import com.caverock.androidsvg.SVG
import java.io.IOException
import kotlin.math.roundToInt

internal fun renderEquityChart(bytes: ByteArray): Bitmap {
    SVG.setInternalEntitiesEnabled(false)
    val svg = bytes.inputStream().use { SVG.getFromInputStream(it) }
    val aspectRatio = svg.documentAspectRatio
    if (!aspectRatio.isFinite() || aspectRatio <= 0f) {
        throw IOException("Invalid equity chart dimensions")
    }
    if (svg.documentViewBox == null) {
        svg.setDocumentViewBox(0f, 0f, svg.documentWidth, svg.documentHeight)
    }
    // The published SVG uses point dimensions. Use the bitmap viewport for the outer size.
    svg.setDocumentWidth("100%")
    svg.setDocumentHeight("100%")

    val maxEdge = 1296
    val width = (maxEdge * aspectRatio.coerceAtMost(1f)).roundToInt().coerceAtLeast(1)
    val height = (maxEdge / aspectRatio.coerceAtLeast(1f)).roundToInt().coerceAtLeast(1)
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    svg.renderToCanvas(Canvas(bitmap))
    return bitmap
}
