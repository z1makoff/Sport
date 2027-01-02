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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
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
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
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
import androidx.compose.ui.platform.LocalView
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
import com.z1makoff.sport.core.WeightDirection
import com.z1makoff.sport.core.dailyKcal
import com.z1makoff.sport.core.formatKg
import com.z1makoff.sport.core.formatKgDelta
import com.z1makoff.sport.core.formatTime
import com.z1makoff.sport.core.isGoodChange
import com.z1makoff.sport.core.kcalSummary
import com.z1makoff.sport.core.lastDays
import com.z1makoff.sport.core.selfieStreak
import com.z1makoff.sport.core.timelapseDates
import com.z1makoff.sport.core.timelapseLengthMs
import com.z1makoff.sport.core.weightGoalLine
import com.z1makoff.sport.core.weightSummary
import com.z1makoff.sport.data.SportDao
import com.z1makoff.sport.body.goals
import com.z1makoff.sport.health.HealthAction
import com.z1makoff.sport.health.InsightPanel
import com.z1makoff.sport.health.Insights
import com.z1makoff.sport.strength.StrengthDao
import com.z1makoff.sport.ui.LocalUndo
import com.z1makoff.sport.ui.hapticConfirm
import com.z1makoff.sport.ui.hapticTick
import com.z1makoff.sport.ui.strength.StepperButton
import com.z1makoff.sport.ui.theme.Ahead
import com.z1makoff.sport.ui.theme.Behind
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.launch

private enum class Range(val label: String, val days: Int?) { D30("30 дн", 30), D90("90 дн", 90), Y1("Год", 365), All("Всё", null) }

private enum class BodyTab(val label: String) { Weight("Вес"), Food("Еда"), Selfies("Селфи"), Health("Здоровье") }

private val TIME = DateTimeFormatter.ofPattern("HH:mm")

