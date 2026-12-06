package com.z1makoff.sport.core

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

enum class ActivityDayStatus {
    DONE,
    MISSED,
    TODAY_PENDING,
    FUTURE,
}

data class CalendarDayCell(
    val date: LocalDate,
    val status: ActivityDayStatus,
    val isToday: Boolean,
)

data class MonthActivitySummary(
    val doneCount: Int,
    val missedCount: Int,
)

/** Converts event timestamps (millis) into the set of calendar dates in [zone]. */
fun activeDatesFromMillis(
    timestamps: Iterable<Long>,
    zone: ZoneId = ZoneId.systemDefault(),
): Set<LocalDate> = timestamps.mapTo(HashSet()) { millis ->
    Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
}

/**
 * Status of a calendar day:
 * - any recorded workout or run -> DONE (green check),
 * - past day without activity -> MISSED (red cross),
 * - today without activity yet -> TODAY_PENDING (still in progress),
 * - future day -> FUTURE.
 */
fun dayStatus(
    date: LocalDate,
    today: LocalDate,
    activeDates: Set<LocalDate>,
): ActivityDayStatus = when {
    date in activeDates -> ActivityDayStatus.DONE
    date.isBefore(today) -> ActivityDayStatus.MISSED
    date == today -> ActivityDayStatus.TODAY_PENDING
    else -> ActivityDayStatus.FUTURE
}

/**
 * Builds Monday-first calendar rows (each row has exactly 7 slots; null = padding outside the month).
 */
fun buildMonthGrid(
    month: YearMonth,
    today: LocalDate,
    activeDates: Set<LocalDate>,
): List<List<CalendarDayCell?>> {
    val firstDay = month.atDay(1)
    val leadingEmpty = firstDay.dayOfWeek.value - 1 // Monday = 1 -> 0 leading blanks
    val daysInMonth = month.lengthOfMonth()
    val cells = ArrayList<CalendarDayCell?>(leadingEmpty + daysInMonth + 6)
    repeat(leadingEmpty) { cells.add(null) }
    for (day in 1..daysInMonth) {
        val date = month.atDay(day)
        cells.add(
            CalendarDayCell(
                date = date,
                status = dayStatus(date, today, activeDates),
                isToday = date == today,
            )
        )
    }
    while (cells.size % 7 != 0) {
        cells.add(null)
    }
    return cells.chunked(7)
}

fun monthSummary(
    month: YearMonth,
    today: LocalDate,
    activeDates: Set<LocalDate>,
): MonthActivitySummary {
    var done = 0
    var missed = 0
    for (day in 1..month.lengthOfMonth()) {
        when (dayStatus(month.atDay(day), today, activeDates)) {
            ActivityDayStatus.DONE -> done++
            ActivityDayStatus.MISSED -> missed++
            ActivityDayStatus.TODAY_PENDING, ActivityDayStatus.FUTURE -> Unit
        }
    }
    return MonthActivitySummary(doneCount = done, missedCount = missed)
}

private val MONTH_NAMES_RU = arrayOf(
    "Январь", "Февраль", "Март", "Апрель", "Май", "Июнь",
    "Июль", "Август", "Сентябрь", "Октябрь", "Ноябрь", "Декабрь",
)

fun formatMonthTitle(month: YearMonth): String =
    "${MONTH_NAMES_RU[month.monthValue - 1]} ${month.year}"
