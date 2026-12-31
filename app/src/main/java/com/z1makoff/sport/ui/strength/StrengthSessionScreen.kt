package com.z1makoff.sport.ui.strength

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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.z1makoff.sport.body.BodyDao
import com.z1makoff.sport.core.LiftResult
import com.z1makoff.sport.core.RecordState
import com.z1makoff.sport.core.defaultRepsForSet
import com.z1makoff.sport.core.formatDuration
import com.z1makoff.sport.core.formatKg
import com.z1makoff.sport.core.formatReps
import com.z1makoff.sport.core.formatRepsCount
import com.z1makoff.sport.core.formatRest
import com.z1makoff.sport.core.formatTime
import com.z1makoff.sport.core.formatWeight
import com.z1makoff.sport.core.parseReps
import com.z1makoff.sport.core.parseWeight
import com.z1makoff.sport.core.rangeBeaten
import com.z1makoff.sport.ui.RpePicker
import com.z1makoff.sport.core.planRangeLabel
import com.z1makoff.sport.core.heavierBodyProgress
import com.z1makoff.sport.core.LoadHint
import com.z1makoff.sport.core.PastLift
import com.z1makoff.sport.core.loadHint
import com.z1makoff.sport.core.stallHint
import com.z1makoff.sport.core.stallText
import com.z1makoff.sport.core.tdeeByWeight
import com.z1makoff.sport.core.dailyDeficit
import com.z1makoff.sport.body.point
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import com.z1makoff.sport.core.loadHintText
import com.z1makoff.sport.strength.lift
import com.z1makoff.sport.core.recordState
import com.z1makoff.sport.core.repsSummary
import com.z1makoff.sport.core.restHint
import com.z1makoff.sport.core.sessionDurationMs
import com.z1makoff.sport.core.stepReps
import com.z1makoff.sport.core.stepWeight
import com.z1makoff.sport.health.PulseBar
import com.z1makoff.sport.health.SetMarks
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
import com.z1makoff.sport.ui.theme.Behind
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** What is on screen for one exercise: the saved row plus the text as typed. */
private data class EntryUi(val entry: EntryEntity, val weightText: String, val reps: List<String>) {
    val totalReps: Int get() = reps.sumOf { it.trim().toIntOrNull() ?: 0 }
}

private fun EntryEntity.toUi() = EntryUi(
    entry = this,
    weightText = weightKg?.let { formatKg(it) } ?: "",
    reps = parseReps(reps).map { it?.toString() ?: "" },
)

private sealed interface SessionExerciseDialog {
    data object Add : SessionExerciseDialog
    data class Edit(val index: Int, val ui: EntryUi) : SessionExerciseDialog
}

