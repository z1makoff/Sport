package com.z1makoff.sport.ui.strength

import com.z1makoff.sport.body.BodyDao
import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.z1makoff.sport.core.defaultRepsForSet
import com.z1makoff.sport.core.formatDuration
import com.z1makoff.sport.core.formatKg
import com.z1makoff.sport.core.formatReps
import com.z1makoff.sport.core.formatRest
import com.z1makoff.sport.core.formatTime
import com.z1makoff.sport.core.formatWeight
import com.z1makoff.sport.core.nextSetLabel
import com.z1makoff.sport.core.parseReps
import com.z1makoff.sport.core.parseWeight
import com.z1makoff.sport.core.planBeaten
import com.z1makoff.sport.core.planLabel
import com.z1makoff.sport.core.repsSummary
import com.z1makoff.sport.core.restHint
import com.z1makoff.sport.core.sessionDurationMs
import com.z1makoff.sport.core.stepReps
import com.z1makoff.sport.rest.RestState
import com.z1makoff.sport.rest.RestTimer
import com.z1makoff.sport.strength.EntryEntity
import com.z1makoff.sport.strength.SessionEntity
import com.z1makoff.sport.strength.StrengthDao
import com.z1makoff.sport.ui.LocalUndo
import com.z1makoff.sport.ui.formatDay
import com.z1makoff.sport.ui.hapticConfirm
import com.z1makoff.sport.ui.hapticTick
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

private val QUICK_REST_PRESETS = listOf(60, 120, 180)