/**
 * «Тело» in tabs: weight against its goal, food against the calorie goal, and the selfie strip
 * with the timelapse export, plus the bracelet data when it is on. Charts mark training days so you see weight and food next to training.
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
    val marksFlow = remember(body) { body.dayMarks() }
    val marks by marksFlow.collectAsStateWithLifecycle(emptyList())
    val incompleteDays = remember(marks) { marks.filter { it.incomplete }.map { LocalDate.parse(it.date) }.toSet() }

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

    val goals = settings.goals()
    val direction = goals.weight?.direction
    // Eating above the calorie goal is not a problem when the goal is to gain.
    val overIsBad = direction != WeightDirection.GAIN

    // The bracelet data has its own tab, there only while some of it is switched on.
    val healthSources by Insights.selected.collectAsStateWithLifecycle()
    val tabs = if (healthSources.isEmpty()) BodyTab.entries - BodyTab.Health else BodyTab.entries
    var chosenTab by rememberSaveable { mutableStateOf(BodyTab.Weight) }
    val tab = if (chosenTab in tabs) chosenTab else BodyTab.Weight
    val listStates = BodyTab.entries.associateWith { rememberLazyListState() }
    var weightDetails by rememberSaveable { mutableStateOf(false) }
    var weightGoalDialog by remember { mutableStateOf(false) }
    var newMeal by remember { mutableStateOf(false) }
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
        topBar = {
            Column {
                TopAppBar(title = { Text("Тело", fontWeight = FontWeight.Bold) }, actions = { HealthAction(weights) })
                TabRow(selectedTabIndex = tab.ordinal, containerColor = MaterialTheme.colorScheme.background) {
                    tabs.forEach { b ->
                        Tab(
                            selected = b == tab,
                            onClick = { chosenTab = b },
                            text = { Text(b.label, style = MaterialTheme.typography.titleSmall) },
                            unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
        bottomBar = bottomBar,
    ) { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad),
            state = listStates.getValue(tab),
            contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (tab == BodyTab.Weight) {
                item {
                    Card(colors = cardColors()) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        summary.latest?.let { "${formatKg(it.kg)} кг" } ?: "—",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 40.sp,
                                    )
                                    if (summary.change30 != null) {
                                        Text(
                                            "за 30 дней ${formatKgDelta(summary.change30)} кг",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = goodColor(isGoodChange(summary.change30, direction)) ?: MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                val weightGoal = goals.weight
                                if (weightGoal == null) {
                                    OutlinedButton(onClick = { weightGoalDialog = true }) { Text("Задать цель") }
                                } else {
                                    Column(
                                        Modifier.clip(RoundedCornerShape(12.dp))
                                            .clickable(onClickLabel = "Изменить цель") { weightGoalDialog = true }
                                            .padding(8.dp),
                                        horizontalAlignment = Alignment.End,
                                    ) {
                                        Text(weightGoal.direction.label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                        Text(
                                            weightGoalLine(summary.latest?.kg, weightGoal) ?: "без числа",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                            if (summary.latest == null) {
                                Hint("Запиши вес, и здесь появится график. Вес из силовых тренировок подтягивается сам.")
                            } else {
                                val shown = lastDays(points.sortedBy { it.date }, today, range.days) { it.date }
                                if (shown.isEmpty()) {
                                    Hint("За этот период записей нет.")
                                } else {
                                    val from = range.days?.let { today.minusDays((it - 1).toLong()) } ?: shown.first().date
                                    WeightChart(shown, from, today, training, goals.weight?.targetKg)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Range.entries.forEach { r ->
                                        FilterChip(selected = r == range, onClick = { range = r }, label = { Text(r.label) })
                                    }
                                }
                                TextButton(onClick = { weightDetails = !weightDetails }) { Text(if (weightDetails) "Свернуть" else "Подробнее") }
                                if (weightDetails) {
                                    Cells(
                                        listOf(
                                            Triple("За 7 дней", formatKgDelta(summary.change7), goodColor(isGoodChange(summary.change7, direction))),
                                            Triple("Средний за неделю", summary.avg7?.let { "${formatKg(Math.round(it * 10) / 10.0)} кг" } ?: "—", null),
                                            Triple("Минимум", "${formatKg(summary.min!!.kg)} кг", null),
                                            Triple("Максимум", "${formatKg(summary.max!!.kg)} кг", null),
                                            Triple(
                                                summary.first?.let { "С ${it.date.format(DateTimeFormatter.ofPattern("d.MM.yy"))}" } ?: "С начала",
                                                formatKgDelta(summary.changeAll), goodColor(isGoodChange(summary.changeAll, direction)),
                                            ),
                                            Triple("Тренировок за 30 дней", "$training30", null),
                                        )
                                    )
                                    Text(
                                        "Точки: взвешивания. Линия: среднее за 7 дней. Зелёные риски: дни тренировок.",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
                item {
                    WeightEntryCard(
                        todayKg = weights.firstOrNull { it.date == today.toString() }?.kg,
                        lastKg = weights.firstOrNull()?.kg,
                        onType = { editWeight = today },
                        onSave = { kg -> scope.launch { body.setWeight(today, kg) } },
                    )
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
                                Text(formatKgDelta(delta) + "  ", style = MaterialTheme.typography.labelMedium, color = goodColor(isGoodChange(delta, direction)) ?: MaterialTheme.colorScheme.onSurfaceVariant)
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

            if (tab == BodyTab.Food) {
                item {
                    Card(colors = cardColors()) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            val over = goal != null && kcal7.today > goal
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text("${kcal7.today} ккал", fontWeight = FontWeight.Bold, fontSize = 40.sp)
                                    Text(
                                        when {
                                            goal == null -> "сегодня"
                                            over -> "на ${kcal7.today - goal} больше цели"
                                            else -> "до цели ещё ${goal - kcal7.today}"
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = if (over && overIsBad) Behind else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                OutlinedButton(onClick = { goalDialog = true }) { Text(if (goal == null) "Задать цель" else "Цель $goal") }
                            }
                            if (goal != null) {
                                LinearProgressIndicator(
                                    progress = { (kcal7.today.toFloat() / goal).coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                                    color = if (over && overIsBad) Behind else MaterialTheme.colorScheme.primary,
                                )
                            }
                            Button(onClick = { newMeal = true }, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                                Text("Записать еду", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            }
                            if (recent.isNotEmpty()) {
                                Text("Частое, одним нажатием", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(recent, key = { it.id }) { m ->
                                        AssistChip(
                                            onClick = {
                                                scope.launch {
                                                    val id = body.insertMeal(MealEntity(date = today.toString(), eatenAt = System.currentTimeMillis(), name = m.name, kcal = m.kcal))
                                                    undo.show("Записано: ${m.name}, ${m.kcal} ккал") { body.deleteMeal(id) }
                                                }
                                            },
                                            label = { Text("${m.name} · ${m.kcal}") },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                val todays = meals.filter { it.date == today.toString() }
                if (todays.isNotEmpty()) {
                    item {
                        Section("Сегодня") {
                            todays.forEach { m ->
                                Row(
                                    Modifier.fillMaxWidth().clickable { editMeal = m }.padding(vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        java.time.Instant.ofEpochMilli(m.eatenAt).atZone(java.time.ZoneId.systemDefault()).format(TIME),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.width(48.dp),
                                    )
                                    Text(m.name.ifBlank { "Еда" }, Modifier.weight(1f))
                                    Text("${m.kcal} ккал", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
                item {
                    Section("Две недели") {
                        KcalBars(kcalDays, goal, training, overIsBad)
                        Cells(
                            listOf(
                                Triple("Среднее за 7 дней", kcal7.avgLogged?.toString() ?: "—", null),
                                Triple("Записано дней", "${kcal14.loggedDays} из 14", null),
                            ) + if (goal == null) emptyList() else listOf(
                                Triple("Дней выше цели", "${kcal14.daysOverGoal}", if (overIsBad && kcal14.daysOverGoal > 0) Behind else null),
                            )
                        )
                    }
                }
            }

            if (tab == BodyTab.Food) {
                item {
                    val todayIncomplete = marks.any { it.date == today.toString() && it.incomplete }
                    Row(
                        Modifier.fillMaxWidth().clickable { scope.launch { body.setIncomplete(today.toString(), !todayIncomplete) } }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Сегодня записано не всё")
                            Text(
                                "Такой день не войдёт в расчёт расхода по весу",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        androidx.compose.material3.Switch(
                            checked = todayIncomplete,
                            onCheckedChange = { v -> scope.launch { body.setIncomplete(today.toString(), v) } },
                        )
                    }
                }
                item {
                    EnergyCard(weights, meals, incomplete = incompleteDays, direction = direction, goal = goal, today = today,
                        onSetGoal = { g -> scope.launch { body.setKcalGoal(g) } })
                }
            }

            if (tab == BodyTab.Health) {
                item { InsightPanel(meals, weights) }
            }

            if (tab == BodyTab.Selfies) {
                // ---------- Selfies & timelapse ----------
                item {
                    Section("Селфи-таймлапс") {
                        Cells(
                            listOf(
                                Triple("Подряд дней", "$streak", if (streak > 0) Ahead else null),
                                Triple("Всего видео", "${selfies.size}", null),
                            )
                        )
                        val doneToday = today in selfieDates
                        Button(onClick = onSelfie, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                            Text(
                                if (doneToday) "Переснять сегодняшнее" else "Снять селфи",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                        }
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
                    if (old != null) undo.show("Вес удалён") { body.setWeight(d, old.kg) }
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
    if (newMeal) {
        MealDialog(
            initial = null,
            initialDate = today,
            recent = recent,
            onDismiss = { newMeal = false },
            onSave = { d, name, k ->
                newMeal = false
                scope.launch { body.insertMeal(MealEntity(date = d.toString(), eatenAt = System.currentTimeMillis(), name = name, kcal = k)) }
            },
            onDelete = {},
        )
    }
    if (weightGoalDialog) {
        WeightGoalDialog(goals.weight, onDismiss = { weightGoalDialog = false }) {
            scope.launch { body.setWeightGoal(it) }
            weightGoalDialog = false
        }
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

/** Today's weight without the keyboard: starts from the last one, ±0.1 kg per tap; tap the number to type it. */
@Composable
private fun WeightEntryCard(todayKg: Double?, lastKg: Double?, onType: () -> Unit, onSave: (Double) -> Unit) {
    val view = LocalView.current
    var kg by remember(todayKg, lastKg) { mutableStateOf(todayKg ?: lastKg) }
    val value = kg
    val saved = todayKg != null && value == todayKg
    fun step(by: Double) {
        view.hapticTick()
        kg = Math.round(((value ?: return) + by) * 10) / 10.0
    }
    Card(colors = cardColors()) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (value != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StepperButton("−", "Меньше на 0,1") { step(-0.1) }
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Ввести вес", onClick = onType),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(formatKg(value), fontSize = 28.sp, fontWeight = FontWeight.Bold)
                        Text("кг сегодня", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    StepperButton("+", "Больше на 0,1") { step(0.1) }
                }
            }
            Button(
                onClick = {
                    if (value == null) onType()
                    else {
                        view.hapticConfirm()
                        onSave(value)
                    }
                },
                enabled = !saved,
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) {
                Text(
                    when {
                        saved -> "Записано"
                        todayKg != null -> "Исправить"
                        else -> "Записать вес"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun cardColors() = CardDefaults.cardColors(
    containerColor = MaterialTheme.colorScheme.surfaceContainer,
    contentColor = MaterialTheme.colorScheme.onSurface,
)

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
    Card(colors = cardColors()) {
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
