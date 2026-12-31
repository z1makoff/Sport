package com.z1makoff.sport.ui.body

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.z1makoff.sport.SportApp
import com.z1makoff.sport.body.MealEntity
import com.z1makoff.sport.body.WeightEntity
import com.z1makoff.sport.body.point
import com.z1makoff.sport.core.WeightDirection
import com.z1makoff.sport.core.braceletBias
import com.z1makoff.sport.core.braceletBiasText
import com.z1makoff.sport.core.dailyDeficit
import com.z1makoff.sport.core.deficitWarning
import com.z1makoff.sport.core.formatKgDelta
import com.z1makoff.sport.core.suggestedKcalGoal
import com.z1makoff.sport.core.tdeeByWeight
import com.z1makoff.sport.core.tdeeMissingText
import com.z1makoff.sport.health.Insights
import com.z1makoff.sport.health.Source
import kotlinx.coroutines.CancellationException
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private const val PREFS = "energy"
private const val GOAL_SET_AT = "kcal_goal_set_at"
private const val WEEK_MS = 7L * 24 * 3600 * 1000
private val DAY = DateTimeFormatter.ofPattern("dd.MM")

/** When the suggested calorie goal was last taken, so it moves at most once a week. */
internal fun goalSetAt(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(GOAL_SET_AT, 0L)

/**
 * The real burn from weight and food (research topic 2), with a suggested calorie goal and how
 * the bracelet's number compares (topics 2 and 4: the bracelet is only a rough guide).
 */
@Composable
internal fun EnergyCard(
    weights: List<WeightEntity>,
    meals: List<MealEntity>,
    incomplete: Set<LocalDate>,
    direction: WeightDirection?,
    goal: Int?,
    today: LocalDate,
    onSetGoal: (Int) -> Unit,
) {
    val context = LocalContext.current
    val food = remember(meals) { meals.groupBy { LocalDate.parse(it.date) }.mapValues { (_, v) -> v.sumOf { it.kcal } } }
    val points = remember(weights) { weights.map { it.point() } }
    val (estimate, missing) = remember(points, food, incomplete, today) { tdeeByWeight(points, food, today, incomplete) }
    var setAt by remember { mutableLongStateOf(goalSetAt(context)) }

    // The bracelet's burn for the same days, only when that source is on.
    val sources by Insights.selected.collectAsState()
    var bracelet by remember { mutableStateOf<Map<LocalDate, Double>>(emptyMap()) }
    val app = context.applicationContext as SportApp
    LaunchedEffect(sources, estimate != null) {
        bracelet = if (Source.ENERGY !in sources || estimate == null) emptyMap() else try {
            Insights.snapshot(app, 29, summary = true).days.mapNotNull { d -> d.kcal?.let { d.day to it } }.toMap()
        } catch (e: CancellationException) { throw e } catch (_: Exception) { emptyMap() }
    }

    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Расход по весу", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            if (estimate == null) {
                Text(tdeeMissingText(missing), style = MaterialTheme.typography.bodyMedium)
                Text("Считается по тренду веса за 4 недели и записанной еде: 1 кг ≈ 7700 ккал.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                return@Column
            }
            Text("≈ ${estimate.kcal} ккал в день", fontWeight = FontWeight.Bold, fontSize = 28.sp)
            Text(
                "Ел в среднем ${estimate.intake} ккал (${estimate.foodDays} дн.), вес ${formatKgDelta(estimate.kgPerWeek)} кг в неделю " +
                    "(${estimate.weighIns} взвеш. за ${estimate.days} дн.)",
                style = MaterialTheme.typography.bodyMedium,
            )
            val foodDays = food.filter { (d, k) -> k > 0 && d !in incomplete }.keys
            braceletBias(estimate.kcal, bracelet, foodDays)?.let {
                Text(braceletBiasText(it), style = MaterialTheme.typography.bodyMedium)
            }
            val deficit = dailyDeficit(estimate.kcal, food, today, incomplete)
            deficitWarning(deficit)?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }

            val weight = weights.maxByOrNull { it.date }?.kg
            if (direction != null && weight != null) {
                val next = suggestedKcalGoal(estimate.kcal, weight, direction, goal)
                val wait = setAt + WEEK_MS - System.currentTimeMillis()
                when {
                    next == null -> Text("Цель ${goal ?: "—"} ккал подходит к направлению «${direction.label.lowercase()}».",
                        style = MaterialTheme.typography.bodySmall)
                    wait > 0 -> Text("Следующая поправка цели с ${LocalDate.now().plusDays(wait / (24 * 3600 * 1000) + 1).format(DAY)}: цель меняется не чаще раза в неделю.",
                        style = MaterialTheme.typography.bodySmall)
                    else -> FilledTonalButton(onClick = {
                        onSetGoal(next)
                        val now = System.currentTimeMillis()
                        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong(GOAL_SET_AT, now).apply()
                        setAt = now
                    }) { Text("Цель $next ккал (${direction.label.lowercase()})") }
                }
            } else {
                Text("Задай направление веса во вкладке «Вес», и приложение предложит цель по калориям.", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