/**
 * The gym screen: each exercise with its plan, weight, per-exercise rest countdown timer
 * (works with screen on or in background notification), and automatic workout duration tracking.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StrengthSessionScreen(dao: StrengthDao, body: BodyDao, sessionId: Long, onClose: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val undo = LocalUndo.current

    var session by remember { mutableStateOf<SessionEntity?>(null) }
    var dayName by remember { mutableStateOf("") }
    var bodyWeight by remember { mutableStateOf("") }
    val items = remember { mutableStateListOf<EntryUi>() }
    var previous by remember { mutableStateOf<Pair<SessionEntity, Map<String, EntryEntity>>?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmFinish by remember { mutableStateOf(false) }
    var exerciseDialog by remember { mutableStateOf<SessionExerciseDialog?>(null) }

    // Live elapsed workout time while the session is active.
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    // The countdown itself lives in RestTimer, so it goes on when this screen is closed.
    val rest by RestTimer.state.collectAsStateWithLifecycle()
    var pendingNotifAsked by remember { mutableStateOf(false) }

    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    val scope = rememberCoroutineScope()

    val restActive = rest?.done == false
    DisposableEffect(restActive) {
        view.keepScreenOn = restActive
        onDispose { view.keepScreenOn = false }
    }

    LaunchedEffect(sessionId) {
        var s = dao.sessionOnce(sessionId) ?: run { onClose(); return@LaunchedEffect }
        // Weighed in this morning on the «Тело» tab? Use that, so it is typed only once a day.
        if (s.bodyWeightKg == null && !s.finished) {
            body.weightOn(sessionDate(s.startedAt).toString())?.let { w ->
                s = s.copy(bodyWeightKg = w.kg)
                dao.updateSession(s)
            }
        }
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

    fun startRest(label: String, hint: String, restSec: Int, source: String? = null) {
        if (restSec <= 0) return
        if (Build.VERSION.SDK_INT >= 33 && !pendingNotifAsked) {
            pendingNotifAsked = true
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        RestTimer.start(context, sessionId, label, hint, restSec, source)
    }

    /** A set was just recorded: rest starts by itself, except after the very last set. */
    fun onSetLogged(index: Int, set: Int) {
        view.hapticConfirm()
        if (session?.finished != false) return
        val ui = items[index]
        val next = (items.drop(index + 1) + items.take(index)).firstOrNull { o -> o.reps.any { it.isBlank() } }
        val hint = restHint(ui.reps.size, ui.reps.count { it.isNotBlank() }, next?.entry?.name)
        if (hint == null) RestTimer.stop(context)
        else startRest(ui.entry.name, hint, ui.entry.restSec, source = "${ui.entry.id}:$set")
    }

    fun finishWorkout() {
        val current = session ?: return
        if (!current.finished) RestTimer.stop(context)
        scope.launch {
            if (!current.finished) {
                val finishNow = System.currentTimeMillis()
                dao.updateSession(
                    current.copy(
                        finished = true,
                        finishedAt = finishNow,
                        durationMs = sessionDurationMs(current.startedAt, finishNow),
                    )
                )
            }
            onClose()
        }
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

    val doneSets = items.sumOf { ui -> ui.reps.count { it.isNotBlank() } }
    val plannedSets = items.sumOf { it.entry.sets }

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
                                val setsPart = if (plannedSets > 0) " · $doneSets/$plannedSets подх." else ""
                                Text(
                                    "идёт ${formatTime(elapsed)}$setsPart",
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
                    if (s != null && !s.finished) {
                        TextButton(onClick = { confirmFinish = true }) {
                            Text("Завершить", fontWeight = FontWeight.SemiBold)
                        }
                    }
                    IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Default.Delete, contentDescription = "Удалить") }
                },
            )
        },
    ) { pad ->
        if (s == null) return@Scaffold
        Column(Modifier.fillMaxSize().padding(pad).imePadding()) {
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 32.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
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
                                    scope.launch {
                                        dao.updateSession(upd)
                                        // The same number goes to the weight log and its chart.
                                        if (kg != null && kg >= 20.0) body.setWeight(sessionDate(s.startedAt), kg)
                                    }
                                }
                            },
                            modifier = Modifier.width(104.dp),
                            singleLine = true,
                            placeholder = {
                                Text(
                                    previous?.first?.bodyWeightKg?.let { formatKg(it) } ?: "—",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                                )
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                        )
                    }
                }
                itemsIndexed(items, key = { _, it -> it.entry.id }) { index, ui ->
                    val filled = ui.reps.count { it.isNotBlank() }
                    ExerciseCard(
                        ui = ui,
                        last = previous?.second?.get(ui.entry.name),
                        lastSession = previous?.first,
                        onChange = { change(index, it) },
                        onStartRest = {
                            startRest(
                                label = ui.entry.name,
                                hint = nextSetLabel(ui.reps.size, filled),
                                restSec = ui.entry.restSec,
                            )
                        },
                        onSetLogged = { set -> onSetLogged(index, set) },
                        onSetCleared = { set -> RestTimer.stopIfFrom(context, "${ui.entry.id}:$set") },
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
                        onClick = { if (s.finished) finishWorkout() else confirmFinish = true },
                        modifier = Modifier.fillMaxWidth().height(56.dp),
                    ) {
                        Text(
                            if (s.finished) "Готово" else "Завершить тренировку",
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
            // Below the list, so the exercises do not jump when a rest starts or ends.
            val activeRest = rest
            if (activeRest != null) {
                RestTimerBar(
                    rest = activeRest,
                    onMinus30s = { view.hapticTick(); RestTimer.adjust(context, -30) },
                    onPlus30s = { view.hapticTick(); RestTimer.adjust(context, 30) },
                    onStop = { RestTimer.stop(context) },
                )
            } else if (!s.finished) {
                QuickRestStrip(
                    onStart = { sec -> startRest("Быстрый таймер", "следующий подход", sec) },
                )
            }
        }
    }

    if (confirmFinish) {
        AlertDialog(
            onDismissRequest = { confirmFinish = false },
            title = { Text("Завершить тренировку?") },
            text = {
                val elapsed = s?.let { formatDuration(sessionDurationMs(it.startedAt, nowMs)) }.orEmpty()
                Text("Подходов сделано: $doneSets из $plannedSets. Время: $elapsed.")
            },
            confirmButton = {
                TextButton(onClick = { confirmFinish = false; finishWorkout() }) { Text("Завершить") }
            },
            dismissButton = { TextButton(onClick = { confirmFinish = false }) { Text("Вернуться") } },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Удалить тренировку?") },
            text = { Text("Все записанные подходы этого дня пропадут.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    RestTimer.stop(context)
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
                    val removed = items.removeAt(dlg.index)
                    scope.launch {
                        dao.deleteEntry(removed.entry.id)
                        undo.show("Упражнение удалено") {
                            dao.insertEntry(removed.entry)
                            items.add(dlg.index.coerceAtMost(items.size), removed)
                        }
                    }
                },
            )
        }
    }
}

