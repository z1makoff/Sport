package com.z1makoff.sport.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.z1makoff.sport.core.rpeLabel

/**
 * "Насколько тяжело?" 1–10 (session RPE, research topic 5). Tapping the chosen value again clears it.
 * Feeds the week load: minutes × RPE.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RpePicker(value: Int?, onChange: (Int?) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            "Насколько тяжело, 1–10" + (value?.let { ": ${rpeLabel(it)}" } ?: ""),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
            (1..10).forEach { n ->
                FilterChip(selected = value == n, onClick = { onChange(if (value == n) null else n) }, label = { Text("$n") })
            }
        }
    }
}
