package com.z1makoff.sport.ui.body

import android.graphics.BitmapFactory
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.z1makoff.sport.body.BodyDao
import com.z1makoff.sport.body.MealEntity
import com.z1makoff.sport.body.SelfieStore
import com.z1makoff.sport.body.TimelapseExporter
import com.z1makoff.sport.body.TimelapseState
import com.z1makoff.sport.body.localDate
import com.z1makoff.sport.body.meal
import com.z1makoff.sport.body.point
import com.z1makoff.sport.core.TimelapsePeriod
import com.z1makoff.sport.core.dailyKcal
import com.z1makoff.sport.core.formatKg
import com.z1makoff.sport.core.formatKgDelta
import com.z1makoff.sport.core.formatTime
import com.z1makoff.sport.core.kcalSummary
import com.z1makoff.sport.core.lastDays
import com.z1makoff.sport.core.selfieStreak
import com.z1makoff.sport.core.timelapseDates
import com.z1makoff.sport.core.timelapseLengthMs
import com.z1makoff.sport.core.weightSummary
import com.z1makoff.sport.data.SportDao
import com.z1makoff.sport.strength.StrengthDao
import com.z1makoff.sport.ui.LocalUndo
import com.z1makoff.sport.ui.theme.Ahead
import com.z1makoff.sport.ui.theme.Behind
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private enum class Range(val label: String, val days: Int?) { D30("30 дн", 30), D90("90 дн", 90), Y1("Год", 365), All("Всё", null) }

private val TIME = DateTimeFormatter.ofPattern("HH:mm")

