package com.z1makoff.sport.ui.running

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.z1makoff.sport.core.RunData
import com.z1makoff.sport.core.formatKm
import com.z1makoff.sport.core.formatPace
import com.z1makoff.sport.core.formatSpeed
import com.z1makoff.sport.core.formatTime
import com.z1makoff.sport.core.paceMsPerKm
import com.z1makoff.sport.core.paceRecordIds
import com.z1makoff.sport.core.runTotals
import com.z1makoff.sport.core.speedKmh
import com.z1makoff.sport.core.trend
import com.z1makoff.sport.core.weekStarts
import com.z1makoff.sport.core.weeklyDistanceM
import com.z1makoff.sport.core.tomorrowStart
import com.z1makoff.sport.data.RunEntity
import com.z1makoff.sport.data.SportDao
import com.z1makoff.sport.ui.LocalUndo
import com.z1makoff.sport.ui.formatDateTime
import com.z1makoff.sport.ui.theme.Ahead
import com.z1makoff.sport.ui.theme.Behind
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val WEEKS = 8
private const val PACE_POINTS = 20

/** Either a new run or an existing one to fix. */
private sealed interface RunDialog {
    data object New : RunDialog
    data class Fix(val run: RunEntity) : RunDialog
}

private fun RunEntity.data() = RunData(id, startedAt, durationMs, distanceM)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RunningScreen(dao: SportDao, bottomBar: @Composable () -> Unit) {
    val flow = remember(dao) { dao.runs() }
    val runs by flow.collectAsStateWithLifecycle(initialValue = null)
    val scope = rememberCoroutineScope()
    val undo = LocalUndo.current
    var dialog by remember { mutableStateOf<RunDialog?>(null) }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Бег", fontWeight = FontWeight.Bold) }) },
        bottomBar = bottomBar,
        floatingActionButton = {
            if (!runs.isNullOrEmpty()) {
                ExtendedFloatingActionButton(
                    onClick = { dialog = RunDialog.New },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    icon = { Icon(Icons.Default.Add, contentDescription = null) },
                    text = { Text("Пробежка", fontWeight = FontWeight.SemiBold) },
                )
            }
        },
    ) { pad ->
        val list = runs ?: return@Scaffold
        if (list.isEmpty()) {
            Column(
                Modifier.fillMaxSize().padding(pad).padding(32.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "Пока нет пробежек",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "Впиши дистанцию и время — темп, скорость и статистика посчитаются сами, а день отметится в календаре.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Button(onClick = { dialog = RunDialog.New }) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Text("  Записать первую пробежку", fontWeight = FontWeight.SemiBold)
                }
            }
            return@Scaffold
        }
        // Keep legacy future dates editable in history but exclude them from all statistics.
        val now = remember(list) { tomorrowStart(System.currentTimeMillis()) - 1 }
        val data = remember(list, now) { list.filter { it.startedAt <= now }.map { it.data() } }
        val totals = remember(data) { runTotals(data) }
        val records = remember(data) { paceRecordIds(data) }
        LazyColumn(
            Modifier.fillMaxSize().padding(pad),
            contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Section("Всего") {
                    StatGrid(
                        listOf(
                            "Пробежек" to totals.count.toString(),
                            "Дистанция" to formatKm(totals.distanceM.toInt()),
                            "Время" to formatTime(totals.durationMs),
                            "Средний темп" to formatPace(totals.avgPaceMsPerKm),
                            "Средняя дистанция" to formatKm(totals.avgDistanceM.toInt()),
                            "Средняя скорость" to formatSpeed(speedKmh(totals.durationMs, totals.distanceM.toInt())),
                        )
                    )
                }
            }
            item {
                Section("Лучшие") {
                    BestRow("Самая длинная", totals.longest?.let { formatKm(it.distanceM) }, totals.longest?.startedAt)
                    BestRow("Самая долгая", totals.longestTime?.let { formatTime(it.durationMs) }, totals.longestTime?.startedAt)
                    BestRow(
                        "Лучший темп (от 1 км)",
                        totals.fastest?.let { formatPace(paceMsPerKm(it.durationMs, it.distanceM)) },
                        totals.fastest?.startedAt,
                    )
                }
            }
            item {
                val t = remember(data) { trend(data, now) }
                Section("30 дней против прошлых 30") {
                    TrendRow("Дистанция", formatKm(t.recentDistanceM.toInt()), formatKm(t.previousDistanceM.toInt()),
                        better = when {
                            t.recentDistanceM > t.previousDistanceM -> true
                            t.recentDistanceM < t.previousDistanceM -> false
                            else -> null
                        })
                    TrendRow("Темп", formatPace(t.recentPace), formatPace(t.previousPace),
                        better = if (t.recentPace == null || t.previousPace == null || t.recentPace == t.previousPace) null
                        else t.recentPace < t.previousPace)
                }
            }
            item {
                val weekly = remember(data) { weeklyDistanceM(data, now, WEEKS) }
                val starts = remember(now) { weekStarts(now, WEEKS) }
                Section("Км по неделям") { WeeklyBars(weekly, starts) }
            }
            val paced = data.filter { it.distanceM > 0 && it.durationMs > 0 }
                .sortedWith(compareBy<RunData> { it.startedAt }.thenBy { it.id })
                .takeLast(PACE_POINTS)
            if (paced.size >= 2) {
                item {
                    Section("Темп по пробежкам (выше — быстрее)") {
                        PaceLine(paced.map { paceMsPerKm(it.durationMs, it.distanceM)!! })
                    }
                }
            }
            item { Text("История", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp)) }
            items(list, key = { it.id }) { r ->
                RunRow(r, isPaceRecord = r.id in records, isBestPace = r.id == totals.fastest?.id) { dialog = RunDialog.Fix(r) }
                com.z1makoff.sport.health.SessionLink(r.startedAt, r.durationMs)
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
            }
        }
    }

    dialog?.let { d ->
        val existing = (d as? RunDialog.Fix)?.run
        RunEditDialog(
            initial = existing,
            onDismiss = { dialog = null },
            onSave = { startedAt, durationMs, distanceM, rpe ->
                scope.launch {
                    if (existing == null) {
                        dao.insertRun(RunEntity(startedAt = startedAt, durationMs = durationMs, distanceM = distanceM, rpe = rpe))
                    } else {
                        dao.updateRun(existing.copy(startedAt = startedAt, durationMs = durationMs, distanceM = distanceM, rpe = rpe))
                    }
                    dialog = null
                }
            },
            onDelete = {
                scope.launch {
                    existing?.let { r ->
                        dao.deleteRun(r)
                        undo.show("Пробежка удалена") { dao.insertRun(r) }
                    }
                    dialog = null
                }
            },
        )
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface,
        )
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun StatGrid(cells: List<Pair<String, String>>) {
    cells.chunked(2).forEach { row ->
        Row(Modifier.fillMaxWidth()) {
            row.forEach { (label, value) ->
                Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                    Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(value, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                }
            }
            if (row.size == 1) Box(Modifier.weight(1f))
        }
    }
}

