package com.z1makoff.sport.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import com.z1makoff.sport.core.CalendarDayCell
import com.z1makoff.sport.core.activeDatesFromMillis
import com.z1makoff.sport.core.buildMonthGrid
import com.z1makoff.sport.core.formatMonthTitle
import com.z1makoff.sport.core.monthSummary
import com.z1makoff.sport.data.SportDao
import com.z1makoff.sport.strength.StrengthDao
import com.z1makoff.sport.ui.theme.Ahead
import com.z1makoff.sport.ui.theme.Behind
import java.time.LocalDate
import java.time.YearMonth

private val WEEKDAYS_RU = listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс")

/** Monthly activity calendar on the home screen: green check for active days, red cross for missed ones. */
@Composable
fun ActivityCalendarCard(sportDao: SportDao, strengthDao: StrengthDao) {
    val runDatesFlow = remember(sportDao) { sportDao.runDates() }
    val attemptDatesFlow = remember(sportDao) { sportDao.attemptDates() }
    val strengthDatesFlow = remember(strengthDao) { strengthDao.finishedSessionDates() }

    val runDates by runDatesFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val attemptDates by attemptDatesFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val strengthDates by strengthDatesFlow.collectAsStateWithLifecycle(initialValue = emptyList())

    val today = LocalDate.now()
    val currentMonth = YearMonth.from(today)
    var displayedMonth by remember { mutableStateOf(currentMonth) }

    val activeDates = remember(runDates, attemptDates, strengthDates) {
        activeDatesFromMillis(runDates + attemptDates + strengthDates)
    }
    val weeks = remember(displayedMonth, today, activeDates) {
        buildMonthGrid(displayedMonth, today, activeDates)
    }
    val summary = remember(displayedMonth, today, activeDates) {
        monthSummary(displayedMonth, today, activeDates)
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { displayedMonth = displayedMonth.minusMonths(1) }) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Предыдущий месяц")
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(enabled = displayedMonth != currentMonth) { displayedMonth = currentMonth }
                        .padding(vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        formatMonthTitle(displayedMonth),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            Icon(Icons.Default.Check, contentDescription = null, tint = Ahead, modifier = Modifier.size(14.dp))
                            Text("${summary.doneCount}", style = MaterialTheme.typography.labelMedium, color = Ahead)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            Icon(Icons.Default.Close, contentDescription = null, tint = Behind, modifier = Modifier.size(14.dp))
                            Text("${summary.missedCount}", style = MaterialTheme.typography.labelMedium, color = Behind)
                        }
                    }
                }
                IconButton(
                    onClick = { displayedMonth = displayedMonth.plusMonths(1) },
                    enabled = displayedMonth < currentMonth,
                ) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Следующий месяц")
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

            weeks.forEach { week ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    week.forEach { cell ->
                        if (cell == null) {
                            Spacer(Modifier.weight(1f))
                        } else {
                            CalendarCellView(cell, Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CalendarCellView(cell: CalendarDayCell, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(8.dp)
    val bg = when (cell.status) {
        ActivityDayStatus.DONE -> Ahead.copy(alpha = 0.14f)
        ActivityDayStatus.MISSED -> Behind.copy(alpha = 0.12f)
        ActivityDayStatus.TODAY_PENDING, ActivityDayStatus.FUTURE -> Color.Transparent
    }
    val textColor = when (cell.status) {
        ActivityDayStatus.FUTURE -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
        else -> MaterialTheme.colorScheme.onSurface
    }
    val borderMod = if (cell.isToday) {
        Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, shape)
    } else {
        Modifier
    }
    Column(
        modifier = modifier
            .clip(shape)
            .background(bg)
            .then(borderMod)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = cell.date.dayOfMonth.toString(),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (cell.isToday) FontWeight.Bold else FontWeight.Normal,
            color = textColor,
        )
        when (cell.status) {
            ActivityDayStatus.DONE -> Icon(
                Icons.Default.Check,
                contentDescription = "Занимался",
                tint = Ahead,
                modifier = Modifier.size(16.dp),
            )
            ActivityDayStatus.MISSED -> Icon(
                Icons.Default.Close,
                contentDescription = "Пропущен",
                tint = Behind,
                modifier = Modifier.size(16.dp),
            )
            ActivityDayStatus.TODAY_PENDING, ActivityDayStatus.FUTURE -> Spacer(Modifier.height(16.dp))
        }
    }
}
