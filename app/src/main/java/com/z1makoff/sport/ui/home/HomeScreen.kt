package com.z1makoff.sport.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.z1makoff.sport.R
import com.z1makoff.sport.core.formatTime
import com.z1makoff.sport.core.goalMs
import com.z1makoff.sport.data.SportDao
import com.z1makoff.sport.data.WorkoutSummary
import com.z1makoff.sport.ui.formatDay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    dao: SportDao,
    onOpen: (Long) -> Unit,
    onCreate: () -> Unit,
    onBackup: () -> Unit = {},
    header: @Composable () -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
) {
    val flow = remember(dao) { dao.summaries() }
    val items by flow.collectAsStateWithLifecycle(initialValue = null)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Мои тренировки", fontWeight = FontWeight.Bold) },
                actions = {
                    IconButton(onClick = onBackup) {
                        Icon(painterResource(R.drawable.ic_cloud), contentDescription = "Резервная копия")
                    }
                },
            )
        },
        bottomBar = bottomBar,
    ) { pad ->
        val list = items.orEmpty()
        LazyColumn(
            Modifier.fillMaxSize().padding(pad),
            contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "header") { header() }
            // Shown even when empty: this is the only way to create a timed workout.
            if (items != null) {
                item(key = "timed-title") {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 4.dp, top = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "На время",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onCreate) { Text("+ Добавить") }
                    }
                }
                if (list.isEmpty()) {
                    item(key = "timed-empty") {
                        Text(
                            "Круг упражнений на секундомер: первая попытка станет рекордом, дальше бьёшь его.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )
                    }
                }
                items(list, key = { it.id }) { w ->
                    WorkoutCard(w = w, onClick = { onOpen(w.id) })
                }
            }
        }
    }
}

@Composable
private fun WorkoutCard(w: WorkoutSummary, onClick: () -> Unit) {
    Card(
        Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Row(
            Modifier.padding(start = 16.dp, top = 14.dp, bottom = 14.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    w.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    when {
                        w.attempts == 0 -> "Ещё не было попыток"
                        else -> "Попыток: ${w.attempts} · последняя ${formatDay(w.lastAt ?: 0)}"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val best = w.bestMs
            if (best != null) {
                Column(horizontalAlignment = Alignment.End) {
                    Text("побей", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        formatTime(goalMs(best)!!),
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 22.sp,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text("рекорд ${formatTime(best)}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            )
        }
    }
}
