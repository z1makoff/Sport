package com.z1makoff.sport.core

import java.util.Calendar

/**
 * Strength days: exercises written like "6×4 70 кг" (6 reps, 4 sets, 70 kg).
 * "Макс" (an M on paper) means as many reps as possible; no weight means body weight.
 */

/** Reps of each set, stored as "8,8,8,5"; an empty slot is a set not done yet. */
fun parseReps(csv: String): List<Int?> =
    if (csv.isBlank()) emptyList() else csv.split(',').map { it.trim().toIntOrNull() }

fun formatReps(reps: List<Int?>): String = reps.joinToString(",") { it?.toString() ?: "" }

/** "8, 8, 8, 5" for display, skipping sets that were not done. */
fun repsSummary(csv: String): String = parseReps(csv).filterNotNull().joinToString(", ")

fun planLabel(targetReps: Int?, sets: Int): String =
    "${targetReps?.toString() ?: "макс"} × $sets"

fun formatKg(kg: Double): String {
    val r = Math.round(kg * 100) / 100.0
    return if (r == Math.floor(r)) r.toLong().toString() else r.toString().replace('.', ',')
}

fun formatWeight(kg: Double?): String = if (kg == null) "свой вес" else "${formatKg(kg)} кг"

/** Weight typed by the user; blank means body weight (null). Returns false when unreadable. */
fun parseWeight(text: String): Pair<Boolean, Double?> {
    val t = text.trim().replace(',', '.')
    if (t.isEmpty()) return true to null
    val v = t.toDoubleOrNull() ?: return false to null
    return if (v < 0 || v > 1000) false to null else true to v
}

/** All planned sets done with at least the planned reps: time to add weight. */
fun planBeaten(targetReps: Int?, sets: Int, reps: List<Int?>): Boolean {
    if (targetReps == null || reps.size < sets) return false
    return reps.take(sets).all { it != null && it >= targetReps }
}

/** "без отдыха", "45 сек", "1 мин", "1:30", "3 мин". */
fun formatRest(restSec: Int): String {
    val s = restSec.coerceAtLeast(0)
    if (s == 0) return "без отдыха"
    if (s < 60) return "$s сек"
    val min = s / 60
    val rem = s % 60
    return if (rem == 0) "$min мин" else "%d:%02d".format(min, rem)
}

/** Human-readable workout duration: "45 сек", "15 мин", "1 ч", "1 ч 15 мин". */
fun formatDuration(durationMs: Long): String {
    val totalSec = durationMs.coerceAtLeast(0L) / 1000L
    if (totalSec < 60L) return "$totalSec сек"
    val totalMin = totalSec / 60L
    val h = totalMin / 60L
    val m = totalMin % 60L
    return when {
        h == 0L -> "$m мин"
        m == 0L -> "$h ч"
        else -> "$h ч $m мин"
    }
}

fun sessionDurationMs(startedAt: Long, finishedAt: Long): Long =
    (finishedAt - startedAt).coerceAtLeast(0L)

/** Label for the next set after resting, e.g. "подход 2 из 6" or "подходы выполнены". */
fun nextSetLabel(plannedSets: Int, filledSets: Int): String = when {
    plannedSets <= 0 -> "следующий подход"
    filledSets >= plannedSets -> "все $plannedSets подх. выполнены"
    else -> "подход ${filledSets + 1} из $plannedSets"
}

/**
 * Default reps pre-filled for a set from the previous workout, falling back to
 * the last recorded set, planned target reps, or 10 for open-ended ("макс") exercises.
 */
fun defaultRepsForSet(setIndex: Int, lastReps: List<Int?>, targetReps: Int?): Int =
    lastReps.getOrNull(setIndex)
        ?: lastReps.filterNotNull().lastOrNull()
        ?: targetReps
        ?: 10

/** New end of a rest after "−30" / "+30": counts from now if it already ended, and never ends in the past. */
fun adjustedRestEnd(endAtMs: Long, nowMs: Long, deltaSec: Int): Long =
    (maxOf(endAtMs, nowMs) + deltaSec * 1000L).coerceAtLeast(nowMs + 1000L)

/** What to do after resting: the next set of this exercise, or the next exercise with sets left; null = all done. */
fun restHint(sets: Int, filled: Int, nextExercise: String?): String? = when {
    filled < sets -> nextSetLabel(sets, filled)
    nextExercise != null -> "дальше: $nextExercise"
    else -> null
}

/** One exercise from a finished workout, for finding records. */
data class LiftResult(val name: String, val weightKg: Double?, val totalReps: Int)

/** How the reps done so far compare with earlier workouts. */
sealed interface RecordState {
    /** The exercise was never done before. */
    data object FirstTime : RecordState
    /** Done before, but always lighter. */
    data object NewWeight : RecordState
    /** [best] reps in total is the record at this weight; [left] more to beat it, 0 = beaten. */
    data class Chase(val best: Int, val left: Int) : RecordState
}

/**
 * The record is the most reps in one workout with this weight or a heavier one
 * (body weight counts as 0 kg added).
 */
fun recordState(history: List<LiftResult>, name: String, weightKg: Double?, totalReps: Int): RecordState {
    val earlier = history.filter { it.name == name && it.totalReps > 0 }
    if (earlier.isEmpty()) return RecordState.FirstTime
    val best = earlier.filter { (it.weightKg ?: 0.0) >= (weightKg ?: 0.0) }.maxOfOrNull { it.totalReps }
        ?: return RecordState.NewWeight
    return RecordState.Chase(best, (best + 1 - totalReps).coerceAtLeast(0))
}

