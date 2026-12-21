package com.z1makoff.sport.ui.body

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.z1makoff.sport.body.BodyDao
import com.z1makoff.sport.body.MealEntity
import com.z1makoff.sport.body.SelfieStore
import com.z1makoff.sport.core.formatKg
import com.z1makoff.sport.core.formatKgDelta
import com.z1makoff.sport.ui.LocalUndo
import com.z1makoff.sport.ui.theme.Ahead
import com.z1makoff.sport.ui.theme.Behind
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * «Сегодня»: the three daily habits in one row — weigh in, log food, record the selfie.
 * Lives on the home screen above the calendar and at the top of the «Тело» tab.
 */
@Composable
fun TodayCheckInCard(body: BodyDao, onSelfie: () -> Unit, onOpenBody: (() -> Unit)? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val undo = LocalUndo.current
    val today = LocalDate.now()
    val weightsFlow = remember(body) { body.weights() }
    val mealsFlow = remember(body) { body.meals() }
    val selfiesFlow = remember(body) { body.selfies() }
    val settingsFlow = remember(body) { body.settings() }
    val recentFlow = remember(body) { body.recentMeals() }
    val weights by weightsFlow.collectAsStateWithLifecycle(emptyList())
    val meals by mealsFlow.collectAsStateWithLifecycle(emptyList())
    val selfies by selfiesFlow.collectAsStateWithLifecycle(emptyList())
    val settings by settingsFlow.collectAsStateWithLifecycle(null)
    val recent by recentFlow.collectAsStateWithLifecycle(emptyList())

    var weightDialog by remember { mutableStateOf(false) }
    var mealDialog by remember { mutableStateOf(false) }

    val todayStr = today.toString()
    val todayWeight = weights.firstOrNull { it.date == todayStr }
    val prevWeight = weights.firstOrNull { it.date < todayStr }
    val kcal = meals.filter { it.date == todayStr }.sumOf { it.kcal }
    val goal = settings?.kcalGoal
    val hasSelfie = selfies.any { it.date == todayStr }
    val thumb = remember(hasSelfie, selfies.firstOrNull()?.createdAt) {
        if (!hasSelfie) null
        else SelfieStore.thumb(context, today).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.absolutePath)?.asImageBitmap() }
    }

    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Сегодня", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                if (onOpenBody != null) TextButton(onClick = onOpenBody) { Text("Тело →") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Tile(
                    title = "Вес",
                    done = todayWeight != null,
                    value = todayWeight?.let { formatKg(it.kg) } ?: "+",
                    sub = when {
                        todayWeight != null && prevWeight != null -> "${formatKgDelta(todayWeight.kg - prevWeight.kg)} кг"
                        todayWeight != null -> "кг"
                        prevWeight != null -> "было ${formatKg(prevWeight.kg)}"
                        else -> "впиши"
                    },
                    subColor = if (todayWeight != null && prevWeight != null) {
                        when {
                            todayWeight.kg < prevWeight.kg -> Ahead
                            todayWeight.kg > prevWeight.kg -> Behind
                            else -> null
                        }
                    } else null,
                    modifier = Modifier.weight(1f),
                    onClick = { weightDialog = true },
                )
                Tile(
                    title = "Еда",
                    done = kcal > 0,
                    value = if (kcal > 0) "$kcal" else "+",
                    sub = when {
                        goal != null && goal > 0 && kcal > 0 -> if (kcal > goal) "+${kcal - goal} к цели" else "ещё ${goal - kcal}"
                        kcal > 0 -> "ккал"
                        goal != null && goal > 0 -> "цель $goal"
                        else -> "ккал"
                    },
                    subColor = if (goal != null && goal > 0 && kcal > goal) Behind else null,
                    modifier = Modifier.weight(1f),
                    onClick = { mealDialog = true },
                )
                Box(
                    Modifier.weight(1f).height(84.dp).clip(RoundedCornerShape(12.dp))
                        .background(if (hasSelfie) Ahead.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceContainerHigh)
                        .clickable(onClick = onSelfie),
                    contentAlignment = Alignment.Center,
                ) {
                    if (thumb != null) {
                        Image(thumb, contentDescription = "Селфи сегодня", contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        if (thumb == null) {
                            Text("Селфи", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("●", color = Behind, fontSize = 22.sp)
                            Text("1 секунда", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }

    if (weightDialog) {
        WeightDialog(
            initialDate = today,
            existing = { d -> weights.firstOrNull { it.date == d.toString() }?.kg },
            hint = weights.firstOrNull()?.kg,
            onDismiss = { weightDialog = false },
            onSave = { d, kg -> scope.launch { body.setWeight(d, kg); weightDialog = false } },
            onDelete = { d ->
                val old = weights.firstOrNull { it.date == d.toString() }
                scope.launch {
                    body.deleteWeight(d.toString())
                    weightDialog = false
                    if (old != null) undo.show("Вес удалён") { body.upsertWeight(old) }
                }
            },
        )
    }
    if (mealDialog) {
        MealDialog(
            initial = null,
            initialDate = today,
            recent = recent,
            onDismiss = { mealDialog = false },
            onSave = { d, name, k ->
                scope.launch {
                    body.insertMeal(MealEntity(date = d.toString(), eatenAt = System.currentTimeMillis(), name = name, kcal = k))
                    mealDialog = false
                }
            },
            onDelete = {},
        )
    }
}

@Composable
private fun Tile(
    title: String,
    done: Boolean,
    value: String,
    sub: String,
    subColor: androidx.compose.ui.graphics.Color?,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    Column(
        modifier.height(84.dp).clip(RoundedCornerShape(12.dp))
            .background(if (done) Ahead.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClick = onClick)
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            value,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 22.sp,
            color = if (done) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.primary,
        )
        Text(
            sub,
            style = MaterialTheme.typography.labelSmall,
            color = subColor ?: MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}
