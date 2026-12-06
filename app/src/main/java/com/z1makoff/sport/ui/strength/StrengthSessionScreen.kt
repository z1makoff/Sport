package com.z1makoff.sport.ui.strength

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.z1makoff.sport.audio.Cues
import com.z1makoff.sport.core.formatDuration
import com.z1makoff.sport.core.formatKg
import com.z1makoff.sport.core.formatReps
import com.z1makoff.sport.core.formatRest
import com.z1makoff.sport.core.formatTime
import com.z1makoff.sport.core.formatWeight
import com.z1makoff.sport.core.parseReps
import com.z1makoff.sport.core.parseWeight
import com.z1makoff.sport.core.planBeaten
import com.z1makoff.sport.core.planLabel
import com.z1makoff.sport.core.repsSummary
import com.z1makoff.sport.core.sessionDurationMs
import com.z1makoff.sport.strength.EntryEntity
import com.z1makoff.sport.strength.SessionEntity
import com.z1makoff.sport.strength.StrengthDao
import com.z1makoff.sport.ui.formatDay
import com.z1makoff.sport.ui.theme.Ahead
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What is on screen for one exercise: the saved row plus the text as typed. */
private data class EntryUi(val entry: EntryEntity, val weightText: String, val reps: List<String>)

private fun EntryEntity.toUi() = EntryUi(
    entry = this,
    weightText = weightKg?.let { formatKg(it) } ?: "",
    reps = parseReps(reps).map { it?.toString() ?: "" },
)

private sealed interface SessionExerciseDialog {
    data object Add : SessionExerciseDialog
    data class Edit(val index: Int, val ui: EntryUi) : SessionExerciseDialog
}

