package com.z1makoff.sport.ui

import android.app.TimePickerDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
internal fun WorkoutStart(start: Long, change: (Long) -> Unit) {
    val context = LocalContext.current
    val time = Instant.ofEpochMilli(start).atZone(ZoneId.systemDefault())
    TextButton(onClick = {
        TimePickerDialog(context, { _, hour, minute ->
            change(time.withHour(hour).withMinute(minute).withSecond(0).withNano(0).toInstant().toEpochMilli())
        }, time.hour, time.minute, true).show()
    }) {
        Text("Начало · ${time.format(DateTimeFormatter.ofPattern("dd.MM HH:mm"))}")
    }
}
