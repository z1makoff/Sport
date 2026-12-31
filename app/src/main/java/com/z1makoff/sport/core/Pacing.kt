package com.z1makoff.sport.core

import kotlin.math.floor
import kotlin.math.roundToLong
import kotlin.math.sqrt

/*
 * Beating a timed record (research topic 3): an even "ghost" instead of the old splits.
 * If the record was set with a fast start and a slump, chasing its splits repeats the same
 * mistake. The plan keeps the record's shape only as much as it was even, and aims a bit faster
 * overall. Times are in ms.
 */

/** Round durations from the cumulative split of every step; null when they do not fit. */
fun roundDurations(cumulative: List<Long>, stepsPerRound: Int): List<Long>? {
    if (stepsPerRound <= 0 || cumulative.isEmpty() || cumulative.size % stepsPerRound != 0) return null
    val ends = (stepsPerRound - 1 until cumulative.size step stepsPerRound).map { cumulative[it] }
    return ends.mapIndexed { i, e -> e - (if (i == 0) 0L else ends[i - 1]) }
}

/** How even the rounds were: CV (spread, %) and FI (slowest later round vs the first, %). */
data class PaceStats(val cvPct: Double, val fiPct: Double)

/** Needs 3+ rounds. */
fun paceStats(rounds: List<Long>): PaceStats? {
    if (rounds.size < 3 || rounds.any { it <= 0 }) return null
    val mean = rounds.average()
    val sd = sqrt(rounds.sumOf { (it - mean) * (it - mean) } / (rounds.size - 1))
    val fi = (rounds.drop(1).max() - rounds.first()).toDouble() / rounds.first() * 100
    return PaceStats(sd / mean * 100, fi)
}

/** How strongly to even out the record: 0.30 already even, 0.55 some drift, 0.75 a slump. */
fun smoothing(stats: PaceStats): Double = when {
    stats.cvPct > 8 || stats.fiPct > 15 -> 0.75
    stats.cvPct > 4 || stats.fiPct > 8 -> 0.55
    else -> 0.30
}

/**
 * The reference shape for N rounds (sum = N): short workouts (≤10 min) a soft reverse J,
 * medium (10–20 min) a held start and a finish, long (>20 min) a calm start and a strong finish.
 */
fun referenceWeights(n: Int, totalMs: Long): List<Double> {
    val min = totalMs / 60_000.0
    val five = when {
        min <= 10 -> listOf(0.975, 1.000, 1.015, 1.020, 0.990)
        min <= 20 -> listOf(0.995, 1.005, 1.010, 1.010, 0.980)
        else -> listOf(1.010, 1.005, 1.005, 1.005, 0.975)
    }
    if (n == 5) return five
    if (n < 3) return List(n) { 1.0 }
    val first = five.first(); val last = five.last()
    val mid = (n - first - last) / (n - 2)
    return listOf(first) + List(n - 2) { mid } + last
}

enum class PbGoalMode { OneSecond, Buffer }

/** How much faster than the record to aim: 1 s, or a 1% buffer (at least 5 s, at most 2%). */
fun goalDeltaMs(recordMs: Long, mode: PbGoalMode): Long = when (mode) {
    PbGoalMode.OneSecond -> 1000L
    PbGoalMode.Buffer -> maxOf(5000L, recordMs / 100).coerceAtMost(recordMs / 50).coerceAtLeast(1000L)
}

/** Today's goal for a record and a mode. */
fun goalFor(recordMs: Long?, mode: PbGoalMode): Long? =
    recordMs?.let { (it - goalDeltaMs(it, mode)).coerceAtLeast(1000) }

/** Rounds [parts] (summing to [total] as doubles) to whole seconds that add up exactly to [total] rounded. */
private fun wholeSeconds(parts: List<Double>, total: Long): List<Long> {
    val sec = parts.map { it / 1000 }
    val target = (total / 1000.0).roundToLong()
    val floors = sec.map { floor(it).toLong() }
    var left = target - floors.sum()
    val order = sec.indices.sortedByDescending { sec[it] - floors[it] }
    val out = floors.toMutableList()
    for (i in order) { if (left <= 0) break; out[i]++; left-- }
    return out.map { it * 1000 }
}

/**
 * Target time of each round: the record's shape blended with the reference shape
 * (w = (1−α)·t/mean + α·w*), scaled to [goalMs], in whole seconds that add up to the goal.
 */
