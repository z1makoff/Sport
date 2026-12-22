package com.z1makoff.sport.health

import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.*
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.health.connect.client.units.Energy
import androidx.health.connect.client.units.Length
import java.time.Instant
import java.time.ZoneId
import kotlin.reflect.KClass

internal val Channel.permissions: Set<String> get() {
    if (this == Channel.FOOD) return setOf(HealthPermission.getWritePermission(NutritionRecord::class))
    val exercise = setOf(HealthPermission.getWritePermission(ExerciseSessionRecord::class),
        HealthPermission.getReadPermission(ExerciseSessionRecord::class))
    return if (this == Channel.RUN) exercise + HealthPermission.getWritePermission(DistanceRecord::class) else exercise
}

internal suspend fun <T : Record> HealthConnectClient.pages(
    type: KClass<T>, from: Instant, until: Instant
): List<T> {
    if (from >= until) return emptyList()
    val all = mutableListOf<T>()
    var token: String? = null
    do {
        val page = readRecords(ReadRecordsRequest(type, TimeRangeFilter.between(from, until), pageToken = token))
        all.addAll(page.records)
        token = page.pageToken
    } while (token != null)
    return all.distinctBy { it.metadata.dataOrigin.packageName to it.metadata.id }
}

internal fun Channel.key(id: Long) = "sport:${table}:$id"
internal fun Channel.type() = when (this) {
    Channel.RUN -> ExerciseSessionRecord.EXERCISE_TYPE_RUNNING
    Channel.LIFT -> ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING
    else -> ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT
}

internal fun LocalEvent.records(
    kind: Channel, version: Long, now: Long, segments: List<ExerciseSegment> = emptyList()
): List<Record> {
    require(duration > 0 && start <= now && duration <= 86400000L)
    val zone = ZoneId.systemDefault()
    val end = Instant.ofEpochMilli(minOf(start + duration, now)).atZone(zone)
    val begin = end.minus(java.time.Duration.ofMillis(duration))
    val id = kind.key(this.id)
    fun meta(key: String) = Metadata.manualEntry(clientRecordId = key, clientRecordVersion = version)
    if (kind == Channel.FOOD) {
        require(amount > 0)
        return listOf(NutritionRecord(startTime = begin.toInstant(), startZoneOffset = begin.offset,
            endTime = end.toInstant(), endZoneOffset = end.offset, name = label.ifBlank { null },
            energy = Energy.kilocalories(amount.toDouble()), metadata = meta(id)))
    }
    val exercise = ExerciseSessionRecord(startTime = begin.toInstant(), startZoneOffset = begin.offset,
        endTime = end.toInstant(), endZoneOffset = end.offset, exerciseType = kind.type(),
        title = label, metadata = meta(id), segments = segments)
    if (kind != Channel.RUN) return listOf(exercise)
    require(amount > 0)
    return listOf(exercise, DistanceRecord(startTime = begin.toInstant(), startZoneOffset = begin.offset,
        endTime = end.toInstant(), endZoneOffset = end.offset,
        distance = Length.meters(amount.toDouble()), metadata = meta("$id:distance")))
}

internal suspend fun HealthConnectClient.remove(kind: Channel, id: Long) {
    val key = kind.key(id)
    if (kind == Channel.RUN) deleteRecords(DistanceRecord::class, emptyList(), listOf("$key:distance"))
    if (kind == Channel.FOOD) deleteRecords(NutritionRecord::class, emptyList(), listOf(key))
    else deleteRecords(ExerciseSessionRecord::class, emptyList(), listOf(key))
}

internal fun overlap(a: Long, b: Long, x: Long, y: Long): Double {
    if (b <= a || y <= x) return 0.0
    return (minOf(b,y) - maxOf(a,x)).coerceAtLeast(0).toDouble() / minOf(b-a,y-x)
}

internal fun LocalEvent.matches(kind: Channel, e: ExerciseSessionRecord): Boolean {
    val same = when (kind) {
        Channel.RUN -> e.exerciseType == kind.type() || e.exerciseType == ExerciseSessionRecord.EXERCISE_TYPE_RUNNING_TREADMILL
        Channel.LIFT -> e.exerciseType in setOf(kind.type(), ExerciseSessionRecord.EXERCISE_TYPE_WEIGHTLIFTING,
            ExerciseSessionRecord.EXERCISE_TYPE_CALISTHENICS, ExerciseSessionRecord.EXERCISE_TYPE_OTHER_WORKOUT)
        Channel.TIMER -> true
        else -> false
    }
    return same && overlap(start, start+duration, e.startTime.toEpochMilli(), e.endTime.toEpochMilli()) >= 0.5
}