@Composable
private fun BestRow(label: String, value: String?, at: Long?) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label)
            if (at != null) Text(formatDateTime(at), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(value ?: "—", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 20.sp, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun TrendRow(label: String, recent: String, previous: String, better: Boolean?) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                recent + when (better) { true -> "  ▲"; false -> "  ▼"; null -> "" },
                fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold,
                color = when (better) { true -> Ahead; false -> Behind; null -> MaterialTheme.colorScheme.onSurface },
            )
            Text("было $previous", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun WeeklyBars(weekly: List<Long>, starts: List<Long>) {
    val max = (weekly.maxOrNull() ?: 0L).coerceAtLeast(1L)
    val barColor = MaterialTheme.colorScheme.primary
    val emptyColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
    val fmt = remember { SimpleDateFormat("d.MM", Locale("ru")) }
    Row(Modifier.fillMaxWidth()) {
        weekly.forEach { m ->
            Text(
                if (m > 0) "%.1f".format(Locale.ROOT, m / 1000.0) else "",
                Modifier.weight(1f), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
            )
        }
    }
    Canvas(Modifier.fillMaxWidth().height(110.dp)) {
        val slot = size.width / weekly.size
        val barW = slot * 0.6f
        weekly.forEachIndexed { i, m ->
            val h = if (m == 0L) 3.dp.toPx() else (size.height * m / max).coerceAtLeast(3.dp.toPx())
            drawRoundRect(
                color = if (m == 0L) emptyColor else barColor,
                topLeft = Offset(i * slot + (slot - barW) / 2, size.height - h),
                size = Size(barW, h),
                cornerRadius = CornerRadius(4.dp.toPx()),
            )
        }
    }
    Row(Modifier.fillMaxWidth()) {
        starts.forEach { s ->
            Text(
                fmt.format(Date(s)), Modifier.weight(1f), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
            )
        }
    }
}

/** Pace of each run in order; faster pace is drawn higher. */
@Composable
private fun PaceLine(paces: List<Long>) {
    val lineColor = MaterialTheme.colorScheme.primary
    val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
    val fast = paces.min()
    val slow = paces.max()
    Row(Modifier.fillMaxWidth()) {
        Text("лучший ${formatPace(fast)}", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = Ahead)
        Text("последний ${formatPace(paces.last())}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Canvas(Modifier.fillMaxWidth().height(120.dp).padding(vertical = 6.dp)) {
        val range = (slow - fast).coerceAtLeast(1L).toFloat()
        fun y(p: Long) = if (slow == fast) size.height / 2 else (p - fast) / range * size.height
        val stepX = size.width / (paces.size - 1)
        drawLine(gridColor, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx())
        drawLine(gridColor, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx())
        val path = Path()
        paces.forEachIndexed { i, p ->
            val pt = Offset(i * stepX, y(p))
            if (i == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y)
        }
        drawPath(path, lineColor, style = Stroke(width = 2.5.dp.toPx()))
        paces.forEachIndexed { i, p ->
            drawCircle(if (p == fast) Ahead else lineColor, radius = 4.dp.toPx(), center = Offset(i * stepX, y(p)))
        }
    }
    Text(
        "медленнее всего ${formatPace(slow)} · последние ${paces.size} пробежек",
        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun RunRow(r: RunEntity, isPaceRecord: Boolean, isBestPace: Boolean, onClick: () -> Unit) {
    val pace = paceMsPerKm(r.durationMs, r.distanceM)
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(formatDateTime(r.startedAt))
            Text(
                "${formatTime(r.durationMs)} · ${formatSpeed(speedKmh(r.durationMs, r.distanceM))}",
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (isBestPace || isPaceRecord) {
                Text(
                    if (isBestPace) "лучший темп" else "был рекордом темпа",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isBestPace) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(formatKm(r.distanceM), fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 20.sp)
            Text(formatPace(pace), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelMedium,
                color = if (isBestPace) Ahead else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
