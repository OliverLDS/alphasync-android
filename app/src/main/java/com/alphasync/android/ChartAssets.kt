package com.alphasync.android

import android.graphics.Bitmap
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONException

internal class ChartAssets(
    directory: File?,
    private val read: (String, Boolean) -> ByteArray,
    private val timing: (String) -> Unit = {},
) {
    private val points = BoundedMemoryCache<EquitySeries>(100_000) { series ->
        series.lines.sumOf { it.points.size }
    }
    private val bitmaps = BoundedMemoryCache<Bitmap>(12 * 1024 * 1024) { it.allocationByteCount }
    private val disk = ImmutableAssetCache(directory)
    private val reads = Array(32) { Mutex() }

    suspend fun points(path: String, isSnapshot: Boolean, id: String, timeframe: String): EquitySeries =
        load(path, isSnapshot, "$timeframe:$id", points) { parseEquitySeries(it, id, timeframe) }

    suspend fun svg(path: String, isSnapshot: Boolean): Bitmap =
        load(path, isSnapshot, "svg", bitmaps, ::renderPublishedSvg)

    private suspend fun <T : Any> load(
        path: String,
        isSnapshot: Boolean,
        kind: String,
        memory: BoundedMemoryCache<T>,
        decode: (ByteArray) -> T,
    ): T {
        val key = "$isSnapshot:$kind:$path"
        // Fixed stripes limit the lock count while coalescing concurrent reads of the same asset.
        return reads[(key.hashCode() and Int.MAX_VALUE) % reads.size].withLock {
            memory.get(key)?.let {
                timing("source=memory")
                return@withLock it
            }
            if (!isSnapshot) {
                val cached = withContext(Dispatchers.IO) { disk.readDisk(path) }
                if (cached != null) {
                    try {
                        return@withLock decodeTimed("disk", cached, decode).also { memory.put(key, it) }
                    } catch (_: JSONException) {
                        withContext(Dispatchers.IO) { disk.removeDisk(path) }
                    } catch (_: IOException) {
                        withContext(Dispatchers.IO) { disk.removeDisk(path) }
                    } catch (_: com.caverock.androidsvg.SVGParseException) {
                        withContext(Dispatchers.IO) { disk.removeDisk(path) }
                    }
                }
            }

            val source = if (isSnapshot) "snapshot" else "network"
            val began = System.nanoTime()
            val bytes = try {
                withContext(Dispatchers.IO) { read(path, isSnapshot) }
            } catch (error: IOException) {
                timing("source=$source read_failed_ms=${(System.nanoTime() - began) / 1_000_000}")
                throw error
            }
            timing("source=$source read_ms=${(System.nanoTime() - began) / 1_000_000} decoded_bytes=${bytes.size}")
            val result = decodeTimed(source, bytes, decode)
            if (!isSnapshot) withContext(Dispatchers.IO) { disk.writeDisk(path, bytes) }
            memory.put(key, result)
            result
        }
    }

    private suspend fun <T> decodeTimed(source: String, bytes: ByteArray, decode: (ByteArray) -> T): T =
        withContext(Dispatchers.Default) {
            val began = System.nanoTime()
            decode(bytes).also {
                timing("source=$source parse_ms=${(System.nanoTime() - began) / 1_000_000}")
            }
        }
}

internal class BoundedMemoryCache<T : Any>(private val budget: Int, private val weight: (T) -> Int) {
    private val entries = LinkedHashMap<String, T>(8, 0.75f, true)
    private var total = 0

    @Synchronized
    fun get(key: String): T? = entries[key]

    @Synchronized
    fun put(key: String, value: T) {
        val size = weight(value).coerceAtLeast(1)
        if (size > budget) return
        entries.put(key, value)?.let { total -= weight(it).coerceAtLeast(1) }
        total += size
        val older = entries.iterator()
        while (total > budget && older.hasNext()) {
            total -= weight(older.next().value).coerceAtLeast(1)
            older.remove()
        }
    }
}
