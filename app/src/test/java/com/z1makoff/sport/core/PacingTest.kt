package com.z1makoff.sport.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The worked example of research topic 3 (5 rounds, record 15:00), recalculated by hand. */
class PacingTest {
    private val s = 1000L
    private val record = listOf(155, 175, 190, 198, 182).map { it * s }

    @Test fun statsOfTheRecord() {
        val st = paceStats(record)!!
        assertEquals(9.12, st.cvPct, 0.01)
        assertEquals(27.74, st.fiPct, 0.01)
        assertEquals(0.75, smoothing(st), 0.0)
        assertNull(paceStats(record.take(2)))
    }

    @Test fun targetsOfTheExample() {
        assertEquals(listOf(173, 179, 184, 186, 177).map { it * s }, targetRounds(record, 899 * s))
        assertEquals(listOf(171, 177, 182, 184, 176).map { it * s }, targetRounds(record, 890 * s))
        val even = targetRounds(record, 890 * s)!!
        assertTrue(paceStats(even)!!.cvPct < 3.0)
    }

    @Test fun rescaleAfterTwoRounds() {
        val plan = listOf(171, 177, 182, 184, 176).map { it * s }
        // 8 s behind after round 2: the last three rounds share 534 s.
        assertEquals(listOf(179, 181, 174).map { it * s }, rescaledRounds(plan, 2, 356 * s))
    }

    @Test fun goalModes() {
        assertEquals(1000L, goalDeltaMs(900 * s, PbGoalMode.OneSecond))
        assertEquals(9000L, goalDeltaMs(900 * s, PbGoalMode.Buffer))
        // At least 5 s, but never more than 2%.
        assertEquals(5000L, goalDeltaMs(300 * s, PbGoalMode.Buffer))
        assertEquals(4000L, goalDeltaMs(200 * s, PbGoalMode.Buffer))
        assertEquals(891 * s, goalFor(900 * s, PbGoalMode.Buffer))
        assertNull(goalFor(null, PbGoalMode.Buffer))
    }

    @Test fun weightsSumToN() {
        for (n in 3..10) for (t in listOf(8, 15, 30)) {
            assertEquals(n.toDouble(), referenceWeights(n, t * 60_000L).sum(), 1e-9)
        }
    }

    @Test fun roundsAndSteps() {
        // 2 steps a round, 3 rounds.
        val cum = listOf(40, 100, 150, 200, 260, 300).map { it * s }
        assertEquals(listOf(100, 100, 100).map { it * s }, roundDurations(cum, 2))
        assertNull(roundDurations(cum.take(5), 2))
        val steps = targetSplits(cum, 2, listOf(90, 100, 110).map { it * s })!!
        assertEquals(listOf(36, 90, 140, 190, 256, 300).map { it * s }, steps)
    }

    @Test fun cues() {
        assertTrue(tooFastStart(165 * s, 171 * s))
        assertFalse(tooFastStart(168 * s, 171 * s))
        assertTrue(finishPush(718 * s, 714 * s))
        assertTrue(finishPush(705 * s, 714 * s))
        assertFalse(finishPush(725 * s, 714 * s))
    }

    @Test fun advice() {
        assertTrue(paceAdvice(record, listOf(171 * s))!!.startsWith("Раунды неровные (разброс 9%), провал после 1-го (+28%)"))
        assertTrue(paceAdvice(record, listOf(171 * s))!!.endsWith("не быстрее 2:51."))
        assertTrue(paceAdvice(listOf(180, 181, 182).map { it * s }, null)!!.startsWith("Раунды ровные"))
    }

    @Test fun nextAttempt() {
        val day = 24L * 3600 * 1000
        assertEquals(28, daysBetweenAttempts(900 * s, 5.0))
        assertEquals(21, daysBetweenAttempts(400 * s, 5.0))
        assertEquals(56, daysBetweenAttempts(1800 * s, null))
        assertEquals(10, daysBetweenAttempts(900 * s, 27.7))
        assertEquals(28 * day, nextAttemptAt(0, 900 * s, 2.0))
        assertNull(nextAttemptAt(null, 900 * s, 2.0))
        assertTrue(isRealAttempt(910 * s, 900 * s))
        assertFalse(isRealAttempt(930 * s, 900 * s))
    }
}
