package com.z1makoff.sport.core

import java.time.LocalDate
import kotlin.math.roundToInt

/*
 * «Тело»: body weight once a day, food calories per meal, and a 1-second selfie
 * clip per day that is glued into a timelapse. Pure logic, no Android here.
 */

data class WeightPoint(val date: LocalDate, val kg: Double)

data class WeightSummary(
    val latest: WeightPoint?,
    /**
     * Latest minus the weight about 7 / 30 days before it: the closest entry on or before that day,
     * but no older than twice the period — a weigh-in from months ago is not "this week's" change.
     */
    val change7: Double?,
    val change30: Double?,
    /** Latest minus the very first entry. */
    val changeAll: Double?,
    val first: WeightPoint?,
    val min: WeightPoint?,
    val max: WeightPoint?,
    /** Average of the entries of the last 7 days (counting from [today]). */
    val avg7: Double?,
)

/** Typed body weight in kg: "81,5" or "81.5". Null when empty or not a sane weight. */
fun parseBodyWeight(text: String): Double? {
    val v = text.trim().replace(',', '.').toDoubleOrNull() ?: return null
    return if (v in 20.0..400.0) v else null
}

/** "−0,4", "+1,2", "0" with one decimal; null when unknown. */
fun formatKgDelta(delta: Double?): String {
    if (delta == null) return "—"
    val r = (delta * 10).roundToInt() / 10.0
    if (r == 0.0) return "0"
    val abs = formatKg(kotlin.math.abs(r))
    return if (r > 0) "+$abs" else "−$abs"
}

/** Weight at or before [date]: the closest earlier entry. Points must be sorted by date. */
private fun weightOnOrBefore(sorted: List<WeightPoint>, date: LocalDate): WeightPoint? =
    sorted.lastOrNull { !it.date.isAfter(date) }

fun weightSummary(points: List<WeightPoint>, today: LocalDate): WeightSummary {
    val sorted = points.sortedBy { it.date }
    val latest = sorted.lastOrNull() ?: return WeightSummary(null, null, null, null, null, null, null, null)
    fun changeSince(days: Long): Double? {
        val ref = weightOnOrBefore(sorted, latest.date.minusDays(days)) ?: return null
        if (ref.date.isBefore(latest.date.minusDays(days * 2))) return null
        return latest.kg - ref.kg
    }
    val week = sorted.filter { !it.date.isBefore(today.minusDays(6)) && !it.date.isAfter(today) }
    return WeightSummary(
        latest = latest,
        change7 = changeSince(7),
        change30 = changeSince(30),
        changeAll = if (sorted.size > 1) latest.kg - sorted.first().kg else null,
        first = if (sorted.size > 1) sorted.first() else null,
        min = sorted.minByOrNull { it.kg },
        max = sorted.maxByOrNull { it.kg },
        avg7 = if (week.isEmpty()) null else week.sumOf { it.kg } / week.size,
    )
}

/**
 * Trend line: for each entry, the average of entries in the [window] days ending on it.
 * Smooths out the day-to-day water swings.
 */
fun movingAverage(points: List<WeightPoint>, window: Int = 7): List<WeightPoint> {
    val sorted = points.sortedBy { it.date }
    return sorted.map { p ->
        val from = p.date.minusDays((window - 1).toLong())
        val inWindow = sorted.filter { !it.date.isBefore(from) && !it.date.isAfter(p.date) }
        WeightPoint(p.date, inWindow.sumOf { it.kg } / inWindow.size)
    }
}

/** Entries in the last [days] days up to [today]; null days = all of them. */
fun <T> lastDays(items: List<T>, today: LocalDate, days: Int?, dateOf: (T) -> LocalDate): List<T> {
    if (days == null) return items
    val from = today.minusDays((days - 1).toLong())
    return items.filter { val d = dateOf(it); !d.isBefore(from) && !d.isAfter(today) }
}

/* ---------- Calories ---------- */

data class Meal(val date: LocalDate, val kcal: Int)

data class DayKcal(val date: LocalDate, val kcal: Int)

/** Calories per day for the [days] days ending on [today], oldest first; 0 for days with nothing. */
fun dailyKcal(meals: List<Meal>, today: LocalDate, days: Int): List<DayKcal> {
    val byDay = meals.groupBy { it.date }.mapValues { (_, m) -> m.sumOf { it.kcal } }
    return (days - 1 downTo 0).map { back ->
        val d = today.minusDays(back.toLong())
        DayKcal(d, byDay[d] ?: 0)
    }
}

data class KcalSummary(
    val today: Int,
    /** Average over the logged days only (days with 0 are "not logged", not "fasted"). */
    val avgLogged: Int?,
    val loggedDays: Int,
    val daysOverGoal: Int,
)

fun kcalSummary(days: List<DayKcal>, today: LocalDate, goal: Int?): KcalSummary {
    val logged = days.filter { it.kcal > 0 }
    return KcalSummary(
        today = days.firstOrNull { it.date == today }?.kcal ?: 0,
        avgLogged = if (logged.isEmpty()) null else (logged.sumOf { it.kcal }.toDouble() / logged.size).roundToInt(),
        loggedDays = logged.size,
        daysOverGoal = if (goal == null || goal <= 0) 0 else logged.count { it.kcal > goal },
    )
}

/** Typed calories: whole number 1..20000, or null. */
fun parseKcal(text: String): Int? = text.trim().toIntOrNull()?.takeIf { it in 1..20_000 }

/* ---------- Selfies & timelapse ---------- */

/** Recorded length of a daily clip and the part of it used in the timelapse (skips the start-up). */
const val SELFIE_RECORD_MS = 1_500L
const val SELFIE_CLIP_START_MS = 300L
const val SELFIE_CLIP_END_MS = 1_300L

/** How many days in a row there is a selfie, counting back from today (or yesterday if today is not done yet). */
fun selfieStreak(dates: Set<LocalDate>, today: LocalDate): Int {
    var d = if (today in dates) today else today.minusDays(1)
    var n = 0
    while (d in dates) { n++; d = d.minusDays(1) }
    return n
}

enum class TimelapsePeriod(val label: String, val days: Int?) {
    Month("30 дней", 30),
    Quarter("3 месяца", 91),
    All("Всё время", null),
}

/** Dates of the clips that go into a timelapse, oldest first. */
fun timelapseDates(dates: Collection<LocalDate>, today: LocalDate, period: TimelapsePeriod): List<LocalDate> =
    lastDays(dates.sorted(), today, period.days) { it }

/** Length of the finished timelapse in ms, one second-long clip per day. */
fun timelapseLengthMs(clips: Int): Long = clips * (SELFIE_CLIP_END_MS - SELFIE_CLIP_START_MS)

