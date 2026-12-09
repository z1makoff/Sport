package com.z1makoff.sport.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class BodyTest {
    private val today = LocalDate.of(2026, 12, 9)
    private fun d(back: Long) = today.minusDays(back)

    @Test fun parsing() {
        assertEquals(81.5, parseBodyWeight("81,5")!!, 1e-9)
        assertEquals(81.5, parseBodyWeight(" 81.5 ")!!, 1e-9)
        assertNull(parseBodyWeight(""))
        assertNull(parseBodyWeight("5"))
        assertEquals(450, parseKcal("450"))
        assertNull(parseKcal("0"))
        assertNull(parseKcal("abc"))
    }

    @Test fun deltas() {
        assertEquals("−0,4", formatKgDelta(-0.4))
        assertEquals("+1,2", formatKgDelta(1.2000001))
        assertEquals("0", formatKgDelta(0.02))
        assertEquals("—", formatKgDelta(null))
    }

    @Test fun summary() {
        val pts = listOf(
            WeightPoint(d(40), 84.0),
            WeightPoint(d(30), 83.0),
            WeightPoint(d(8), 82.0),
            WeightPoint(d(3), 81.6),
            WeightPoint(d(0), 81.0),
        )
        val s = weightSummary(pts, today)
        assertEquals(81.0, s.latest!!.kg, 1e-9)
        assertEquals(-1.0, s.change7!!, 1e-9) // vs d(8), the closest on or before d(7)
        assertEquals(-2.0, s.change30!!, 1e-9)
        assertEquals(-3.0, s.changeAll!!, 1e-9)
        assertEquals(81.0, s.min!!.kg, 1e-9)
        assertEquals(84.0, s.max!!.kg, 1e-9)
        assertEquals(81.3, s.avg7!!, 1e-9)
        assertNull(weightSummary(emptyList(), today).latest)
        assertNull(weightSummary(listOf(WeightPoint(today, 80.0)), today).change7)
        // Only an old weigh-in months ago: no "week" or "month" change, just "since".
        val gap = weightSummary(listOf(WeightPoint(d(96), 82.0), WeightPoint(today, 100.0)), today)
        assertNull(gap.change7)
        assertNull(gap.change30)
        assertEquals(18.0, gap.changeAll!!, 1e-9)
        assertEquals(d(96), gap.first!!.date)
    }

    @Test fun trendLine() {
        val avg = movingAverage(listOf(WeightPoint(d(2), 80.0), WeightPoint(d(1), 82.0), WeightPoint(d(0), 84.0)), 2)
        assertEquals(listOf(80.0, 81.0, 83.0), avg.map { it.kg })
    }

    @Test fun calories() {
        val meals = listOf(Meal(d(0), 500), Meal(d(0), 700), Meal(d(2), 2500), Meal(d(9), 9999))
        val days = dailyKcal(meals, today, 7)
        assertEquals(7, days.size)
        assertEquals(d(6), days.first().date)
        assertEquals(1200, days.last().kcal)
        val s = kcalSummary(days, today, goal = 2000)
        assertEquals(1200, s.today)
        assertEquals(2, s.loggedDays)
        assertEquals(1850, s.avgLogged)
        assertEquals(1, s.daysOverGoal)
    }

    @Test fun selfies() {
        val dates = setOf(d(1), d(2), d(3), d(5))
        assertEquals(3, selfieStreak(dates, today))
        assertEquals(4, selfieStreak(dates + today, today))
        assertEquals(0, selfieStreak(setOf(d(3)), today))
        val all = (0L..120L).map { d(it) }
        assertEquals(30, timelapseDates(all, today, TimelapsePeriod.Month).size)
        assertEquals(91, timelapseDates(all, today, TimelapsePeriod.Quarter).size)
        assertEquals(d(29), timelapseDates(all, today, TimelapsePeriod.Month).first())
        assertEquals(91_000L, timelapseLengthMs(91))
    }
}
