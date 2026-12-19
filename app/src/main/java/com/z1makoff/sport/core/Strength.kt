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
    val exercises: List<SeedExercise> = STRENGTH_SEED[dayIndex].exercises,
)

/** ILJA's three days from the paper notebook. */
val STRENGTH_SEED: List<SeedDay> = listOf(
    SeedDay(
        "Push A", "Наклонная скамья",
        listOf(
            SeedExercise("Жим на наклонной скамье", 6, 4, 70.0, restSec = 180),
            SeedExercise("Брусья", null, 3, null, restSec = 120),
            SeedExercise("Махи в стороны", null, 3, 8.0, restSec = 60),
            SeedExercise("Отжимания", null, 2, null, restSec = 90),
            SeedExercise("Подъём ног к перекладине", null, 3, null, restSec = 90),
        ),
    ),
    SeedDay(
        "Pull", "Спина и бицепс",
        listOf(
            SeedExercise("Подтягивания", 6, 4, 20.0, restSec = 180),
            SeedExercise("Махи в стороны", null, 3, 8.0, restSec = 60),
            SeedExercise("Тяга в наклоне", 8, 3, 60.0, restSec = 120),
            SeedExercise("Подтягивания обратным хватом", null, 3, null, restSec = 120),
            SeedExercise("Жим стоя", 6, 3, 55.0, restSec = 180),
            SeedExercise("Молотки", 12, 3, 10.0, restSec = 60),
        ),
    ),
    SeedDay(
        "Push B", "Жим лёжа",
        listOf(
            SeedExercise("Жим лёжа", 6, 4, 80.0, restSec = 180),
            SeedExercise("Брусья", null, 3, null, restSec = 120),
            SeedExercise("Махи в стороны", null, 3, 10.0, restSec = 60),
            SeedExercise("Отжимания", null, 2, null, restSec = 90),
            SeedExercise("Подъём ног к перекладине", null, 3, null, restSec = 90),
            SeedExercise("Подтягивания", 10, 3, null, restSec = 180),
        ),
    ),
)

/** ILJA's column from the notebook (days 214–216), so "last time" is filled from day one. */
val STRENGTH_SEED_HISTORY: List<SeedSession> = listOf(
    SeedSession(0, 2026, 8, 23, 79.0, listOf("8,8,8,5", "25,20,14", "12,12,10", "21,15", "15,10,10")),
    SeedSession(1, 2026, 8, 25, 80.0, listOf("7,7,7,6", "15,12,11", "10,8,8", "9,5,5", "8,8,8", "20,20")),
    // Keep the original notebook session independent of the updated Push B plan.
    SeedSession(2, 2026, 9, 4, 82.0, listOf("7,7,7,7", "13,11,7", "12,12,12", "22,15", "13,12,12"),
        exercises = listOf(
            SeedExercise("Жим лёжа", 6, 4, 70.0, 180),
            SeedExercise("Брусья", null, 3, 20.0, 120),
            SeedExercise("Махи в стороны", null, 3, 8.0, 60),
            SeedExercise("Отжимания", null, 2, null, 90),
            SeedExercise("Подъём ног к перекладине", null, 3, null, 90),
        )),
    SeedSession(2, 2026, 12, 10, null, listOf("8,8,8,8", "12,10,10", "15,12,10", "20,14", "10,10,6", "12,10,7")),
)

fun SeedSession.millis(): Long = Calendar.getInstance().apply {
    clear(); set(year, month - 1, day, 18, 0)
}.timeInMillis
