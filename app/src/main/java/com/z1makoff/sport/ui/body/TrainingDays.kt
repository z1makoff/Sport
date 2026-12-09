package com.z1makoff.sport.ui.body

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.z1makoff.sport.core.activeDatesFromMillis
import com.z1makoff.sport.data.SportDao
import com.z1makoff.sport.strength.StrengthDao
import java.time.LocalDate

/** Every day with a timed workout, a run or a finished gym day — the same days the calendar marks green. */
@Composable
fun rememberTrainingDays(sport: SportDao, strength: StrengthDao): Set<LocalDate> {
    val runsFlow = remember(sport) { sport.runDates() }
    val attemptsFlow = remember(sport) { sport.attemptDates() }
    val gymFlow = remember(strength) { strength.finishedSessionDates() }
    val runs by runsFlow.collectAsStateWithLifecycle(emptyList())
    val attempts by attemptsFlow.collectAsStateWithLifecycle(emptyList())
    val gym by gymFlow.collectAsStateWithLifecycle(emptyList())
    return remember(runs, attempts, gym) { activeDatesFromMillis(runs + attempts + gym) }
}
