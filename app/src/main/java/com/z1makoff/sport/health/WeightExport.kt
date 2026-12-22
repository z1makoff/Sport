package com.z1makoff.sport.health

import com.z1makoff.sport.body.WeightEntity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

internal data class WeightExport(
    val id: String,
    val version: Long,
    val time: ZonedDateTime,
    val kg: Double,
)

internal fun WeightEntity.forHealth(zone: ZoneId, now: Instant): WeightExport {
    val day = LocalDate.parse(date)
    val localNow = now.atZone(zone)
    require(!day.isAfter(localNow.toLocalDate()) && kg.isFinite() && kg > 0)
    // Room stores an edit timestamp, not a measurement time. Keep backdated entries on their day.
    val edited = Instant.ofEpochMilli(updatedAt).atZone(zone)
    val time = if (edited.toLocalDate() == day) edited else day.atTime(12, 0).atZone(zone)
    return WeightExport("weight:$day", updatedAt.coerceAtLeast(1), minOf(time, localNow), kg)
}
