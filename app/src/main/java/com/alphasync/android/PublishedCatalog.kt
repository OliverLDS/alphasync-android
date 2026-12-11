package com.alphasync.android

import java.io.File
import java.io.IOException
import org.json.JSONException

internal data class CatalogDocument(val path: String, val bytes: ByteArray)

internal class PublishedCatalog<T : Any>(
    directory: File?,
    private val key: String,
    private val bundled: () -> CatalogDocument,
    private val published: (() -> CatalogDocument)?,
    private val parse: (CatalogDocument, isSnapshot: Boolean) -> T,
    private val now: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private val disk = ImmutableAssetCache(directory)
    private val stateLock = Any()
    private val refreshLock = Any()
    @Volatile private var loaded: T? = null
    private var refreshAfter: Long? = null
    @Volatile var lastRefreshFailed: Boolean = false
        private set

    /** Called off the main thread. The last validated catalog includes its exact release path. */
    fun current(): T = loaded ?: synchronized(stateLock) {
        loaded ?: (restore() ?: parse(bundled(), true)).also { loaded = it }
    }

    fun refresh(force: Boolean = false): T = synchronized(refreshLock) {
        val fetch = published ?: return@synchronized current()
        if (!force && refreshAfter?.let { now() < it } == true) return@synchronized current()

        try {
            val document = fetch()
            val model = parse(document, false)
            val header = "${document.path}\n".encodeToByteArray()
            disk.writeDisk(key, header + document.bytes)
            synchronized(stateLock) { loaded = model }
            lastRefreshFailed = false
            refreshAfter = now() + 60_000
            model
        } catch (_: IOException) {
            lastRefreshFailed = true
            refreshAfter = now() + 15_000
            current()
        } catch (_: JSONException) {
            lastRefreshFailed = true
            refreshAfter = now() + 15_000
            current()
        }
    }

    private fun restore(): T? {
        if (published == null) return null
        val stored = disk.readDisk(key) ?: return null
        val separator = stored.indexOf(10)
        if (separator in 1..512 && separator < stored.lastIndex) {
            val path = stored.decodeToString(endIndex = separator)
            try {
                return parse(CatalogDocument(path, stored.copyOfRange(separator + 1, stored.size)), false)
            } catch (_: JSONException) {
                // A catalog that fails validation after an app upgrade is discarded.
            }
        }
        disk.removeDisk(key)
        return null
    }
}
