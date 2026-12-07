package com.alphasync.android

import java.io.InputStream
import java.util.zip.GZIPInputStream

internal fun readBundledAsset(path: String, open: (String) -> InputStream): ByteArray {
    val name = "snapshot$path"
    if ("/curve-points/" in path || "/curve-overviews/" in path) {
        // Android packaging treats .gz specially. Keep the compressed asset under a literal suffix.
        return open("$name.gzip").use { asset -> GZIPInputStream(asset).use { it.readBytes() } }
    }
    return open(name).use { it.readBytes() }
}
