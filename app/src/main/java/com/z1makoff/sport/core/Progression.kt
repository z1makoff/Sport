package com.z1makoff.sport.core

import kotlin.math.abs

/*
 * When to add weight (research topic 1). Pure logic: the screens pass what was done
 * in earlier workouts and get a hint back.
 */

/** One exercise as it was done in an earlier workout. Lists of these go newest first. */
data class PastLift(
    val weightKg: Double?,
    /** Bottom of the planned reps (or the only number); null = "макс". */
    val targetReps: Int?,
    val sets: Int,
    val reps: List<Int?>,
    /** Top of a rep range like 6–8; null = a single number. */
    val targetRepsMax: Int? = null,
    val bodyWeightKg: Double? = null,
    val startedAt: Long = 0,
)

val PastLift.total: Int get() = reps.sumOf { it ?: 0 }

/** Reps every set has to reach before the weight goes up: the top of the range, or the plan. */
fun PastLift.goalReps(): Int? = targetRepsMax ?: targetReps

/** Lifts done with your own body plus a belt, where the body counts as load. */
fun isBodyweightLift(name: String): Boolean = bodyweightThreshold(name) != null

/**
 * Reps in every set after which a body weight exercise should get a belt:
 * pull-ups 10, dips 10, push-ups 20 (topic 1: 8–10, 10, 15–20; the upper end, to be safe).
 */
fun bodyweightThreshold(name: String): Int? {
    val n = name.lowercase()
    return when {
        "push-up" in n || "pushup" in n || "отжим" in n -> 20
        "pull-up" in n || "chin-up" in n || "подтяг" in n -> 10
        "dip" in n || "брус" in n -> 10
        else -> null
    }
}

/** Most reps a set of a small dumbbell exercise should reach before the next dumbbell. */
const val SMALL_JUMP_REPS = 15

/** A weight step bigger than this share of the weight is "too big a jump" (topic 1: ~10%). */
const val MAX_JUMP_SHARE = 0.10

sealed interface LoadHint {
    /** Try [kg] next: the plan was beaten. [why] is shown under the hint. */
    data class AddWeight(val kg: Double, val why: String) : LoadHint
    /** Body weight only so far: time to hang a belt with [kg]. */
    data class AddBelt(val kg: Double, val why: String) : LoadHint
    /** The next dumbbell is a big jump: first reach [reps] in every set. */
    data class MoreReps(val reps: Int, val nextKg: Double, val why: String) : LoadHint
}

private fun allAtLeast(lift: PastLift, reps: Int): Boolean =
    lift.reps.size >= lift.sets && lift.reps.take(lift.sets).all { it != null && it >= reps }

private fun sameWeight(a: Double?, b: Double?) = abs((a ?: 0.0) - (b ?: 0.0)) < 0.01

private fun listReps(lift: PastLift) = lift.reps.take(lift.sets).joinToString(",") { it?.toString() ?: "—" }

/**
 * What to try today, from the same exercise in earlier workouts ([recent], newest first)
 * and the weight it starts with today. Null = keep going as planned.
 *
 * Weight goes up when the last workout beat the plan with a margin (every set at the goal and
 * the last one 2 more), or beat it two workouts in a row ("2 for 2", NSCA). A body weight exercise
 * gets a belt after two workouts in a row at the threshold in every set. A step of more than 10%
 * (small dumbbells) first asks for 15 reps in every set.
 */
fun loadHint(name: String, recent: List<PastLift>, todayKg: Double?): LoadHint? {
    val last = recent.firstOrNull() ?: return null
    // Already moved on since then: nothing to suggest.
    if (!sameWeight(last.weightKg, todayKg)) return null
    val prev = recent.getOrNull(1)?.takeIf { sameWeight(it.weightKg, last.weightKg) }

    val threshold = bodyweightThreshold(name)
    val goal = last.goalReps()
    if (todayKg == null && threshold != null) {
        val reached = allAtLeast(last, threshold) && prev != null && allAtLeast(prev, threshold)
        return if (reached) LoadHint.AddBelt(2.5, "${threshold}+ во всех подходах две тренировки подряд") else null
    }

    if (todayKg == null) return null
    val next = stepWeight(todayKg, up = true) ?: return null
    val isMax = goal == null
    val reps = goal ?: threshold ?: 12
    val twice = allAtLeast(last, reps) && prev != null && allAtLeast(prev, reps)
    val margin = !isMax && allAtLeast(last, reps) && (last.reps.getOrNull(last.sets - 1) ?: 0) >= reps + 2
    val beaten = twice || margin
    val why = when {
        margin -> "прошлый раз ${listReps(last)}, план $reps"
        isMax -> "$reps+ во всех подходах две тренировки подряд"
        else -> "план выполнен две тренировки подряд"
    }
    // With a belt the body is most of the load, so a 2.5 kg step is small.
    val jump = if (threshold != null) null else smallJump(todayKg, next)
    if (jump != null && reps < jump) {
        // Small dumbbells: the next one only after 15 reps in every set.
        return when {
            allAtLeast(last, jump) -> LoadHint.AddWeight(next, "$jump+ во всех подходах")
            beaten -> LoadHint.MoreReps(jump, next, "${formatKg(next)} кг это больше +10%")
            else -> null
        }
    }
    return if (beaten) LoadHint.AddWeight(next, why) else null
}

/** For a step of more than 10%: the reps to reach first; null when the step is fine. */
private fun smallJump(kg: Double?, next: Double): Int? {
    if (kg == null || kg <= 0.0) return null
    return if ((next - kg) / kg > MAX_JUMP_SHARE + 1e-9) SMALL_JUMP_REPS else null
}