/**
 * The gym screen: each exercise with its plan, weight, per-exercise rest timer,
 * and automatic workout duration tracking from start to finish.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StrengthSessionScreen(dao: StrengthDao, sessionId: Long, onClose: () -> Unit) {
    val context = LocalContext.current
    val cues = remember(context) { Cues(context) }
    DisposableEffect(cues) { onDispose { cues.release() } }

    var session by remember { mutableStateOf<SessionEntity?>(null) }
    var dayName by remember { mutableStateOf("") }
    var bodyWeight by remember { mutableStateOf("") }
    val items = remember { mutableStateListOf<EntryUi>() }
    var previous by remember { mutableStateOf<Pair<SessionEntity, Map<String, EntryEntity>>?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var exerciseDialog by remember { mutableStateOf<SessionExerciseDialog?>(null) }

    // Live elapsed workout time while the session is active.
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    // Per-exercise rest countdown timer.
    var restLabel by remember { mutableStateOf<String?>(null) }
    var restEndAtMs by remember { mutableStateOf<Long?>(null) }
    var restRemainingMs by remember { mutableLongStateOf(0L) }
    var restDone by remember { mutableStateOf(false) }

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

    val isActive = session?.finished == false
    LaunchedEffect(session?.id, isActive) {
        while (isActive) {
            nowMs = System.currentTimeMillis()
            delay(1000L)
        }
    }

    LaunchedEffect(restEndAtMs) {
        val end = restEndAtMs ?: return@LaunchedEffect
        restDone = false
        while (true) {
            val left = (end - System.currentTimeMillis()).coerceAtLeast(0L)
            restRemainingMs = left
            if (left == 0L) {
                restDone = true
                cues.vibrate(400)
                cues.say("Отдых закончен")
                break
            }
            delay(250L)
        }
    }

    fun startRest(exerciseName: String, restSec: Int) {
        if (restSec <= 0) return
        restLabel = exerciseName
        restDone = false
        restRemainingMs = restSec * 1000L
        restEndAtMs = System.currentTimeMillis() + restSec * 1000L
    }

    fun stopRest() {
        restLabel = null
        restEndAtMs = null
        restRemainingMs = 0L
        restDone = false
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
                            if (!s.finished) {
                                val elapsed = sessionDurationMs(s.startedAt, nowMs)
                                Text(
                                    "идёт ${formatTime(elapsed)}",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontFamily = FontFamily.Monospace,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            } else {
                                val subtitle = buildString {
                                    append(formatDay(s.startedAt))
                                    s.durationMs?.takeIf { it > 0L }?.let {
                                        append(" · ")
                                        append(formatDuration(it))
                                    }
                                }
                                Text(
                                    subtitle,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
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
        Column(Modifier.fillMaxSize().padding(pad).imePadding()) {
            if (restLabel != null) {
                RestBanner(
                    exerciseName = restLabel ?: "",
                    remainingMs = restRemainingMs,
                    done = restDone,
                    onAdd30s = {
                        val base = maxOf(restEndAtMs ?: System.currentTimeMillis(), System.currentTimeMillis())
                        restDone = false
                        restEndAtMs = base + 30_000L
                    },
                    onStop = { stopRest() },
                )
            }
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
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
                    ExerciseCard(
                        ui = ui,
                        last = previous?.second?.get(ui.entry.name),
                        lastSession = previous?.first,
                        onChange = { change(index, it) },
                        onStartRest = { startRest(ui.entry.name, ui.entry.restSec) },
                        onEdit = { exerciseDialog = SessionExerciseDialog.Edit(index, ui) },
                    )
                }
                item {
                    OutlinedButton(
                        onClick = { exerciseDialog = SessionExerciseDialog.Add },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Добавить упражнение")
                    }
                }
                item {
                    Button(
                        onClick = {
                            scope.launch {
                                if (!s.finished) {
                                    val finishNow = System.currentTimeMillis()
                                    dao.updateSession(
                                        s.copy(
                                            finished = true,
                                            finishedAt = finishNow,
                                            durationMs = sessionDurationMs(s.startedAt, finishNow),
                                        )
                                    )
                                }
                                onClose()
                            }
                        },
                        modifier = Modifier.fillMaxWidth().height(56.dp),
                    ) { Text(if (s.finished) "Готово" else "Завершить тренировку") }
                }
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

    exerciseDialog?.let { dlg ->
        when (dlg) {
            SessionExerciseDialog.Add -> ExerciseEditDialog(
                title = "Добавить упражнение",
                canDelete = false,
                onDismiss = { exerciseDialog = null },
                onSave = { form ->
                    exerciseDialog = null
                    scope.launch {
                        val pos = (items.maxOfOrNull { it.entry.position } ?: -1) + 1
                        val fresh = EntryEntity(
                            sessionId = sessionId,
                            position = pos,
                            name = form.name,
                            targetReps = form.targetReps,
                            sets = form.sets,
                            weightKg = form.weightKg,
                            reps = formatReps(List(form.sets) { null }),
                            restSec = form.restSec,
                        )
                        val newId = dao.insertEntry(fresh)
                        items.add(fresh.copy(id = newId).toUi())
                    }
                },
            )
            is SessionExerciseDialog.Edit -> ExerciseEditDialog(
                title = "Изменить упражнение",
                initial = ExerciseFormValues(
                    name = dlg.ui.entry.name,
                    targetReps = dlg.ui.entry.targetReps,
                    sets = dlg.ui.entry.sets,
                    weightKg = dlg.ui.entry.weightKg,
                    restSec = dlg.ui.entry.restSec,
                ),
                canDelete = true,
                onDismiss = { exerciseDialog = null },
                onSave = { form ->
                    exerciseDialog = null
                    val currentReps = dlg.ui.reps.toMutableList()
                    while (currentReps.size < form.sets) currentReps.add("")
                    val updatedEntry = dlg.ui.entry.copy(
                        name = form.name,
                        targetReps = form.targetReps,
                        sets = form.sets,
                        weightKg = form.weightKg,
                        restSec = form.restSec,
                        reps = formatReps(currentReps.map { it.trim().toIntOrNull() }),
                    )
                    items[dlg.index] = EntryUi(
                        entry = updatedEntry,
                        weightText = form.weightKg?.let { formatKg(it) } ?: "",
                        reps = currentReps,
                    )
                    scope.launch { dao.updateEntry(updatedEntry) }
                },
                onDelete = {
                    exerciseDialog = null
                    val idToDelete = dlg.ui.entry.id
                    items.removeAt(dlg.index)
                    scope.launch { dao.deleteEntry(idToDelete) }
                },
            )
        }
    }
}

@Composable
private fun RestBanner(
    exerciseName: String,
    remainingMs: Long,
    done: Boolean,
    onAdd30s: () -> Unit,
    onStop: () -> Unit,
) {
    Surface(
        color = if (done) Ahead.copy(alpha = 0.2f) else MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 4.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    if (done) "Отдых закончен — пора в подход!" else "Отдых · $exerciseName",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (done) Ahead else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    if (done) "0:00" else formatTime(remainingMs),
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 26.sp,
                    color = if (done) Ahead else MaterialTheme.colorScheme.primary,
                )
            }
            TextButton(onClick = onAdd30s) { Text("+30с") }
            IconButton(onClick = onStop) {
                Icon(Icons.Default.Close, contentDescription = "Остановить отдых")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExerciseCard(
    ui: EntryUi,
    last: EntryEntity?,
    lastSession: SessionEntity?,
    onChange: (EntryUi) -> Unit,
    onStartRest: () -> Unit,
    onEdit: () -> Unit,
) {
    val e = ui.entry
    val lastReps = last?.let { parseReps(it.reps) }.orEmpty()
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    e.name,
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                IconButton(onClick = onEdit) {
                    Icon(
                        Icons.Default.Edit,
                        contentDescription = "Изменить упражнение",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "План ${planLabel(e.targetReps, e.sets)}",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    if (e.restSec > 0) {
                        FilledTonalButton(
                            onClick = onStartRest,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        ) {
                            Text("Отдых ${formatRest(e.restSec)}")
                        }
                    } else {
                        Text(
                            "Без отдыха",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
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