private const val NONE = -1L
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
    var history by remember { mutableStateOf<List<LiftResult>>(emptyList()) }
    // Earlier workouts per exercise, newest first: load hints, body weight records, stalls.
    var past by remember { mutableStateOf<Map<String, List<PastLift>>>(emptyMap()) }
    // Food below the real burn (by weight trend), kcal a day; null = not enough data.
    var deficit by remember { mutableStateOf<Int?>(null) }
    // The exercise opened by hand or by finishing the one before it; NONE = the first one with sets left.
    var openId by rememberSaveable { mutableLongStateOf(NONE) }
    var closing by remember { mutableStateOf(false) }
    val writes = remember { Mutex() }
    var askBodyWeight by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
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
        history = dao.entriesBefore(s.startedAt, s.id)
            .map { LiftResult(it.name, it.weightKg, parseReps(it.reps).sumOf { r -> r ?: 0 }) }
        past = dao.pastEntries(s.startedAt, s.id).groupBy { it.entry.name }.mapValues { (_, list) -> list.map { it.lift() } }
        if (!s.finished) {
            val day = sessionDate(s.startedAt)
            val food = body.meals().first().groupBy { LocalDate.parse(it.date) }.mapValues { (_, v) -> v.sumOf { it.kcal } }
            val incomplete = body.dayMarks().first().filter { it.incomplete }.map { LocalDate.parse(it.date) }.toSet()
            val tdee = tdeeByWeight(body.weights().first().map { it.point() }, food, day, incomplete).first?.kcal
            deficit = dailyDeficit(tdee, food, day, incomplete)
        }
        // Already weighed today: no need to ask again. Old workouts keep the field so it can be corrected.
        askBodyWeight = s.bodyWeightKg == null || s.finished
        bodyWeight = s.bodyWeightKg?.let { formatKg(it) } ?: ""
        dayName = dao.dayOnce(s.dayId)?.name ?: ""
        dao.previousSession(s.dayId, s.startedAt, s.id)?.let { p ->
            previous = p to dao.entriesOnce(p.id).associateBy { it.name }
        }
        val loaded = dao.entriesOnce(sessionId).map { it.toUi() }
        items.clear()
        items.addAll(loaded)
        // Last: the list appears only now, when the reps suggested from last time are known.
        session = s
    }

    val isActive = session?.finished == false
    LaunchedEffect(session?.id, isActive) {
        while (isActive) {
            nowMs = System.currentTimeMillis()
            delay(1000L)
        }
    }

    // One edit at a time, and the workout closes only after the last one has reached the database.
    fun write(action: suspend () -> Unit) {
        if (!closing) scope.launch { writes.withLock { action() } }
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
        // Exercise done: fold it and open the next one.
        openId = if (ui.reps.any { it.isBlank() }) ui.entry.id else next?.entry?.id ?: NONE
        val hint = restHint(ui.reps.size, ui.reps.count { it.isNotBlank() }, next?.entry?.name)
        if (hint == null) RestTimer.stop(context)
        else startRest(ui.entry.name, hint, ui.entry.restSec, source = "${ui.entry.id}:$set")
    }

    fun finishWorkout(rpe: Int? = null) {
        val current = session ?: return
        if (closing) return
        closing = true
        scope.launch {
            writes.withLock {
                if (!current.finished) {
                    RestTimer.stop(context)
                    val finishNow = System.currentTimeMillis()
                    dao.updateSession(
                        current.copy(
                            finished = true,
                            finishedAt = finishNow,
                            durationMs = sessionDurationMs(current.startedAt, finishNow),
                            rpe = rpe,
                        )
                    )
                }
            }
            onClose()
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

    fun record(ui: EntryUi) = recordState(history, ui.entry.name, ui.entry.weightKg, ui.totalReps)

    val doneSets = items.sumOf { ui -> ui.reps.count { it.isNotBlank() } }
    val plannedSets = items.sumOf { it.reps.size }
    val allDone = plannedSets > 0 && doneSets == plannedSets
    val openEntryId = when {
        items.any { it.entry.id == openId } -> openId
        session?.finished == false -> items.firstOrNull { o -> o.reps.any { it.isBlank() } }?.entry?.id
        else -> null
    }
    LaunchedEffect(openEntryId) {
        val index = items.indexOfFirst { it.entry.id == openEntryId }
        if (index < 0) return@LaunchedEffect
        delay(250L) // let the cards fold first
        val info = listState.layoutInfo
        val row = info.visibleItemsInfo.firstOrNull { it.key == openEntryId }
        val fits = row != null && row.offset >= 0 && row.offset + row.size <= info.viewportEndOffset
        if (!fits) listState.animateScrollToItem(index + if (askBodyWeight) 1 else 0)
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
                                val setsPart = if (plannedSets > 0) " · $doneSets из $plannedSets" else ""
                                Text(
                                    "${formatTime(elapsed)}$setsPart",
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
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
            if (!s.finished) {
                SetsProgress(done = doneSets, total = plannedSets)
                PulseBar(restActive, restDone = rest?.done == true)
            }
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 32.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (askBodyWeight) item(key = "body-weight") {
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
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                                )
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                        )
                    }
                }
                itemsIndexed(items, key = { _, it -> it.entry.id }) { index, ui ->
                    if (ui.entry.id == openEntryId) {
                        OpenExerciseCard(
                            ui = ui,
                            last = previous?.second?.get(ui.entry.name),
                            // Only before the first set of a live workout.
                            hint = if (!s.finished && ui.reps.all { it.isBlank() })
                                loadHint(ui.entry.name, past[ui.entry.name].orEmpty(), ui.entry.weightKg) else null,
                            stall = if (!s.finished && ui.reps.all { it.isBlank() })
                                stallHint(past[ui.entry.name].orEmpty(), s.startedAt, deficit)?.let(::stallText) else null,
                            record = record(ui),
                            onChange = { change(index, it) },
                            onSetLogged = { set -> onSetLogged(index, set) },
                            onSetCleared = { set -> RestTimer.stopIfFrom(context, "${ui.entry.id}:$set") },
                            onEdit = { exerciseDialog = SessionExerciseDialog.Edit(index, ui) },
                        )
                    } else {
                        FoldedExerciseCard(ui, record(ui)) { openId = ui.entry.id }
                    }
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
                    // Prominent only when there is nothing left to do.
                    val finish = { if (s.finished) finishWorkout() else confirmFinish = true }
                    if (s.finished || allDone) {
                        Button(onClick = finish, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                            Text(if (s.finished) "Готово" else "Завершить тренировку", fontWeight = FontWeight.Bold)
                        }
                    } else {
                        TextButton(onClick = finish, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                            Text("Завершить раньше")
                        }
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

    if (confirmFinish && doneSets == 0) {
        AlertDialog(
            onDismissRequest = { confirmFinish = false },
            title = { Text("Нет записанных подходов") },
            text = { Text("Запиши хотя бы один подход или удали тренировку.") },
            confirmButton = { TextButton(onClick = { confirmFinish = false }) { Text("Продолжить") } },
            dismissButton = { TextButton(onClick = { confirmFinish = false; confirmDelete = true }) { Text("Удалить") } },
        )
    } else if (confirmFinish) {
        var rpe by remember { mutableStateOf<Int?>(null) }
        AlertDialog(
            onDismissRequest = { confirmFinish = false },
            title = { Text(if (allDone) "$dayName: всё сделано" else "Завершить тренировку?") },
            text = {
                val elapsed = s?.let { formatDuration(sessionDurationMs(it.startedAt, nowMs)) }.orEmpty()
                val records = items.filter { it.totalReps > 0 }.mapNotNull { ui ->
                    val what = "${ui.entry.name}: ${formatRepsCount(ui.totalReps)}, ${formatWeight(ui.entry.weightKg)}"
                    when (val rec = record(ui)) {
                        is RecordState.Chase -> if (rec.left == 0) "$what (было ${rec.best})" else null
                        RecordState.NewWeight -> "$what (новый вес)"
                        RecordState.FirstTime -> null
                    }
                }
                val heavierBody = items.mapNotNull { ui ->
                    heavierBodyProgress(ui.entry.name, past[ui.entry.name].orEmpty(), ui.entry.weightKg, s?.bodyWeightKg, ui.totalReps)
                        ?.let { "${ui.entry.name}: столько же повторов, а вес тела с поясом больше на ${formatKg(it)} кг" }
                }
                val heavier = items.filter { ui -> rangeBeaten(ui.entry.targetReps, ui.entry.targetRepsMax, ui.entry.sets, ui.reps.map { it.toIntOrNull() }) }
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("Подходов: $doneSets из $plannedSets. Время: $elapsed.")
                    if (records.isNotEmpty()) {
                        Text("Рекорды", color = Ahead, fontWeight = FontWeight.Bold)
                        records.forEach { Text(it) }
                    }
                    if (heavierBody.isNotEmpty()) {
                        Text("Сильнее с учётом веса тела", color = Ahead, fontWeight = FontWeight.Bold)
                        heavierBody.forEach { Text(it) }
                    }
                    if (heavier.isNotEmpty()) {
                        Text("План выполнен, в следующий раз можно добавить вес: " + heavier.joinToString(", ") { it.entry.name })
                    }
                    RpePicker(rpe) { rpe = it }
                }
            },
            confirmButton = {
                TextButton(onClick = { confirmFinish = false; finishWorkout(rpe) }) { Text("Завершить") }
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
                    if (!closing) {
                        closing = true
                        scope.launch { writes.withLock { dao.deleteSession(sessionId) }; onClose() }
                    }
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
                    write {
                        val pos = (items.maxOfOrNull { it.entry.position } ?: -1) + 1
                        val fresh = EntryEntity(
                            sessionId = sessionId,
                            position = pos,
                            name = form.name,
                            targetReps = form.targetReps,
                            targetRepsMax = form.targetRepsMax,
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
                    targetRepsMax = dlg.ui.entry.targetRepsMax,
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
                        targetRepsMax = form.targetRepsMax,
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
                    val removed = items.removeAt(dlg.index)
                    write {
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

/** "Пробуем 82,5 кг?" with one tap to take the new weight. */
@Composable
private fun LoadHintRow(hint: LoadHint, onTake: (Double) -> Unit) {
    val kg = when (hint) {
        is LoadHint.AddWeight -> hint.kg
        is LoadHint.AddBelt -> hint.kg
        is LoadHint.MoreReps -> null
    }
    val why = when (hint) {
        is LoadHint.AddWeight -> hint.why
        is LoadHint.AddBelt -> hint.why
        is LoadHint.MoreReps -> hint.why
    }
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(12.dp)) {
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(loadHintText(hint), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                Text(why, style = MaterialTheme.typography.bodySmall)
            }
            if (kg != null) TextButton(onClick = { onTake(kg) }) { Text("Да, ${formatKg(kg)} кг") }
        }
    }
}

/** One segment per set, green when done. */
@Composable
private fun SetsProgress(done: Int, total: Int) {
    if (total <= 0) return
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
            .clearAndSetSemantics { contentDescription = "Сделано подходов: $done из $total" },
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        repeat(total) { i ->
            val color by animateColorAsState(
                if (i < done) Ahead else MaterialTheme.colorScheme.surfaceContainerHighest, label = "segment",
            )
            Box(Modifier.weight(1f).height(5.dp).clip(RoundedCornerShape(3.dp)).background(color))
        }
    }
}

@Composable
private fun FoldedExerciseCard(ui: EntryUi, record: RecordState, onOpen: () -> Unit) {
    val filled = ui.reps.count { it.isNotBlank() }
    val done = ui.reps.isNotEmpty() && filled == ui.reps.size
    val beaten = ui.totalReps > 0 && (record == RecordState.NewWeight || (record is RecordState.Chase && record.left == 0))
    Card(
        onClick = onOpen,
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(ui.entry.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                if (filled > 0) {
                    Text(
                        "${repsSummary(ui.entry.reps)} · ${formatWeight(ui.entry.weightKg)}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Text(
                when {
                    beaten && done -> "рекорд"
                    done -> "готово"
                    else -> "$filled из ${ui.reps.size}"
                },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (beaten && done) FontWeight.Bold else FontWeight.Normal,
                color = if (done) Ahead else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** The exercise being done now: weight, reps and one big button that records the set. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OpenExerciseCard(
    ui: EntryUi,
    last: EntryEntity?,
    hint: LoadHint?,
    stall: String? = null,
    record: RecordState,
    onChange: (EntryUi) -> Unit,
    onSetLogged: (Int) -> Unit,
    onSetCleared: (Int) -> Unit,
    onEdit: () -> Unit,
) {
    val e = ui.entry
    val view = LocalView.current
    val lastReps = last?.let { parseReps(it.reps) }.orEmpty()
    val nextSet = ui.reps.indexOfFirst { it.isBlank() }
    var reps by rememberSaveable(e.id, nextSet) {
        mutableIntStateOf(if (nextSet < 0) 0 else defaultRepsForSet(nextSet, lastReps, e.targetReps))
    }
    var editSet by remember { mutableStateOf<Int?>(null) }
    var typeWeight by remember { mutableStateOf(false) }
    var typeReps by remember { mutableStateOf(false) }

    fun withSet(index: Int, value: String) = ui.copy(
        entry = e.copy(setTimes = SetMarks.update(e.setTimes, index, value.isNotBlank(), System.currentTimeMillis())),
        reps = ui.reps.toMutableList().also { it[index] = value },
    )
    fun setWeight(kg: Double?) = onChange(ui.copy(weightText = kg?.let { formatKg(it) } ?: ""))

    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Column(
            Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(e.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(
                        if (last != null) "Прошлый раз: ${repsSummary(last.reps).ifEmpty { "—" }} · ${formatWeight(last.weightKg)}"
                        else "План ${planRangeLabel(e.targetReps, e.targetRepsMax, e.sets)}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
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

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                maxItemsInEachRow = 5,
            ) {
                ui.reps.forEachIndexed { i, text ->
                    SetChip(
                        number = i + 1,
                        text = text.ifBlank { defaultRepsForSet(i, lastReps, e.targetReps).toString() },
                        done = text.isNotBlank(),
                        next = i == nextSet,
                        modifier = Modifier.weight(1f),
                        onClick = { editSet = i },
                    )
                }
            }

            if (hint != null) LoadHintRow(hint) { kg -> view.hapticConfirm(); setWeight(kg) }
            else if (stall != null) Text(stall, style = MaterialTheme.typography.bodySmall, color = Behind)

            val (recordText, recordColor) = when {
                record is RecordState.Chase && record.left == 0 ->
                    "Рекорд побит: ${formatRepsCount(ui.totalReps)}, было ${record.best}" to Ahead
                record is RecordState.Chase -> "До рекорда ещё ${formatRepsCount(record.left)}" to MaterialTheme.colorScheme.onSurface
                record == RecordState.NewWeight -> "Такого веса ещё не было, любой результат станет рекордом" to MaterialTheme.colorScheme.onSurface
                else -> "Первый раз: результат станет рекордом" to MaterialTheme.colorScheme.onSurface
            }
            Text(recordText, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = recordColor)

            StepperRow(
                value = e.weightKg?.let { formatKg(it) } ?: "свой вес",
                unit = if (e.weightKg == null) null else "кг",
                minus = "Меньше вес",
                plus = "Больше вес",
                onMinus = { view.hapticTick(); setWeight(stepWeight(e.weightKg, up = false)) },
                onPlus = { view.hapticTick(); setWeight(stepWeight(e.weightKg, up = true)) },
                onType = { typeWeight = true },
            )
            if (nextSet >= 0) {
                StepperRow(
                    value = reps.toString(),
                    unit = formatRepsCount(reps).substringAfter(' '),
                    minus = "Меньше повторов",
                    plus = "Больше повторов",
                    onMinus = { view.hapticTick(); reps = stepReps(reps, reps, -1) },
                    onPlus = { view.hapticTick(); reps = stepReps(reps, reps, +1) },
                    onType = { typeReps = true },
                )
                Button(
                    onClick = {
                        onChange(withSet(nextSet, reps.toString()))
                        onSetLogged(nextSet)
                    },
                    modifier = Modifier.fillMaxWidth().height(60.dp),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Text("Записать подход ${nextSet + 1}", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
                // Optional: with a start time the set goes to Health Connect as a segment of its own.
                val started = SetMarks.start(e.setTimes, nextSet) != null
                TextButton(
                    onClick = {
                        val now = if (started) null else System.currentTimeMillis()
                        onChange(ui.copy(entry = e.copy(setTimes = SetMarks.begin(e.setTimes, nextSet, now))))
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (started) "Идёт подход ${nextSet + 1} · отменить отсчёт" else "Засечь подход ${nextSet + 1}")
                }
            } else {
                OutlinedButton(
                    onClick = { onChange(ui.copy(reps = ui.reps + "")) },
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Ещё подход")
                }
            }
        }
    }

    editSet?.let { i ->
        val done = ui.reps.getOrNull(i)?.isNotBlank() == true
        ManualRepsDialog(
            title = "Подход ${i + 1}",
            initial = ui.reps.getOrNull(i)?.takeIf { it.isNotBlank() } ?: defaultRepsForSet(i, lastReps, e.targetReps).toString(),
            onDismiss = { editSet = null },
            onSave = { value ->
                editSet = null
                onChange(withSet(i, value))
                if (!done) onSetLogged(i)
            },
            // A recorded set can be cleared; an empty one can be dropped, unless it is the only one.
            removeLabel = if (done) "Стереть" else "Убрать подход",
            onRemove = if (!done && ui.reps.size <= 1) null else ({
                editSet = null
                if (done) {
                    onChange(withSet(i, ""))
                    onSetCleared(i)
                } else {
                    onChange(
                        ui.copy(
                            entry = e.copy(setTimes = SetMarks.remove(e.setTimes, i)),
                            reps = ui.reps.filterIndexed { j, _ -> j != i },
                        )
                    )
                }
            }),
        )
    }
    if (typeReps) {
        ManualRepsDialog(
            title = "Подход ${nextSet + 1}",
            initial = reps.toString(),
            onDismiss = { typeReps = false },
            onSave = { typeReps = false; reps = it.toInt() },
        )
    }
    if (typeWeight) {
        WeightInputDialog(e.weightKg, onDismiss = { typeWeight = false }) { typeWeight = false; setWeight(it) }
    }
}

@Composable
private fun SetChip(number: Int, text: String, done: Boolean, next: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    val bg by animateColorAsState(
        if (done) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.surfaceContainerLow, label = "chip",
    )
    Box(
        modifier
            .widthIn(min = 48.dp)
            .height(48.dp)
            .clip(shape)
            .background(bg)
            .then(if (next) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, shape) else Modifier)
            .clickable(onClick = onClick)
            .semantics { contentDescription = if (done) "Подход $number: $text, записан" else "Подход $number, не сделан" },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            color = when {
                done -> MaterialTheme.colorScheme.onTertiaryContainer
                next -> MaterialTheme.colorScheme.onSurface
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}

@Composable
private fun StepperRow(
    value: String,
    unit: String?,
    minus: String,
    plus: String,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
    onType: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StepperButton("−", minus, onMinus)
        Column(
            Modifier.weight(1f).heightIn(min = 56.dp).clip(RoundedCornerShape(12.dp))
                .clickable(onClickLabel = "Ввести число", onClick = onType),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(value, fontSize = if (unit == null) 22.sp else 30.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            if (unit != null) {
                Text(unit, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        StepperButton("+", plus, onPlus)
    }
}

@Composable
internal fun StepperButton(symbol: String, description: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(56.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .clickable(onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Text(symbol, fontSize = 26.sp, fontWeight = FontWeight.Bold)
    }
}

/** Typed weight; empty means body weight. */
@Composable
private fun WeightInputDialog(initial: Double?, onDismiss: () -> Unit, onSave: (Double?) -> Unit) {
    var text by remember { mutableStateOf(initial?.let { formatKg(it) } ?: "") }
    val (ok, kg) = parseWeight(text)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Вес") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("кг, пусто = свой вес") },
                singleLine = true,
                isError = !ok,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = { TextButton(onClick = { onSave(kg) }, enabled = ok) { Text("Сохранить") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}

@Composable
private fun ManualRepsDialog(
    title: String,
    initial: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
    removeLabel: String = "",
    onRemove: (() -> Unit)? = null,
) {
    var text by remember(initial) { mutableStateOf(initial) }
    val valid = text.toIntOrNull()?.let { it in 0..999 } == true
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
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
            Row {
                if (onRemove != null) TextButton(onClick = onRemove) { Text(removeLabel, color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = onDismiss) { Text("Отмена") }
            }
        },
    )
}

private fun sessionDate(millis: Long): java.time.LocalDate =
    java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
