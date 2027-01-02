package com.z1makoff.sport.ui.strength

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.z1makoff.sport.core.DEFAULT_REST_SEC
import com.z1makoff.sport.core.formatKg
import com.z1makoff.sport.core.formatRest
import com.z1makoff.sport.core.parseWeight
import com.z1makoff.sport.core.parseRepRange
import com.z1makoff.sport.ui.theme.Behind

data class ExerciseFormValues(
    val name: String,
    val targetReps: Int?,
    val sets: Int,
    val weightKg: Double?,
    val restSec: Int,
    /** Top of a rep range: "6–8" is targetReps 6, targetRepsMax 8. */
    val targetRepsMax: Int? = null,
)

private val REST_PRESETS = listOf(0, 60, 90, 120, 180)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExerciseEditDialog(
    title: String,
    initial: ExerciseFormValues = ExerciseFormValues(
        name = "",
        targetReps = 8,
        sets = 3,
        weightKg = null,
        restSec = DEFAULT_REST_SEC,
    ),
    canDelete: Boolean,
    onDismiss: () -> Unit,
    onSave: (ExerciseFormValues) -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    var name by remember(initial) { mutableStateOf(initial.name) }
    var repsText by remember(initial) { mutableStateOf(initial.targetReps?.let { min -> if (initial.targetRepsMax != null && initial.targetRepsMax > min) "$min-${initial.targetRepsMax}" else "$min" } ?: "") }
    var setsText by remember(initial) { mutableStateOf(initial.sets.toString()) }
    var weightText by remember(initial) { mutableStateOf(initial.weightKg?.let { formatKg(it) } ?: "") }
    var restMinText by remember(initial) { mutableStateOf((initial.restSec / 60).toString()) }
    var restSecText by remember(initial) { mutableStateOf((initial.restSec % 60).toString().padStart(2, '0')) }

    val trimmedName = name.trim()
    val sets = setsText.toIntOrNull()?.takeIf { it in 1..20 }
    val range = if (repsText.isBlank()) null else parseRepRange(repsText)
    val targetReps = range?.first
    val targetRepsMax = range?.second
    val repsValid = repsText.isBlank() || range != null
    val (weightOk, weightKg) = parseWeight(weightText)
    val restMin = restMinText.ifBlank { "0" }.toIntOrNull()
    val restSecPart = restSecText.ifBlank { "0" }.toIntOrNull()
    val restValid = restMin != null && restSecPart != null && restMin in 0..30 && restSecPart in 0..59
    val totalRestSec = if (restValid) restMin!! * 60 + restSecPart!! else null
    val canSave = trimmedName.isNotEmpty() && sets != null && repsValid && weightOk && totalRestSec != null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Упражнение") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = repsText,
                        onValueChange = { repsText = it.filter { c -> c.isDigit() || c == '-' || c == '–' }.take(5) },
                        label = { Text("Повторы") },
                        supportingText = { Text("6-8 = диапазон") },
                        placeholder = { Text("макс") },
                        singleLine = true,
                        isError = !repsValid,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = setsText,
                        onValueChange = { setsText = it.filter(Char::isDigit).take(2) },
                        label = { Text("Подходы") },
                        singleLine = true,
                        isError = sets == null,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                }
                OutlinedTextField(
                    value = weightText,
                    onValueChange = { weightText = it },
                    label = { Text("Вес, кг (пусто = свой вес)") },
                    placeholder = { Text("свой вес") },
                    singleLine = true,
                    isError = !weightOk,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "Отдых между подходами",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    REST_PRESETS.forEach { preset ->
                        FilterChip(
                            selected = totalRestSec == preset,
                            onClick = {
                                restMinText = (preset / 60).toString()
                                restSecText = (preset % 60).toString().padStart(2, '0')
                            },
                            label = { Text(if (preset == 0) "Без" else formatRest(preset)) },
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = restMinText,
                        onValueChange = { restMinText = it.filter(Char::isDigit).take(2) },
                        label = { Text("мин") },
                        singleLine = true,
                        isError = restMin == null || restMin !in 0..30,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = restSecText,
                        onValueChange = { restSecText = it.filter(Char::isDigit).take(2) },
                        label = { Text("сек") },
                        singleLine = true,
                        isError = restSecPart == null || restSecPart !in 0..59,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(
                        ExerciseFormValues(
                            name = trimmedName,
                            targetReps = targetReps,
                            targetRepsMax = targetRepsMax,
                            sets = sets!!,
                            weightKg = weightKg,
                            restSec = totalRestSec!!,
                        )
                    )
                },
                enabled = canSave,
            ) { Text("Сохранить") }
        },
        dismissButton = {
            Row {
                if (canDelete && onDelete != null) {
                    TextButton(onClick = onDelete) { Text("Удалить", color = Behind) }
                }
                TextButton(onClick = onDismiss) { Text("Отмена") }
            }
        },
    )
}
