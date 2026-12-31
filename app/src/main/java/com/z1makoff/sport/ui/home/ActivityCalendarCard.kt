package com.z1makoff.sport.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.z1makoff.sport.core.ActivityDayStatus
import com.z1makoff.sport.core.ActivityKind
import com.z1makoff.sport.core.ActivityRecord
import com.z1makoff.sport.core.CalendarDayCell
import com.z1makoff.sport.core.activeDaysInMonth
import com.z1makoff.sport.core.activeDaysInWeek
import com.z1makoff.sport.core.buildMonthGrid
import com.z1makoff.sport.core.buildWeekRow
import com.z1makoff.sport.core.formatDuration
import com.z1makoff.sport.core.formatKm
import com.z1makoff.sport.core.formatMonthTitle
import com.z1makoff.sport.core.formatTimeBreakdownParts
import com.z1makoff.sport.core.formatWeekProgress
import com.z1makoff.sport.core.groupActivitiesByDate
import com.z1makoff.sport.core.monthTimeBreakdown
import com.z1makoff.sport.core.summarizeTime
import com.z1makoff.sport.core.weekTimeBreakdown
import com.z1makoff.sport.core.weekLoad
import com.z1makoff.sport.core.weekPlan
import com.z1makoff.sport.core.weekPlanText
import com.z1makoff.sport.core.weekLoadText
import com.z1makoff.sport.body.BodyDao
import com.z1makoff.sport.core.formatKg
import com.z1makoff.sport.data.SportDao
import com.z1makoff.sport.body.goals
import com.z1makoff.sport.strength.StrengthDao
import com.z1makoff.sport.ui.theme.Ahead
import java.time.LocalDate
import kotlinx.coroutines.launch
import java.time.YearMonth

private val WEEKDAYS_RU = listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс")
private val SHORT_MONTHS_GEN = arrayOf(
    "янв", "фев", "мар", "апр", "май", "июн",
    "июл", "авг", "сен", "окт", "ноя", "дек",
)

private fun formatShortDate(date: LocalDate, today: LocalDate): String = when (date) {
    today -> "Сегодня"
    today.minusDays(1) -> "Вчера"
    else -> "${date.dayOfMonth} ${SHORT_MONTHS_GEN[date.monthValue - 1]}"
}

/**
 * Activity calendar on the home screen:
 * - defaults to a compact 7-day current-week strip so workouts stay above the fold;
 * - expands into a full navigable month grid with one tap;
 * - counts training days against the weekly goal; a day without a workout is a rest day, not a failure.
 */
