package com.z1makoff.sport.ui.running

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.z1makoff.sport.core.formatKm
import com.z1makoff.sport.core.formatPace
import com.z1makoff.sport.core.formatSpeed
import com.z1makoff.sport.core.paceMsPerKm
import com.z1makoff.sport.core.parseKm
import com.z1makoff.sport.core.speedKmh
import com.z1makoff.sport.data.RunEntity
import com.z1makoff.sport.ui.formatDay
import com.z1makoff.sport.ui.theme.Behind
import java.util.Calendar
import java.time.LocalDate
import androidx.compose.material3.SelectableDates
import com.z1makoff.sport.core.editableKm
import java.util.TimeZone

/** Moves [base] to another calendar day, keeping its time of day. */
private fun withDay(base: Long, y: Int, m: Int, d: Int): Long =
    Calendar.getInstance().apply { timeInMillis = base; set(y, m, d) }.timeInMillis

private fun daysAgo(n: Int): Long = Calendar.getInstance().apply { add(Calendar.DAY_OF_MONTH, -n) }.timeInMillis

private fun sameDay(a: Long, b: Long): Boolean {
    val x = Calendar.getInstance().apply { timeInMillis = a }
    val y = Calendar.getInstance().apply { timeInMillis = b }
    return x.get(Calendar.YEAR) == y.get(Calendar.YEAR) && x.get(Calendar.DAY_OF_YEAR) == y.get(Calendar.DAY_OF_YEAR)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RunEditDialog(
    initial: RunEntity?,
    onDismiss: () -> Unit,
    onSave: (startedAt: Long, durationMs: Long, distanceM: Int, rpe: Int?) -> Unit,
    onDelete: () -> Unit,
) {
    var km by remember {
        mutableStateOf(initial?.let { editableKm(it.distanceM) } ?: "")
    }
    val d = initial?.durationMs?.div(1000)
    var h by remember { mutableStateOf(d?.let { (it / 3600).takeIf { x -> x > 0 }?.toString() } ?: "") }
    var min by remember { mutableStateOf(d?.let { ((it % 3600) / 60).toString() } ?: "") }
    var sec by remember { mutableStateOf(d?.let { (it % 60).toString() } ?: "") }
    var startedAt by remember { mutableStateOf(initial?.startedAt ?: System.currentTimeMillis()) }
    var explicitTime by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    var rpe by remember { mutableStateOf(initial?.rpe) }

    val distanceM = parseKm(km)
    val secOk = (sec.toIntOrNull() ?: 0) < 60
    val minOk = h.isBlank() || (min.toIntOrNull() ?: 0) < 60
    val enteredMs = if (secOk && minOk) {
        ((h.toLongOrNull() ?: 0) * 3600 + (min.toLongOrNull() ?: 0) * 60 + (sec.toLongOrNull() ?: 0)) * 1000
    } else 0L
    val durationMs = if (initial != null && enteredMs / 1000 == d) initial.durationMs else enteredMs
    val now = System.currentTimeMillis()
    val start = if (initial == null && !explicitTime) minOf(startedAt, now-durationMs) else startedAt
    val future = startedAt > now || (explicitTime && start + durationMs > now)
    val valid = distanceM != null && durationMs > 0 && !future

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Новая пробежка" else "Пробежка") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = km, onValueChange = { v -> km = v.filter { it.isDigit() || it == '.' || it == ',' }.take(8) },
                    label = { Text("Дистанция, км") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    isError = km.isNotBlank() && distanceM == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = h, onValueChange = { h = it.filter(Char::isDigit).take(2) },
                        label = { Text("ч") }, singleLine = true, modifier = Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    OutlinedTextField(
                        value = min, onValueChange = { min = it.filter(Char::isDigit).take(3) },
                        label = { Text("мин") }, singleLine = true, modifier = Modifier.weight(1f),
                        isError = !minOk,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                    OutlinedTextField(
                        value = sec, onValueChange = { sec = it.filter(Char::isDigit).take(2) },
                        label = { Text("сек") }, singleLine = true, modifier = Modifier.weight(1f),
                        isError = !secOk,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val today = sameDay(startedAt, daysAgo(0))
                    val yesterday = sameDay(startedAt, daysAgo(1))
                    FilterChip(today, onClick = {
                        val c = Calendar.getInstance()
                        startedAt = withDay(startedAt, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH))
                    }, label = { Text("Сегодня") })
                    FilterChip(yesterday, onClick = {
                        val c = Calendar.getInstance().apply { timeInMillis = daysAgo(1) }
                        startedAt = withDay(startedAt, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH))
                    }, label = { Text("Вчера") })
                    FilterChip(!today && !yesterday, onClick = { picking = true },
                        label = { Text(if (!today && !yesterday) formatDay(startedAt) else "Дата…") })
                }
                com.z1makoff.sport.ui.WorkoutStart(start) { startedAt=it; explicitTime=true }
                com.z1makoff.sport.ui.RpePicker(rpe) { rpe = it }
                if (future) Text("Проверьте время начала и окончания пробежки.", color = MaterialTheme.colorScheme.error)
                if (valid) {
                    Text(
                        "${formatKm(distanceM!!)} · темп ${formatPace(paceMsPerKm(durationMs, distanceM))} · ${formatSpeed(speedKmh(durationMs, distanceM))}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (valid) onSave(start, durationMs, distanceM!!, rpe)
            }, enabled = valid) { Text("Сохранить") }
        },
        dismissButton = {
            Row {
                if (initial != null) TextButton(onClick = onDelete) { Text("Удалить", color = Behind) }
                TextButton(onClick = onDismiss) { Text("Отмена") }
            }
        },
    )

    if (picking) {
        // The picker works in UTC midnights; convert to and from the local calendar day.
        val local = Calendar.getInstance().apply { timeInMillis = startedAt }
        val utcInitial = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear(); set(local.get(Calendar.YEAR), local.get(Calendar.MONTH), local.get(Calendar.DAY_OF_MONTH))
        }.timeInMillis
        val todayUtc = LocalDate.now().toEpochDay() * 86_400_000L
        val state = rememberDatePickerState(
            initialSelectedDateMillis = minOf(utcInitial, todayUtc),
            selectableDates = remember(todayUtc) {
                object : SelectableDates {
                    override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis <= todayUtc
                }
            },
        )
        DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { sel ->
                        val u = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = sel }
                        startedAt = withDay(startedAt, u.get(Calendar.YEAR), u.get(Calendar.MONTH), u.get(Calendar.DAY_OF_MONTH))
                    }
                    picking = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { picking = false }) { Text("Отмена") } },
        ) { DatePicker(state) }
    }
}
