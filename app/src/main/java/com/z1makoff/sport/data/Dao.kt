package com.z1makoff.sport.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

data class AttemptActivity(
    val id: Long,
    @ColumnInfo(name = "workout_name") val workoutName: String,
    @ColumnInfo(name = "started_at") val startedAt: Long,
    @ColumnInfo(name = "total_ms") val totalMs: Long,
)

/** One exercise name of a timed workout, to tell what muscles it loads. */
data class WorkoutExerciseName(
    @ColumnInfo(name = "workout_id") val workoutId: Long,
    val name: String,
)

/** A timed attempt with its workout id, for the week plan. */
data class AttemptOfWorkout(
    @ColumnInfo(name = "workout_id") val workoutId: Long,
    @ColumnInfo(name = "workout_name") val workoutName: String,
    @ColumnInfo(name = "started_at") val startedAt: Long,
    @ColumnInfo(name = "total_ms") val totalMs: Long,
    val rpe: Int?,
)

@Dao
abstract class SportDao {
    @Query("SELECT workout_id, name FROM exercises")
    abstract fun exerciseNames(): Flow<List<WorkoutExerciseName>>

    @Query("SELECT a.workout_id, w.name AS workout_name, a.started_at, a.total_ms, a.rpe FROM attempts a JOIN workouts w ON w.id = a.workout_id WHERE a.started_at >= :since")
    abstract fun attemptsSince(since: Long): Flow<List<AttemptOfWorkout>>

    @Query("SELECT * FROM runs WHERE started_at >= :since")
    abstract fun runsSince(since: Long): Flow<List<RunEntity>>

    @Query(
        """
        SELECT w.id, w.name, MIN(a.total_ms) AS best_ms, COUNT(a.id) AS attempts, MAX(a.started_at) AS last_at
        FROM workouts w LEFT JOIN attempts a ON a.workout_id = w.id
        WHERE EXISTS (SELECT 1 FROM exercises e WHERE e.workout_id = w.id) OR w.name != 'Pull-Ups'
        GROUP BY w.id ORDER BY w.created_at
        """
    )
    abstract fun summaries(): Flow<List<WorkoutSummary>>

    @Query("SELECT * FROM workouts WHERE id = :id")
    abstract fun workout(id: Long): Flow<WorkoutEntity?>

    @Query("SELECT * FROM workouts WHERE id = :id")
    abstract suspend fun workoutOnce(id: Long): WorkoutEntity?

    @Query("SELECT * FROM exercises WHERE workout_id = :workoutId ORDER BY position")
    abstract fun exercises(workoutId: Long): Flow<List<ExerciseEntity>>

    @Query("SELECT * FROM exercises WHERE workout_id = :workoutId ORDER BY position")
    abstract suspend fun exercisesOnce(workoutId: Long): List<ExerciseEntity>

    @Query("SELECT * FROM attempts WHERE workout_id = :workoutId ORDER BY started_at DESC")
    abstract fun attempts(workoutId: Long): Flow<List<AttemptEntity>>

    @Query("SELECT * FROM attempts WHERE workout_id = :workoutId")
    abstract suspend fun attemptsOnce(workoutId: Long): List<AttemptEntity>

    @Insert abstract suspend fun insertWorkout(w: WorkoutEntity): Long
    @Update abstract suspend fun updateWorkout(w: WorkoutEntity)
    @Query("UPDATE workouts SET name = :name WHERE id = :id") abstract suspend fun renameWorkout(id: Long, name: String)
    @Query("DELETE FROM workouts WHERE id = :id") abstract suspend fun deleteWorkout(id: Long)

    @Insert abstract suspend fun insertExercises(e: List<ExerciseEntity>)
    @Query("DELETE FROM exercises WHERE workout_id = :workoutId") abstract suspend fun deleteExercises(workoutId: Long)

    @Query("SELECT started_at FROM attempts") abstract fun attemptDates(): Flow<List<Long>>
    @Query(
        """
        SELECT a.id, w.name AS workout_name, a.started_at, a.total_ms
        FROM attempts a JOIN workouts w ON w.id = a.workout_id
        ORDER BY a.started_at DESC
        """
    )
    abstract fun attemptActivities(): Flow<List<AttemptActivity>>
    @Insert abstract suspend fun insertAttempt(a: AttemptEntity): Long
    @Update abstract suspend fun updateAttempt(a: AttemptEntity)
    @Delete abstract suspend fun deleteAttempt(a: AttemptEntity)

    @Query("SELECT * FROM runs ORDER BY started_at DESC, id DESC")
    abstract fun runs(): Flow<List<RunEntity>>

    @Query("SELECT started_at FROM runs") abstract fun runDates(): Flow<List<Long>>

    @Insert abstract suspend fun insertRun(r: RunEntity): Long
    @Update abstract suspend fun updateRun(r: RunEntity)
    @Delete abstract suspend fun deleteRun(r: RunEntity)

    @Transaction
    open suspend fun saveWorkout(w: WorkoutEntity, exercises: List<ExerciseEntity>): Long {
        val id = if (w.id == 0L) insertWorkout(w) else { updateWorkout(w); w.id }
        deleteExercises(id)
        insertExercises(exercises.mapIndexed { i, e -> e.copy(id = 0, workoutId = id, position = i) })
        return id
    }
}
