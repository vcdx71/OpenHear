package com.openhear.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

class TelemetryDbTest {

    @Test
    fun `collapseDropIncidents merges burst cascades and keeps root cause`() {
        val events = listOf(
            1_000_000L to 8,   // RF timeout starts incident 1
            1_007_000L to 22,  // LE Audio watchdog 7s later (same incident)
            1_033_000L to 22,  // LE Audio watchdog 26s later (same incident)
            1_400_000L to 34,  // LL timeout >60s later -> incident 2
            1_420_000L to 22,  // follow-on reset 20s later (same incident)
            1_600_000L to 8,   // RF timeout >60s later -> incident 3
        )
        val collapsed = TelemetryDb.collapseDropIncidents(events, windowMs = 60_000L)
        assertEquals(
            listOf(
                1_000_000L to 8,
                1_400_000L to 34,
                1_600_000L to 8,
            ),
            collapsed,
        )
    }

    @Test
    fun `collapseDropIncidents keeps separate events at or beyond window`() {
        val events = listOf(
            0L to 8,
            60_000L to 22,
            120_000L to 34,
        )
        val collapsed = TelemetryDb.collapseDropIncidents(events, windowMs = 60_000L)
        assertEquals(3, collapsed.size)
    }

    @Test
    fun `collapseDropIncidents handles empty and zero window`() {
        assertEquals(emptyList<Pair<Long, Int>>(), TelemetryDb.collapseDropIncidents(emptyList()))
        val events = listOf(100L to 8, 200L to 22)
        assertEquals(events, TelemetryDb.collapseDropIncidents(events, windowMs = 0L))
    }
}
