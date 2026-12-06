package com.z1makoff.sport.ui.strength

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.z1makoff.sport.core.formatKg
import com.z1makoff.sport.core.formatReps
import com.z1makoff.sport.core.formatWeight
import com.z1makoff.sport.core.parseReps
import com.z1makoff.sport.core.parseWeight
import com.z1makoff.sport.core.planBeaten
import com.z1makoff.sport.core.planLabel
import com.z1makoff.sport.core.repsSummary
import com.z1makoff.sport.strength.EntryEntity
import com.z1makoff.sport.strength.SessionEntity
import com.z1makoff.sport.strength.StrengthDao
import com.z1makoff.sport.ui.formatDay
import kotlinx.coroutines.launch

/** What is on screen for one exercise: the saved row plus the text as typed. */
private data class EntryUi(val entry: EntryEntity, val weightText: String, val reps: List<String>)

private fun EntryEntity.toUi() = EntryUi(
    entry = this,
    weightText = weightKg?.let { formatKg(it) } ?: "",
    reps = parseReps(reps).map { it?.toString() ?: "" },
)

/**
 * The gym screen: each exercise with its plan, weight and a box per set to type the reps.
 * Everything is saved as you type, so closing the app mid-workout loses nothing.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StrengthSessionScreen(dao: StrengthDao, sessionId: Long, onClose: () -> Unit) {
    var session by remember { mutableStateOf<SessionEntity?>(null) }
    var dayName by remember { mutableStateOf("") }
    var bodyWeight by remember { mutableStateOf("") }
    val items = remember { mutableStateListOf<EntryUi>() }
    var previous by remember { mutableStateOf<Pair<SessionEntity, Map<String, EntryEntity>>?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(sessionId) {
        val s = dao.sessionOnce(sessionId) ?: run { onClose(); return@LaunchedEffect }
        session = s
        bodyWeight = s.bodyWeightKg?.let { formatKg(it) } ?: ""
        items.clear()
        items.addAll(dao.entriesOnce(sessionId).map { it.toUi() })
        dao.previousSession(s.dayId, s.startedAt, s.id)?.let { p ->
            previous = p to dao.entriesOnce(p.id).associateBy { it.name }
        }
        dayName = dao.dayOnce(s.dayId)?.name ?: ""
    }

    fun change(index: Int, ui: EntryUi) {
        val (ok, kg) = parseWeight(ui.weightText)
        val entry = ui.entry.copy(
            weightKg = if (ok) kg else ui.entry.weightKg,
            reps = formatReps(ui.reps.map { it.trim().toIntOrNull() }),
        )
        items[index] = ui.copy(entry = entry)
        scope.launch { dao.updateEntry(entry) }
    }

    val s = session
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(dayName, fontWeight = FontWeight.Bold)
                        if (s != null) {
                            Text(formatDay(s.startedAt), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Назад") }
                },
                actions = {
                    IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, contentDescription = "Удалить") }
                },
            )
        },
    ) { pad ->
        if (s == null) return@Scaffold
        LazyColumn(
            Modifier.fillMaxSize().padding(pad).imePadding(),
            contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 32.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Мой вес сегодня, кг", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    OutlinedTextField(
                        value = bodyWeight,
                        onValueChange = { t ->
                            bodyWeight = t
                            val (ok, kg) = parseWeight(t)
                            if (ok) {
                                val upd = s.copy(bodyWeightKg = kg)
                                session = upd
                                scope.launch { dao.updateSession(upd) }
                            }
                        },
                        modifier = Modifier.width(96.dp),
                        singleLine = true,
                        placeholder = { Text(previous?.first?.bodyWeightKg?.let { formatKg(it) } ?: "") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                    )
                }
            }
            itemsIndexed(items, key = { _, it -> it.entry.id }) { index, ui ->
                ExerciseCard(ui, previous?.second?.get(ui.entry.name), previous?.first) { change(index, it) }
            }
            item {
                Button(
                    onClick = {
                        scope.launch {
                            dao.updateSession(s.copy(finished = true))
                            onClose()
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                ) { Text(if (s.finished) "Готово" else "Завершить тренировку") }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Удалить тренировку?") },
            text = { Text("Все записанные подходы этого дня пропадут.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch { dao.deleteSession(sessionId); onClose() }
                }) { Text("Удалить") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Отмена") } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExerciseCard(ui: EntryUi, last: EntryEntity?, lastSession: SessionEntity?, onChange: (EntryUi) -> Unit) {
    val e = ui.entry
    val lastReps = last?.let { parseReps(it.reps) }.orEmpty()
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(e.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "План ${planLabel(e.targetReps, e.sets)}",
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                OutlinedTextField(
                    value = ui.weightText,
                    onValueChange = { onChange(ui.copy(weightText = it)) },
                    modifier = Modifier.width(96.dp),
                    singleLine = true,
                    placeholder = { Text("свой") },
                    suffix = { Text("кг") },
                    isError = !parseWeight(ui.weightText).first,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                )
            }
            if (last != null && lastSession != null) {
                Text(
                    "В прошлый раз (${formatDay(lastSession.startedAt)}): ${repsSummary(last.reps).ifEmpty { "—" }} · ${formatWeight(last.weightKg)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ui.reps.forEachIndexed { i, text ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        OutlinedTextField(
                            value = text,
                            onValueChange = { t ->
                                val digits = t.filter { it.isDigit() }.take(3)
                                onChange(ui.copy(reps = ui.reps.toMutableList().also { it[i] = digits }))
                            },
                            modifier = Modifier.width(64.dp),
                            singleLine = true,
                            textStyle = MaterialTheme.typography.titleMedium.copy(textAlign = TextAlign.Center),
                            placeholder = {
                                Text(
                                    lastReps.getOrNull(i)?.toString() ?: e.targetReps?.toString() ?: "",
                                    Modifier.fillMaxWidth(),
                                    textAlign = TextAlign.Center,
                                )
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                        )
                        Text("${i + 1}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                IconButton(onClick = { onChange(ui.copy(reps = ui.reps + "")) }) {
                    Icon(Icons.Default.Add, contentDescription = "Ещё подход")
                }
            }
            if (planBeaten(e.targetReps, e.sets, ui.reps.map { it.toIntOrNull() })) {
                Text(
                    "План выполнен, в следующий раз можно добавить вес",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}
