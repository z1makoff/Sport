package com.z1makoff.sport.health

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.contracts.ExerciseRouteRequestContract
import androidx.health.connect.client.records.*
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.z1makoff.sport.SportApp
import com.z1makoff.sport.body.MealEntity
import com.z1makoff.sport.body.WeightEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import java.time.*
import java.time.format.DateTimeFormatter
import kotlin.math.*

private fun Long.minutes() = "${this/60} ч ${this%60} мин"
private fun Double.one() = "%.1f".format(this)
private val dateFormat = DateTimeFormatter.ofPattern("dd.MM")
private fun VitalDay.line() = listOfNotNull(
    sleep?.let { "сон ${it.minutes()}" }, rest?.let { "покой $it уд/мин" },
    hrv?.let { "HRV ${it.roundToInt()} мс" }, steps?.let { "$it шагов" },
    distance?.let { "${it.one()} км" }
).joinToString(" · ")

internal fun balance(intake:Int?, expense:Double?):String {
    if (intake==null || expense==null || expense<=0) return "Нет данных для баланса"
    val difference=intake-expense.roundToInt()
    return when {
        difference<0 -> "По браслету дефицит ≈ ${-difference} ккал"
        difference>0 -> "По браслету избыток ≈ $difference ккал"
        else -> "По браслету баланс ≈ 0 ккал"
    }
}

