package com.z1makoff.sport.ui.strength

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.z1makoff.sport.core.formatDuration
import com.z1makoff.sport.core.formatKg
import com.z1makoff.sport.core.formatRest
import com.z1makoff.sport.core.formatWeight
import com.z1makoff.sport.core.planRangeLabel
import com.z1makoff.sport.core.repsSummary
import com.z1makoff.sport.strength.DayExerciseEntity
import com.z1makoff.sport.strength.EntryEntity
import com.z1makoff.sport.strength.SessionEntity
import com.z1makoff.sport.strength.StrengthDao
import com.z1makoff.sport.ui.LocalUndo
import com.z1makoff.sport.strength.startWeight
import com.z1makoff.sport.ui.formatDay
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private sealed interface PlanDialog {
    data object New : PlanDialog
    data class Edit(val exercise: DayExerciseEntity) : PlanDialog
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StrengthDayScreen(dao: StrengthDao, dayId: Long, onOpenSession: (Long) -> Unit, onBack: () -> Unit) {
    val dayFlow = remember(dayId) { dao.day(dayId) }
    val planFlow = remember(dayId) { dao.dayExercises(dayId) }
    val sessionsFlow = remember(dayId) { dao.finishedSessions(dayId) }
    val entriesFlow = remember(dayId) { dao.finishedEntries(dayId).map { l -> l.groupBy { it.sessionId } } }
    val draftFlow = remember(dayId) { dao.daySummaries().map { l -> l.firstOrNull { it.id == dayId }?.draftId } }
    val day by dayFlow.collectAsStateWithLifecycle(initialValue = null)
    val plan by planFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val sessions by sessionsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val entries by entriesFlow.collectAsStateWithLifecycle(initialValue = emptyMap())
    val draftId by draftFlow.collectAsStateWithLifecycle(initialValue = null)
    val scope = rememberCoroutineScope()
    val undo = LocalUndo.current
    var starting by remember { mutableStateOf(false) }
    var showRename by remember { mutableStateOf(false) }
    var planDialog by remember { mutableStateOf<PlanDialog?>(null) }
    val previous = sessions.firstOrNull()
    val lastEntries = previous?.let { entries[it.id] }.orEmpty()
    fun startWeight(ex: DayExerciseEntity) =
        ex.startWeight(previous?.startedAt, lastEntries.firstOrNull { it.name == ex.name })

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(day?.name ?: "", fontWeight = FontWeight.Bold)
                        val note = day?.note.orEmpty()
                        if (note.isNotBlank()) {
                            Text(note, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад") }
                },
                actions = {
                    if (day != null) {
                        IconButton(onClick = { showRename = true }) {
                            Icon(Icons.Default.Edit, contentDescription = "Переименовать")
                        }
                    }
                },
            )
        },
    ) { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad),
            contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 32.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    )
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (plan.isEmpty()) {
                            Text(
                                "Упражнений пока нет. Добавь первое упражнение ниже.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        plan.forEachIndexed { index, ex ->
                            if (index > 0) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { planDialog = PlanDialog.Edit(ex) }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(ex.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                                    val w = startWeight(ex)
                                    val last = lastEntries.firstOrNull { it.name == ex.name }
                                    if (last != null && last.weightKg != w) {
                                        Text("Прошлый раз · ${formatWeight(last.weightKg)}",
                                            style = MaterialTheme.typography.bodySmall)
                                    }
                                    Text(
                                        "${planRangeLabel(ex.targetReps, ex.targetRepsMax, ex.sets)} · ${formatWeight(w)} · отдых ${formatRest(ex.restSec)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Icon(
                                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = "Изменить упражнение",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = { planDialog = PlanDialog.New },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Добавить упражнение")
                        }
                    }
                }
            }
            item {
                val draft = draftId
                Button(
                    onClick = {
                        if (draft != null) onOpenSession(draft)
                        else if (!starting) {
                            starting = true
                            scope.launch {
                                onOpenSession(dao.startSession(dayId, System.currentTimeMillis()))
                                starting = false
                            }
                        }
                    },
                    enabled = draft != null || plan.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                    Text(if (draft != null) "  Продолжить тренировку" else "  Начать тренировку")
                }
            }
            if (sessions.isNotEmpty()) {
                item {
                    Text(
                        "История",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp, top = 8.dp),
                    )
                }
            }
            items(sessions, key = { it.id }) { s ->
                SessionCard(s, entries[s.id].orEmpty()) { onOpenSession(s.id) }
                com.z1makoff.sport.health.SessionLink(s.startedAt, s.durationMs ?: s.finishedAt?.minus(s.startedAt) ?: 0L,
                    entries[s.id].orEmpty().flatMap { com.z1makoff.sport.health.SetMarks.ends(it.setTimes) })
            }
        }
    }

    val currentDay = day
    if (showRename && currentDay != null) {
        RenameStrengthDayDialog(
            initialName = currentDay.name,
            initialNote = currentDay.note,
            onDismiss = { showRename = false },
            onSave = { name, note ->
                showRename = false
                scope.launch { dao.updateDay(currentDay.id, name, note) }
            },
        )
    }

    planDialog?.let { dlg ->
        when (dlg) {
            PlanDialog.New -> ExerciseEditDialog(
                title = "Новое упражнение",
                canDelete = false,
                onDismiss = { planDialog = null },
                onSave = { form ->
                    planDialog = null
                    scope.launch {
                        val pos = dao.maxDayExercisePosition(dayId) + 1
                        dao.insertDayExercise(
                            DayExerciseEntity(
                                dayId = dayId,
                                position = pos,
                                weightEditedAt = System.currentTimeMillis(),
                                name = form.name,
                                targetReps = form.targetReps,
                                targetRepsMax = form.targetRepsMax,
                                sets = form.sets,
                                weightKg = form.weightKg,
                                restSec = form.restSec,
                            )
                        )
                    }
                },
            )
            is PlanDialog.Edit -> ExerciseEditDialog(
                title = "Изменить упражнение",
                initial = ExerciseFormValues(
                    name = dlg.exercise.name,
                    targetReps = dlg.exercise.targetReps,
                    targetRepsMax = dlg.exercise.targetRepsMax,
                    sets = dlg.exercise.sets,
                    weightKg = startWeight(dlg.exercise),
                    restSec = dlg.exercise.restSec,
                ),
                canDelete = true,
                onDismiss = { planDialog = null },
                onSave = { form ->
                    planDialog = null
                    scope.launch {
                        val changed = form.weightKg != startWeight(dlg.exercise) || form.name != dlg.exercise.name
                        dao.updateDayExercise(
                            dlg.exercise.copy(
                                weightEditedAt = if (changed) System.currentTimeMillis() else dlg.exercise.weightEditedAt,
                                name = form.name,
                                targetReps = form.targetReps,
                                targetRepsMax = form.targetRepsMax,
                                sets = form.sets,
                                weightKg = if (changed) form.weightKg else dlg.exercise.weightKg,
                                restSec = form.restSec,
                            )
                        )
                    }
                },
                onDelete = {
                    planDialog = null
                    scope.launch {
                        dao.deleteDayExercise(dlg.exercise.id)
                        undo.show("Упражнение удалено") { dao.insertDayExercise(dlg.exercise) }
                    }
                },
            )
        }
    }
}

@Composable
private fun SessionCard(s: SessionEntity, entries: List<EntryEntity>, onClick: () -> Unit) {
    Card(
        Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(formatDay(s.startedAt), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                val meta = buildList {
                    s.durationMs?.takeIf { it > 0L }?.let { add(formatDuration(it)) }
                    s.bodyWeightKg?.let { add("вес ${formatKg(it)} кг") }
                }
                if (meta.isNotEmpty()) {
                    Text(
                        meta.joinToString(" · "),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            entries.forEach { e ->
                val done = repsSummary(e.reps)
                Text(
                    "${e.name} · ${formatWeight(e.weightKg)}: ${done.ifEmpty { "—" }}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
