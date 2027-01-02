package com.z1makoff.sport.core

import java.time.LocalDate
import kotlin.math.ln
import kotlin.math.sqrt

/*
 * Readiness from the bracelet (research topic 4/5, W4). No single number: three signals plus how
 * you feel. HRV: 7-day mean of ln rMSSD below the 28-day mean minus 0.5 SD (needs 3+ nights in the
 * last 7 and 14+ in 28). Resting pulse: the last 2 days both above the 28-day mean plus 1 SD.
 * Sleep: last night 6 h or less. Feeling 1–2 of 5 counts as a signal too.
 */

data class NightVitals(val day: LocalDate, val hrvMs: Double?, val restBpm: Long?, val sleepMin: Long?)

data class Readiness(val signals: List<String>, val missing: List<String>) {
    val level get() = signals.size
}

private fun meanSd(v: List<Double>): Pair<Double, Double> {
    val m = v.average()
    return m to sqrt(v.sumOf { (it - m) * (it - m) } / (v.size - 1).coerceAtLeast(1))
}

fun readiness(nights: List<NightVitals>, today: LocalDate, feeling: Int?): Readiness {
    val signals = mutableListOf<String>()
    val missing = mutableListOf<String>()
    val byDay = nights.associateBy { it.day }
    fun range(from: Long, to: Long) = (from..to).mapNotNull { byDay[today.minusDays(it)] }

    // HRV: today's night counts (the bracelet writes it in the morning).
    val week = range(0, 6).mapNotNull { it.hrvMs?.takeIf { v -> v > 0 }?.let(::ln) }
    val base = range(0, 27).mapNotNull { it.hrvMs?.takeIf { v -> v > 0 }?.let(::ln) }
    if (week.size >= 3 && base.size >= 14) {
        val (m, sd) = meanSd(base)
        if (week.average() < m - 0.5 * sd) signals += "HRV ниже своей нормы"
    } else missing += "HRV: нужно 3 ночи за неделю и 14 за 4 недели"

    val rest = range(0, 27).mapNotNull { it.restBpm?.toDouble() }
    val last2 = listOf(0L, 1L).map { byDay[today.minusDays(it)]?.restBpm }
    if (rest.size >= 14 && last2.all { it != null }) {
        val (m, sd) = meanSd(rest)
        if (last2.all { it!! > m + sd }) signals += "пульс в покое выше обычного 2 дня"
    } else missing += "пульс в покое: мало дней"

    val sleep = byDay[today]?.sleepMin
    if (sleep == null) missing += "сон за ночь"
    else if (sleep <= 360) signals += "сон ${sleep / 60} ч ${sleep % 60} мин"

    if (feeling != null && feeling <= 2) signals += "самочувствие $feeling из 5"
    return Readiness(signals, missing)
}

/** One line for the home screen; null when there is nothing to judge by. */
fun readinessText(r: Readiness, feeling: Int?): String? = when {
    r.level >= 2 -> "Готовность низкая: ${r.signals.joinToString(", ")}. Сегодня облегчи: меньше подходов или лёгкий бег."
    r.level == 1 -> "Один сигнал: ${r.signals.single()}. Тренируйся по плану, если разминка идёт нормально."
    r.missing.size < 3 || feeling != null -> "Готовность в норме: тренируйся по плану."
    else -> null
}