fun targetRounds(recordRounds: List<Long>, goalMs: Long): List<Long>? {
    val stats = paceStats(recordRounds) ?: return null
    val n = recordRounds.size
    val total = recordRounds.sum()
    val mean = total.toDouble() / n
    val alpha = smoothing(stats)
    val ref = referenceWeights(n, total)
    val perRound = goalMs.toDouble() / n
    val parts = recordRounds.indices.map { ((1 - alpha) * recordRounds[it] / mean + alpha * ref[it]) * perRound }
    return wholeSeconds(parts, goalMs)
}

/**
 * Cumulative target for every step: each round's target split between its steps the way the
 * record split that round. Null when the record has no splits for every step.
 */
fun targetSplits(recordCumulative: List<Long>, stepsPerRound: Int, rounds: List<Long>): List<Long>? {
    val recRounds = roundDurations(recordCumulative, stepsPerRound) ?: return null
    if (recRounds.size != rounds.size) return null
    val out = ArrayList<Long>(recordCumulative.size)
    var roundStart = 0L
    var recStart = 0L
    for (r in rounds.indices) {
        for (s in 0 until stepsPerRound) {
            val i = r * stepsPerRound + s
            val share = if (recRounds[r] > 0) (recordCumulative[i] - recStart).toDouble() / recRounds[r] else (s + 1.0) / stepsPerRound
            out.add(roundStart + (rounds[r] * share).roundToLong())
        }
        roundStart += rounds[r]
        recStart += recRounds[r]
        out[out.lastIndex] = roundStart
    }
    return out
}

/** After [done] rounds at [actualMs] in total: what is left of the goal, spread like the plan. */
fun rescaledRounds(targets: List<Long>, done: Int, actualMs: Long): List<Long> {
    val rest = targets.drop(done)
    if (rest.isEmpty()) return emptyList()
    val left = (targets.sum() - actualMs).coerceAtLeast(rest.size * 1000L)
    val planned = rest.sum().toDouble()
    return wholeSeconds(rest.map { it / planned * left }, left)
}

/* ---------- Cues during the workout ---------- */

/** First round more than 3% faster than planned: slow down, the record is won in the second half. */
fun tooFastStart(firstRoundMs: Long, targetFirstMs: Long): Boolean =
    targetFirstMs > 0 && firstRoundMs < targetFirstMs * 0.97

/** Into the last round between 10 s ahead and 5 s behind the plan: time for the finishing push. */
fun finishPush(actualMs: Long, plannedMs: Long): Boolean = actualMs - plannedMs in -10_000L..5_000L

/* ---------- After the workout ---------- */

/** "Раунды ровные", "провал после 1-го раунда (+28%)" and what to do next time. */
fun paceAdvice(rounds: List<Long>, nextTargets: List<Long>?): String? {
    val s = paceStats(rounds) ?: return null
    val cv = "%.0f".format(s.cvPct)
    val fi = "%.0f".format(s.fiPct)
    val first = nextTargets?.firstOrNull()?.let { " В следующий раз первый раунд не быстрее ${formatTime(it)}." } ?: ""
    return when {
        s.cvPct > 8 || s.fiPct > 15 -> "Раунды неровные (разброс $cv%), провал после 1-го (+$fi%). Начни спокойнее, дели отжимания и подтягивания до отказа.$first"
        s.cvPct > 4 || s.fiPct > 8 -> "Есть дрейф (разброс $cv%, замедление +$fi%). Ровнее первые раунды дадут 1–3%.$first"
        else -> "Раунды ровные (разброс $cv%). Дальше секунды — в переходах и форме."
    }
}


/* ---------- When to try again (topic 3) ---------- */

private const val DAY_MS = 24L * 3600 * 1000

/** Weeks between real record attempts by length: ≤10 min 3, ≤20 min 4, more 8; 1–2 after a slump. */
fun daysBetweenAttempts(recordMs: Long, fiPct: Double?): Int = when {
    fiPct != null && fiPct > 15 -> 10
    recordMs <= 10 * 60_000L -> 21
    recordMs <= 20 * 60_000L -> 28
    else -> 56
}

/** A real attempt: within 2% of the record at that time. */
fun isRealAttempt(totalMs: Long, recordMs: Long): Boolean = totalMs <= recordMs * 1.02

/** When the next record attempt makes sense; null = any time. */
fun nextAttemptAt(lastRealAttemptAt: Long?, recordMs: Long?, fiPct: Double?): Long? {
    if (lastRealAttemptAt == null || recordMs == null) return null
    return lastRealAttemptAt + daysBetweenAttempts(recordMs, fiPct) * DAY_MS
}
