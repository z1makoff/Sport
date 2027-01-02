package com.z1makoff.sport.core

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.roundToInt

/*
 * The real calorie burn from body weight and food (research topic 2), and how the
 * bracelet's number compares with it (topic 4: Charge 6 calories are only a rough guide).
 */

/** kcal in one kg of body weight change (fat + water mix used by the research). */
const val KCAL_PER_KG = 7700.0

const val TDEE_WINDOW_DAYS = 28
const val TDEE_MIN_SPAN_DAYS = 14
const val TDEE_MIN_FOOD_DAYS = 8
const val TDEE_MIN_WEIGH_INS = 3

data class TdeeEstimate(
    /** Real burn per day, kcal. */
    val kcal: Int,
    /** Weight trend, kg per week (negative = losing). */
    val kgPerWeek: Double,
    /** Average food on the logged days, kcal. */
    val intake: Int,
    val foodDays: Int,
    val weighIns: Int,
    val days: Int,
)

/** Why there is no estimate yet: what is still missing. */
data class TdeeMissing(val spanDays: Int, val foodDays: Int, val weighIns: Int)

/** Least squares slope of kg over days. */
fun weightSlopePerDay(points: List<WeightPoint>): Double? {
    if (points.size < 2) return null
    val x0 = points.minOf { it.date }
    val xs = points.map { ChronoUnit.DAYS.between(x0, it.date).toDouble() }
    val ys = points.map { it.kg }
    val mx = xs.average(); val my = ys.average()
    val sxx = xs.sumOf { (it - mx) * (it - mx) }
    if (sxx == 0.0) return null
    return xs.indices.sumOf { (xs[it] - mx) * (ys[it] - my) } / sxx
}

/**
 * Real burn over the last [window] days before [today] (today is not over, so it is left out):
 * average food on logged days minus the weight trend × 7700. [food] is kcal per day; days with 0
 * or in [incomplete] (marked "not fully logged") do not count. Null with what is missing when
 * there are fewer than 14 days between the first and last weigh-in, 8 food days or 3 weigh-ins.
 */
fun tdeeByWeight(
    weights: List<WeightPoint>,
    food: Map<LocalDate, Int>,
    today: LocalDate,
    incomplete: Set<LocalDate> = emptySet(),
    window: Int = TDEE_WINDOW_DAYS,
): Pair<TdeeEstimate?, TdeeMissing> {
    val from = today.minusDays(window.toLong())
    val inWindow = { d: LocalDate -> !d.isBefore(from) && d.isBefore(today) }
    val w = weights.filter { inWindow(it.date) }.sortedBy { it.date }
    val days = food.filter { (d, k) -> inWindow(d) && k > 0 && d !in incomplete }
    val span = if (w.size < 2) 0 else ChronoUnit.DAYS.between(w.first().date, w.last().date).toInt()
    val missing = TdeeMissing(span, days.size, w.size)
    if (span < TDEE_MIN_SPAN_DAYS || days.size < TDEE_MIN_FOOD_DAYS || w.size < TDEE_MIN_WEIGH_INS) return null to missing
    val slope = weightSlopePerDay(w) ?: return null to missing
    val intake = days.values.average()
    val tdee = intake - slope * KCAL_PER_KG
    return TdeeEstimate(tdee.roundToInt(), slope * 7, intake.roundToInt(), days.size, w.size, window) to missing
}

fun tdeeMissingText(m: TdeeMissing): String {
    val parts = listOfNotNull(
        if (m.spanDays < TDEE_MIN_SPAN_DAYS) "взвешивания ещё ${TDEE_MIN_SPAN_DAYS - m.spanDays} дн." else null,
        if (m.weighIns < TDEE_MIN_WEIGH_INS) "ещё ${TDEE_MIN_WEIGH_INS - m.weighIns} взвеш." else null,
        if (m.foodDays < TDEE_MIN_FOOD_DAYS) "ещё ${TDEE_MIN_FOOD_DAYS - m.foodDays} дн. с едой" else null,
    )
    return "Расход по весу появится, когда наберётся: " + parts.joinToString(", ")
}

/* ---------- Calorie goal from the weight direction (topic 2 #2) ---------- */

/** Weekly weight change the goal aims for, share of body weight: lose −0.5%, gain +0.25%, hold 0. */
fun weeklyRate(direction: WeightDirection): Double = when (direction) {
    WeightDirection.LOSE -> -0.005
    WeightDirection.GAIN -> 0.0025
    WeightDirection.HOLD -> 0.0
}

/** Largest change of the calorie goal in one step (one step a week). */
const val KCAL_GOAL_STEP = 150

/**
 * Suggested daily calorie goal: real burn plus the planned change (rate × weight × 7700 / 7),
 * rounded to 10 kcal, moved at most 150 kcal from the [current] goal. Null when it would not change.
 */
fun suggestedKcalGoal(tdee: Int, weightKg: Double, direction: WeightDirection, current: Int?): Int? {
    val ideal = tdee + weeklyRate(direction) * weightKg * KCAL_PER_KG / 7
    var target = (ideal / 10).roundToInt() * 10
    if (current != null) target = target.coerceIn(current - KCAL_GOAL_STEP, current + KCAL_GOAL_STEP)
    return if (current != null && abs(target - current) < 30) null else target
}

/* ---------- Bracelet vs the real burn (topic 2 #3, topic 4) ---------- */

/** Days with a bracelet number needed before comparing. */
const val BRACELET_MIN_DAYS = 7

/**
 * How far the bracelet's daily burn is from the real one: + = bracelet counts too much.
 * Uses the same days the food was logged on. Null with fewer than 7 such days.
 */
fun braceletBias(tdee: Int, bracelet: Map<LocalDate, Double>, foodDays: Set<LocalDate>): Int? {
    val same = bracelet.filter { (d, k) -> d in foodDays && k > 0 }
    if (same.size < BRACELET_MIN_DAYS) return null
    return (same.values.average() - tdee).roundToInt()
}

fun braceletBiasText(bias: Int): String = when {
    bias > 50 -> "Браслет завышает расход на ~$bias ккал в день"
    bias < -50 -> "Браслет занижает расход на ~${-bias} ккал в день"
    else -> "Браслет совпадает с расходом по весу"
}

/** Food below the real burn, kcal per day, over the logged days of the last week. */
fun dailyDeficit(tdee: Int?, food: Map<LocalDate, Int>, today: LocalDate, incomplete: Set<LocalDate> = emptySet()): Int? {
    tdee ?: return null
    val week = food.filter { (d, k) -> k > 0 && d !in incomplete && d.isBefore(today) && !d.isBefore(today.minusDays(7)) }
    if (week.size < 3) return null
    return (tdee - week.values.average()).roundToInt()
}
