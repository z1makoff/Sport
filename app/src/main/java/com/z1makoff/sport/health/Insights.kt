package com.z1makoff.sport.health

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.aggregate.AggregateMetric
import androidx.health.connect.client.changes.DeletionChange
import androidx.health.connect.client.changes.UpsertionChange
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.*
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.request.*
import androidx.health.connect.client.time.TimeRangeFilter
import com.z1makoff.sport.SportApp
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.*
import kotlin.reflect.KClass

internal enum class Source(val label:String, type:KClass<out Record>) {
    WORKOUT("Тренировки и маршруты",ExerciseSessionRecord::class),
    DISTANCE("Дистанция",DistanceRecord::class),
    PULSE("Пульс",HeartRateRecord::class),
    REST("Пульс в покое",RestingHeartRateRecord::class),
    HRV("Вариабельность пульса",HeartRateVariabilityRmssdRecord::class),
    SLEEP("Сон и фазы",SleepSessionRecord::class),
    STEPS("Шаги",StepsRecord::class),
    ENERGY("Общий расход энергии",TotalCaloriesBurnedRecord::class),
    ACTIVE("Активные калории других источников",ActiveCaloriesBurnedRecord::class);
    val permission = HealthPermission.getReadPermission(type)
}

internal data class VitalDay(
    val day:LocalDate, val steps:Long?, val kcal:Double?, val rest:Long?, val hrv:Double?,
    val sleep:Long?, val phases:Map<Int,Long>, val distance:Double?
)
internal data class Snapshot(val days:List<VitalDay>, val workouts:List<ExerciseSessionRecord>, val errors:List<String>)
internal data class Pulse(val time:Long,val bpm:Int)
internal data class SessionStats(val points:List<Pulse>,val active:Double?,val distance:Double?)

internal fun recovery(points:List<Pulse>, end:Long, next:Long):Int? {
    fun near(t:Long) = points.filter { it.time < next && kotlin.math.abs(it.time-t)<=10000 }.minByOrNull { kotlin.math.abs(it.time-t) }?.bpm
    if (next-end < 60000) return null
    return (near(end) ?: return null) - (near(end+60000) ?: return null)
}

internal fun sleepMinutes(session:SleepSessionRecord):Long {
    val awake = session.stages.filter { it.stage in setOf(SleepSessionRecord.STAGE_TYPE_AWAKE,
        SleepSessionRecord.STAGE_TYPE_OUT_OF_BED,SleepSessionRecord.STAGE_TYPE_AWAKE_IN_BED) }
        .sumOf { Duration.between(it.startTime,it.endTime).seconds }
    return (Duration.between(session.startTime,session.endTime).seconds-awake).coerceAtLeast(0)/60
}

// This index lives only while the app runs. A cold start or expired cursor safely reloads the visible window.
private class ExerciseIndex {
    private var cursor:String? = null
    private var since:Instant? = null
    private val sessions = mutableMapOf<String,ExerciseSessionRecord>()
    fun clear() { sessions.clear(); cursor=null; since=null }
    suspend fun load(hc:HealthConnectClient, start:Instant, end:Instant, own:String):List<ExerciseSessionRecord> {
        if (start!=since) clear()
        if (cursor!=null) {
            do {
                val page=hc.getChanges(cursor!!)
                if (page.changesTokenExpired) { clear(); break }
                for (change in page.changes) when(change) {
                    is DeletionChange -> sessions.remove(change.recordId)
                    is UpsertionChange -> (change.record as? ExerciseSessionRecord)?.let { sessions[it.metadata.id]=it }
                }
                cursor=page.nextChangesToken
            } while(page.hasMore)
        }
        if (cursor==null) {
            val next=hc.getChangesToken(ChangesTokenRequest(setOf(ExerciseSessionRecord::class)))
            val rows=hc.pages(ExerciseSessionRecord::class,start,end)
            sessions.clear()
            rows.associateByTo(sessions) { it.metadata.id }
            cursor=next
            since=start
        }
        return sessions.values.filter { it.metadata.dataOrigin.packageName!=own && it.startTime>=start && it.startTime<end }
            .sortedByDescending { it.startTime }
    }
}

internal object Insights {
    private fun prefs(c:Context) = c.getSharedPreferences("health_sync",Context.MODE_PRIVATE)
    private val selection = MutableStateFlow<Set<Source>>(emptySet())
    val selected = selection.asStateFlow()
    private val gate=Mutex()
    private val index=ExerciseIndex()
    fun refresh(c:Context) {
        selection.value=Source.entries.filter { prefs(c).getBoolean("read_$it",false) }.toSet()
    }
    fun select(c:Context,s:Source,on:Boolean) {
        prefs(c).edit().putBoolean("read_$s",on).apply()
        refresh(c)
        if (!on && s==Source.WORKOUT) clearIndex()
    }
    private fun clearIndex() {
        CoroutineScope(Dispatchers.IO).launch { gate.withLock { index.clear() } }
    }