/** Next weight for "−" / "+": 2.5 kg steps from 20 kg up, 1 kg below; under 1 kg is body weight (null). */
fun stepWeight(kg: Double?, up: Boolean): Double? {
    val w = kg ?: 0.0
    val step = if (w > 20.0 || (up && w >= 20.0)) 2.5 else 1.0
    val next = if (up) w + step else w - step
    return if (next < 1.0) null else next.coerceAtMost(1000.0)
}

/** "1 повтор", "3 повтора", "14 повторов". */
fun formatRepsCount(n: Int): String {
    val word = when {
        n % 100 in 11..14 -> "повторов"
        n % 10 == 1 -> "повтор"
        n % 10 in 2..4 -> "повтора"
        else -> "повторов"
    }
    return "$n $word"
}

/** Adjusts reps by [delta] (+1 / -1), starting from [defaultValue] when the set was not yet logged. */
fun stepReps(current: Int?, defaultValue: Int, delta: Int): Int =
    ((current ?: defaultValue) + delta).coerceIn(0, 999)

const val DEFAULT_REST_SEC = 120

data class SeedExercise(
    val name: String,
    val targetReps: Int?,
    val sets: Int,
    val weightKg: Double?,
    val restSec: Int = DEFAULT_REST_SEC,
)
data class SeedDay(val name: String, val note: String, val exercises: List<SeedExercise>)
data class SeedSession(
    val dayIndex: Int,
    val year: Int, val month: Int, val day: Int,
    val bodyWeightKg: Double?,
    /** Reps per exercise, same order as the day's exercises. */
    val reps: List<String>,
    val exercises: List<SeedExercise> = legacyPlans[dayIndex].exercises,
)

val LEG_DAY = SeedDay("Leg Day", "Squats and Deadlifts", listOf(
    SeedExercise("Squats", 10, 4, 70.0),
    SeedExercise("Split Squats", 6, 3, 45.0),
    SeedExercise("Deadlifts", 10, 4, 75.0),
))

private val legacyPlans: List<SeedDay> = listOf(
    SeedDay(
        "Push Day", "Incline Bench Press",
        listOf(
            SeedExercise("Incline Bench Press", 6, 4, 70.0, restSec = 180),
            SeedExercise("Dips", null, 3, null, restSec = 120),
            SeedExercise("Lateral Raises", null, 3, 8.0, restSec = 60),
            SeedExercise("Push-Ups", null, 2, null, restSec = 90),
            SeedExercise("Toes to Bar", null, 3, null, restSec = 90),
        ),
    ),
    SeedDay(
        "Pull Day", "Back and Biceps",
        listOf(
            SeedExercise("Pull-Ups", 6, 4, 20.0, restSec = 180),
            SeedExercise("Lateral Raises", null, 3, 8.0, restSec = 60),
            SeedExercise("Bent-Over Rows", 8, 3, 60.0, restSec = 120),
            SeedExercise("Chin-Ups", null, 3, null, restSec = 120),
            SeedExercise("Overhead Press", 6, 3, 55.0, restSec = 180),
            SeedExercise("Hammer Curls", 12, 3, 10.0, restSec = 60),
        ),
    ),
    SeedDay(
        "Push Day", "Bench Press",
        listOf(
            SeedExercise("Bench Press", 6, 4, 80.0, restSec = 180),
            SeedExercise("Dips", null, 3, null, restSec = 120),
            SeedExercise("Lateral Raises", null, 3, 10.0, restSec = 60),
            SeedExercise("Push-Ups", null, 2, null, restSec = 90),
            SeedExercise("Toes to Bar", null, 3, null, restSec = 90),
            SeedExercise("Pull-Ups", 10, 3, null, restSec = 180),
        ),
    ),
)

val STRENGTH_SEED = listOf(
    legacyPlans[0].copy(exercises = legacyPlans[0].exercises.map {
        if (it.name == "Dips") it.copy(weightKg = 20.0) else it
    }),
    legacyPlans[1].copy(exercises = legacyPlans[1].exercises.map {
        if (it.name == "Pull-Ups") it.copy(targetReps = 7) else it
    }),
    LEG_DAY,
)

/** ILJA's column from the notebook (days 214–216), so "last time" is filled from day one. */
val STRENGTH_SEED_HISTORY: List<SeedSession> = listOf(
    SeedSession(0, 2026, 8, 23, 79.0, listOf("8,8,8,5", "25,20,14", "12,12,10", "21,15", "15,10,10")),
    SeedSession(1, 2026, 8, 25, 80.0, listOf("7,7,7,6", "15,12,11", "10,8,8", "9,5,5", "8,8,8", "20,20")),
    // Keep the original notebook session independent of the updated Push B plan.
    SeedSession(2, 2026, 9, 4, 82.0, listOf("7,7,7,7", "13,11,7", "12,12,12", "22,15", "13,12,12"),
        exercises = listOf(
            SeedExercise("Bench Press", 6, 4, 70.0, 180),
            SeedExercise("Dips", null, 3, 20.0, 120),
            SeedExercise("Lateral Raises", null, 3, 8.0, 60),
            SeedExercise("Push-Ups", null, 2, null, 90),
            SeedExercise("Toes to Bar", null, 3, null, 90),
        )),
    SeedSession(2, 2026, 12, 10, null, listOf("8,8,8,8", "12,10,10", "15,12,10", "20,14", "10,10,6", "12,10,7")),
)

fun SeedSession.millis(): Long = Calendar.getInstance().apply {
    clear(); set(year, month - 1, day, 18, 0)
}.timeInMillis
