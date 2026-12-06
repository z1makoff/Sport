package com.z1makoff.sport.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset

class ActivityCalendarTest {
    private val utc = ZoneOffset.UTC
    private fun millis(y: Int, m: Int, d: Int, h: Int = 12): Long =
        LocalDate.of(y, m, d).atTime(h, 0).toInstant(utc).toEpochMilli()

    @Test fun convertsTimestampsToUniqueLocalDates() {
        val dates = activeDatesFromMillis(
            listOf(
                millis(2026, 12, 1, 7),
                millis(2026, 12, 1, 21), // same day
                millis(2026, 12, 4, 18),
            ),
            utc,
        )
        assertEquals(setOf(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 4)), dates)
    }

    @Test fun computesAllDayStatuses() {
        val today = LocalDate.of(2026, 12, 6)
        val active = setOf(LocalDate.of(2026, 12, 2), LocalDate.of(2026, 12, 6))

        assertEquals(ActivityDayStatus.DONE, dayStatus(LocalDate.of(2026, 12, 2), today, active))
        assertEquals(ActivityDayStatus.MISSED, dayStatus(LocalDate.of(2026, 12, 3), today, active))
        assertEquals(ActivityDayStatus.DONE, dayStatus(today, today, active))
        assertEquals(ActivityDayStatus.TODAY_PENDING, dayStatus(today, today, emptySet()))
        assertEquals(ActivityDayStatus.FUTURE, dayStatus(LocalDate.of(2026, 12, 7), today, active))
    }

    @Test fun buildsMondayFirstGridForDecember2026() {
        val today = LocalDate.of(2026, 12, 6)
        val active = setOf(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 5))
        val grid = buildMonthGrid(YearMonth.of(2026, 12), today, active)

        assertEquals(5, grid.size)
        assertTrue(grid.all { it.size == 7 })
        // 2026-12-01 is Tuesday -> Monday slot is empty
        assertNull(grid[0][0])
        assertEquals(LocalDate.of(2026, 12, 1), grid[0][1]!!.date)
        assertEquals(ActivityDayStatus.DONE, grid[0][1]!!.status)
        assertEquals(ActivityDayStatus.MISSED, grid[0][2]!!.status)
        assertEquals(ActivityDayStatus.DONE, grid[0][5]!!.status)
        // Sunday 2026-12-06 is today without activity
        assertEquals(today, grid[0][6]!!.date)
        assertTrue(grid[0][6]!!.isToday)
        assertEquals(ActivityDayStatus.TODAY_PENDING, grid[0][6]!!.status)
        // 2026-12-07 is future
        assertFalse(grid[1][0]!!.isToday)
        assertEquals(ActivityDayStatus.FUTURE, grid[1][0]!!.status)
        // Last day is 31st
        val allDates = grid.flatten().filterNotNull().map { it.date }
        assertEquals(31, allDates.size)
        assertEquals(LocalDate.of(2026, 12, 31), allDates.last())
    }

    @Test fun handlesLeapFebruaryAndMonthSummary() {
        val today = LocalDate.of(2026, 12, 6)
        val active = setOf(LocalDate.of(2024, 2, 1), LocalDate.of(2024, 2, 29))
        val grid = buildMonthGrid(YearMonth.of(2024, 2), today, active)
        assertEquals(29, grid.flatten().filterNotNull().size)

        val febSummary = monthSummary(YearMonth.of(2024, 2), today, active)
        assertEquals(MonthActivitySummary(doneCount = 2, missedCount = 27), febSummary)

        val decSummary = monthSummary(YearMonth.of(2026, 12), today, setOf(LocalDate.of(2026, 12, 2)))
        // Dec 1..5 are past (1 done, 4 missed); Dec 6 is today pending; Dec 7..31 future
        assertEquals(MonthActivitySummary(doneCount = 1, missedCount = 4), decSummary)
    }

    @Test fun formatsMonthTitlesInRussian() {
        assertEquals("Декабрь 2026", formatMonthTitle(YearMonth.of(2026, 12)))
        assertEquals("Январь 2027", formatMonthTitle(YearMonth.of(2027, 1)))
    }

    @Test fun sumsStrengthAndRunTimeForDayAndMonth() {
        val records = listOf(
            // Dec 6: 1 hour strength + 15 min run = 1 h 15 min total
            ActivityRecord(ActivityKind.STRENGTH, "Push A", millis(2026, 12, 6, 17), 3_600_000L),
            ActivityRecord(ActivityKind.RUN, "Бег · 2.50 км", millis(2026, 12, 6, 18), 900_000L),
            // Dec 4: 10 min timed workout
            ActivityRecord(ActivityKind.TIMED, "Разминка", millis(2026, 12, 4, 9), 600_000L),
            // Nov 30: another month, must not enter Dec summary
            ActivityRecord(ActivityKind.RUN, "Бег · 5.00 км", millis(2026, 11, 30, 10), 1_500_000L),
            // Old notebook session with null duration: counts as active day, adds 0 ms
            ActivityRecord(ActivityKind.STRENGTH, "Pull", millis(2026, 12, 2, 18), null),
        )
        val byDate = groupActivitiesByDate(records, utc)
        assertEquals(setOf(
            LocalDate.of(2026, 12, 6),
            LocalDate.of(2026, 12, 4),
            LocalDate.of(2026, 12, 2),
            LocalDate.of(2026, 11, 30),
        ), byDate.keys)

        val dec6 = summarizeTime(byDate[LocalDate.of(2026, 12, 6)].orEmpty())
        assertEquals(4_500_000L, dec6.totalMs)
        assertEquals(3_600_000L, dec6.strengthMs)
        assertEquals(900_000L, dec6.runMs)
        assertEquals("1 ч 15 мин", formatDuration(dec6.totalMs))
        assertEquals("силовые 1 ч · бег 15 мин", formatTimeBreakdownParts(dec6))

        val decMonth = monthTimeBreakdown(YearMonth.of(2026, 12), byDate)
        assertEquals(5_100_000L, decMonth.totalMs)
        assertEquals(3_600_000L, decMonth.strengthMs)
        assertEquals(900_000L, decMonth.runMs)
        assertEquals(600_000L, decMonth.timedMs)

        // Week of Sunday 2026-12-06 is Monday 2026-11-30 .. Sunday 2026-12-06
        val weekRow = buildWeekRow(LocalDate.of(2026, 12, 6), LocalDate.of(2026, 12, 6), byDate.keys)
        assertEquals(7, weekRow.size)
        assertEquals(LocalDate.of(2026, 11, 30), weekRow.first().date)
        assertEquals(LocalDate.of(2026, 12, 6), weekRow.last().date)
        assertEquals(ActivityDayStatus.DONE, weekRow.first().status)
        assertEquals(ActivityDayStatus.MISSED, weekRow[1].status) // Dec 1

        val wkSummary = weekSummary(LocalDate.of(2026, 12, 6), LocalDate.of(2026, 12, 6), byDate.keys)
        assertEquals(MonthActivitySummary(doneCount = 4, missedCount = 3), wkSummary)

        val wkTime = weekTimeBreakdown(LocalDate.of(2026, 12, 6), byDate)
        // Includes Nov 30 (1.5M) + Dec 4 (0.6M) + Dec 6 (4.5M) = 6.6M
        assertEquals(6_600_000L, wkTime.totalMs)
    }
}