    suspend fun snapshot(app:SportApp, count:Int, summary:Boolean=false, only:Set<Source>?=null):Snapshot = withContext(Dispatchers.IO) {
        val hc=HealthConnectClient.getOrCreate(app)
        val permissions=hc.permissionController.getGrantedPermissions()
        val requested=(if (summary) selection.value.intersect(setOf(Source.STEPS,Source.ENERGY)) else selection.value)
            .let { if (only==null) it else it.intersect(only) }
        val allowed=requested.filter { it.permission in permissions }.toSet()
        val errors=(requested-allowed).map { "Нет разрешения · ${it.label}" }.toMutableList()
        val zone=ZoneId.systemDefault()
        val today=LocalDate.now(zone)
        val first=today.minusDays(count-1L)
        val start=first.atStartOfDay(zone).toInstant()
        val end=Instant.now()
        val metrics=mutableSetOf<AggregateMetric<*>>()
        if (Source.STEPS in allowed) metrics.add(StepsRecord.COUNT_TOTAL)
        if (Source.ENERGY in allowed) metrics.add(TotalCaloriesBurnedRecord.ENERGY_TOTAL)
        if (Source.REST in allowed) metrics.add(RestingHeartRateRecord.BPM_AVG)
        suspend fun <T> safe(label:String,block:suspend ()->T):T? = try { block() }
            catch (e:CancellationException) { throw e }
            catch (_:Exception) { errors.add("Недоступно · $label"); null }
        val daily=if (metrics.isEmpty()) emptyMap() else safe("итоги дня") {
            hc.aggregateGroupByPeriod(AggregateGroupByPeriodRequest(metrics,
                TimeRangeFilter.between(first.atStartOfDay(),LocalDateTime.now()), Period.ofDays(1)))
                .associate { it.startTime.toLocalDate() to it.result }
        }.orEmpty()
        // Never count our exported run a second time as a distance from the tracker.
        val distances=if (Source.DISTANCE !in allowed) emptyMap() else safe("дистанция") {
            val origins=hc.pages(DistanceRecord::class,start,end).map { it.metadata.dataOrigin }
                .filterNot { it.packageName==app.packageName }.toSet()
            if (origins.isEmpty()) emptyMap() else hc.aggregateGroupByPeriod(AggregateGroupByPeriodRequest(
                setOf(DistanceRecord.DISTANCE_TOTAL),TimeRangeFilter.between(first.atStartOfDay(),LocalDateTime.now()),
                Period.ofDays(1),dataOriginFilter=origins))
                .associate { it.startTime.toLocalDate() to it.result[DistanceRecord.DISTANCE_TOTAL]?.inKilometers }
        }.orEmpty()
        val sleep=if (Source.SLEEP !in allowed) emptyMap() else safe("сон") {
            hc.pages(SleepSessionRecord::class,start.minusSeconds(86400),end)
                .groupBy { it.endTime.atZone(zone).toLocalDate() }
                .mapValues { (_,list)->list.maxBy { sleepMinutes(it) } }
        }.orEmpty()
        // Trends from one device only: the source with most nights (a phone app and the bracelet differ).
        val hrv=if (Source.HRV !in allowed) emptyMap() else safe("HRV") {
            val all=hc.pages(HeartRateVariabilityRmssdRecord::class,start,end)
            val main=all.groupBy { it.metadata.dataOrigin.packageName }.maxByOrNull { it.value.size }?.key
            all.filter { it.metadata.dataOrigin.packageName==main }
                .groupBy { it.time.atZone(zone).toLocalDate() }.mapValues { (_,list)->list.map { it.heartRateVariabilityMillis }.average() }
        }.orEmpty()
        val workouts=if (summary || (only!=null && Source.WORKOUT !in only)) emptyList() else gate.withLock {
            if (Source.WORKOUT !in allowed) { index.clear(); emptyList() }
            else safe("тренировки") { index.load(hc,start,end,app.packageName) }.orEmpty()
        }
        val days=(0 until count).map { offset ->
            val day=today.minusDays(offset.toLong())
            val d=daily[day]
            val night=sleep[day]
            val phases=night?.stages.orEmpty().groupBy { it.stage }.mapValues { (_,list)->
                list.sumOf { Duration.between(it.startTime,it.endTime).seconds }/60
            }
            VitalDay(day,d?.get(StepsRecord.COUNT_TOTAL),d?.get(TotalCaloriesBurnedRecord.ENERGY_TOTAL)?.inKilocalories,
                d?.get(RestingHeartRateRecord.BPM_AVG),hrv[day],night?.let(::sleepMinutes),phases,
                distances[day])
        }
        Snapshot(days,workouts,errors)
    }

    suspend fun session(app:SportApp,from:Instant,to:Instant,origin:String?=null):SessionStats = withContext(Dispatchers.IO) {
        val hc=HealthConnectClient.getOrCreate(app)
        val permissions=hc.permissionController.getGrantedPermissions()
        val allowed=selection.value.filter { it.permission in permissions }
        val points=if (Source.PULSE in allowed) hc.pages(HeartRateRecord::class,from,to)
            .filter { it.metadata.dataOrigin.packageName!=app.packageName }
            .groupBy { it.metadata.dataOrigin.packageName }
            .values.map { records -> records.flatMap { it.samples }.filter { it.time>=from && it.time<to } }
            .maxByOrNull { it.size }.orEmpty().map { Pulse(it.time.toEpochMilli(),it.beatsPerMinute.toInt()) }
            .distinctBy { it.time }.sortedBy { it.time } else emptyList()
        val filter=TimeRangeFilter.between(from,to)
        val active=if (Source.ACTIVE in allowed) hc.aggregate(AggregateRequest(setOf(ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL),filter))[ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL]?.inKilocalories else null
        val distance=if (Source.DISTANCE in allowed && origin!=null) hc.aggregate(AggregateRequest(setOf(DistanceRecord.DISTANCE_TOTAL),filter,
            dataOriginFilter=setOf(androidx.health.connect.client.records.metadata.DataOrigin(origin))))[DistanceRecord.DISTANCE_TOTAL]?.inKilometers else null
        SessionStats(points,active,distance)
    }
}