/**
 * «Тело»: today's check-in, weight statistics and chart, calories vs goal, the selfie strip
 * and the timelapse export. Charts mark training days so you see weight and food next to training.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BodyScreen(
    body: BodyDao,
    sport: SportDao,
    strength: StrengthDao,
    onSelfie: () -> Unit,
    bottomBar: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val undo = LocalUndo.current
    val today = LocalDate.now()

    val weightsFlow = remember(body) { body.weights() }
    val mealsFlow = remember(body) { body.meals() }
    val selfiesFlow = remember(body) { body.selfies() }
    val settingsFlow = remember(body) { body.settings() }
    val recentFlow = remember(body) { body.recentMeals() }
    val weights by weightsFlow.collectAsStateWithLifecycle(emptyList())
    val meals by mealsFlow.collectAsStateWithLifecycle(emptyList())
    val selfies by selfiesFlow.collectAsStateWithLifecycle(emptyList())
    val settings by settingsFlow.collectAsStateWithLifecycle(null)
    val recent by recentFlow.collectAsStateWithLifecycle(emptyList())
    val training = rememberTrainingDays(sport, strength)
    val export by TimelapseExporter.state.collectAsStateWithLifecycle()

    var range by rememberSaveable { mutableStateOf(Range.D90) }
    var editWeight by remember { mutableStateOf<LocalDate?>(null) }
    var editMeal by remember { mutableStateOf<MealEntity?>(null) }
    var goalDialog by remember { mutableStateOf(false) }
    var playSelfie by remember { mutableStateOf<LocalDate?>(null) }
    var deleteSelfie by remember { mutableStateOf<LocalDate?>(null) }
    var withDates by remember { mutableStateOf(true) }
    var showAllWeights by rememberSaveable { mutableStateOf(false) }

    val points = remember(weights) { weights.map { it.point() } }
    val summary = remember(points, today) { weightSummary(points, today) }
    val goal = settings?.kcalGoal
    val kcalDays = remember(meals, today) { dailyKcal(meals.map { it.meal() }, today, 14) }
    val kcal7 = remember(kcalDays, goal) { kcalSummary(kcalDays.takeLast(7), today, goal) }
    val kcal14 = remember(kcalDays, goal) { kcalSummary(kcalDays, today, goal) }
    val selfieDates = remember(selfies) { selfies.map { it.localDate }.toSet() }
    val streak = selfieStreak(selfieDates, today)
    val training30 = training.count { !it.isBefore(today.minusDays(29)) && !it.isAfter(today) }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Тело", fontWeight = FontWeight.Bold) }) },
        bottomBar = bottomBar,
    ) { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad),
            contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { TodayCheckInCard(body, onSelfie) }

            // ---------- Weight ----------
            item {
                Section("Вес") {
                    if (summary.latest == null) {
                        Hint("Впиши вес в карточке «Сегодня» — здесь появятся график и изменения. Вес из силовых тренировок подтягивается сам.")
                    } else {
                        Cells(
                            listOf(
                                Triple("Сейчас", "${formatKg(summary.latest.kg)} кг", null),
                                Triple("За 7 дней", formatKgDelta(summary.change7), deltaColor(summary.change7)),
                                Triple("За 30 дней", formatKgDelta(summary.change30), deltaColor(summary.change30)),
                                Triple(
                                    summary.first?.let { "С ${it.date.format(DateTimeFormatter.ofPattern("d.MM.yy"))}" } ?: "С начала",
                                    formatKgDelta(summary.changeAll), deltaColor(summary.changeAll),
                                ),
                                Triple("Минимум", "${formatKg(summary.min!!.kg)} кг", null),
                                Triple("Средний за неделю", summary.avg7?.let { "${formatKg(Math.round(it * 10) / 10.0)} кг" } ?: "—", null),
                            )
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Range.entries.forEach { r ->
                                FilterChip(selected = r == range, onClick = { range = r }, label = { Text(r.label) })
                            }
                        }
                        val shown = lastDays(points.sortedBy { it.date }, today, range.days) { it.date }
                        if (shown.isEmpty()) {
                            Hint("За этот период записей нет.")
                        } else {
                            val from = range.days?.let { today.minusDays((it - 1).toLong()) } ?: shown.first().date
                            WeightChart(shown, from, today, training)
                            Text(
                                "Точки — взвешивания, линия — среднее за 7 дней, зелёные риски — дни тренировок. " +
                                    "За 30 дней: ${formatKgDelta(summary.change30)} кг при $training30 тренировках.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            // ---------- Calories ----------
            item {
                Section("Калории", action = { TextButton(onClick = { goalDialog = true }) { Text(if (goal == null) "Задать цель" else "Цель $goal") } }) {
                    Cells(
                        listOf(
                            Triple("Сегодня", "${kcal7.today}", if (goal != null && kcal7.today > goal) Behind else null),
                            Triple("Среднее за 7 дн", kcal7.avgLogged?.toString() ?: "—", null),
                            Triple("Записано дней (14)", "${kcal14.loggedDays}", null),
                            Triple("Выше цели (14)", if (goal == null) "—" else "${kcal14.daysOverGoal}", if (kcal14.daysOverGoal > 0) Behind else null),
                        )
                    )
                    KcalBars(kcalDays, goal, training)
                    val todays = meals.filter { it.date == today.toString() }
                    if (todays.isEmpty()) {
                        Hint("Пиши ккал после каждого приёма пищи — кнопка «Еда» в карточке «Сегодня».")
                    } else {
                        todays.forEach { m ->
                            Row(
                                Modifier.fillMaxWidth().clickable { editMeal = m }.padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(java.time.Instant.ofEpochMilli(m.eatenAt).atZone(java.time.ZoneId.systemDefault()).format(TIME),
                                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.width(48.dp))
                                Text(m.name.ifBlank { "Еда" }, Modifier.weight(1f))
                                Text("${m.kcal} ккал", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            // ---------- Selfies & timelapse ----------
            item {
                Section("Селфи-таймлапс") {
                    Cells(
                        listOf(
                            Triple("Подряд дней", "$streak", if (streak > 0) Ahead else null),
                            Triple("Всего видео", "${selfies.size}", null),
                        )
                    )
                    if (selfies.isEmpty()) {
                        Hint("Каждый день — 1 секунда селфи. Из 30 дней получится 30 секунд видео, из 3 месяцев — около полутора минут. Видео хранятся только в приложении, в галерею не попадают.")
                    } else {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(selfies.take(60), key = { it.date }) { s ->
                                SelfieThumb(s.localDate) { playSelfie = s.localDate }
                            }
                        }
                        when (val st = export) {
                            is TimelapseState.Working -> {
                                Text("Собираю таймлапс из ${st.clips} видео… ${st.percent}%")
                                LinearProgressIndicator(progress = { st.percent / 100f }, modifier = Modifier.fillMaxWidth())
                                TextButton(onClick = { TimelapseExporter.cancel() }) { Text("Отменить") }
                            }
                            is TimelapseState.Done -> {
                                Text("Готово: ${st.clips} дней, ${formatTime(timelapseLengthMs(st.clips))}", color = Ahead, fontWeight = FontWeight.SemiBold)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(onClick = { TimelapseExporter.share(context, st.file) }) { Text("Поделиться") }
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                        OutlinedButton(onClick = {
                                            val ok = TimelapseExporter.saveToGallery(context, st.file)
                                            Toast.makeText(context, if (ok) "Сохранено в Movies/Sport" else "Не удалось сохранить", Toast.LENGTH_SHORT).show()
                                        }) { Text("В галерею") }
                                    }
                                }
                                TextButton(onClick = { TimelapseExporter.reset() }) { Text("Собрать другой") }
                            }
                            else -> {
                                if (st is TimelapseState.Failed) Text(st.message, color = MaterialTheme.colorScheme.error)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(checked = withDates, onCheckedChange = { withDates = it })
                                    Text("Дата на каждом кадре")
                                }
                                TimelapsePeriod.entries.forEach { p ->
                                    val dates = timelapseDates(selfieDates, today, p)
                                    OutlinedButton(
                                        onClick = { TimelapseExporter.start(context, dates, withDates) },
                                        enabled = dates.isNotEmpty(),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text("${p.label}: ${dates.size} видео · ${formatTime(timelapseLengthMs(dates.size))}")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // ---------- Weight history ----------
            if (weights.isNotEmpty()) {
                item { Text("История веса", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp)) }
                val list = if (showAllWeights) weights else weights.take(14)
                items(list, key = { "w" + it.date }) { w ->
                    val idx = weights.indexOf(w)
                    val prev = weights.getOrNull(idx + 1)
                    val d = LocalDate.parse(w.date)
                    Row(
                        Modifier.fillMaxWidth().clickable { editWeight = d }.padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(formatBodyDate(d, today), Modifier.weight(1f))
                        if (d in training) Text("тренировка  ", style = MaterialTheme.typography.labelSmall, color = Ahead)
                        prev?.let {
                            val delta = w.kg - it.kg
                            Text(formatKgDelta(delta) + "  ", style = MaterialTheme.typography.labelMedium, color = deltaColor(delta) ?: MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text("${formatKg(w.kg)} кг", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                }
                if (weights.size > 14 && !showAllWeights) {
                    item { TextButton(onClick = { showAllWeights = true }) { Text("Показать все (${weights.size})") } }
                }
            }
        }
    }

    editWeight?.let { start ->
        WeightDialog(
            initialDate = start,
            existing = { d -> weights.firstOrNull { it.date == d.toString() }?.kg },
            hint = weights.firstOrNull()?.kg,
            onDismiss = { editWeight = null },
            onSave = { d, kg -> scope.launch { body.setWeight(d, kg); editWeight = null } },
            onDelete = { d ->
                val old = weights.firstOrNull { it.date == d.toString() }
                scope.launch {
                    body.deleteWeight(d.toString())
                    editWeight = null
                    if (old != null) undo.show("Вес удалён") { body.upsertWeight(old) }
                }
            },
        )
    }
    editMeal?.let { m ->
        MealDialog(
            initial = m,
            initialDate = today,
            recent = recent,
            onDismiss = { editMeal = null },
            onSave = { d, name, k -> scope.launch { body.updateMeal(m.copy(date = d.toString(), name = name, kcal = k)); editMeal = null } },
            onDelete = {
                scope.launch {
                    body.deleteMeal(m.id)
                    editMeal = null
                    undo.show("Запись о еде удалена") { body.insertMeal(m) }
                }
            },
        )
    }
    if (goalDialog) {
        KcalGoalDialog(goal, onDismiss = { goalDialog = false }) { g ->
            scope.launch { body.setKcalGoal(g); goalDialog = false }
        }
    }
    playSelfie?.let { d ->
        AlertDialog(
            onDismissRequest = { playSelfie = null },
            title = { Text(formatBodyDate(d, today)) },
            text = {
                ReviewPlayer(
                    SelfieStore.video(context, d).absolutePath,
                    Modifier.fillMaxWidth().aspectRatio(9f / 16f).clip(RoundedCornerShape(12.dp)),
                )
            },
            confirmButton = { TextButton(onClick = { playSelfie = null }) { Text("Закрыть") } },
            dismissButton = {
                TextButton(onClick = {
                    playSelfie = null
                    deleteSelfie = d
                }) { Text("Удалить", color = MaterialTheme.colorScheme.error) }
            },
        )
    }
    // The clip file is erased for good, so this one asks first instead of offering an undo.
    deleteSelfie?.let { d ->
        AlertDialog(
            onDismissRequest = { deleteSelfie = null },
            title = { Text("Удалить селфи?") },
            text = { Text("${formatBodyDate(d, today)}. Вернуть видео будет нельзя.") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        SelfieStore.delete(context, d)
                        body.deleteSelfie(d.toString())
                        deleteSelfie = null
                    }
                }) { Text("Удалить", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleteSelfie = null }) { Text("Отмена") } },
        )
    }
}

private fun deltaColor(delta: Double?) = when {
    delta == null || Math.abs(delta) < 0.05 -> null
    delta < 0 -> Ahead
    else -> Behind
}

@Composable
private fun SelfieThumb(date: LocalDate, onClick: () -> Unit) {
    val context = LocalContext.current
    val bmp = remember(date) {
        SelfieStore.thumb(context, date).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.absolutePath)?.asImageBitmap() }
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.width(56.dp).height(84.dp).clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable(onClick = onClick),
        ) {
            if (bmp != null) Image(bmp, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
        }
        Text(date.format(DateTimeFormatter.ofPattern("d.MM")), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Section(title: String, action: (@Composable () -> Unit)? = null, content: @Composable () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface,
        )
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                action?.invoke()
            }
            content()
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Cells(cells: List<Triple<String, String, androidx.compose.ui.graphics.Color?>>) {
    cells.chunked(2).forEach { row ->
        Row(Modifier.fillMaxWidth()) {
            row.forEach { (label, value, color) ->
                Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                    Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(value, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 20.sp, color = color ?: MaterialTheme.colorScheme.onSurface)
                }
            }
            if (row.size == 1) Box(Modifier.weight(1f))
        }
    }
}
