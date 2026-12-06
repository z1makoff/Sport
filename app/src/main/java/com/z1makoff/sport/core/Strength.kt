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

data class SeedExercise(val name: String, val targetReps: Int?, val sets: Int, val weightKg: Double?)
data class SeedDay(val name: String, val note: String, val exercises: List<SeedExercise>)
data class SeedSession(
    val dayIndex: Int,
    val year: Int, val month: Int, val day: Int,
    val bodyWeightKg: Double?,
    /** Reps per exercise, same order as the day's exercises. */
    val reps: List<String>,
)

/** ILJA's three days from the paper notebook. */
val STRENGTH_SEED: List<SeedDay> = listOf(
    SeedDay(
        "Push A", "Наклонная скамья",
        listOf(
            SeedExercise("Жим на наклонной скамье", 6, 4, 70.0),
            SeedExercise("Брусья", null, 3, null),
            SeedExercise("Махи в стороны", null, 3, 8.0),
            SeedExercise("Отжимания", null, 2, null),
            SeedExercise("Подъём ног к перекладине", null, 3, null),
        ),
    ),
    SeedDay(
        "Pull", "Спина и бицепс",
        listOf(
            SeedExercise("Подтягивания", 6, 4, 20.0),
            SeedExercise("Махи в стороны", null, 3, 8.0),
            SeedExercise("Тяга в наклоне", 8, 3, 60.0),
            SeedExercise("Подтягивания обратным хватом", null, 3, null),
            SeedExercise("Жим стоя", 6, 3, 55.0),
            SeedExercise("Молотки", 12, 3, 10.0),
        ),
    ),
    SeedDay(
        "Push B", "Жим лёжа",
        listOf(
            SeedExercise("Жим лёжа", 6, 4, 70.0),
            SeedExercise("Брусья", null, 3, 20.0),
            SeedExercise("Махи в стороны", null, 3, 8.0),
            SeedExercise("Отжимания", null, 2, null),
            SeedExercise("Подъём ног к перекладине", null, 3, null),
        ),
    ),
)

/** ILJA's column from the notebook (days 214–216), so "last time" is filled from day one. */
val STRENGTH_SEED_HISTORY: List<SeedSession> = listOf(
    SeedSession(0, 2026, 8, 23, 79.0, listOf("8,8,8,5", "25,20,14", "12,12,10", "21,15", "15,10,10")),
    SeedSession(1, 2026, 8, 25, 80.0, listOf("7,7,7,6", "15,12,11", "10,8,8", "9,5,5", "8,8,8", "20,20")),
    SeedSession(2, 2026, 9, 4, 82.0, listOf("7,7,7,7", "13,11,7", "12,12,12", "22,15", "13,12,12")),
)

fun SeedSession.millis(): Long = Calendar.getInstance().apply {
    clear(); set(year, month - 1, day, 18, 0)
}.timeInMillis