@Composable
private fun QuickRestStrip(onStart: (Int) -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                "Отдых:",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            QUICK_REST_PRESETS.forEach { sec ->
                FilterChip(
                    selected = false,
                    onClick = { onStart(sec) },
                    label = { Text(formatRest(sec)) },
                )
            }
        }
    }
}

@Composable
private fun RestTimerBar(rest: RestState, onMinus30s: () -> Unit, onPlus30s: () -> Unit, onStop: () -> Unit) {
    // Ticks here, so only this bar redraws and not the whole workout.
    var remainingMs by remember(rest) { mutableLongStateOf((rest.endAtMs - System.currentTimeMillis()).coerceAtLeast(0L)) }
    LaunchedEffect(rest) {
        while (!rest.done && remainingMs > 0L) {
            delay(200L)
            remainingMs = (rest.endAtMs - System.currentTimeMillis()).coerceAtLeast(0L)
        }
    }
    val left = if (rest.done) 0f else (remainingMs / (rest.totalSec * 1000f).coerceAtLeast(1f)).coerceIn(0f, 1f)
    Surface(
        color = if (rest.done) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth().clickable(enabled = rest.done, onClick = onStop),
    ) {
        Column(
            Modifier.padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                if (rest.done) "${rest.label} · ${rest.hint}" else "Отдых · ${rest.hint}",
                style = MaterialTheme.typography.bodyMedium,
                color = if (rest.done) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    if (rest.done) "Пора!" else formatTime(remainingMs + 999L),
                    modifier = Modifier.weight(1f),
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 34.sp,
                    color = if (rest.done) Ahead else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
                RestButton("−30", "Убавить 30 секунд", onMinus30s)
                RestButton("+30", "Добавить 30 секунд", onPlus30s)
                IconButton(onClick = onStop, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Остановить таймер")
                }
            }
            LinearProgressIndicator(
                progress = { left },
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainer,
            )
        }
    }
}

@Composable
private fun RestButton(text: String, description: String, onClick: () -> Unit) {
    FilledTonalButton(
        onClick = onClick,
        modifier = Modifier.height(48.dp).semantics { contentDescription = description },
        contentPadding = PaddingValues(horizontal = 14.dp),
    ) { Text(text) }
}

