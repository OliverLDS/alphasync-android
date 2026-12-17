package com.alphasync.android

import org.json.JSONException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SimulatedTradesTest {
    @Test
    fun arenaFiltersOtherCompetitorsAndSeasonsAndGroupsRebalancesNewestFirst() {
        val history = parseArenaTrades(
            """[
              {"competitor_id":"ai","timestamp":"2026-10-01","symbol":"TLT","rebalance_id":"r1"},
              {"competitor_id":"ai","timestamp":"2026-10-03","symbol":"SPY","rebalance_id":"r2","qty":2},
              {"competitor_id":"ai","timestamp":"2026-10-04","symbol":"GLD","status":"superseded"},
              {"competitor_id":"other","timestamp":"2026-10-03","symbol":"EWJ"},
              {"competitor_id":"ai","timestamp":"2026-10-04","symbol":"XLK","season_id":"older"},
              {"competitor_id":"ai","timestamp":"2026-10-02","symbol":"HYG","rebalance_id":"r2"}
            ]""".encodeToByteArray(), "ai", "season",
        )
        assertEquals("Arena season · season", history.scope)
        assertEquals(listOf(listOf("SPY", "HYG"), listOf("TLT")), history.groups.map { it.map(SimulatedTrade::symbol) })
        assertEquals(2.0, history.groups.first().first().quantity)
        assertTrue(parseArenaTrades("[]".encodeToByteArray(), "ai", "season").groups.isEmpty())
    }

    @Test
    fun strategyReadsHistoricalFillsNewestFirst() {
        val history = parseStrategyTrades(strategy(), "entry", "1d")
        assertEquals("Historical backtest · Through 2026-10-03", history.scope)
        assertEquals(listOf("2026-10-03T00:00:00Z", "2026-10-01T00:00:00Z"), history.groups.map { it.single().timestamp })
    }

    @Test(expected = JSONException::class)
    fun rejectsMismatchedStrategyEntry() {
        parseStrategyTrades(strategy(), "other", "1d")
    }

    private fun strategy() = """{
        "schema_version":"1.1","entry_id":"entry","timeframe":"1d",
        "simulation":"historical_strategy_library_research","methodology":{"live_execution":false},
        "transaction_count":2,"evidence_through":"2026-10-03",
        "transactions":[
          {"sequence":1,"bar_time":"2026-10-01T00:00:00Z","symbol":"SPY","action":"open",
           "direction_after":"long","quantity":2,"price":50,"notional":100,"equity_after":100,"estimated_transaction_fee":0},
          {"sequence":2,"bar_time":"2026-10-03T00:00:00Z","symbol":"SPY","action":"close",
           "direction_after":"flat","quantity":2,"price":55,"notional":110,"equity_after":110,"estimated_transaction_fee":0}
        ]
    }""".encodeToByteArray()
}
