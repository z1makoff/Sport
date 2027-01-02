package com.z1makoff.sport.core

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/*
 * Gym, runs and timed workouts in one week (research topic 5). A timed bodyweight workout counts
 * as a hard session (like run intervals): at most 2 a week, 48 h apart. A timed workout full of
 * push-ups or burpees should not come less than 48 h before a push day, pull-ups before a pull day.
 */

enum class Focus { Push, Pull, Legs }

enum class Kind { Gym, Timed, Run }

/** One thing done: a gym day, a timed workout or a run. */
data class Activity(val at: Long, val kind: Kind, val name: String, val focus: Set<Focus> = emptySet(), val km: Double = 0.0, val load: Int? = null)

/** What a gym day trains, from its name: Push…, Pull…, Leg…, or Russian words for the same. */
fun dayFocus(name: String): Set<Focus> {
    val n = name.lowercase()
    return buildSet {
        if ("push" in n || "жим" in n || "грудь" in n) add(Focus.Push)
        if ("pull" in n || "тяг" in n || "спин" in n) add(Focus.Pull)
        if ("leg" in n || "ног" in n || "присед" in n) add(Focus.Legs)
    }
}

/** What a timed workout loads, from its exercise names. Burpees count as push and legs. */
fun timedFocus(exercises: List<String>): Set<Focus> = buildSet {
    for (e in exercises.map { it.lowercase() }) {
        val burpee = "burpee" in e || "бёрп" in e || "берп" in e
        if (burpee || "push" in e || "отжим" in e || "dip" in e || "брус" in e) add(Focus.Push)
        if ("pull" in e || "chin" in e || "подтяг" in e || "row" in e || "тяг" in e) add(Focus.Pull)
        if (burpee || "squat" in e || "присед" in e || "lunge" in e || "выпад" in e || "jump" in e || "прыж" in e) add(Focus.Legs)
    }
}

/** Planned sessions a week, split from the weekly goal: 5 = 3 gym days, 1 timed, 1 run (topic 5). */
data class WeekPlan(val gym: Int, val timed: Int, val runs: Int) {
    val total get() = gym + timed + runs
}

fun weekPlan(total: Int): WeekPlan = when {
    total <= 2 -> WeekPlan(total.coerceAtLeast(1), 0, 0)
    total == 3 -> WeekPlan(2, 0, 1)
    total == 4 -> WeekPlan(3, 0, 1)
    total == 5 -> WeekPlan(3, 1, 1)
    total == 6 -> WeekPlan(3, 1, 2)
    else -> WeekPlan(3, 2, 2)
}

/** "Зал 2 из 3 · на время 0 из 1 · бег 1 из 1, 5,2 км". */
fun weekPlanText(load: WeekLoad, plan: WeekPlan): String = buildList {
    add("Зал ${load.gym} из ${plan.gym}")
    if (plan.timed > 0 || load.timed > 0) add("на время ${load.timed} из ${plan.timed}")
    if (plan.runs > 0 || load.runs > 0) add("бег ${load.runs} из ${plan.runs}" + if (load.km > 0) ", ${"%.1f".format(load.km).replace('.', ',')} км" else "")
}.joinToString(" · ")

const val HARD_PER_WEEK = 2
const val HARD_GAP_H = 48

data class WeekLoad(val gym: Int, val timed: Int, val runs: Int, val km: Double, val warnings: List<String>)

private const val HOUR = 3600_000L

fun weekStart(today: LocalDate): LocalDate = today.with(DayOfWeek.MONDAY)

/** The week (Monday to Sunday) of [today]: counts against the plan and what broke the rules. */
fun weekLoad(all: List<Activity>, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): WeekLoad {
    val from = weekStart(today).atStartOfDay(zone).toInstant().toEpochMilli()
    val to = weekStart(today).plusDays(7).atStartOfDay(zone).toInstant().toEpochMilli()
    val week = all.filter { it.at in from until to }.sortedBy { it.at }
    val warnings = mutableListOf<String>()
    val hard = week.filter { it.kind == Kind.Timed }
    if (hard.size > HARD_PER_WEEK) warnings += "Тяжёлых на время уже ${hard.size}: больше 2 в неделю мешает росту силы."
    hard.zipWithNext().firstOrNull { (a, b) -> b.at - a.at < HARD_GAP_H * HOUR }?.let { (a, b) ->
        warnings += "Две тренировки на время с разрывом ${(b.at - a.at) / HOUR} ч, нужно от 48."
    }
    for (t in hard) {
        val gym = week.firstOrNull { it.kind == Kind.Gym && it.at > t.at && it.at - t.at < HARD_GAP_H * HOUR && (it.focus intersect t.focus).isNotEmpty() }
        if (gym != null) warnings += "«${t.name}» была за ${(gym.at - t.at) / HOUR} ч до ${gym.name}: те же мышцы, лучше от 48 ч."
    }
    return WeekLoad(
        gym = week.count { it.kind == Kind.Gym },
        timed = hard.size,
        runs = week.count { it.kind == Kind.Run },
        km = week.sumOf { it.km },
        warnings = warnings,
    )
}

