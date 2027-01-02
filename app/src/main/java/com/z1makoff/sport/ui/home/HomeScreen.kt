package com.z1makoff.sport.ui.home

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
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.z1makoff.sport.R
import com.z1makoff.sport.core.formatTime
import com.z1makoff.sport.core.goalFor
import androidx.compose.ui.platform.LocalContext
import com.z1makoff.sport.ui.run.savedGoalMode
import com.z1makoff.sport.data.SportDao
import com.z1makoff.sport.data.WorkoutSummary
import com.z1makoff.sport.strength.DaySummary
import com.z1makoff.sport.strength.StrengthDao
import com.z1makoff.sport.strength.StrengthDayEntity
import com.z1makoff.sport.ui.formatDay
import com.z1makoff.sport.ui.strength.RenameStrengthDayDialog
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    dao: SportDao,
    strength: StrengthDao,
    onOpen: (Long) -> Unit,
    onCreate: () -> Unit,
    onOpenDay: (Long) -> Unit,
    onBackup: () -> Unit = {},
    header: @Composable () -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
) {
    val flow = remember(dao) { dao.summaries() }
    val items by flow.collectAsStateWithLifecycle(initialValue = null)
    val daysFlow = remember(strength) { strength.daySummaries() }
    val days by daysFlow.collectAsStateWithLifecycle(initialValue = null)
    val scope = rememberCoroutineScope()
    var askKind by remember { mutableStateOf(false) }
    var newDay by remember { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Мои тренировки", fontWeight = FontWeight.Bold) },
                actions = {
                    IconButton(onClick = onBackup) {
                        Icon(painterResource(R.drawable.ic_cloud), contentDescription = "Резервная копия")
                    }
                },
            )
        },
        bottomBar = bottomBar,
    ) { pad ->
        val list = items.orEmpty()
        LazyColumn(
            Modifier.fillMaxSize().padding(pad),
            contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "header") { header() }
            if (items != null && days != null) {
                item(key = "title") {
                    Text(
                        "Все тренировки",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 4.dp, top = 8.dp),
                    )
                }
                items(days.orEmpty(), key = { "day${it.id}" }) { d ->
                    DayCard(d = d, onClick = { onOpenDay(d.id) })
                }
                items(list, key = { it.id }) { w ->
                    WorkoutCard(w = w, onClick = { onOpen(w.id) })
                }
                item(key = "add") {
                    OutlinedButton(onClick = { askKind = true }, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Text("  Новая тренировка")
                    }
                }
            }
        }
    }

    if (askKind) {
        AlertDialog(
            onDismissRequest = { askKind = false },
            title = { Text("Новая тренировка") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    KindOption("Силовая", "Подходы, вес и отдых между ними") { askKind = false; newDay = true }
                    KindOption("На время", "Круг упражнений на секундомер: бьёшь свой рекорд") { askKind = false; onCreate() }
                }
            },
            confirmButton = { TextButton(onClick = { askKind = false }) { Text("Отмена") } },
        )
    }
    if (newDay) {
        RenameStrengthDayDialog(
            title = "Новая силовая",
            initialName = "",
            initialNote = "",
            onDismiss = { newDay = false },
            onSave = { name, note ->
                newDay = false
                scope.launch {
                    val pos = strength.maxDayPosition() + 1
                    onOpenDay(strength.insertDay(StrengthDayEntity(name = name, note = note, position = pos)))
                }
            },
        )
    }
}

@Composable
private fun KindOption(title: String, text: String, onClick: () -> Unit) {
    Card(
        Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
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
                Text(d.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                if (d.note.isNotBlank()) {
                    Text(d.note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (d.draftId != null) {
                Text("идёт сейчас", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            } else {
                Text(
                    d.lastAt?.let { formatDay(it) } ?: "ещё не было",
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
private fun WorkoutCard(w: WorkoutSummary, onClick: () -> Unit) {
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
                    w.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    when {
                        w.attempts == 0 -> "Ещё не было попыток"
                        else -> "Попыток: ${w.attempts} · последняя ${formatDay(w.lastAt ?: 0)}"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val best = w.bestMs
            if (best != null) {
                Column(horizontalAlignment = Alignment.End) {
                    Text("побей", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        formatTime(goalFor(best, savedGoalMode(LocalContext.current))!!),
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 22.sp,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text("рекорд ${formatTime(best)}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            )
        }
    }
}