@Composable
fun ActivityCalendarCard(sportDao: SportDao, strengthDao: StrengthDao, bodyDao: BodyDao) {
    val runsFlow = remember(sportDao) { sportDao.runs() }
    val attemptsFlow = remember(sportDao) { sportDao.attemptActivities() }
    val strengthFlow = remember(strengthDao) { strengthDao.finishedSessionSummaries() }

    val runsOrNull by runsFlow.collectAsStateWithLifecycle(initialValue = null)
    val attemptsOrNull by attemptsFlow.collectAsStateWithLifecycle(initialValue = null)
    val strengthSessionsOrNull by strengthFlow.collectAsStateWithLifecycle(initialValue = null)
    val runs = runsOrNull.orEmpty()
    val attempts = attemptsOrNull.orEmpty()
    val strengthSessions = strengthSessionsOrNull.orEmpty()
    // Until all three lists are read, the week must not flash as empty.
    val loaded = runsOrNull != null && attemptsOrNull != null && strengthSessionsOrNull != null
    val weightsFlow = remember(bodyDao) { bodyDao.weights() }
    val mealsFlow = remember(bodyDao) { bodyDao.meals() }
    val selfiesFlow = remember(bodyDao) { bodyDao.selfies() }
    val weights by weightsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val meals by mealsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val selfies by selfiesFlow.collectAsStateWithLifecycle(initialValue = emptyList())

    val settingsFlow = remember(bodyDao) { bodyDao.settings() }
    val settings by settingsFlow.collectAsStateWithLifecycle(initialValue = null)
    val goals = settings.goals()
    val scope = rememberCoroutineScope()
    var goalDialog by remember { mutableStateOf(false) }

    val today = LocalDate.now()
    val currentMonth = YearMonth.from(today)
    var expanded by remember { mutableStateOf(false) }
    var displayedMonth by remember { mutableStateOf(currentMonth) }
    var selectedDate by remember { mutableStateOf<LocalDate?>(today) }

    val byDate = remember(runs, attempts, strengthSessions) {
        val records = buildList {
            strengthSessions.forEach { s ->
                add(ActivityRecord(ActivityKind.STRENGTH, s.dayName, s.startedAt, s.durationMs))
            }
            runs.forEach { r ->
                add(ActivityRecord(ActivityKind.RUN, "Бег · ${formatKm(r.distanceM)}", r.startedAt, r.durationMs))
            }
            attempts.forEach { a ->
                add(ActivityRecord(ActivityKind.TIMED, a.workoutName, a.startedAt, a.totalMs))
            }
        }
        groupActivitiesByDate(records)
    }
    val activeDates = byDate.keys
    val weekFlow = remember(sportDao, strengthDao, today) { weekActivities(sportDao, strengthDao, today) }
    val weekActs by weekFlow.collectAsStateWithLifecycle(initialValue = null)
    val weekLoadState = remember(weekActs, today) { weekActs?.let { weekLoad(it, today) } }

    val weekCells = remember(today, activeDates) { buildWeekRow(today, today, activeDates) }
    val weeks = remember(displayedMonth, today, activeDates) { buildMonthGrid(displayedMonth, today, activeDates) }

    val weekDone = remember(today, activeDates) { activeDaysInWeek(today, activeDates) }
    val periodTime = remember(expanded, displayedMonth, today, byDate) {
        if (expanded) monthTimeBreakdown(displayedMonth, byDate)
        else weekTimeBreakdown(today, byDate)
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (!expanded) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClickLabel = "Изменить цель на неделю") { goalDialog = true }
                            .padding(4.dp),
                    ) {
                        Text(
                            if (loaded) formatWeekProgress(weekDone, goals.weekly) else "",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            when {
                                !loaded -> ""
                                weekDone >= goals.weekly -> "Цель недели выполнена"
                                periodTime.totalMs > 0L -> "На этой неделе · ${formatDuration(periodTime.totalMs)}"
                                else -> "На этой неделе"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (loaded && weekDone >= goals.weekly) Ahead else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    TextButton(
                        onClick = {
                            displayedMonth = currentMonth
                            expanded = true
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Text("Месяц")
                        Spacer(Modifier.width(2.dp))
                        Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Развернуть месяц", modifier = Modifier.size(18.dp))
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = {
                        displayedMonth = displayedMonth.minusMonths(1)
                        selectedDate = null
                    }) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Предыдущий месяц")
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(enabled = displayedMonth != currentMonth) {
                                displayedMonth = currentMonth
                                selectedDate = today
                            }
                            .padding(vertical = 2.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            formatMonthTitle(displayedMonth),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            "Дней с тренировкой: ${activeDaysInMonth(displayedMonth, activeDates)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(
                        onClick = {
                            displayedMonth = displayedMonth.plusMonths(1)
                            selectedDate = if (displayedMonth == currentMonth) today else null
                        },
                        enabled = displayedMonth < currentMonth,
                    ) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Следующий месяц")
                    }
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                WEEKDAYS_RU.forEach { dayName ->
                    Text(
                        text = dayName,
                        modifier = Modifier.weight(1f),
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (!expanded) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    weekCells.forEach { cell ->
                        CalendarCellView(
                            cell = cell,
                            selected = selectedDate == cell.date,
                            onClick = {
                                selectedDate = if (selectedDate == cell.date) null else cell.date
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                val load = weekLoadState
                if (loaded && load != null) {
                    Text(
                        weekPlanText(load, weekPlan(goals.weekly)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    weekLoadText(weekActs.orEmpty(), today)?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    load.warnings.forEach {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            } else {
                weeks.forEach { week ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        week.forEach { cell ->
                            if (cell == null) {
                                Spacer(Modifier.weight(1f))
                            } else {
                                CalendarCellView(
                                    cell = cell,
                                    selected = selectedDate == cell.date,
                                    onClick = {
                                        selectedDate = if (selectedDate == cell.date) null else cell.date
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }

            val day = selectedDate
            val dayRecords = if (day != null) byDate[day].orEmpty() else emptyList()
            // Body notes for a past day; today's are in the tiles below the calendar.
            val bodyLine = if (day == null || day == today) null else {
                val key = day.toString()
                listOfNotNull(
                    weights.firstOrNull { it.date == key }?.let { "вес ${formatKg(it.kg)} кг" },
                    meals.filter { it.date == key }.sumOf { it.kcal }.takeIf { it > 0 }?.let { "$it ккал" },
                    if (selfies.any { it.date == key }) "селфи ✓" else null,
                ).joinToString(" · ").ifEmpty { null }
            }
            val showDayDetails = day != null && (dayRecords.isNotEmpty() || day != today || bodyLine != null)
            // In the week view the total is already under the title, so only a mix of kinds is worth a line.
            val kinds = listOf(periodTime.strengthMs, periodTime.runMs, periodTime.timedMs).count { it > 0L }
            val showPeriodBreakdown = if (expanded) kinds > 0 else kinds > 1

            if (showDayDetails || showPeriodBreakdown) {
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f),
                    modifier = Modifier.padding(top = 2.dp),
                )
            }

            if (showDayDetails && day != null) {
                val dayTime = remember(dayRecords) { summarizeTime(dayRecords) }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            formatShortDate(day, today),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        when {
                            dayTime.totalMs > 0L -> Text(
                                "Всего: ${formatDuration(dayTime.totalMs)}",
                                style = MaterialTheme.typography.labelLarge,
                                color = Ahead,
                            )
                            dayRecords.isEmpty() -> Text(
                                if (day.isBefore(today)) "День отдыха" else "Нет записей",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    val parts = formatTimeBreakdownParts(dayTime)
                    if (dayRecords.size > 1 && parts.isNotEmpty()) {
                        Text(
                            parts,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    bodyLine?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    dayRecords.forEach { rec ->
                        val line = buildString {
                            append("• ")
                            append(rec.title)
                            rec.durationMs?.takeIf { it > 0L }?.let {
                                append(" — ")
                                append(formatDuration(it))
                            }
                        }
                        Text(
                            line,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (showPeriodBreakdown) {
                val parts = formatTimeBreakdownParts(periodTime)
                Text(
                    if (expanded) "За месяц: ${formatDuration(periodTime.totalMs)} ($parts)" else parts,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (expanded) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    TextButton(
                        onClick = {
                            expanded = false
                            selectedDate = today
                        },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
                    ) {
                        Text("Свернуть до недели")
                        Spacer(Modifier.width(2.dp))
                        Icon(Icons.Default.KeyboardArrowUp, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }

    if (goalDialog) {
        WeeklyGoalDialog(goals.weekly, onDismiss = { goalDialog = false }) {
            scope.launch { bodyDao.setWeeklyGoal(it) }
            goalDialog = false
        }
    }
}

@Composable
private fun WeeklyGoalDialog(current: Int, onDismiss: () -> Unit, onSave: (Int) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Тренировок в неделю") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1..4, 5..7).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { n -> FilterChip(selected = n == current, onClick = { onSave(n) }, label = { Text("$n") }) }
                    }
                }
                Text(
                    "Считаются дни, когда была силовая, бег или тренировка на время.",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Закрыть") } },
    )
}

@Composable
private fun CalendarCellView(
    cell: CalendarDayCell,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(8.dp)
    val bg = when (cell.status) {
        ActivityDayStatus.DONE -> Ahead.copy(alpha = if (selected) 0.28f else 0.14f)
        ActivityDayStatus.REST, ActivityDayStatus.TODAY_PENDING, ActivityDayStatus.FUTURE ->
            if (selected) MaterialTheme.colorScheme.surfaceContainerHigh else Color.Transparent
    }
    val textColor = when (cell.status) {
        ActivityDayStatus.FUTURE -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
        else -> MaterialTheme.colorScheme.onSurface
    }
    val borderMod = when {
        cell.isToday -> Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, shape)
        selected -> Modifier.border(1.dp, MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f), shape)
        else -> Modifier
    }
    Column(
        modifier = modifier
            .clip(shape)
            .background(bg)
            .then(borderMod)
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = cell.date.dayOfMonth.toString(),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (cell.isToday || selected) FontWeight.Bold else FontWeight.Normal,
            color = textColor,
        )
        when (cell.status) {
            ActivityDayStatus.DONE -> Icon(
                Icons.Default.Check,
                contentDescription = "Занимался",
                tint = Ahead,
                modifier = Modifier.size(16.dp),
            )
            ActivityDayStatus.REST -> Box(Modifier.size(16.dp), contentAlignment = Alignment.Center) {
                Box(
                    Modifier.size(4.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)),
                )
            }
            ActivityDayStatus.TODAY_PENDING, ActivityDayStatus.FUTURE -> Spacer(Modifier.height(16.dp))
        }
    }
}
