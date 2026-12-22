package com.z1makoff.sport.health

import androidx.health.connect.client.records.ExerciseSegment
import com.z1makoff.sport.SportApp
import com.z1makoff.sport.strength.EntryEntity
import java.time.Instant

internal object SetMarks {
    private fun field(s: String, i: Int) = s.split(',').getOrNull(i).orEmpty()
    fun start(s: String, i: Int) = field(s,i).substringBefore(':').toLongOrNull()
    private fun put(s: String,i: Int,value: String): String {
        val parts = s.split(',').toMutableList()
        while (parts.size <= i) parts.add("")
        parts[i] = value
        return parts.joinToString(",")
    }
    fun begin(s: String, i: Int, now: Long?) = put(s,i,now?.toString().orEmpty())
    fun update(s: String, i: Int, done: Boolean, now: Long): String {
        if (!done) return put(s,i,"")
        if (field(s,i).contains(':')) return s
        return put(s,i,"${start(s,i) ?: ""}:$now")
    }
    /** Drops the mark of a set removed from the workout, so the later ones stay with their sets. */
    fun remove(s: String, i: Int) = s.split(',').filterIndexed { j, _ -> j != i }.joinToString(",")
    fun ends(s: String) = s.split(',').mapNotNull { it.substringAfter(':',"").toLongOrNull() }

    private fun type(name: String) = when(name) {
        "Pull-Ups", "Chin-Ups" -> ExerciseSegment.EXERCISE_SEGMENT_TYPE_PULL_UP
        "Squats" -> ExerciseSegment.EXERCISE_SEGMENT_TYPE_SQUAT
        "Incline Bench Press", "Bench Press" -> ExerciseSegment.EXERCISE_SEGMENT_TYPE_BENCH_PRESS
        "Overhead Press" -> ExerciseSegment.EXERCISE_SEGMENT_TYPE_SHOULDER_PRESS
        "Hammer Curls" -> ExerciseSegment.EXERCISE_SEGMENT_TYPE_ARM_CURL
        "Lateral Raises" -> ExerciseSegment.EXERCISE_SEGMENT_TYPE_LATERAL_RAISE
        "Deadlifts" -> ExerciseSegment.EXERCISE_SEGMENT_TYPE_DEADLIFT
        else -> ExerciseSegment.EXERCISE_SEGMENT_TYPE_OTHER_WORKOUT
    }
    suspend fun segments(app: SportApp, row: LocalEvent) = segments(app.strength.entriesOnce(row.id),row)
    fun segments(entries: List<EntryEntity>, row: LocalEvent): List<ExerciseSegment> {
        val parts = entries.flatMap { e ->
            e.reps.split(',').mapIndexedNotNull { i, text ->
                val reps = text.toIntOrNull() ?: return@mapIndexedNotNull null
                val start = start(e.setTimes,i) ?: return@mapIndexedNotNull null
                val end = field(e.setTimes,i).substringAfter(':',"").toLongOrNull() ?: return@mapIndexedNotNull null
                if (start < row.start || start >= end || end > row.start + row.duration || reps <= 0) null
                else ExerciseSegment(Instant.ofEpochMilli(start),Instant.ofEpochMilli(end),type(e.name),reps)
            }
        }
        var previous = Instant.MIN
        return parts.sortedBy { it.startTime }.filter {
            if (it.startTime < previous) false else { previous = it.endTime; true }
        }
    }
}
