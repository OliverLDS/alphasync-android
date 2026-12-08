package com.alphasync.android

internal class EquitySeriesCache {
    private val memory = LinkedHashMap<String, EquitySeries>(8, 0.75f, true)

    @Synchronized
    fun readMemory(key: String): EquitySeries? = memory[key]

    @Synchronized
    fun remember(key: String, series: EquitySeries) {
        memory[key] = series
        if (memory.size > MEMORY_ENTRIES) memory.remove(memory.keys.first())
    }

    companion object {
        private const val MEMORY_ENTRIES = 4
    }
}
