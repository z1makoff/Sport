package com.z1makoff.sport.ui.strength

import com.z1makoff.sport.body.BodyDao
import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
import com.z1makoff.sport.core.sessionDurationMs
import com.z1makoff.sport.core.stepReps
import com.z1makoff.sport.service.RestCountdown
import com.z1makoff.sport.service.RestTimerState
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
    var emptyDraft by remember { mutableStateOf(false) }
    var closing by remember { mutableStateOf(false) }
    val writes = remember { Mutex() }

    var session by remember { mutableStateOf<SessionEntity?>(null) }
    var dayName by remember { mutableStateOf("") }
    var bodyWeight by remember { mutableStateOf("") }
    val items = remember { mutableStateListOf<EntryUi>() }
    var previous by remember { mutableStateOf<Pair<SessionEntity, Map<String, EntryEntity>>?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var exerciseDialog by remember { mutableStateOf<SessionExerciseDialog?>(null) }

    // Live elapsed workout time while the session is active.
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    // Rest countdown timer between sets.
    val activeRest by RestCountdown.state.collectAsState()
    val restTimer = activeRest?.takeIf { it.sessionId == sessionId }
    var restRemainingMs by remember(restTimer) {
        mutableLongStateOf(restTimer?.remaining(System.currentTimeMillis()) ?: 0L)
    }
    val restDone = restTimer != null && restRemainingMs == 0L
    var pendingNotifAsked by remember { mutableStateOf(false) }

    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    val scope = rememberCoroutineScope()

    // Finish only after queued edits have reached Room, even on a rapid tap sequence.
    fun write(action: suspend () -> Unit) {
        if (!closing) scope.launch { writes.withLock { action() } }
    }

    val restActive = restTimer != null && !restDone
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
        bodyWeight = s.bodyWeightKg?.let { formatKg(it) } ?: ""
        items.clear()
        items.addAll(dao.entriesOnce(sessionId).map { it.toUi() })
        dao.previousSession(s.dayId, s.startedAt, s.id)?.let { p ->
            previous = p to dao.entriesOnce(p.id).associateBy { it.name }
        }
        dayName = dao.dayOnce(s.dayId)?.name ?: ""
        session = s
    }

    val isActive = session?.finished == false
    LaunchedEffect(session?.id, isActive) {
        while (isActive) {
            nowMs = System.currentTimeMillis()
            delay(1000L)
        }
    }

    LaunchedEffect(restTimer) {
        val timer = restTimer ?: return@LaunchedEffect
        while (restRemainingMs > 0) {
            delay(200L)
            restRemainingMs = timer.remaining(System.currentTimeMillis())
        }
    }

    fun startRest(label: String, nextSetHint: String, restSec: Int) {
        if (restSec <= 0) return
        if (Build.VERSION.SDK_INT >= 33 && !pendingNotifAsked) {
            pendingNotifAsked = true
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        RestCountdown.start(context, RestTimerState(
            sessionId, label, nextSetHint, restSec, System.currentTimeMillis() + restSec * 1000L,
        ))
    }

    fun adjustRest(deltaSec: Int) {
        val timer = restTimer ?: return
        RestCountdown.start(context, timer.adjusted(System.currentTimeMillis(), deltaSec))
    }

    fun stopRest() = RestCountdown.cancel(context, sessionId)

    fun finishWorkout() {
        val current = session ?: return
        if (closing || emptyDraft || confirmDelete) return
        closing = true
        scope.launch {
            writes.withLock {
                if (!current.finished) {
                    if (dao.entriesOnce(sessionId).none { entry -> parseReps(entry.reps).any { it != null } }) {
                        emptyDraft = true
                        closing = false
                        return@withLock
                    }
                    val finishNow = System.currentTimeMillis()
                    dao.updateSession(current.copy(
                        finished = true,
                        finishedAt = finishNow,
                        durationMs = sessionDurationMs(current.startedAt, finishNow),
                    ))
                }
                stopRest()
                onClose()
            }
        }
    }

    fun change(index: Int, ui: EntryUi) {
        if (closing) return
        val (ok, kg) = parseWeight(ui.weightText)
        val entry = ui.entry.copy(
            weightKg = if (ok) kg else ui.entry.weightKg,
            reps = formatReps(ui.reps.map { it.trim().toIntOrNull() }),
        )
        items[index] = ui.copy(entry = entry)
        write { dao.updateEntry(entry) }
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
                        TextButton(enabled = !closing, onClick = { finishWorkout() }) {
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
            val activeTimer = restTimer
            if (!s.finished) com.z1makoff.sport.health.PulseBar(restActive)
            if (activeTimer != null) {
                RestTimerBanner(
                    timer = activeTimer,
                    remainingMs = restRemainingMs,
                    done = restDone,
                    onMinus30s = { adjustRest(-30) },
                    onPlus30s = { adjustRest(30) },
                    onStop = { stopRest() },
                )
            } else if (!s.finished) {
                QuickRestStrip(
                    onStart = { sec -> startRest("Быстрый таймер", "следующий подход", sec) },
                )
            }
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
                                    write {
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
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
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
                                nextSetHint = nextSetLabel(ui.entry.sets, filled),
                                restSec = ui.entry.restSec,
                            )
                        },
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
                        enabled = !closing,
                        onClick = { finishWorkout() },
                        modifier = Modifier.fillMaxWidth().height(56.dp),
                    ) {
                        Text(
                            if (s.finished) "Готово" else "Завершить тренировку",
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }

    if (confirmDelete || emptyDraft) {
        fun dismiss() {
            confirmDelete = false
            emptyDraft = false
        }
        AlertDialog(
            onDismissRequest = { dismiss() },
            title = { Text(if (emptyDraft) "Нет записанных подходов" else "Удалить тренировку?") },
            text = { Text(if (emptyDraft) "Запишите хотя бы один подход или удалите черновик."
                          else "Все записанные подходы этого дня пропадут.") },
            confirmButton = {
                if (emptyDraft) {
                    TextButton(onClick = { dismiss() }) { Text("Продолжить") }
                } else {
                    TextButton(onClick = {
                        if (!closing) {
                            closing = true
                            dismiss()
                            stopRest()
                            scope.launch { writes.withLock { dao.deleteSession(sessionId) }; onClose() }
                        }
                    }) { Text("Удалить") }
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    if (emptyDraft) {
                        emptyDraft = false
                        confirmDelete = true
                    } else dismiss()
                }) { Text(if (emptyDraft) "Удалить черновик" else "Отмена") }
            },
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
                    write {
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
                    write { dao.updateEntry(updatedEntry) }
                },
                onDelete = {
                    exerciseDialog = null
                    val idToDelete = dlg.ui.entry.id
                    items.removeAt(dlg.index)
                    write { dao.deleteEntry(idToDelete) }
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
private fun RestTimerBanner(
    timer: RestTimerState,
    remainingMs: Long,
    done: Boolean,
    onMinus30s: () -> Unit,
    onPlus30s: () -> Unit,
    onStop: () -> Unit,
) {
    val totalMs = (timer.totalSec * 1000L).coerceAtLeast(1L)
    val progress = if (done) 1f else (1f - remainingMs.toFloat() / totalMs.toFloat()).coerceIn(0f, 1f)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .let { if (done) it.clickable(onClick = onStop) else it },
        colors = CardDefaults.cardColors(
            containerColor = if (done) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
        border = BorderStroke(
            width = 1.5.dp,
            color = if (done) Ahead else MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
        ),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        if (done) "Отдых закончен!" else "Отдых · ${timer.label}",
                        style = if (done) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = if (done) Ahead else MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        if (done) "${timer.label} · ${timer.nextSetHint}" else timer.nextSetHint,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (done) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!done) {
                    IconButton(onClick = onStop) {
                        Icon(Icons.Default.Close, contentDescription = "Остановить таймер")
                    }
                }
            }

            if (!done) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        formatTime(remainingMs),
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 38.sp,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        OutlinedButton(
                            onClick = onMinus30s,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        ) { Text("−30с") }
                        OutlinedButton(
                            onClick = onPlus30s,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        ) { Text("+30с") }
                    }
                }
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainer,
                )
            }
        }
    }
}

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
    val filledCount = ui.reps.count { it.isNotBlank() }
    val allDone = e.sets > 0 && filledCount >= e.sets
    var manualSetIndex by remember { mutableStateOf<Int?>(null) }

    fun updateSet(index: Int, value: String) {
        val marks = com.z1makoff.sport.health.SetMarks.update(e.setTimes, index, value.isNotBlank(), System.currentTimeMillis())
        onChange(ui.copy(entry = e.copy(setTimes = marks), reps = ui.reps.toMutableList().also { it[index] = value }))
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
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                        )
                    },
                    suffix = if (ui.weightText.isNotBlank()) ({ Text("кг") }) else null,
                    isError = !parseWeight(ui.weightText).first,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val next = ui.reps.indexOfFirst { it.isBlank() }
                if (next >= 0) {
                    val started = com.z1makoff.sport.health.SetMarks.start(e.setTimes, next)
                    TextButton(onClick = {
                        val times = com.z1makoff.sport.health.SetMarks.begin(e.setTimes, next, if (started == null) System.currentTimeMillis() else null)
                        onChange(ui.copy(entry = e.copy(setTimes = times)))
                    }) { Text(if (started == null) "Засечь подход ${next+1}" else "Идёт подход ${next+1} · отменить отсчёт") }
                }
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
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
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

            if (e.restSec > 0) {
                FilledTonalButton(
                    onClick = onStartRest,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ),
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Таймер отдыха · ${formatRest(e.restSec)}", fontWeight = FontWeight.SemiBold)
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
    val rowBg = if (done) Ahead.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceContainerLow
    val rowBorder = if (done) Ahead.copy(alpha = 0.65f) else MaterialTheme.colorScheme.outlineVariant

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(rowShape)
            .background(rowBg)
            .border(1.dp, rowBorder, rowShape)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            if (done) "Подход $setNumber\nЗаписано" else "Подход $setNumber",
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (done) FontWeight.SemiBold else FontWeight.Normal,
            color = if (done) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )

        StepperButton("−", onClick = onMinus)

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

        StepperButton("+", onClick = onPlus)

        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(if (done) Ahead else MaterialTheme.colorScheme.surfaceContainerHigh)
                .border(
                    width = 1.dp,
                    color = if (done) Ahead else MaterialTheme.colorScheme.outline,
                    shape = RoundedCornerShape(10.dp),
                )
                .clickable(onClick = onToggleDone),
            contentAlignment = Alignment.Center,
        ) {
            if (done) {
                Text("↶", fontSize = 22.sp, color = Color(0xFF042111),
                    modifier = Modifier.semantics { contentDescription = "Отменить запись подхода" })
            } else {
                Icon(Icons.Default.Check, contentDescription = "Записать подход",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun StepperButton(symbol: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClick = onClick),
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
