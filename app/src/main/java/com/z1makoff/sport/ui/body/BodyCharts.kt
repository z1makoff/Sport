package com.z1makoff.sport.ui.body

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.z1makoff.sport.core.DayKcal
import com.z1makoff.sport.core.WeightPoint
import com.z1makoff.sport.core.formatKg
import com.z1makoff.sport.core.movingAverage
import com.z1makoff.sport.ui.theme.Ahead
import com.z1makoff.sport.ui.theme.Behind
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

private val SHORT = DateTimeFormatter.ofPattern("d.MM")

/**
 * Weight over time: dots are the weigh-ins, the line is the 7-day average,
 * and the small green ticks along the bottom are training days (any workout, run or gym day).
 */
@Composable
fun WeightChart(points: List<WeightPoint>, from: LocalDate, to: LocalDate, trainingDays: Set<LocalDate>) {
    val dotColor = MaterialTheme.colorScheme.onSurfaceVariant
    val lineColor = MaterialTheme.colorScheme.primary
    val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
    val trend = remember(points) { movingAverage(points) }
    val lo = points.minOf { it.kg }
    val hi = points.maxOf { it.kg }
    val pad = ((hi - lo) * 0.15).coerceAtLeast(0.5)
    val yMin = lo - pad
    val yMax = hi + pad
    val span = ChronoUnit.DAYS.between(from, to).coerceAtLeast(1).toFloat()
    Row(Modifier.fillMaxWidth()) {
        Text("${formatKg(hi)} кг", Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Canvas(Modifier.fillMaxWidth().height(150.dp).padding(vertical = 4.dp)) {
        val tickH = 6.dp.toPx()
        val h = size.height - tickH - 4.dp.toPx()
        fun x(d: LocalDate) = ChronoUnit.DAYS.between(from, d) / span * size.width
        fun y(kg: Double) = (h - (kg - yMin) / (yMax - yMin) * h).toFloat()
        drawLine(gridColor, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx())
        drawLine(gridColor, Offset(0f, h), Offset(size.width, h), 1.dp.toPx())
        trainingDays.filter { !it.isBefore(from) && !it.isAfter(to) }.forEach { d ->
            drawRoundRect(
                Ahead.copy(alpha = 0.7f),
                topLeft = Offset(x(d) - 1.5.dp.toPx(), size.height - tickH),
                size = Size(3.dp.toPx(), tickH),
                cornerRadius = CornerRadius(1.5.dp.toPx()),
            )
        }
        points.forEach { p -> drawCircle(dotColor.copy(alpha = 0.6f), radius = 3.dp.toPx(), center = Offset(x(p.date), y(p.kg))) }
        if (trend.size >= 2) {
            val path = Path()
            trend.forEachIndexed { i, p -> if (i == 0) path.moveTo(x(p.date), y(p.kg)) else path.lineTo(x(p.date), y(p.kg)) }
            drawPath(path, lineColor, style = Stroke(width = 2.5.dp.toPx()))
        }
        trend.lastOrNull()?.let { drawCircle(lineColor, radius = 4.5.dp.toPx(), center = Offset(x(it.date), y(it.kg))) }
    }
    Row(Modifier.fillMaxWidth()) {
        Text(
            "${formatKg(lo)} кг · ${from.format(SHORT)}",
            Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(to.format(SHORT), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Calories per day as bars; the dashed line is the goal, bars above it are red. */
@Composable
fun KcalBars(days: List<DayKcal>, goal: Int?, trainingDays: Set<LocalDate>) {
    val barColor = MaterialTheme.colorScheme.primary
    val emptyColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
    val goalColor = MaterialTheme.colorScheme.onSurfaceVariant
    val max = maxOf(days.maxOfOrNull { it.kcal } ?: 0, goal ?: 0, 1)
    Canvas(Modifier.fillMaxWidth().height(120.dp)) {
        val tickH = 5.dp.toPx()
        val h = size.height - tickH - 4.dp.toPx()
        val slot = size.width / days.size
        val barW = slot * 0.62f
        days.forEachIndexed { i, d ->
            val bh = if (d.kcal == 0) 2.dp.toPx() else (h * d.kcal / max).coerceAtLeast(3.dp.toPx())
            val over = goal != null && goal > 0 && d.kcal > goal
            drawRoundRect(
                color = when { d.kcal == 0 -> emptyColor; over -> Behind; else -> barColor },
                topLeft = Offset(i * slot + (slot - barW) / 2, h - bh),
                size = Size(barW, bh),
                cornerRadius = CornerRadius(3.dp.toPx()),
            )
            if (d.date in trainingDays) {
                drawRoundRect(
                    Ahead.copy(alpha = 0.7f),
                    topLeft = Offset(i * slot + (slot - barW) / 2, size.height - tickH),
                    size = Size(barW, tickH),
                    cornerRadius = CornerRadius(1.5.dp.toPx()),
                )
            }
        }
        if (goal != null && goal > 0) {
            val gy = h - h * goal / max
            drawLine(goalColor, Offset(0f, gy), Offset(size.width, gy), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)))
        }
    }
    Row(Modifier.fillMaxWidth()) {
        Text(days.first().date.format(SHORT), Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("зелёным — дни тренировок", Modifier.weight(2f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall, color = Ahead.copy(alpha = 0.8f))
        Text(days.last().date.format(SHORT), Modifier.weight(1f), textAlign = TextAlign.End, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