@Composable
private fun ExerciseCard(
    ui: EntryUi,
    last: EntryEntity?,
    lastSession: SessionEntity?,
    onChange: (EntryUi) -> Unit,
    onStartRest: () -> Unit,
    onSetLogged: (Int) -> Unit,
    onSetCleared: (Int) -> Unit,
    onEdit: () -> Unit,
) {
    val e = ui.entry
    val lastReps = last?.let { parseReps(it.reps) }.orEmpty()
    val filledCount = ui.reps.count { it.isNotBlank() }
    val allDone = e.sets > 0 && filledCount >= e.sets
    var manualSetIndex by remember { mutableStateOf<Int?>(null) }
    val view = LocalView.current

    fun updateSet(index: Int, value: String) {
        val wasBlank = ui.reps[index].isBlank()
        onChange(ui.copy(reps = ui.reps.toMutableList().also { it[index] = value }))
        when {
            wasBlank && value.isNotBlank() -> onSetLogged(index)
            !wasBlank && value.isBlank() -> onSetCleared(index)
            else -> view.hapticTick()
        }
    }

    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        e.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        "План ${planLabel(e.targetReps, e.sets)} · сделано $filledCount из ${e.sets}",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (allDone) Ahead else MaterialTheme.colorScheme.primary,
                    )
                }
                IconButton(onClick = onEdit) {
                    Icon(
                        Icons.Default.Edit,
                        contentDescription = "Изменить упражнение",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (last != null && lastSession != null) {
                    Text(
                        "Прошлый раз (${formatDay(lastSession.startedAt)}):\n${repsSummary(last.reps).ifEmpty { "—" }} · ${formatWeight(last.weightKg)}",
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(
                        "Вес",
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OutlinedTextField(
                    value = ui.weightText,
                    onValueChange = { onChange(ui.copy(weightText = it)) },
                    modifier = Modifier.width(116.dp),
                    singleLine = true,
                    placeholder = {
                        Text(
                            "свой вес",
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                        )
                    },
                    suffix = if (ui.weightText.isNotBlank()) ({ Text("кг") }) else null,
                    isError = !parseWeight(ui.weightText).first,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ui.reps.forEachIndexed { i, text ->
                    val logged = text.trim().toIntOrNull()
                    val defaultVal = defaultRepsForSet(i, lastReps, e.targetReps)
                    SetStepperRow(
                        setNumber = i + 1,
                        loggedReps = logged,
                        defaultReps = defaultVal,
                        onMinus = {
                            val next = stepReps(logged, defaultVal, -1)
                            updateSet(i, next.toString())
                        },
                        onPlus = {
                            val next = stepReps(logged, defaultVal, +1)
                            updateSet(i, next.toString())
                        },
                        onToggleDone = {
                            if (logged != null) updateSet(i, "") else updateSet(i, defaultVal.toString())
                        },
                        onManualEdit = { manualSetIndex = i },
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (e.restSec > 0) {
                        TextButton(
                            onClick = onStartRest,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Отдых ${formatRest(e.restSec)}")
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(
                        onClick = { onChange(ui.copy(reps = ui.reps + "")) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Ещё подход")
                    }
                }
            }

            if (planBeaten(e.targetReps, e.sets, ui.reps.map { it.toIntOrNull() })) {
                Text(
                    "План выполнен, в следующий раз можно добавить вес",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Ahead,
                )
            }
        }
    }

    manualSetIndex?.let { idx ->
        val defaultVal = defaultRepsForSet(idx, lastReps, e.targetReps)
        val initialText = ui.reps.getOrNull(idx)?.takeIf { it.isNotBlank() } ?: defaultVal.toString()
        ManualRepsDialog(
            setNumber = idx + 1,
            initial = initialText,
            onDismiss = { manualSetIndex = null },
            onSave = { value ->
                manualSetIndex = null
                updateSet(idx, value)
            },
        )
    }
}

@Composable
private fun SetStepperRow(
    setNumber: Int,
    loggedReps: Int?,
    defaultReps: Int,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
    onToggleDone: () -> Unit,
    onManualEdit: () -> Unit,
) {
    val done = loggedReps != null
    val displayed = loggedReps ?: defaultReps
    val rowShape = RoundedCornerShape(10.dp)
    val rowBg by animateColorAsState(
        if (done) Ahead.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceContainerLow, label = "row",
    )
    val rowBorder by animateColorAsState(
        if (done) Ahead.copy(alpha = 0.65f) else MaterialTheme.colorScheme.outlineVariant, label = "border",
    )
    val checkBg by animateColorAsState(
        if (done) Ahead else MaterialTheme.colorScheme.surfaceContainerHigh, label = "check",
    )

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(rowShape)
            .background(rowBg)
            .border(1.dp, rowBorder, rowShape)
            .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            "Подход $setNumber",
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (done) FontWeight.SemiBold else FontWeight.Normal,
            color = if (done) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )

        StepperButton("−", "Меньше повторов", onClick = onMinus)

        Box(
            modifier = Modifier
                .width(52.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onManualEdit)
                .padding(vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = displayed.toString(),
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 20.sp,
                color = if (done) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                textAlign = TextAlign.Center,
            )
        }

        StepperButton("+", "Больше повторов", onClick = onPlus)

        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(checkBg)
                .border(
                    width = 1.dp,
                    color = if (done) Ahead else MaterialTheme.colorScheme.outline,
                    shape = RoundedCornerShape(10.dp),
                )
                .clickable(onClick = onToggleDone),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Default.Check,
                contentDescription = if (done) "Снять отметку" else "Записать подход",
                tint = if (done) Color(0xFF042111) else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun StepperButton(symbol: String, description: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClickLabel = description, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = symbol,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun ManualRepsDialog(
    setNumber: Int,
    initial: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var text by remember(initial) { mutableStateOf(initial) }
    val valid = text.toIntOrNull()?.let { it in 0..999 } == true
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Подход $setNumber") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.filter(Char::isDigit).take(3) },
                label = { Text("Сколько повторов") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onSave(text) }, enabled = valid) { Text("Сохранить") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}

private fun sessionDate(millis: Long): java.time.LocalDate =
    java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
