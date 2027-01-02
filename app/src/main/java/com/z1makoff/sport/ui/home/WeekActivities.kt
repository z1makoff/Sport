package com.z1makoff.sport.ui.home

import com.z1makoff.sport.core.Activity
import com.z1makoff.sport.core.Kind
import com.z1makoff.sport.core.dayFocus
import com.z1makoff.sport.core.sessionLoad
import com.z1makoff.sport.core.timedFocus
import com.z1makoff.sport.core.weekStart
import com.z1makoff.sport.data.SportDao
import com.z1makoff.sport.strength.StrengthDao
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/**
 * Gym days, timed workouts and runs from this week and the 2 days before it (for the 48 h rules),
 * with what muscles each one loaded.
 */
private fun load(durationMs: Long?, rpe: Int?): Int? =
    if (durationMs == null || rpe == null) null else sessionLoad((durationMs + 30_000) / 60_000, rpe)

fun weekActivities(sport: SportDao, strength: StrengthDao, today: LocalDate = LocalDate.now()): Flow<List<Activity>> {
    val since = weekStart(today).minusDays(2).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    return combine(
        strength.finishedSessionSummaries(),
        sport.attemptsSince(since),
        sport.exerciseNames(),
        sport.runsSince(since),
    ) { gym, attempts, names, runs ->
        val byWorkout = names.groupBy({ it.workoutId }, { it.name })
        buildList {
            gym.filter { it.startedAt >= since }.forEach {
                add(Activity(it.startedAt, Kind.Gym, it.dayName, dayFocus(it.dayName), load = load(it.durationMs, it.rpe)))
            }
            attempts.forEach {
                add(Activity(it.startedAt, Kind.Timed, it.workoutName, timedFocus(byWorkout[it.workoutId].orEmpty()), load = load(it.totalMs, it.rpe)))
            }
            runs.forEach { add(Activity(it.startedAt, Kind.Run, "Бег", km = it.distanceM / 1000.0, load = load(it.durationMs, it.rpe))) }
        }.sortedBy { it.at }
    }
}
