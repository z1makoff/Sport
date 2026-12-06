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
            assertEquals(STRENGTH_SEED[s.dayIndex].exercises.size, s.reps.size)
        }
    }
}
