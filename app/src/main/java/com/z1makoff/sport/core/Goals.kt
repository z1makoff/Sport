package com.z1makoff.sport.core

import kotlin.math.abs

/* Goals: how many days a week to train, and where the body weight should go. */

const val DEFAULT_WEEKLY_GOAL = 3

enum class WeightDirection(val label: String) { GAIN("Набираю"), HOLD("Держу"), LOSE("Снижаю") }

data class WeightGoal(val direction: WeightDirection, val targetKg: Double?)

data class GoalsState(val weekly: Int = DEFAULT_WEEKLY_GOAL, val weight: WeightGoal? = null)

/** Day-to-day swings of this size say nothing when the goal is to hold the weight. */
private const val HOLD_SWING_KG = 1.0

/** Whether a weight change goes the right way: true = good, false = bad, null = neither (or no goal set). */
fun isGoodChange(delta: Double?, direction: WeightDirection?): Boolean? = when {
    delta == null || direction == null || abs(delta) < 0.05 -> null
    direction == WeightDirection.GAIN -> delta > 0
    direction == WeightDirection.LOSE -> delta < 0
    else -> if (abs(delta) <= HOLD_SWING_KG) null else false
}

/** "до 84 кг ещё 1,6", "цель 84 кг достигнута"; null when no target weight is set. */
fun weightGoalLine(currentKg: Double?, goal: WeightGoal): String? {
    val target = goal.targetKg ?: return null
    if (currentKg == null || goal.direction == WeightDirection.HOLD) return "цель ${formatKg(target)} кг"
    val left = if (goal.direction == WeightDirection.GAIN) target - currentKg else currentKg - target
    return if (left < 0.05) "цель ${formatKg(target)} кг достигнута"
    else "до ${formatKg(target)} кг ещё ${formatKg(Math.round(left * 10) / 10.0)}"
}

/** "2 тренировки из 3", "0 тренировок из 3". */
fun formatWeekProgress(done: Int, goal: Int): String {
    val word = when {
        done % 100 in 11..14 -> "тренировок"
        done % 10 == 1 -> "тренировка"
        done % 10 in 2..4 -> "тренировки"
        else -> "тренировок"
    }
    return "$done $word из $goal"
}

/** A gym day and when it was last done, for choosing the next one. */
data class QueuedDay(val id: Long, val lastAt: Long?, val hasExercises: Boolean)

/** The gym day not done for the longest time; one never done comes first, an empty one never. */
fun nextInQueue(days: List<QueuedDay>): Long? =
    days.filter { it.hasExercises }.minByOrNull { it.lastAt ?: Long.MIN_VALUE }?.id
