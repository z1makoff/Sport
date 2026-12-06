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

enum class ActivityKind {
    STRENGTH,
    RUN,
    TIMED,
}

data class ActivityRecord(
    val kind: ActivityKind,
    val title: String,
    val startedAt: Long,
    val durationMs: Long?,
)

data class TimeBreakdown(
    val strengthMs: Long = 0L,
    val runMs: Long = 0L,
    val timedMs: Long = 0L,
) {
    val totalMs: Long get() = strengthMs + runMs + timedMs
}

fun groupActivitiesByDate(
    records: Iterable<ActivityRecord>,
    zone: ZoneId = ZoneId.systemDefault(),
): Map<LocalDate, List<ActivityRecord>> {
    val result = LinkedHashMap<LocalDate, MutableList<ActivityRecord>>()
    for (r in records) {
        val date = Instant.ofEpochMilli(r.startedAt).atZone(zone).toLocalDate()
        result.getOrPut(date) { ArrayList() }.add(r)
    }
    return result
}

fun summarizeTime(records: Iterable<ActivityRecord>): TimeBreakdown {
    var strength = 0L
    var run = 0L
    var timed = 0L
    for (r in records) {
        val d = (r.durationMs ?: 0L).coerceAtLeast(0L)
        when (r.kind) {
            ActivityKind.STRENGTH -> strength += d
            ActivityKind.RUN -> run += d
            ActivityKind.TIMED -> timed += d
        }
    }
    return TimeBreakdown(strengthMs = strength, runMs = run, timedMs = timed)
}

fun monthTimeBreakdown(
    month: YearMonth,
    byDate: Map<LocalDate, List<ActivityRecord>>,
): TimeBreakdown {
    val monthRecords = ArrayList<ActivityRecord>()
    for ((date, list) in byDate) {
        if (YearMonth.from(date) == month) monthRecords.addAll(list)
    }
    return summarizeTime(monthRecords)
}

/** Monday..Sunday row containing [anchorDate]. */
fun buildWeekRow(
    anchorDate: LocalDate,
    today: LocalDate,
    activeDates: Set<LocalDate>,
): List<CalendarDayCell> {
    val monday = anchorDate.minusDays((anchorDate.dayOfWeek.value - 1).toLong())
    return (0L..6L).map { offset ->
        val date = monday.plusDays(offset)
        CalendarDayCell(
            date = date,
            status = dayStatus(date, today, activeDates),
            isToday = date == today,
        )
    }
}

fun weekSummary(
    anchorDate: LocalDate,
    today: LocalDate,
    activeDates: Set<LocalDate>,
): MonthActivitySummary {
    var done = 0
    var missed = 0
    for (cell in buildWeekRow(anchorDate, today, activeDates)) {
        when (cell.status) {
            ActivityDayStatus.DONE -> done++
            ActivityDayStatus.MISSED -> missed++
            ActivityDayStatus.TODAY_PENDING, ActivityDayStatus.FUTURE -> Unit
        }
    }
    return MonthActivitySummary(doneCount = done, missedCount = missed)
}

fun weekTimeBreakdown(
    anchorDate: LocalDate,
    byDate: Map<LocalDate, List<ActivityRecord>>,
): TimeBreakdown {
    val monday = anchorDate.minusDays((anchorDate.dayOfWeek.value - 1).toLong())
    val weekRecords = ArrayList<ActivityRecord>()
    for (offset in 0L..6L) {
        byDate[monday.plusDays(offset)]?.let { weekRecords.addAll(it) }
    }
    return summarizeTime(weekRecords)
}

/** Formats non-zero parts of a breakdown, e.g. "силовые 1 ч · бег 15 мин". */
fun formatTimeBreakdownParts(breakdown: TimeBreakdown): String {
    val parts = ArrayList<String>(3)
    if (breakdown.strengthMs > 0L) parts.add("силовые ${formatDuration(breakdown.strengthMs)}")
    if (breakdown.runMs > 0L) parts.add("бег ${formatDuration(breakdown.runMs)}")
    if (breakdown.timedMs > 0L) parts.add("на время ${formatDuration(breakdown.timedMs)}")
    return parts.joinToString(" · ")
}
