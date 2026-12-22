package com.z1makoff.sport.core

import com.z1makoff.sport.backup.RestoreBatch
import com.z1makoff.sport.service.RestTimerState
import com.z1makoff.sport.strength.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AuditRegressionTest {
    @Test fun untouchedAttemptKeepsMilliseconds() {
        assertEquals(63847L, editedTimeMs(63847, "1", "03"))
        assertEquals(64000L, editedTimeMs(63847, "1", "04"))
        assertEquals(458L, editedTimeMs(458, "0", "0"))
        assertNull(editedTimeMs(null, "1", "60"))
    }

    @Test fun metresRoundTrip() {
        for (m in listOf(1, 999, 1000, 5123, 999999, 1000000))
            assertEquals(m, parseKm(editableKm(m)))
    }

    @Test fun weekExcludesFuture() {
        val now = 1797249600000L
        val utc = java.util.TimeZone.getTimeZone("UTC")
        val runs = listOf(now, tomorrowStart(now, utc), now + 604800000L).map { RunData(it, it, 300000, 1000) }
        assertEquals(listOf(1000L), weeklyDistanceM(runs, now, 1, utc))
    }

    @Test fun editedWeightWinsUntilNextWorkout() {
        val ex = DayExerciseEntity(dayId = 1, position = 0, name = "A", targetReps = 6,
            sets = 4, weightKg = 85.0, weightEditedAt = 20)
        val last = EntryEntity(sessionId = 1, position = 0, name = "A", targetReps = 6,
            sets = 4, weightKg = 80.0, reps = "8")
        assertEquals(85.0, ex.startWeight(10, last))
        assertNull(ex.copy(weightKg = null).startWeight(10, last))
        assertEquals(80.0, ex.startWeight(30, last))
        assertNull(ex.startWeight(30, last.copy(weightKg = null)))
    }

    @Test fun timerUsesDeadline() {
        val timer = RestTimerState(5, "A", "", 60, 61000)
        assertEquals(40000L, timer.remaining(21000))
        assertEquals(0L, timer.remaining(71000))
        assertEquals(55000L, timer.adjusted(21000, 15).remaining(21000))
    }

    @Test fun failedValidationRestoresOriginalsAndRemovesNewFiles() {
        val dir = Files.createTempDirectory("sport-test").toFile()
        try {
            val root = File(dir, "stage").apply { mkdirs() }
            val original = File(dir, "db").apply { writeText("old") }
            val clip = File(dir, "video")
            val batch = RestoreBatch(root, mapOf("data" to original, "clip" to clip))
            File(root, "data").writeText("new")
            File(root, "clip").writeText("new clip")
            batch.markReady()
            assertFalse(batch.apply { check(original.readText() == "new"); error("failure") })
            assertEquals("old", original.readText())
            assertFalse(clip.exists())
        } finally { dir.deleteRecursively() }
    }

    @Test fun interruptedRestoreRollsBackOnNextStart() {
        val dir = Files.createTempDirectory("sport-test").toFile()
        try {
            val root = File(dir, "stage").apply { mkdirs() }
            val live = File(dir, "db").apply { writeText("old") }
            File(root, "data").writeText("new")
            val batch = RestoreBatch(root, mapOf("data" to live))
            batch.markReady()
            try { batch.apply { throw AssertionError("simulated process exit") } } catch (_: AssertionError) {}
            assertEquals("new", live.readText())
            assertFalse(batch.apply { fail() })
            assertEquals("old", live.readText())
        } finally { dir.deleteRecursively() }
    }
}
