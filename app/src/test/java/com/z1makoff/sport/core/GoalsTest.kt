package com.z1makoff.sport.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GoalsTest {
    @Test fun changeIsJudgedByDirection() {
        assertEquals(true, isGoodChange(0.7, WeightDirection.GAIN))
        assertEquals(false, isGoodChange(-0.7, WeightDirection.GAIN))
        assertEquals(true, isGoodChange(-0.7, WeightDirection.LOSE))
        assertNull(isGoodChange(0.7, WeightDirection.HOLD))
        assertEquals(false, isGoodChange(-1.5, WeightDirection.HOLD))
        assertNull(isGoodChange(0.7, null))
        assertNull(isGoodChange(0.0, WeightDirection.GAIN))
        assertNull(isGoodChange(null, WeightDirection.LOSE))
    }

    @Test fun goalLine() {
        assertEquals("до 84 кг ещё 1,6", weightGoalLine(82.4, WeightGoal(WeightDirection.GAIN, 84.0)))
        assertEquals("до 78,5 кг ещё 3,9", weightGoalLine(82.4, WeightGoal(WeightDirection.LOSE, 78.5)))
        assertEquals("цель 84 кг достигнута", weightGoalLine(84.2, WeightGoal(WeightDirection.GAIN, 84.0)))
        assertEquals("цель 84 кг", weightGoalLine(82.0, WeightGoal(WeightDirection.HOLD, 84.0)))
        assertEquals("цель 84 кг", weightGoalLine(null, WeightGoal(WeightDirection.GAIN, 84.0)))
        assertNull(weightGoalLine(82.0, WeightGoal(WeightDirection.GAIN, null)))
    }

    @Test fun weekProgressWordForms() {
        assertEquals("0 тренировок из 3", formatWeekProgress(0, 3))
        assertEquals("1 тренировка из 3", formatWeekProgress(1, 3))
        assertEquals("2 тренировки из 3", formatWeekProgress(2, 3))
        assertEquals("5 тренировок из 4", formatWeekProgress(5, 4))
    }

    @Test fun nextIsTheLongestNotDone() {
        val a = QueuedDay(1, 300, true)
        val b = QueuedDay(2, 100, true)
        val c = QueuedDay(3, 200, true)
        assertEquals(2L, nextInQueue(listOf(a, b, c)))
        assertEquals(4L, nextInQueue(listOf(a, b, QueuedDay(4, null, true))))
        assertEquals(2L, nextInQueue(listOf(a, b, QueuedDay(4, null, false))))
        assertNull(nextInQueue(emptyList()))
    }
}