/** "Пробуем 82,5 кг?" and the like, for the start of an exercise. */
fun loadHintText(hint: LoadHint): String = when (hint) {
    is LoadHint.AddWeight -> "Пробуем ${formatKg(hint.kg)} кг?"
    is LoadHint.AddBelt -> "Пора повесить +${formatKg(hint.kg)} кг"
    is LoadHint.MoreReps -> "Сначала до ${hint.reps} повторов в каждом подходе, потом ${formatKg(hint.nextKg)} кг"
}

/* ---------- Body weight counts as load ---------- */

/**
 * For pull-ups, dips and push-ups: the same reps as the record, but with more of you to lift.
 * Returns the extra load in kg (body + belt now minus then) when today matched the best reps
 * of a lighter load; null otherwise. Needs both body weights.
 */
fun heavierBodyProgress(name: String, history: List<PastLift>, todayKg: Double?, todayBody: Double?, todayReps: Int): Double? {
    if (!isBodyweightLift(name) || todayBody == null || todayReps <= 0) return null
    val load = todayBody + (todayKg ?: 0.0)
    val best = history.filter { it.bodyWeightKg != null && it.total > 0 }
        .maxByOrNull { it.total } ?: return null
    val bestLoad = best.bodyWeightKg!! + (best.weightKg ?: 0.0)
    val extra = load - bestLoad
    return if (todayReps >= best.total && extra >= 1.0) extra else null
}

/* ---------- Rep ranges (double progression) ---------- */

/** "6–8 × 4", "8 × 3", "макс × 3". */
fun planRangeLabel(min: Int?, max: Int?, sets: Int): String =
    if (min != null && max != null && max > min) "$min–$max × $sets" else planLabel(min, sets)

/** Reads "6-8", "6–8" or "8". Returns min to max (max null for a single number). Null = unreadable. */
fun parseRepRange(text: String): Pair<Int, Int?>? {
    val t = text.trim().replace('–', '-').replace('—', '-')
    if (t.isEmpty()) return null
    val parts = t.split('-').map { it.trim() }
    val a = parts.getOrNull(0)?.toIntOrNull() ?: return null
    if (parts.size == 1) return if (a in 1..100) a to null else null
    val b = parts.getOrNull(1)?.toIntOrNull() ?: return null
    if (parts.size != 2 || a !in 1..100 || b !in 1..100 || b < a) return null
    return a to b.takeIf { it > a }
}

/** All planned sets at the top of the range (or the single number): add weight next time. */
fun rangeBeaten(min: Int?, max: Int?, sets: Int, reps: List<Int?>): Boolean = planBeaten(max ?: min, sets, reps)

/* ---------- Stalls (topic 1 #6, with topic 2 #5) ---------- */

sealed interface StallHint {
    /** Reps fell [times] workouts in a row at the same weight. */
    data class Falling(val times: Int, val deficit: Int?) : StallHint
    /** No progress for [weeks] weeks. */
    data class Flat(val weeks: Int, val deficit: Int?) : StallHint
}

/**
 * From the same exercise in earlier workouts ([recent], newest first, today's not included):
 * reps falling 2+ workouts in a row at the same weight, or no better result (more reps or more
 * weight) for 3+ weeks over 3+ workouts. [deficitKcal] (food below the real burn, per day) changes
 * the advice: in a big deficit a stall is expected.
 */
fun stallHint(recent: List<PastLift>, nowMs: Long, deficitKcal: Int?): StallHint? {
    val done = recent.filter { it.total > 0 }
    if (done.size < 3) return null
    val deficit = deficitKcal?.takeIf { it > 0 }
    // Falling: each of the last workouts did fewer reps than the one before, same weight.
    var falls = 0
    for (i in 0 until done.size - 1) {
        val a = done[i]; val b = done[i + 1]
        if (!sameWeight(a.weightKg, b.weightKg) || a.total >= b.total) break
        falls++
    }
    if (falls >= 2) return StallHint.Falling(falls, deficit)
    // Flat: the newest best result is at least 3 weeks old and there were 3+ workouts since.
    fun score(l: PastLift) = (l.weightKg ?: 0.0) * 1000 + l.total
    val oldestFirst = done.reversed()
    var bestAt = oldestFirst.first()
    for (l in oldestFirst) if (score(l) > score(bestAt)) bestAt = l
    val since = done.count { it.startedAt > bestAt.startedAt }
    val weeks = ((nowMs - bestAt.startedAt) / (7L * 24 * 3600 * 1000)).toInt()
    return if (since >= 3 && weeks >= 3) StallHint.Flat(weeks, deficit) else null
}

fun stallText(hint: StallHint): String = when (hint) {
    is StallHint.Falling -> if (hint.deficit != null && hint.deficit > 500)
        "Повторы падают ${hint.times} раза подряд при дефиците ~${hint.deficit} ккал. Держи вес, не добавляй, или поешь ближе к расходу."
    else "Повторы падают ${hint.times} раза подряд. Повтори этот вес или облегчи неделю."
    is StallHint.Flat -> if (hint.deficit != null && hint.deficit > 500)
        "Без прогресса ${hint.weeks} нед., но и дефицит ~${hint.deficit} ккал: на сушке удержать силу уже хорошо."
    else "Без прогресса ${hint.weeks} нед. Попробуй другую схему, например 4×6 → 4×8–10."
}

/** Big daily deficit (topic 2 #5): the line for «Тело». Null when there is no warning. */
fun deficitWarning(deficitKcal: Int?): String? =
    if (deficitKcal != null && deficitKcal > 500) "Дефицит ~$deficitKcal ккал в день: сила может встать, вес на штанге не гонись поднимать." else null
