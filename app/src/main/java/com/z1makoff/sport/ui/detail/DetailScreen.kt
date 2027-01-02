package com.z1makoff.sport.ui.detail

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.z1makoff.sport.core.formatDelta
import com.z1makoff.sport.core.formatTime
import com.z1makoff.sport.ui.run.savedGoalMode
import com.z1makoff.sport.core.decodeSplits
import com.z1makoff.sport.core.goalFor
import com.z1makoff.sport.core.isRealAttempt
import com.z1makoff.sport.core.nextAttemptAt
import com.z1makoff.sport.core.paceStats
import com.z1makoff.sport.core.roundDurations
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import com.z1makoff.sport.core.editedTimeMs
import com.z1makoff.sport.data.AttemptEntity
import com.z1makoff.sport.data.SportDao
import com.z1makoff.sport.ui.LocalUndo
import com.z1makoff.sport.ui.formatDateTime
import com.z1makoff.sport.ui.formatDay
import com.z1makoff.sport.ui.theme.Ahead
import com.z1makoff.sport.ui.theme.Behind
import kotlinx.coroutines.launch

/** What to show in the time dialog: a new manual result, or an existing attempt to fix. */
private sealed interface TimeDialog {
    data object New : TimeDialog
    data class Fix(val attempt: AttemptEntity) : TimeDialog
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(dao: SportDao, workoutId: Long, onStart: () -> Unit, onEdit: () -> Unit, onBack: () -> Unit) {
    val workoutFlow = remember(workoutId) { dao.workout(workoutId) }
    val exercisesFlow = remember(workoutId) { dao.exercises(workoutId) }
    val attemptsFlow = remember(workoutId) { dao.attempts(workoutId) }
    val workout by workoutFlow.collectAsStateWithLifecycle(initialValue = null)
    val exercises by exercisesFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val attempts by attemptsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = rememberCoroutineScope()
    val undo = LocalUndo.current
    var dialog by remember { mutableStateOf<TimeDialog?>(null) }

    val best = attempts.minWithOrNull(compareBy<AttemptEntity> { it.totalMs }.thenBy { it.id })
    // Attempts that set a new record at the moment they were made.
    val recordIds = remember(attempts) {
        var bestSoFar = Long.MAX_VALUE
        attempts.sortedWith(compareBy<AttemptEntity> { it.startedAt }.thenBy { it.id }).mapNotNull {
            if (it.totalMs < bestSoFar) { bestSoFar = it.totalMs; it.id } else null
        }.toSet()
    }

    val context = LocalContext.current
    val goalMode = remember { savedGoalMode(context) }
    // Research topic 3: a real record attempt only every few weeks, by the length of the workout.
    val nextAttempt = remember(attempts, exercises) {
        var bestSoFar = Long.MAX_VALUE
        var lastReal: AttemptEntity? = null
        for (a in attempts.sortedWith(compareBy<AttemptEntity> { it.startedAt }.thenBy { it.id })) {
            if (bestSoFar == Long.MAX_VALUE || isRealAttempt(a.totalMs, bestSoFar)) lastReal = a
            bestSoFar = minOf(bestSoFar, a.totalMs)
        }
        val fi = best?.let { b -> roundDurations(decodeSplits(b.splits), exercises.size)?.let { paceStats(it)?.fiPct } }
        nextAttemptAt(lastReal?.startedAt, best?.totalMs, fi)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(workout?.name ?: "") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") } },
                actions = {
                    IconButton(onClick = { dialog = TimeDialog.New }) { Icon(Icons.Default.Add, "Добавить результат вручную") }
                    IconButton(onClick = onEdit) { Icon(Icons.Default.Edit, "Изменить") }
                },
            )
        },
        bottomBar = {
            Button(
                onClick = onStart,
                enabled = exercises.isNotEmpty(),
                modifier = Modifier.fillMaxWidth().padding(16.dp).height(64.dp),
            ) {
                Icon(Icons.Default.PlayArrow, null)
                Text("  Старт", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            }
        },
    ) { pad ->
        val w = workout ?: return@Scaffold
        LazyColumn(
            Modifier.fillMaxSize().padding(pad),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    )
                ) {
                    Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        if (best == null) {
                            Text("Рекорда пока нет", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Первая попытка станет рекордом",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            Text("Сегодня побей", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                formatTime(goalFor(best.totalMs, goalMode)!!),
                                fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 56.sp,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text("Рекорд ${formatTime(best.totalMs)} · ${formatDateTime(best.startedAt)}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            nextAttempt?.takeIf { it > System.currentTimeMillis() }?.let {
                                Text(
                                    "Следующая попытка рекорда с ${formatDay(it)}. До тех пор делай её спокойно, без гонки: форме нужно время вырасти.",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                    }
                }
            }
            item {
                val roundsText = if (w.rounds > 1) "${w.rounds} раунда(ов)" else "1 раунд"
                val restText = if (w.restSec > 0 && w.rounds > 1) ", отдых ${w.restSec} сек" else ""
                Text("$roundsText$restText", style = MaterialTheme.typography.titleMedium)
                Text(
                    exercises.joinToString("\n") { e -> if (e.reps.isBlank()) "• ${e.name}" else "• ${e.name} — ${e.reps}" },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (attempts.isNotEmpty()) {
                item { Text("История", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp)) }
                items(attempts, key = { it.id }) { a ->
                    AttemptRow(a, best, isRecordThen = a.id in recordIds) { dialog = TimeDialog.Fix(a) }
                    com.z1makoff.sport.health.SessionLink(a.startedAt, a.totalMs)
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                }
            }
        }
    }

    dialog?.let { d ->
        TimeEditDialog(
            title = if (d is TimeDialog.Fix) "Исправить время" else "Добавить результат",
            initial = (d as? TimeDialog.Fix)?.attempt?.totalMs,
            initialStart = (d as? TimeDialog.Fix)?.attempt?.startedAt,
            canDelete = d is TimeDialog.Fix,
            hasSplits = d is TimeDialog.Fix && d.attempt.splits.isNotBlank(),
            onDismiss = { dialog = null },
            onSave = { ms, start ->
                scope.launch {
                    when (d) {
                        TimeDialog.New -> dao.insertAttempt(
                            AttemptEntity(
                                workoutId = workoutId, startedAt = start,
                                totalMs = ms, splits = "", manual = true,
                            )
                        )
                        // Splits no longer match a hand-corrected total, so they are dropped.
                        is TimeDialog.Fix -> {
                            if (ms != d.attempt.totalMs) {
                                dao.updateAttempt(d.attempt.copy(startedAt = start, totalMs = ms, splits = "", manual = true))
                            } else if (start != d.attempt.startedAt) {
                                dao.updateAttempt(d.attempt.copy(startedAt = start))
                            }
                        }
                    }
                    dialog = null
                }
            },
            onDelete = {
                scope.launch {
                    (d as? TimeDialog.Fix)?.attempt?.let { a ->
                        dao.deleteAttempt(a)
                        undo.show("Попытка удалена") { dao.insertAttempt(a) }
                    }
                    dialog = null
                }
            },
        )
    }
}

@Composable
private fun AttemptRow(a: AttemptEntity, best: AttemptEntity?, isRecordThen: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(formatDateTime(a.startedAt))
            val tags = buildList {
                if (a.id == best?.id) add("рекорд")
                else if (isRecordThen) add("был рекордом")
                if (a.manual) add("вручную")
            }
            if (tags.isNotEmpty()) {
                Text(
                    tags.joinToString(" · "),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (a.id == best?.id) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(formatTime(a.totalMs), fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 20.sp)
            if (best != null && a.id != best.id) {
                Text(formatDelta(a.totalMs - best.totalMs), fontFamily = FontFamily.Monospace, color = Behind, style = MaterialTheme.typography.labelMedium)
            } else if (a.id == best?.id) {
                Text("лучшее", color = Ahead, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun TimeEditDialog(
    title: String,
    initial: Long?,
    initialStart: Long?,
    canDelete: Boolean,
    hasSplits: Boolean,
    onDismiss: () -> Unit,
    onSave: (Long, Long) -> Unit,
    onDelete: () -> Unit,
) {
    var min by remember { mutableStateOf(initial?.let { (it / 60_000).toString() } ?: "") }
    var sec by remember { mutableStateOf(initial?.let { ((it / 1000) % 60).toString() } ?: "") }
    val parsed = editedTimeMs(initial, min, sec)
    var chosen by remember { mutableStateOf<Long?>(null) }
    val now = System.currentTimeMillis()
    val start = chosen ?: initialStart ?: (now - (parsed ?: 0L))
    val future = chosen != null && start + (parsed ?: 0L) > now
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(title)
                com.z1makoff.sport.ui.WorkoutStart(start) { chosen = it }
                if (future) Text("Окончание тренировки в будущем.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error)
                if (hasSplits && parsed != null && parsed != initial) {
                    Text("При изменении времени промежуточные отметки удалятся.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        text = {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = min, onValueChange = { min = it.filter(Char::isDigit).take(3) },
                    label = { Text("мин") }, singleLine = true, modifier = Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                Text(":", fontSize = 24.sp)
                OutlinedTextField(
                    value = sec, onValueChange = { sec = it.filter(Char::isDigit).take(2) },
                    label = { Text("сек") }, singleLine = true, modifier = Modifier.weight(1f),
                    isError = (sec.toIntOrNull() ?: 0) >= 60,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }
        },
        confirmButton = { TextButton(onClick = { parsed?.let { onSave(it,start) } }, enabled = parsed != null && !future) { Text("Сохранить") } },
        dismissButton = {
            Row {
                if (canDelete) TextButton(onClick = onDelete) { Text("Удалить попытку", color = Behind) }
                TextButton(onClick = onDismiss) { Text("Отмена") }
            }
        },
    )
}
