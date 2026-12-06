package com.alphasync.android

import java.io.File
import java.io.IOException
import java.security.MessageDigest

internal class EquitySeriesCache(private val directory: File?) {
    private val memory = LinkedHashMap<String, EquitySeries>(8, 0.75f, true)

    @Synchronized
    fun readMemory(key: String): EquitySeries? = memory[key]

    @Synchronized
    fun remember(key: String, series: EquitySeries) {
        memory[key] = series
        if (memory.size > MEMORY_ENTRIES) memory.remove(memory.keys.first())
    }

    @Synchronized
    fun readDisk(path: String): ByteArray? {
        val file = cacheFile(path) ?: return null
        return try {
            if (!file.isFile || file.length() !in 1L..MAX_ASSET_BYTES.toLong()) return null
            val bytes = file.readBytes()
            file.setLastModified(System.currentTimeMillis())
            bytes
        } catch (_: IOException) {
            null
        }
    }

    @Synchronized
    fun removeDisk(path: String) {
        cacheFile(path)?.delete()
    }

    @Synchronized
    fun writeDisk(path: String, bytes: ByteArray) {
        val root = directory ?: return
        val file = cacheFile(path) ?: return
        if (bytes.size !in 1..MAX_ASSET_BYTES || (!root.mkdirs() && !root.isDirectory)) {
            return
        }

        try {
            val temp = File.createTempFile("equity-", ".tmp", root)
            try {
                temp.writeBytes(bytes)
                if (temp.renameTo(file)) pruneDisk()
            } finally {
                temp.delete()
            }
        } catch (_: IOException) {
            // Chart availability does not depend on disk cache space.
        }
    }

    private fun cacheFile(path: String): File? {
        val root = directory ?: return null
        val hash = MessageDigest.getInstance("SHA-256").digest(path.encodeToByteArray())
            .joinToString("") { "%02x".format(it) }
        return File(root, "$hash.json")
    }

    private fun pruneDisk() {
        val files = directory?.listFiles { file -> file.isFile && file.extension == "json" } ?: return
        var bytes = files.sumOf { it.length() }
        for (file in files.sortedBy { it.lastModified() }) {
            if (bytes <= DISK_BYTES) break
            val size = file.length()
            if (file.delete()) bytes -= size
        }
    }

    companion object {
        private const val MEMORY_ENTRIES = 4
        private const val DISK_BYTES = 16L * 1024 * 1024
    }
}
