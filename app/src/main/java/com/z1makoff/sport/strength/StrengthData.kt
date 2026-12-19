package com.z1makoff.sport.strength

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.z1makoff.sport.core.DEFAULT_REST_SEC
import com.z1makoff.sport.core.STRENGTH_SEED
import com.z1makoff.sport.core.STRENGTH_SEED_HISTORY
import com.z1makoff.sport.core.formatReps
import com.z1makoff.sport.core.millis
import kotlinx.coroutines.flow.Flow

/*
 * Strength days live in their own database file (strength.db), separate from the
 * timed workouts in sport.db, so each part can change its schema on its own.
 */

@Entity(tableName = "days")
data class StrengthDayEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val note: String,
    val position: Int,
)

@Entity(
    tableName = "day_exercises",
    foreignKeys = [ForeignKey(entity = StrengthDayEntity::class, parentColumns = ["id"], childColumns = ["day_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("day_id")],
)
data class DayExerciseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "day_id") val dayId: Long,
    val position: Int,
    val name: String,
    /** Planned reps per set; null = as many as possible. */
    @ColumnInfo(name = "target_reps") val targetReps: Int?,
    val sets: Int,
    /** null = body weight. */
    @ColumnInfo(name = "weight_kg") val weightKg: Double?,
    /** Rest between sets in seconds; 0 = no rest timer. */
    @ColumnInfo(name = "rest_sec", defaultValue = "120") val restSec: Int = DEFAULT_REST_SEC,
    @ColumnInfo(name = "weight_edited_at", defaultValue = "0") val weightEditedAt: Long = 0,
)

fun DayExerciseEntity.startWeight(previousStart: Long?, last: EntryEntity?): Double? =
    if (last == null || previousStart == null || weightEditedAt > previousStart) weightKg else last.weightKg

@Entity(
    tableName = "sessions",
    foreignKeys = [ForeignKey(entity = StrengthDayEntity::class, parentColumns = ["id"], childColumns = ["day_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("day_id")],
)
data class SessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "day_id") val dayId: Long,
    @ColumnInfo(name = "started_at") val startedAt: Long,
    @ColumnInfo(name = "body_weight_kg") val bodyWeightKg: Double?,
    /** false while the workout is in progress; it is saved as you type. */
    val finished: Boolean,
    @ColumnInfo(name = "finished_at") val finishedAt: Long? = null,
    @ColumnInfo(name = "duration_ms") val durationMs: Long? = null,
)

/** One exercise in a session: a copy of the plan plus the reps actually done. */
@Entity(
    tableName = "entries",
    foreignKeys = [ForeignKey(entity = SessionEntity::class, parentColumns = ["id"], childColumns = ["session_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("session_id")],
)
data class EntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "session_id") val sessionId: Long,
    val position: Int,
    val name: String,
    @ColumnInfo(name = "target_reps") val targetReps: Int?,
    val sets: Int,
    @ColumnInfo(name = "weight_kg") val weightKg: Double?,
    /** "8,8,8,5"; empty slots for sets not done. */
    val reps: String,
    @ColumnInfo(name = "rest_sec", defaultValue = "120") val restSec: Int = DEFAULT_REST_SEC,
)

data class DaySummary(
    val id: Long,
    val name: String,
    val note: String,
    val sessions: Int,
    @ColumnInfo(name = "last_at") val lastAt: Long?,
    @ColumnInfo(name = "draft_id") val draftId: Long?,
    @ColumnInfo(name = "draft_started_at") val draftStartedAt: Long?,
)

data class FinishedStrengthSummary(
    val id: Long,
    @ColumnInfo(name = "day_name") val dayName: String,
    @ColumnInfo(name = "started_at") val startedAt: Long,
    @ColumnInfo(name = "finished_at") val finishedAt: Long?,
    @ColumnInfo(name = "duration_ms") val durationMs: Long?,
)

data class SessionBodyWeight(
    @ColumnInfo(name = "started_at") val startedAt: Long,
    @ColumnInfo(name = "body_weight_kg") val bodyWeightKg: Double,
)

@Dao
abstract class StrengthDao {
    @Query(
        """
        SELECT d.id, d.name, d.note,
            (SELECT COUNT(*) FROM sessions s WHERE s.day_id = d.id AND s.finished = 1) AS sessions,
            (SELECT MAX(s.started_at) FROM sessions s WHERE s.day_id = d.id AND s.finished = 1) AS last_at,
            (SELECT s.id FROM sessions s WHERE s.day_id = d.id AND s.finished = 0 ORDER BY s.started_at DESC LIMIT 1) AS draft_id,
            (SELECT s.started_at FROM sessions s WHERE s.day_id = d.id AND s.finished = 0 ORDER BY s.started_at DESC LIMIT 1) AS draft_started_at
        FROM days d ORDER BY d.position
        """
    )
    abstract fun daySummaries(): Flow<List<DaySummary>>

    @Query("SELECT * FROM days WHERE id = :id") abstract suspend fun dayOnce(id: Long): StrengthDayEntity?

    @Query("SELECT * FROM days WHERE id = :id") abstract fun day(id: Long): Flow<StrengthDayEntity?>
    @Query("SELECT * FROM day_exercises WHERE day_id = :dayId ORDER BY position")
    abstract fun dayExercises(dayId: Long): Flow<List<DayExerciseEntity>>
    @Query("SELECT * FROM day_exercises WHERE day_id = :dayId ORDER BY position")
    abstract suspend fun dayExercisesOnce(dayId: Long): List<DayExerciseEntity>

    @Query("SELECT * FROM sessions WHERE day_id = :dayId AND finished = 1 ORDER BY started_at DESC")
    abstract fun finishedSessions(dayId: Long): Flow<List<SessionEntity>>
    @Query(
        """
        SELECT e.* FROM entries e JOIN sessions s ON s.id = e.session_id
        WHERE s.day_id = :dayId AND s.finished = 1 ORDER BY e.position
        """
    )
    abstract fun finishedEntries(dayId: Long): Flow<List<EntryEntity>>

    @Query("SELECT * FROM sessions WHERE id = :id") abstract suspend fun sessionOnce(id: Long): SessionEntity?
    @Query("SELECT * FROM entries WHERE session_id = :sessionId ORDER BY position")
    abstract suspend fun entriesOnce(sessionId: Long): List<EntryEntity>

    /** The finished session of the same day just before this one, for "last time" numbers. */
    @Query(
        """
        SELECT * FROM sessions WHERE day_id = :dayId AND finished = 1 AND id != :excludeId
        AND started_at <= :before ORDER BY started_at DESC LIMIT 1
        """
    )
    abstract suspend fun previousSession(dayId: Long, before: Long, excludeId: Long): SessionEntity?

    @Query("SELECT COUNT(*) FROM days") abstract suspend fun dayCount(): Int
    @Query("SELECT COALESCE(MAX(position), -1) FROM days") abstract suspend fun maxDayPosition(): Int
    @Query("UPDATE days SET name = :name, note = :note WHERE id = :id")
    abstract suspend fun updateDay(id: Long, name: String, note: String)
    @Query("DELETE FROM days WHERE id = :id") abstract suspend fun deleteDay(id: Long)
    @Query("SELECT started_at FROM sessions WHERE finished = 1")
    abstract fun finishedSessionDates(): Flow<List<Long>>
    @Query(
        """
        SELECT s.id, d.name AS day_name, s.started_at, s.finished_at, s.duration_ms
        FROM sessions s JOIN days d ON d.id = s.day_id
        WHERE s.finished = 1
        ORDER BY s.started_at DESC
        """
    )
    abstract fun finishedSessionSummaries(): Flow<List<FinishedStrengthSummary>>
    @Query("SELECT started_at, body_weight_kg FROM sessions WHERE finished = 1 AND body_weight_kg IS NOT NULL")
    abstract suspend fun sessionBodyWeights(): List<SessionBodyWeight>
    @Insert abstract suspend fun insertDay(d: StrengthDayEntity): Long
    @Insert abstract suspend fun insertDayExercises(e: List<DayExerciseEntity>)
    @Insert abstract suspend fun insertDayExercise(e: DayExerciseEntity): Long
    @Update abstract suspend fun updateDayExercise(e: DayExerciseEntity)
    @Query("DELETE FROM day_exercises WHERE id = :id") abstract suspend fun deleteDayExercise(id: Long)
    @Query("SELECT COALESCE(MAX(position), -1) FROM day_exercises WHERE day_id = :dayId")
    abstract suspend fun maxDayExercisePosition(dayId: Long): Int
    @Transaction
    open suspend fun swapDayExercises(a: DayExerciseEntity, b: DayExerciseEntity) {
        updateDayExercise(a.copy(position = b.position))
        updateDayExercise(b.copy(position = a.position))
    }
    @Insert abstract suspend fun insertSession(s: SessionEntity): Long
    @Update abstract suspend fun updateSession(s: SessionEntity)
    @Query("DELETE FROM sessions WHERE id = :id") abstract suspend fun deleteSession(id: Long)
    @Insert abstract suspend fun insertEntries(e: List<EntryEntity>)
    @Insert abstract suspend fun insertEntry(e: EntryEntity): Long
    @Update abstract suspend fun updateEntry(e: EntryEntity)
    @Query("DELETE FROM entries WHERE id = :id") abstract suspend fun deleteEntry(id: Long)

    /** Starts a workout from the day's plan; weights come from last time if they changed. */
    @Transaction
    open suspend fun startSession(dayId: Long, now: Long): Long {
        val plan = dayExercisesOnce(dayId)
        val previous = previousSession(dayId, now, 0)
        val prev = previous?.let { entriesOnce(it.id) }.orEmpty()
        val id = insertSession(SessionEntity(dayId = dayId, startedAt = now, bodyWeightKg = null, finished = false))
        insertEntries(plan.map { ex ->
            val last = prev.firstOrNull { it.name == ex.name }
            EntryEntity(
                sessionId = id,
                position = ex.position,
                name = ex.name,
                targetReps = ex.targetReps,
                sets = ex.sets,
                weightKg = ex.startWeight(previous?.startedAt, last),
                reps = formatReps(List(ex.sets) { null }),
                restSec = ex.restSec,
            )
        })
        return id
    }

    /** Fills in ILJA's three days and the notebook history on first launch. */
    @Transaction
    open suspend fun seedIfEmpty() {
        if (dayCount() > 0) return
        val dayIds = STRENGTH_SEED.mapIndexed { i, d ->
            val dayId = insertDay(StrengthDayEntity(name = d.name, note = d.note, position = i))
            insertDayExercises(d.exercises.mapIndexed { p, e ->
                DayExerciseEntity(
                    dayId = dayId, position = p, name = e.name,
                    targetReps = e.targetReps, sets = e.sets, weightKg = e.weightKg, restSec = e.restSec,
                )
            })
            dayId
        }
        for (s in STRENGTH_SEED_HISTORY) {
            val sid = insertSession(SessionEntity(dayId = dayIds[s.dayIndex], startedAt = s.millis(), bodyWeightKg = s.bodyWeightKg, finished = true))
            insertEntries(s.exercises.mapIndexed { p, e ->
                EntryEntity(
                    sessionId = sid, position = p, name = e.name,
                    targetReps = e.targetReps, sets = e.sets, weightKg = e.weightKg, reps = s.reps[p], restSec = e.restSec,
                )
            })
        }
    }
}

@Database(
    entities = [StrengthDayEntity::class, DayExerciseEntity::class, SessionEntity::class, EntryEntity::class],
    version = 3,
    exportSchema = false,
)
abstract class StrengthDatabase : RoomDatabase() {
    abstract fun dao(): StrengthDao

    companion object {
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE day_exercises ADD COLUMN weight_edited_at INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** v2: per-exercise rest time and automatic session duration tracking. */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `day_exercises` ADD COLUMN `rest_sec` INTEGER NOT NULL DEFAULT 120")
                db.execSQL("ALTER TABLE `entries` ADD COLUMN `rest_sec` INTEGER NOT NULL DEFAULT 120")
                db.execSQL("ALTER TABLE `sessions` ADD COLUMN `finished_at` INTEGER")
                db.execSQL("ALTER TABLE `sessions` ADD COLUMN `duration_ms` INTEGER")
            }
        }

        fun create(context: Context, name: String = "strength.db"): StrengthDatabase =
            Room.databaseBuilder(context, StrengthDatabase::class.java, name)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .build()
    }
}
