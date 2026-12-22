package com.z1makoff.sport.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StrengthTest {
    @Test fun reps() {
        assertEquals(listOf(8, 8, null, 5), parseReps("8,8,,5"))
        assertEquals(emptyList<Int?>(), parseReps(""))
        assertEquals("8,8,,5", formatReps(listOf(8, 8, null, 5)))
        assertEquals(",,", formatReps(listOf(null, null, null)))
        assertEquals(listOf(null, null, null), parseReps(",,"))
        assertEquals("8, 8, 5", repsSummary("8,8,,5"))
    }

    @Test fun labels() {
        assertEquals("6 × 4", planLabel(6, 4))
        assertEquals("макс × 3", planLabel(null, 3))
        assertEquals("70 кг", formatWeight(70.0))
        assertEquals("62,5 кг", formatWeight(62.5))
        assertEquals("свой вес", formatWeight(null))
    }

    @Test fun weights() {
        assertEquals(true to 62.5, parseWeight("62,5"))
        assertEquals(true to null, parseWeight(" "))
        assertFalse(parseWeight("abc").first)
    }

    @Test fun beaten() {
        assertTrue(planBeaten(6, 4, listOf(8, 8, 8, 6)))
        assertFalse(planBeaten(6, 4, listOf(8, 8, 8, 5)))
        assertFalse(planBeaten(6, 4, listOf(8, 8, 8)))
        assertFalse(planBeaten(null, 3, listOf(20, 20, 20)))
    }

    @Test fun seedHistoryMatchesDays() {
        for (s in STRENGTH_SEED_HISTORY) {
            assertEquals(s.exercises.size, s.reps.size)
        }
        val pushB = STRENGTH_SEED_HISTORY.last { it.dayIndex == 2 }
        assertEquals(listOf("Push Day", "Pull Day", "Leg Day"), STRENGTH_SEED.map { it.name })
        assertEquals(listOf("Incline Bench Press", "Pull-Ups", "Squats"), STRENGTH_SEED.map { it.exercises.first().name })
        assertEquals(listOf(5, 6, 3), STRENGTH_SEED.map { it.exercises.size })
        assertEquals(listOf(80.0, null, 10.0, null, null, null), pushB.exercises.map { it.weightKg })
        assertEquals(SeedExercise("Pull-Ups", 10, 3, null, 180), pushB.exercises.last())
        assertEquals("12,10,7", pushB.reps.last())
    }

    @Test fun restAndDurationFormatting() {
        assertEquals("без отдыха", formatRest(0))
        assertEquals("45 сек", formatRest(45))
        assertEquals("1 мин", formatRest(60))
        assertEquals("1:30", formatRest(90))
        assertEquals("2 мин", formatRest(120))
        assertEquals("3 мин", formatRest(180))

        assertEquals("35 сек", formatDuration(35_000L))
        assertEquals("15 мин", formatDuration(900_000L))
        assertEquals("1 ч", formatDuration(3_600_000L))
        assertEquals("1 ч 15 мин", formatDuration(4_500_000L))
        assertEquals(120_000L, sessionDurationMs(1_000_000L, 1_120_000L))
        assertEquals(0L, sessionDurationMs(2_000_000L, 1_000_000L))

        assertEquals("подход 1 из 6", nextSetLabel(6, 0))
        assertEquals("подход 2 из 6", nextSetLabel(6, 1))
        assertEquals("все 6 подх. выполнены", nextSetLabel(6, 6))

        assertEquals(8, defaultRepsForSet(0, listOf(8, 8, 8, 5), 6))
        assertEquals(5, defaultRepsForSet(3, listOf(8, 8, 8, 5), 6))
        assertEquals(5, defaultRepsForSet(4, listOf(8, 8, 8, 5), 6)) // extra set uses last done
        assertEquals(6, defaultRepsForSet(0, emptyList(), 6)) // no history uses target
        assertEquals(10, defaultRepsForSet(0, emptyList(), null)) // no history and "макс"

        assertEquals(9, stepReps(null, 8, +1))
        assertEquals(7, stepReps(null, 8, -1))
        assertEquals(0, stepReps(0, 8, -1))
        assertEquals(11, stepReps(10, 8, +1))
    }
}

class RestTest {
    @Test
    fun adjustsRestFromEndOrFromNow() {
        assertEquals(130_000L, adjustedRestEnd(endAtMs = 100_000L, nowMs = 50_000L, deltaSec = 30))
        assertEquals(51_000L, adjustedRestEnd(endAtMs = 60_000L, nowMs = 50_000L, deltaSec = -30))
        assertEquals(80_000L, adjustedRestEnd(endAtMs = 40_000L, nowMs = 50_000L, deltaSec = 30))
    }

    @Test
    fun hintsWhatComesAfterRest() {
        assertEquals("подход 2 из 4", restHint(4, 1, "Брусья"))
        assertEquals("дальше: Брусья", restHint(4, 4, "Брусья"))
        assertEquals(null, restHint(3, 3, null))
    }
}

class RecordTest {
    private val history = listOf(
        LiftResult("Жим", 70.0, 29),
        LiftResult("Жим", 72.5, 24),
        LiftResult("Жим", 60.0, 40),
        LiftResult("Брусья", null, 59),
    )

    @Test
    fun recordCountsSameOrHeavierWeight() {
        assertEquals(RecordState.Chase(29, 14), recordState(history, "Жим", 70.0, 16))
        assertEquals(RecordState.Chase(29, 0), recordState(history, "Жим", 70.0, 30))
        // More reps with a lighter weight is not a record for the heavier one.
        assertEquals(RecordState.Chase(24, 25), recordState(history, "Жим", 72.5, 0))
        assertEquals(RecordState.NewWeight, recordState(history, "Жим", 75.0, 5))
        assertEquals(RecordState.Chase(59, 1), recordState(history, "Брусья", null, 59))
        assertEquals(RecordState.FirstTime, recordState(history, "Молотки", 10.0, 0))
    }

    @Test
    fun weightSteps() {
        assertEquals(72.5, stepWeight(70.0, up = true)!!, 0.0)
        assertEquals(67.5, stepWeight(70.0, up = false)!!, 0.0)
        assertEquals(22.5, stepWeight(20.0, up = true)!!, 0.0)
        assertEquals(19.0, stepWeight(20.0, up = false)!!, 0.0)
        assertEquals(1.0, stepWeight(null, up = true)!!, 0.0)
        assertEquals(null, stepWeight(1.0, up = false))
        assertEquals(null, stepWeight(null, up = false))
    }

    @Test
    fun repsWords() {
        assertEquals("1 повтор", formatRepsCount(1))
        assertEquals("3 повтора", formatRepsCount(3))
        assertEquals("14 повторов", formatRepsCount(14))
        assertEquals("22 повтора", formatRepsCount(22))
    }
}
