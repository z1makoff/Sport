package com.z1makoff.sport.ui.strength

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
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
import com.z1makoff.sport.core.formatTime
import com.z1makoff.sport.core.sessionDurationMs
import com.z1makoff.sport.rest.RestTimer
import com.z1makoff.sport.strength.DaySummary
import com.z1makoff.sport.strength.StrengthDao
import com.z1makoff.sport.strength.StrengthDayEntity
import com.z1makoff.sport.ui.formatDay
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Prominent banner at the very top of Home when a strength workout is currently in progress. */
@Composable
fun ActiveSessionBanner(dao: StrengthDao, onOpenSession: (Long) -> Unit) {
    val flow = remember(dao) { dao.daySummaries() }
    val days by flow.collectAsStateWithLifecycle(initialValue = emptyList())
    val active = days.firstOrNull { it.draftId != null } ?: return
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

/** "Силовые дни" block on «Мои тренировки». */
@Composable
fun StrengthDaysSection(dao: StrengthDao, onOpenDay: (Long) -> Unit) {
    LaunchedEffect(dao) { dao.seedIfEmpty() }
    val flow = remember(dao) { dao.daySummaries() }
    val days by flow.collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = rememberCoroutineScope()
    var showCreate by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            "Тренировки",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp, top = 4.dp),
        )
        days.forEach { d ->
            DayCard(d = d, onClick = { onOpenDay(d.id) })
        }
        OutlinedButton(
            onClick = { showCreate = true },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(Icons.Default.Add, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text("Добавить тренировку")
        }
    }

    if (showCreate) {
        RenameStrengthDayDialog(
            title = "Новая тренировка",
            initialName = "",
            initialNote = "",
            onDismiss = { showCreate = false },
            onSave = { name, note ->
                showCreate = false
                scope.launch {
                    val pos = dao.maxDayPosition() + 1
                    val newId = dao.insertDay(StrengthDayEntity(name = name, note = note, position = pos))
                    onOpenDay(newId)
                }
            },
        )
    }
}

@Composable
private fun DayCard(d: DaySummary, onClick: () -> Unit) {
    Card(
        Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Row(
            Modifier.padding(start = 16.dp, top = 14.dp, bottom = 14.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    d.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (d.note.isNotBlank()) {
                    Text(d.note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                if (d.draftId != null) {
                    Text("идёт сейчас", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                }
                val last = d.lastAt
                Text(
                    if (last == null) "ещё не было" else formatDay(last),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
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
