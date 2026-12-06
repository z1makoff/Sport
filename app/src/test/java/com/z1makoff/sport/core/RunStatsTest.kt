package com.z1makoff.sport.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class RunStatsTest {
    private val utc = TimeZone.getTimeZone("UTC")
    private fun at(y: Int, m: Int, d: Int, h: Int = 8): Long =
        Calendar.getInstance(utc).apply { clear(); set(y, m - 1, d, h, 0) }.timeInMillis

    @Test fun paceAndSpeed() {
        assertEquals(300_000L, paceMsPerKm(1_500_000, 5000)) // 25:00 for 5 km = 5:00 /км
        assertNull(paceMsPerKm(1000, 0))
        assertEquals("5:00 /км", formatPace(300_000))
        assertEquals("5:33 /км", formatPace(332_600))
        assertEquals("—", formatPace(null))
        assertEquals(12.0, speedKmh(1_500_000, 5000)!!, 1e-9)
        assertEquals("12.0 км/ч", formatSpeed(12.0))
    }

    @Test fun distances() {
        assertEquals(5250, parseKm("5,25"))
        assertEquals(5000, parseKm(" 5 "))
        assertNull(parseKm("0"))
        assertNull(parseKm("abc"))
        assertEquals("5.25 км", formatKm(5250))
        assertEquals("0.80 км", formatKm(800))
        assertEquals("12.3 км", formatKm(12_300))
    }

    @Test fun totals() {
        val runs = listOf(
            RunData(1, at(2026, 11, 1), 1_800_000, 5000), // 6:00
            RunData(2, at(2026, 11, 3), 3_300_000, 10000), // 5:30
            RunData(3, at(2026, 11, 5), 20_000, 200), // sprint, 1:40 /км — ignored for pace
            RunData(4, at(2026, 11, 7), 1_650_000, 5000), // 5:30, tie with run 2
        )
        val t = runTotals(runs)
        assertEquals(4, t.count)
        assertEquals(20_200L, t.distanceM)
        assertEquals(6_770_000L, t.durationMs)
        assertEquals(2L, t.longest?.id)
        assertEquals(2L, t.longestTime?.id)
        assertEquals(2L, t.fastest?.id)
        assertEquals(5050L, t.avgDistanceM)
        assertEquals(setOf(1L, 2L), paceRecordIds(runs))
        assertNull(runTotals(emptyList()).avgPaceMsPerKm)
    }

    @Test fun weekly() {
        val now = at(2026, 12, 6) // Sunday
        val runs = listOf(
            RunData(1, at(2026, 11, 30, 6), 1, 3000), // Monday this week
            RunData(2, at(2026, 12, 6, 20), 1, 2000), // later today
            RunData(3, at(2026, 11, 29, 23), 1, 4000), // Sunday last week
            RunData(4, at(2026, 10, 1), 1, 9000), // too old
        )
        assertEquals(listOf(0L, 4000L, 5000L), weeklyDistanceM(runs, now, 3, utc))
    }

    @Test fun trendCompare() {
        val now = at(2026, 12, 6)
        val runs = listOf(
            RunData(1, at(2026, 12, 1), 1_500_000, 5000),
            RunData(2, at(2026, 10, 20), 1_800_000, 5000),
            RunData(3, at(2026, 8, 1), 1_800_000, 5000),
        )
        val t = trend(runs, now)
        assertEquals(5000L, t.recentDistanceM)
        assertEquals(5000L, t.previousDistanceM)
        assertEquals(300_000L, t.recentPace)
        assertEquals(360_000L, t.previousPace)
    }
}
