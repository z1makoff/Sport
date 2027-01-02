package com.z1makoff.sport.ui.strength

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.z1makoff.sport.core.LiftResult
import com.z1makoff.sport.core.Activity
import com.z1makoff.sport.core.QueueDay
import com.z1makoff.sport.core.dayFocus
import com.z1makoff.sport.core.pickGymDay
import com.z1makoff.sport.data.SportDao
import com.z1makoff.sport.ui.home.weekActivities
import kotlinx.coroutines.flow.combine
import com.z1makoff.sport.core.RecordState
import com.z1makoff.sport.core.formatRepsCount
import com.z1makoff.sport.core.formatTime
import com.z1makoff.sport.core.formatWeight
import com.z1makoff.sport.core.parseReps
import com.z1makoff.sport.core.recordState
import com.z1makoff.sport.core.sessionDurationMs
import com.z1makoff.sport.rest.RestTimer
import com.z1makoff.sport.strength.DaySummary
import com.z1makoff.sport.strength.StrengthDao
import com.z1makoff.sport.strength.startWeight
import com.z1makoff.sport.ui.formatDay
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Top of Home: the workout in progress, or else the gym day whose turn it is, with a one-tap start.
 */
@Composable
fun NextWorkoutCard(dao: StrengthDao, sport: SportDao, onOpenSession: (Long) -> Unit, onOpenDay: (Long) -> Unit) {
    val scope = rememberCoroutineScope()
    var starting by remember { mutableStateOf(false) }
    val state by produceState<NextWorkout?>(null, dao, sport) {
        dao.seedIfEmpty()
        dao.daySummaries().combine(weekActivities(sport, dao)) { days, acts -> days to acts }
            .collect { (days, acts) -> value = nextWorkout(dao, days, acts) }
    }
    val next = state
    when {
        // Keeps the place, so the cards below don't jump when the data arrives.
        next == null -> Spacer(Modifier.height(NEXT_CARD_HEIGHT))
        next.active != null -> ActiveSessionBanner(next.active, onOpenSession)
        next.day != null -> NextDayCard(
            next = next,
            day = next.day,
            onOpen = { onOpenDay(next.day.id) },
            onStart = {
                if (!starting) {
                    starting = true
                    scope.launch {
                        onOpenSession(dao.startSession(next.day.id, System.currentTimeMillis()))
                        starting = false
                    }
                }
            },
        )
    }
}

private val NEXT_CARD_HEIGHT = 200.dp

private class NextWorkout(
    val active: DaySummary? = null,
    val day: DaySummary? = null,
    val exercises: Int = 0,
    val sets: Int = 0,
    /** First exercise with a record to beat: its name, reps and weight. */
    val chaseName: String? = null,
    val chaseReps: Int = 0,
    val chaseWeightKg: Double? = null,
    /** Why the queue order was changed today (muscles loaded < 48 h ago). */
    val why: String? = null,
)

private suspend fun nextWorkout(dao: StrengthDao, days: List<DaySummary>, acts: List<Activity>): NextWorkout {
    days.firstOrNull { it.draftId != null }?.let { return NextWorkout(active = it) }
    val plans = days.associate { it.id to dao.dayExercisesOnce(it.id) }
    val queue = days.filter { plans[it.id].orEmpty().isNotEmpty() }.map { QueueDay(it.id, it.name, it.lastAt, dayFocus(it.name)) }
    val (id, why) = pickGymDay(queue, acts, System.currentTimeMillis())
    val day = days.firstOrNull { it.id == id } ?: return NextWorkout()
    val plan = plans[day.id].orEmpty()
    val now = System.currentTimeMillis()
    // The same weights the workout will start with.
    val previous = dao.previousSession(day.id, now, 0)
    val last = previous?.let { dao.entriesOnce(it.id) }.orEmpty().associateBy { it.name }
    val history = dao.entriesBefore(now, 0).map { e -> LiftResult(e.name, e.weightKg, parseReps(e.reps).sumOf { it ?: 0 }) }
    val chase = plan.firstNotNullOfOrNull { ex ->
        val kg = ex.startWeight(previous?.startedAt, last[ex.name])
        (recordState(history, ex.name, kg, 0) as? RecordState.Chase)?.let { Triple(ex.name, it.best, kg) }
    }
    return NextWorkout(
        day = day,
        exercises = plan.size,
        sets = plan.sumOf { it.sets },
        chaseName = chase?.first,
        chaseReps = chase?.second ?: 0,
        chaseWeightKg = chase?.third,
        why = why,
    )
}

@Composable
private fun NextDayCard(next: NextWorkout, day: DaySummary, onOpen: () -> Unit, onStart: () -> Unit) {
    Card(
        Modifier.fillMaxWidth().heightIn(min = NEXT_CARD_HEIGHT).clickable(onClickLabel = "Открыть план", onClick = onOpen),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(if (next.why?.contains("подождёт") == true) "Сегодня лучше" else "Следующая по очереди", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(day.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(
                "Упражнений: ${next.exercises} · подходов: ${next.sets} · " +
                    (day.lastAt?.let { "была ${formatDay(it)}" } ?: "ещё не было"),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (next.why != null) {
                Text(
                    next.why,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            if (next.chaseName != null) {
                Text(
                    "${next.chaseName}: побей ${formatRepsCount(next.chaseReps)}, ${formatWeight(next.chaseWeightKg).replace(' ', '\u00A0')}",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            Spacer(Modifier.height(14.dp))
            Button(onClick = onStart, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                Icon(Icons.Default.PlayArrow, contentDescription = null)
                Text("  Начать", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun ActiveSessionBanner(active: DaySummary, onOpenSession: (Long) -> Unit) {
    val draftId = active.draftId ?: return
    val startedAt = active.draftStartedAt ?: System.currentTimeMillis()

    val rest by RestTimer.state.collectAsStateWithLifecycle()
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(draftId) {
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(1000L)
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth().clickable { onOpenSession(draftId) },
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Icons.Default.PlayArrow, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f)) {
                Text(
                    "Идёт тренировка · ${active.name}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    rest?.takeIf { !it.done }?.let { "Отдых ${formatTime((it.endAtMs - nowMs).coerceAtLeast(0L) + 999L)} · ${it.hint}" }
                        ?: "Идёт ${formatTime(sessionDurationMs(startedAt, nowMs))} · нажми, чтобы продолжить",
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = "Продолжить",
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
fun RenameStrengthDayDialog(
    initialName: String,
    initialNote: String,
    onDismiss: () -> Unit,
    onSave: (name: String, note: String) -> Unit,
    title: String = "Переименовать тренировку",
) {
    var name by remember(initialName) { mutableStateOf(initialName) }
    var note by remember(initialNote) { mutableStateOf(initialNote) }
    val trimmedName = name.trim()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Название") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Описание (необязательно)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(trimmedName, note.trim()) },
                enabled = trimmedName.isNotEmpty(),
            ) { Text("Сохранить") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}