/** Why [focus] (a gym day) or a hard session ([hard]) should not be today; null = fine. */
fun conflictToday(focus: Set<Focus>, hard: Boolean, all: List<Activity>, now: Long): String? {
    val recent = all.filter { it.at <= now && now - it.at < HARD_GAP_H * HOUR }.sortedByDescending { it.at }
    fun ago(a: Activity) = "${(now - a.at) / HOUR} ч назад"
    if (hard) recent.firstOrNull { it.kind == Kind.Timed }?.let { return "тренировка на время была ${ago(it)}" }
    for (a in recent) {
        val same = a.focus intersect focus
        if (same.isEmpty()) continue
        return when (a.kind) {
            Kind.Timed -> "«${a.name}» грузила те же мышцы ${ago(a)}"
            Kind.Gym -> "${a.name} был ${ago(a)}"
            Kind.Run -> continue
        }
    }
    return null
}

/** A gym day for the queue: when it was done last and what it trains. */
data class QueueDay(val id: Long, val name: String, val lastAt: Long?, val focus: Set<Focus>)

/**
 * The gym day for today: the queue order (the one not done for longest first), skipping a day
 * whose muscles were loaded less than 48 h ago. Returns the day and, when one was skipped, why.
 */
fun pickGymDay(queue: List<QueueDay>, all: List<Activity>, now: Long): Pair<Long?, String?> {
    val order = queue.sortedBy { it.lastAt ?: Long.MIN_VALUE }
    val first = order.firstOrNull() ?: return null to null
    val why = conflictToday(first.focus, false, all, now) ?: return first.id to null
    val other = order.drop(1).firstOrNull { conflictToday(it.focus, false, all, now) == null }
        ?: return first.id to "${first.name}: $why. Сегодня лучше отдых или лёгкий бег."
    return other.id to "${first.name} подождёт: $why."
}

fun localDate(ms: Long, zone: ZoneId = ZoneId.systemDefault()): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()

/* ---------- Session load, sRPE (Foster) ---------- */

/** Session load = minutes × RPE (0–10, asked 20–30 min after the workout). */
fun sessionLoad(minutes: Long, rpe: Int): Int = (minutes * rpe).toInt()

data class LoadWeek(val total: Int, val monotony: Double?, val strain: Int?)

/**
 * Week load from the daily sums of session loads (rest days count as 0): total, monotony
 * (mean / SD of the 7 days) and strain (total × monotony). Monotony over 2 with a growing total is the warning sign.
 */
fun loadWeek(daily: List<Int>): LoadWeek {
    require(daily.size == 7)
    val total = daily.sum()
    val mean = total / 7.0
    val sd = kotlin.math.sqrt(daily.sumOf { (it - mean) * (it - mean) } / 7)
    if (total == 0 || sd == 0.0) return LoadWeek(total, null, null)
    val mono = mean / sd
    return LoadWeek(total, mono, (total * mono).toInt())
}

/** Daily load sums of the 7 days of [today]'s week, Monday first. */
fun dailyLoads(all: List<Activity>, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): List<Int> {
    val start = weekStart(today)
    return (0..6).map { d -> all.filter { localDate(it.at, zone) == start.plusDays(d.toLong()) }.sumOf { it.load ?: 0 } }
}

/** Borg CR-10 words for a session RPE. */
fun rpeLabel(rpe: Int): String = when (rpe) {
    in 0..2 -> "легко"
    in 3..4 -> "умеренно"
    in 5..6 -> "тяжело"
    in 7..8 -> "очень тяжело"
    else -> "предельно"
}

/**
 * "Нагрузка недели 1905 (минуты × тяжесть), монотонность 1,6" once a workout this week has an RPE;
 * adds a warning when monotony is over 2 (the same load every day, little rest).
 */
fun weekLoadText(all: List<Activity>, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): String? {
    val daily = dailyLoads(all, today, zone)
    if (daily.all { it == 0 }) return null
    val w = loadWeek(daily)
    val mono = w.monotony?.let { ", монотонность ${"%.1f".format(it).replace('.', ',')}" }.orEmpty()
    val warn = if ((w.monotony ?: 0.0) > 2.0) ". Нагрузка почти одинаковая каждый день, нужен день отдыха или лёгкий" else ""
    return "Нагрузка недели ${w.total} (минуты × тяжесть)$mono$warn"
}
