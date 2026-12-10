package com.alphasync.android

import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.json.JSONException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PublishedCatalogTest {
    @get:Rule val files = TemporaryFolder()

    @Test
    fun keepsExactLastGoodReleaseWhenOfflineOrWhenNewCatalogIsInvalid() {
        val folder = files.newFolder()
        var now = 0L
        var response: () -> CatalogDocument = { document("first") }
        val reads = AtomicInteger()
        fun instance() = catalog(folder, { now }) {
            reads.incrementAndGet()
            response()
        }

        val original = instance()
        assertEquals("fixture", original.current())
        assertEquals(0, reads.get())
        assertEquals("first", original.refresh())
        assertEquals("first", original.refresh())
        assertEquals(1, reads.get())

        val restarted = instance()
        assertEquals("first", restarted.current())
        assertEquals(1, reads.get())

        response = { throw IOException("offline") }
        assertEquals("first", restarted.refresh())
        now += 20_000
        response = { CatalogDocument("/new", "wrong-release".encodeToByteArray()) }
        assertEquals("first", restarted.refresh())
        assertEquals("first", instance().current())

        response = { document("new") }
        assertEquals("new", restarted.refresh(force = true))
        assertEquals("new", instance().current())
    }

    @Test
    fun concurrentChartOpensShareAReadAndAReopenCanUseDisk() {
        val directory = files.newFolder()
        val chart = checkNotNull(javaClass.getResourceAsStream("/snapshot/arena/multi-asset.json"))
            .use { it.readBytes().decodeToString() }
        val competitor = parseArena(chart).competitors.first()
        val path = checkNotNull(competitor.pointsPath)
        val bytes = readBundledAsset(path) { name ->
            checkNotNull(javaClass.getResourceAsStream("/$name"))
        }
        val reads = AtomicInteger()
        val assets = ChartAssets(directory, { _, _ ->
            reads.incrementAndGet()
            bytes
        })
        runBlocking {
            val first = async { assets.points(path, false, competitor.id, "1d") }
            val second = async { assets.points(path, false, competitor.id, "1d") }
            assertEquals(first.await(), second.await())
            val afterRestart = ChartAssets(directory, { _, _ -> error("Expected a disk cache hit") })
            assertEquals(first.await(), afterRestart.points(path, false, competitor.id, "1d"))
        }
        assertEquals(1, reads.get())
    }

    @Test
    fun savedChangesIgnoreOlderDataAndCompareLikeObservationDates() {
        val items = SavedItems()
        items.toggle("strategy", SavedMark("2026-12-08", "Long"))
        assertTrue(items.signalChanged("strategy", SavedMark("2026-12-09", "Flat")))
        assertFalse(items.signalChanged("strategy", SavedMark("2026-12-07", "Flat")))
        items.markSeen("strategy", SavedMark("2026-12-07", "Flat"))
        assertTrue(items.signalChanged("strategy", SavedMark("2026-12-09", "Flat")))
        items.markSeen("strategy", SavedMark("2026-12-09", "Flat"))
        assertFalse(items.signalChanged("strategy", SavedMark("2026-12-09", "Flat")))

        items.toggle("plot", SavedMark("2026-10-01", "coverage"))
        assertFalse(items.dateAdvanced("plot", SavedMark("2026-12-04", "observation")))
        items.markSeen("plot", SavedMark("2026-12-04", "observation"))
        assertTrue(items.dateAdvanced("plot", SavedMark("2026-12-05", "observation")))
        items.toggle("plot", SavedMark(null))
        assertFalse(items.contains("plot"))
    }

    private fun document(release: String) = CatalogDocument("/$release", release.encodeToByteArray())

    private fun catalog(folder: File, clock: () -> Long, published: () -> CatalogDocument) =
        PublishedCatalog(folder, "fixture", { document("fixture") }, published, { document, _ ->
            val release = document.bytes.decodeToString()
            if (document.path != "/$release") throw JSONException("Mixing releases")
            release
        }, clock)
}
