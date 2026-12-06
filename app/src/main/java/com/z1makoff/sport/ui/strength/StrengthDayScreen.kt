package com.z1makoff.sport.ui.strength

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import com.z1makoff.sport.core.formatKg
import com.z1makoff.sport.core.formatWeight
import com.z1makoff.sport.core.planLabel
import com.z1makoff.sport.core.repsSummary
import com.z1makoff.sport.strength.EntryEntity
import com.z1makoff.sport.strength.SessionEntity
import com.z1makoff.sport.strength.StrengthDao
import com.z1makoff.sport.ui.formatDay
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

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
    var starting by remember { mutableStateOf(false) }
    var showRename by remember { mutableStateOf(false) }
    // Weights used last time: the plan shows those, not the original numbers.
    val lastWeights = sessions.firstOrNull()?.let { entries[it.id] }.orEmpty().associate { it.name to it.weightKg }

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
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        plan.forEach { ex ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(ex.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    "${planLabel(ex.targetReps, ex.sets)} · ${formatWeight(if (ex.name in lastWeights) lastWeights[ex.name] else ex.weightKg)}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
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
}

@Composable
private fun SessionCard(s: SessionEntity, entries: List<EntryEntity>, onClick: () -> Unit) {
    Card(
        Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row {
                Text(formatDay(s.startedAt), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                s.bodyWeightKg?.let {
                    Text("вес ${formatKg(it)} кг", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
