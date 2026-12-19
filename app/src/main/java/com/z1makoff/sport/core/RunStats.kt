package com.z1makoff.sport.core

import java.util.Calendar
import java.util.TimeZone
import kotlin.math.roundToLong

/** One run, independent of Room so the math can be unit-tested on the JVM. */
data class RunData(val id: Long, val startedAt: Long, val durationMs: Long, val distanceM: Int)

/** Pace in ms per kilometre, or null when the distance is zero. */
fun paceMsPerKm(durationMs: Long, distanceM: Int): Long? =
    if (distanceM <= 0 || durationMs <= 0) null else (durationMs * 1000.0 / distanceM).roundToLong()

/** Speed in km/h, or null when the time is zero. */
fun speedKmh(durationMs: Long, distanceM: Int): Double? =
    if (durationMs <= 0 || distanceM <= 0) null else distanceM / 1000.0 / (durationMs / 3_600_000.0)

/** "5:32 /км". Seconds are rounded to the nearest one. */
fun formatPace(msPerKm: Long?): String {
    if (msPerKm == null) return "—"
    val totalSec = (msPerKm / 1000.0).roundToLong()
    return "%d:%02d /км".format(totalSec / 60, totalSec % 60)
}

/** "10.5 км/ч". */
fun formatSpeed(kmh: Double?): String = if (kmh == null) "—" else "%.1f км/ч".format(java.util.Locale.ROOT, kmh)

/** "5.25 км" for 5250 m, "0.80 км" for 800 m, "12.3 км" from 10 km up. */
fun formatKm(distanceM: Int): String {
    val km = distanceM / 1000.0
    return if (km >= 10) "%.1f км".format(java.util.Locale.ROOT, km) else "%.2f км".format(java.util.Locale.ROOT, km)
}

fun editableKm(distanceM: Int): String =
    java.math.BigDecimal.valueOf(distanceM.toLong(), 3).stripTrailingZeros().toPlainString()

/** Parses kilometres like "5", "5.25" or "5,25" into metres. Null when it is not a positive distance. */
fun parseKm(text: String): Int? {
    val km = text.trim().replace(',', '.').toDoubleOrNull() ?: return null
    if (!km.isFinite() || km <= 0 || km > 1000) return null
    return (km * 1000).roundToLong().toInt().takeIf { it > 0 }
}

data class RunTotals(
    val count: Int,
    val distanceM: Long,
    val durationMs: Long,
    /** Overall pace: total time / total distance. */
    val avgPaceMsPerKm: Long?,
    val avgDistanceM: Long,
    val longest: RunData?,
    val longestTime: RunData?,
    /** Fastest pace among runs of at least [MIN_PACE_DISTANCE_M], so a 100 m sprint does not win. */
    val fastest: RunData?,
)

const val MIN_PACE_DISTANCE_M = 1000

fun runTotals(runs: List<RunData>): RunTotals {
    val dist = runs.sumOf { it.distanceM.toLong() }
    val time = runs.sumOf { it.durationMs }
    val byOrder = compareBy<RunData> { it.startedAt }.thenBy { it.id }
    return RunTotals(
        count = runs.size,
        distanceM = dist,
        durationMs = time,
        avgPaceMsPerKm = if (dist > 0) (time * 1000.0 / dist).roundToLong() else null,
        avgDistanceM = if (runs.isEmpty()) 0 else dist / runs.size,
        // On a tie the earlier run keeps the best.
        longest = runs.sortedWith(byOrder).maxByOrNull { it.distanceM },
        longestTime = runs.sortedWith(byOrder).maxByOrNull { it.durationMs },
        fastest = runs.filter { it.distanceM >= MIN_PACE_DISTANCE_M }
            .sortedWith(byOrder)
            .minByOrNull { paceMsPerKm(it.durationMs, it.distanceM)!! },
    )
}

/** Ids of runs that set a new best pace (≥ 1 km) at the moment they were made, in time order. */
fun paceRecordIds(runs: List<RunData>): Set<Long> {
    var best = Long.MAX_VALUE
    return runs.filter { it.distanceM >= MIN_PACE_DISTANCE_M }
        .sortedWith(compareBy<RunData> { it.startedAt }.thenBy { it.id })
        .mapNotNull { r ->
            val p = paceMsPerKm(r.durationMs, r.distanceM)!!
            if (p < best) { best = p; r.id } else null
        }.toSet()
}

fun tomorrowStart(now: Long, tz: TimeZone = TimeZone.getDefault()): Long {
    val zone = tz.toZoneId()
    return java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate().plusDays(1)
        .atStartOfDay(zone).toInstant().toEpochMilli()
}

/** Distance per calendar week (Monday first), oldest first, through today's local date. */
fun weeklyDistanceM(runs: List<RunData>, now: Long, weeks: Int, tz: TimeZone = TimeZone.getDefault()): List<Long> {
    val starts = weekStarts(now, weeks, tz)
    val result = LongArray(weeks)
    val tomorrow = tomorrowStart(now, tz)
    for (r in runs) {
        if (r.startedAt >= tomorrow) continue
        val i = starts.indexOfLast { r.startedAt >= it }
        if (i >= 0) result[i] += r.distanceM.toLong()
    }
    return result.toList()
}

/** Start (Monday 00:00) of each of the last [weeks] weeks, oldest first. */
fun weekStarts(now: Long, weeks: Int, tz: TimeZone = TimeZone.getDefault()): List<Long> {
    val c = Calendar.getInstance(tz).apply {
        timeInMillis = now
        firstDayOfWeek = Calendar.MONDAY
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        while (get(Calendar.DAY_OF_WEEK) != Calendar.MONDAY) add(Calendar.DAY_OF_MONTH, -1)
    }
    val list = ArrayList<Long>(weeks)
    for (i in 0 until weeks) {
        list.add(0, c.timeInMillis)
        c.add(Calendar.WEEK_OF_YEAR, -1)
    }
    return list
}

/** Compares the last [days] days with the [days] before them. */
data class Trend(val recentDistanceM: Long, val previousDistanceM: Long, val recentPace: Long?, val previousPace: Long?)

fun trend(runs: List<RunData>, now: Long, days: Int = 30): Trend {
    val span = days * DAY_MS
    val recent = runs.filter { it.startedAt in (now - span + 1)..now }
    val prev = runs.filter { it.startedAt in (now - 2 * span + 1)..(now - span) }
    fun pace(l: List<RunData>): Long? {
        val d = l.sumOf { it.distanceM.toLong() }
        return if (d > 0) (l.sumOf { it.durationMs } * 1000.0 / d).roundToLong() else null
    }
    return Trend(recent.sumOf { it.distanceM.toLong() }, prev.sumOf { it.distanceM.toLong() }, pace(recent), pace(prev))
}

private const val HOUR_MS = 3_600_000L
private const val DAY_MS = 24 * HOUR_MS