/** Readiness from HRV, resting pulse and sleep (one device) plus today's feeling; shown only with some data. */
@Composable
internal fun ReadinessLine(feeling:Int?) {
    val sources by Insights.selected.collectAsState()
    val needed=setOf(Source.HRV,Source.REST,Source.SLEEP)
    if ((sources intersect needed).isEmpty()) return
    val app=LocalContext.current.applicationContext as SportApp
    val scope=rememberCoroutineScope()
    var nights by remember(sources) { mutableStateOf<List<com.z1makoff.sport.core.NightVitals>?>(null) }
    LifecycleResumeEffect(sources) {
        val job=scope.launch {
            try {
                nights=Insights.snapshot(app,28,only=needed).days.map {
                    com.z1makoff.sport.core.NightVitals(it.day,it.hrv,it.rest,it.sleep)
                }
            }
            catch (e:CancellationException) { throw e }
            catch (_:Exception) { nights=null }
        }
        onPauseOrDispose { job.cancel() }
    }
    val list=nights ?: return
    val r=com.z1makoff.sport.core.readiness(list,java.time.LocalDate.now(),feeling)
    val text=com.z1makoff.sport.core.readinessText(r,feeling) ?: return
    Text(text,style=MaterialTheme.typography.bodySmall,
        color=if (r.level>=2) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun TodayHealth(intake:Int) {
    val sources by Insights.selected.collectAsState()
    if (Source.STEPS !in sources && Source.ENERGY !in sources) return
    val app=LocalContext.current.applicationContext as SportApp
    val scope=rememberCoroutineScope()
    var day by remember(sources) { mutableStateOf<VitalDay?>(null) }
    LifecycleResumeEffect(sources) {
        val job=scope.launch {
            try { day=Insights.snapshot(app,1,summary=true).days.first() }
            catch (e:CancellationException) { throw e }
            catch (_:Exception) { day=null }
        }
        onPauseOrDispose { job.cancel(); day=null }
    }
    val parts=listOfNotNull(day?.steps?.let { "$it шагов" },
        day?.kcal?.let { "браслет ≈ ${it.roundToInt()} ккал" },
        day?.kcal?.takeIf { intake>0 }?.let { balance(intake,it) })
    if (parts.isNotEmpty()) Text(parts.joinToString(" · "),style=MaterialTheme.typography.bodySmall)
}

@Composable
internal fun InsightPanel(meals:List<MealEntity>,weights:List<WeightEntity>) {
    val sources by Insights.selected.collectAsState()
    if (sources.isEmpty()) return
    val app=LocalContext.current.applicationContext as SportApp
    var revision by remember { mutableIntStateOf(0) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    var failure by remember { mutableStateOf(false) }
    var count by rememberSaveable { mutableIntStateOf(28) }
    var snapshot by remember(sources) { mutableStateOf<Snapshot?>(null) }
    LifecycleResumeEffect(Unit) {
        revision++
        onPauseOrDispose { snapshot=null }
    }
    LaunchedEffect(revision,sources,count) {
        failure=false
        try { snapshot=Insights.snapshot(app,count) }
        catch (e:CancellationException) { throw e }
        catch (_:Exception) { failure=true }
    }
    val intake=remember(meals) { meals.groupBy { it.date }.mapValues { (_,v)->v.sumOf { it.kcal } } }
    val kg=remember(weights) { weights.associate { it.date to it.kg } }
    val data=snapshot
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                Text("Health Connect",Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
                TextButton(onClick={ revision++ }) { Text("Обновить") }
            }
            when {
                failure -> Text("Проверьте доступ через Google Health.")
                data==null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                else -> {
                    val today=data.days.first()
                    if (Source.ENERGY in sources) {
                        Text(balance(intake[today.day.toString()],today.kcal),style=MaterialTheme.typography.titleLarge)
                        Text("Еда ${intake[today.day.toString()] ?: "—"} · расход браслета ${today.kcal?.roundToInt() ?: "—"} ккал")
                        Text("Калории браслета — ориентир, ошибка 15–40%. Для питания смотри расход по весу во вкладке «Тело».",style=MaterialTheme.typography.bodySmall)
                    }
                    Text(today.line().ifEmpty { "Сегодня пока нет показателей." })
                    Text("День ещё идёт. Данные могут поступать с задержкой.",style=MaterialTheme.typography.bodySmall)
                    data.errors.forEach { Text(it,color=MaterialTheme.colorScheme.error) }
                    TextButton(onClick={ expanded=true }) { Text("История и тренировки · ${data.workouts.size}") }
                }
            }
        }
    }
    if (expanded && data!=null) HealthWindow("История Health Connect",{expanded=false}) {
        Row { for (n in listOf(7,28,90)) FilterChip(count==n,{count=n},label={Text("$n дн.")}) }
        if (failure) Text("Не удалось обновить период. Показаны предыдущие данные.")
        else if (data.days.size!=count) LinearProgressIndicator(Modifier.fillMaxWidth())
        Text("Сон отнесён к дате пробуждения. При нескольких записях показан самый длинный сон. Пропуски исключены из средних.",style=MaterialTheme.typography.bodySmall)
        val prior=data.days.drop(1)
        val complete=prior.mapNotNull { d -> d.kcal?.takeIf { it>0 }?.let { out -> intake[d.day.toString()]?.minus(out) } }
        if (complete.isNotEmpty()) Text("Среднее за ${complete.size} дн. · съедено минус браслет ≈ ${complete.average().roundToInt()} ккал/день")
        val weeks=prior.chunked(7)
        for (week in weeks) {
            val values=week.mapNotNull { kg[it.day.toString()] }
            if (values.isNotEmpty()) Text("${week.last().day.format(dateFormat)}–${week.first().day.format(dateFormat)} · средний вес ${values.average().one()} кг · ${values.size} изм.")
        }
        Comparisons(app,data.days,kg)
        if (data.workouts.isNotEmpty()) Text("Тренировки других приложений",style=MaterialTheme.typography.titleMedium)
        var shown by remember { mutableIntStateOf(10) }
        for (session in data.workouts.take(shown)) key(session.metadata.id) {
            val local=session.startTime.atZone(ZoneId.systemDefault())
            val title=session.title ?: when(session.exerciseType) {
                Channel.RUN.type() -> "Бег"
                Channel.LIFT.type() -> "Силовая"
                else -> "Тренировка"
            }
            val duration=Duration.between(session.startTime,session.endTime)
            Text("${local.format(dateFormat)} · $title · ${duration.toMinutes()} мин")
            Text(session.metadata.dataOrigin.packageName,style=MaterialTheme.typography.bodySmall)
            SessionLink(session.startTime.toEpochMilli(),duration.toMillis(),external=session)
        }
        if (shown<data.workouts.size) TextButton(onClick={shown+=10}) { Text("Ещё тренировки") }
        Text("Дни",style=MaterialTheme.typography.titleMedium)
        for (d in data.days) {
            HorizontalDivider()
            Text("${d.day.format(dateFormat)} · ${d.line().ifEmpty { "нет показателей" }}")
            if (Source.ENERGY in sources) Text("Расход ${d.kcal?.roundToInt() ?: "—"} ккал · ${balance(intake[d.day.toString()],d.kcal)}",style=MaterialTheme.typography.bodySmall)
            val phaseNames=mapOf(SleepSessionRecord.STAGE_TYPE_LIGHT to "лёгкий",SleepSessionRecord.STAGE_TYPE_DEEP to "глубокий",SleepSessionRecord.STAGE_TYPE_REM to "REM")
            val phases=phaseNames.mapNotNull { (id,label)->d.phases[id]?.let { "$label $it мин" } }
            if (phases.isNotEmpty()) Text(phases.joinToString(" · "),style=MaterialTheme.typography.bodySmall)
        }
    }
}

private data class ResultRow(val time:Long,val name:String,val value:Double,val unit:String,val higher:Boolean=false)

@Composable
private fun Comparisons(app:SportApp,days:List<VitalDay>,kg:Map<String,Double>) {
    var visible by remember { mutableStateOf(false) }
    TextButton(onClick={visible=!visible}) { Text(if (visible) "Скрыть сравнение" else "Сравнить тренировки и восстановление") }
    if (!visible) return
    var rows by remember { mutableStateOf(emptyList<ResultRow>()) }
    LaunchedEffect(app,days) {
        val timed=app.dao.attemptActivities().first().map { ResultRow(it.startedAt,it.workoutName,it.totalMs/1000.0,"с") }
        val runs=app.dao.runs().first().filter { it.distanceM>0 }.map { ResultRow(it.startedAt,"Бег · ${it.distanceM} м",it.durationMs.toDouble()/it.distanceM,"с/км") }
        val entries=app.strength.completedEntries().groupBy { it.sessionId }
        val lifts=app.strength.finishedSessionSummaries().first().mapNotNull { s ->
            val volume=entries[s.id].orEmpty().sumOf { e ->
                (e.weightKg ?: 0.0)*e.reps.split(',').sumOf { it.toIntOrNull() ?: 0 }
            }
            if (volume>0) ResultRow(s.startedAt,s.dayName,volume,"кг × повт.",true) else null
        }
        rows=(timed+runs+lifts).sortedBy { it.time }
    }
    val byDay=days.associateBy { it.day }
    val zone=ZoneId.systemDefault()
    Text("Звезда отмечает лучший результат за всё время на дату записи. Объём учитывает только указанный вес. Сравнение описательное.",style=MaterialTheme.typography.bodySmall)
    for ((_,group) in rows.groupBy { it.name to it.unit }) {
        var best:Double?=null
        val lines=group.mapNotNull { row ->
            val record=best==null || (if (row.higher) row.value>best!! else row.value<best!!)
            if (record) best=row.value
            val d=byDay[Instant.ofEpochMilli(row.time).atZone(zone).toLocalDate()] ?: return@mapNotNull null
            "${d.day.format(dateFormat)} · ${row.value.one()} ${row.unit}${if(record)" ★" else ""}\nСон ${d.sleep?.minutes() ?: "—"} · HRV ${d.hrv?.roundToInt() ?: "—"} мс · покой ${d.rest ?: "—"} · ${kg[d.day.toString()] ?: "—"} кг"
        }
        if (lines.isEmpty()) continue
        Text("${group.first().name} · ${lines.size} трен.",style=MaterialTheme.typography.titleSmall)
        lines.reversed().forEach { Text(it,style=MaterialTheme.typography.bodySmall) }
    }
}

@Composable
internal fun SessionLink(start:Long,duration:Long,marks:List<Long> = emptyList(),external:ExerciseSessionRecord?=null) {
    val sources by Insights.selected.collectAsState()
    if (duration<=0 || (external==null && Source.PULSE !in sources && Source.ACTIVE !in sources)) return
    val app=LocalContext.current.applicationContext as SportApp
    var open by remember { mutableStateOf(false) }
    TextButton(onClick={open=true}) { Text(if(external==null) "Пульс и восстановление" else "Детали и маршрут") }
    if (!open) return
    HealthWindow("Тренировка",{open=false}) {
        var result by remember { mutableStateOf<SessionStats?>(null) }
        var failed by remember { mutableStateOf(false) }
        LaunchedEffect(start,duration,sources) {
            val end=minOf(System.currentTimeMillis(),start+duration)
            try { result=Insights.session(app,Instant.ofEpochMilli(end-duration),Instant.ofEpochMilli(end),external?.metadata?.dataOrigin?.packageName) }
            catch (e:CancellationException) { throw e }
            catch (_:Exception) { failed=true }
        }
        if (failed) Text("Проверьте разрешения на чтение.")
        else if (result==null) LinearProgressIndicator()
        result?.let { stats ->
            val points=stats.points
            stats.distance?.let { Text("${it.one()} км") }
            stats.active?.let { Text("Активные калории · ${it.roundToInt()} ккал") }
            if (points.isEmpty()) Text("Нет измерений пульса за этот интервал.")
            else {
                Text("Средний ${points.map { it.bpm }.average().roundToInt()} · максимум ${points.maxOf { it.bpm }} уд/мин")
                val sorted=marks.sorted()
                PulsePlot(points,sorted)
                val first=points.first().time
                val last=points.last().time
                Text("${points.size} измерений · ${(last-first)/60000} мин между первым и последним",style=MaterialTheme.typography.bodySmall)
                // No per-set recovery: Health Connect has a point every 1–5 min, and the wrist reads low right after a set.
                if (sorted.isNotEmpty()) Text("Метки — конец подхода.",style=MaterialTheme.typography.bodySmall)
            }
        }
        if (external!=null) RouteView(external)
    }
}

@Composable
private fun PulsePlot(points:List<Pulse>,marks:List<Long>) {
    val tint=MaterialTheme.colorScheme.primary
    val marker=MaterialTheme.colorScheme.onSurfaceVariant
    val min=points.minOf { it.bpm }-3
    val max=points.maxOf { it.bpm }+3
    Text("$max уд/мин",style=MaterialTheme.typography.labelSmall)
    Canvas(Modifier.fillMaxWidth().height(144.dp)) {
        fun x(t:Long)=(t-points.first().time).toFloat()/(points.last().time-points.first().time).coerceAtLeast(1)*size.width
        fun pos(p:Pulse)=Offset(x(p.time),size.height*(max-p.bpm)/(max-min))
        marks.filter { it in points.first().time..points.last().time }.forEach { drawLine(marker,Offset(x(it),0f),Offset(x(it),size.height),1.dp.toPx()) }
        points.forEachIndexed { i,p ->
            if(i>0 && p.time-points[i-1].time<90000) drawLine(tint,pos(points[i-1]),pos(p),2.dp.toPx())
            else drawCircle(tint,2.dp.toPx(),pos(p))
        }
    }
    Text("$min уд/мин",style=MaterialTheme.typography.labelSmall)
}

@Composable
private fun RouteView(session:ExerciseSessionRecord) {
    val routeResult=session.exerciseRouteResult
    var route by remember { mutableStateOf((routeResult as? ExerciseRouteResult.Data)?.exerciseRoute) }
    var refused by remember { mutableStateOf(false) }
    val launcher=rememberLauncherForActivityResult(ExerciseRouteRequestContract()) {
        route=it
        refused=it==null
    }
    if (routeResult is ExerciseRouteResult.ConsentRequired && route==null)
        TextButton(onClick={ try { launcher.launch(session.metadata.id) } catch (_:Exception) { refused=true } }) { Text("Запросить маршрут") }
    val path=route?.route.orEmpty()
    if (path.size<2) { Text(if(refused) "Нет доступа к маршруту." else "Нет доступного маршрута."); return }
    Text("Маршрут · север сверху · точка старта отмечена")
    val tint=MaterialTheme.colorScheme.primary
    val xMin=path.minOf { it.longitude }
    val yMax=path.maxOf { it.latitude }
    val factor=cos(Math.toRadians(yMax))
    val width=(path.maxOf { it.longitude }-xMin)*factor
    val height=yMax-path.minOf { it.latitude }
    Canvas(Modifier.fillMaxWidth().height(250.dp).padding(12.dp)) {
        val scale=min(size.width/width.coerceAtLeast(1e-8),size.height/height.coerceAtLeast(1e-8))
        val pts=path.map { Offset(((it.longitude-xMin)*factor*scale+(size.width-width*scale)/2).toFloat(),
            ((yMax-it.latitude)*scale+(size.height-height*scale)/2).toFloat()) }
        pts.zipWithNext().forEach { (a,b)->drawLine(tint,a,b,2.dp.toPx()) }
        drawCircle(tint,5.dp.toPx(),pts.first())
    }
}
