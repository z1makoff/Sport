package com.z1makoff.sport.ui.body

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.z1makoff.sport.body.MealEntity
import com.z1makoff.sport.core.WeightDirection
import com.z1makoff.sport.core.WeightGoal
import com.z1makoff.sport.core.formatKg
import com.z1makoff.sport.core.parseBodyWeight
import com.z1makoff.sport.core.parseKcal
import java.time.LocalDate

private val MONTHS_GEN = arrayOf("января", "февраля", "марта", "апреля", "мая", "июня", "июля", "августа", "сентября", "октября", "ноября", "декабря")

fun formatBodyDate(date: LocalDate, today: LocalDate = LocalDate.now()): String = when (date) {
    today -> "Сегодня"
    today.minusDays(1) -> "Вчера"
    else -> "${date.dayOfMonth} ${MONTHS_GEN[date.monthValue - 1]}" + if (date.year != today.year) " ${date.year}" else ""
}

/** ‹ Сегодня › — steps a day back or forward, never into the future. */
@Composable
private fun DayStepper(date: LocalDate, onChange: (LocalDate) -> Unit) {
    val today = LocalDate.now()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { onChange(date.minusDays(1)) }) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "День назад")
        }
        Text(formatBodyDate(date, today), Modifier.weight(1f), textAlign = TextAlign.Center, fontWeight = FontWeight.SemiBold)
        IconButton(onClick = { onChange(date.plusDays(1)) }, enabled = date < today) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "День вперёд")
        }
    }
}

/**
 * Weight for a day. [existing] gives the weight already saved for a date, so stepping
 * through days shows what is there; [hint] is the last known weight as a placeholder.
 */
@Composable
fun WeightDialog(
    initialDate: LocalDate,
    existing: (LocalDate) -> Double?,
    hint: Double?,
    onDismiss: () -> Unit,
    onSave: (LocalDate, Double) -> Unit,
    onDelete: (LocalDate) -> Unit,
) {
    var date by remember { mutableStateOf(initialDate) }
    var text by remember { mutableStateOf(existing(initialDate)?.let { formatKg(it) } ?: "") }
    val kg = parseBodyWeight(text)
    val saved = existing(date)
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Вес") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DayStepper(date) { d ->
                    date = d
                    text = existing(d)?.let { formatKg(it) } ?: ""
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    singleLine = true,
                    label = { Text("кг") },
                    placeholder = { Text(hint?.let { formatKg(it) } ?: "например 80,5") },
                    isError = text.isNotBlank() && kg == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                Text(
                    "Лучше взвешиваться утром, до еды — так цифры сравнимы.",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { kg?.let { onSave(date, it) } }, enabled = kg != null) { Text("Сохранить") }
        },
        dismissButton = {
            Row {
                if (saved != null) TextButton(onClick = { onDelete(date) }) { Text("Удалить", color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = onDismiss) { Text("Отмена") }
            }
        },
    )
}

/** A meal: optional name and calories. Recent meals are one tap away. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MealDialog(
    initial: MealEntity?,
    initialDate: LocalDate,
    recent: List<MealEntity>,
    onDismiss: () -> Unit,
    onSave: (date: LocalDate, name: String, kcal: Int) -> Unit,
    onDelete: () -> Unit,
) {
    var date by remember { mutableStateOf(initial?.let { LocalDate.parse(it.date) } ?: initialDate) }
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var kcalText by remember { mutableStateOf(initial?.kcal?.toString() ?: "") }
    val kcal = parseKcal(kcalText)
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (initial == null) focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Еда" else "Исправить") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DayStepper(date) { date = it }
                OutlinedTextField(
                    value = kcalText,
                    onValueChange = { kcalText = it.filter(Char::isDigit).take(5) },
                    modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    singleLine = true,
                    label = { Text("ккал") },
                    isError = kcalText.isNotBlank() && kcal == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(40) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Что (необязательно)") },
                    placeholder = { Text("завтрак, протеин…") },
                )
                if (initial == null && recent.isNotEmpty()) {
                    Text("Недавнее", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        recent.forEach { m ->
                            AssistChip(
                                onClick = { name = m.name; kcalText = m.kcal.toString() },
                                label = { Text("${m.name} · ${m.kcal}") },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { kcal?.let { onSave(date, name.trim(), it) } }, enabled = kcal != null) { Text("Сохранить") }
        },
        dismissButton = {
            Row {
                if (initial != null) TextButton(onClick = onDelete) { Text("Удалить", color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = onDismiss) { Text("Отмена") }
            }
        },
    )
}

@Composable
fun KcalGoalDialog(current: Int?, onDismiss: () -> Unit, onSave: (Int?) -> Unit) {
    var text by remember { mutableStateOf(current?.toString() ?: "") }
    val goal = parseKcal(text)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Цель на день") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.filter(Char::isDigit).take(5) },
                    singleLine = true,
                    label = { Text("ккал в день") },
                    placeholder = { Text("например 2200") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                Text(
                    "Пусто — без цели. Цель видна на графике пунктиром, дни выше неё подсвечены.",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(goal) }, enabled = text.isBlank() || goal != null) { Text("Сохранить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}

/** Which way the weight should go and, if wanted, the target weight. */
@Composable
fun WeightGoalDialog(current: WeightGoal?, onDismiss: () -> Unit, onSave: (WeightGoal?) -> Unit) {
    var direction by remember { mutableStateOf(current?.direction ?: WeightDirection.GAIN) }
    var text by remember { mutableStateOf(current?.targetKg?.let { formatKg(it) } ?: "") }
    val target = parseBodyWeight(text)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Цель по весу") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    WeightDirection.entries.forEach { d ->
                        FilterChip(selected = d == direction, onClick = { direction = d }, label = { Text(d.label) })
                    }
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Целевой вес, кг (необязательно)") },
                    isError = text.isNotBlank() && target == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                Text(
                    "Изменение в нужную сторону будет зелёным, в другую красным.",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(WeightGoal(direction, target)) }, enabled = text.isBlank() || target != null) { Text("Сохранить") }
        },
        dismissButton = {
            Row {
                if (current != null) TextButton(onClick = { onSave(null) }) { Text("Убрать") }
                TextButton(onClick = onDismiss) { Text("Отмена") }
            }
        },
    )
}
