package com.z1makoff.sport.goals

import android.content.Context
import android.content.SharedPreferences
import com.z1makoff.sport.core.DEFAULT_WEEKLY_GOAL
import com.z1makoff.sport.core.GoalsState
import com.z1makoff.sport.core.WeightDirection
import com.z1makoff.sport.core.WeightGoal
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** The user's goals. Kept in shared_prefs, which the backup copies along with the databases. */
object Goals {
    private const val WEEKLY = "weekly"
    private const val DIRECTION = "weight_direction"
    private const val TARGET = "weight_target"

    private var flow: MutableStateFlow<GoalsState>? = null

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences("goals", Context.MODE_PRIVATE)

    @Synchronized
    private fun mutable(context: Context): MutableStateFlow<GoalsState> =
        flow ?: MutableStateFlow(read(prefs(context))).also { flow = it }

    private fun read(p: SharedPreferences): GoalsState {
        val direction = WeightDirection.entries.firstOrNull { it.name == p.getString(DIRECTION, null) }
        return GoalsState(
            weekly = p.getInt(WEEKLY, DEFAULT_WEEKLY_GOAL).coerceIn(1, 7),
            weight = direction?.let { WeightGoal(it, p.getString(TARGET, null)?.toDoubleOrNull()) },
        )
    }

    fun state(context: Context): StateFlow<GoalsState> = mutable(context)

    fun setWeekly(context: Context, days: Int) {
        val state = mutable(context)
        prefs(context).edit().putInt(WEEKLY, days).apply()
        state.value = state.value.copy(weekly = days)
    }

    fun setWeight(context: Context, goal: WeightGoal?) {
        val state = mutable(context)
        prefs(context).edit()
            .putString(DIRECTION, goal?.direction?.name)
            .putString(TARGET, goal?.targetKg?.toString())
            .apply()
        state.value = state.value.copy(weight = goal)
    }
}
