package com.z1makoff.sport.body

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import androidx.room.Upsert
import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.z1makoff.sport.core.DEFAULT_WEEKLY_GOAL
import com.z1makoff.sport.core.GoalsState
import com.z1makoff.sport.core.Meal
import com.z1makoff.sport.core.WeightDirection
import com.z1makoff.sport.core.WeightGoal
import com.z1makoff.sport.core.WeightPoint
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

/*
 * Body tracking lives in its own database file (body.db), like strength.db,
 * so it never needs a migration of the workout or strength databases.
 * Dates are stored as ISO text ("2026-12-09"): one weight and one selfie per calendar day.
 */

@Entity(tableName = "weights")
data class WeightEntity(
    @PrimaryKey val date: String,
    val kg: Double,
    @ColumnInfo(name = "updated_at") val updatedAt: Long,
)

@Entity(tableName = "meals", indices = [Index("date")])
data class MealEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val date: String,
    @ColumnInfo(name = "eaten_at") val eatenAt: Long,
    val name: String,
    val kcal: Int,
)

/** A daily selfie clip; the files are filesDir/selfies/<date>.mp4 and <date>.jpg. */
@Entity(tableName = "selfies")
data class SelfieEntity(
    @PrimaryKey val date: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

/** Single-row settings: the calorie goal, how many days a week to train and where the weight should go. */
@Entity(tableName = "settings")
data class BodySettingsEntity(
    @PrimaryKey val id: Int = 1,
    @ColumnInfo(name = "kcal_goal") val kcalGoal: Int?,
    @ColumnInfo(name = "strength_imported") val strengthImported: Boolean = false,
    @ColumnInfo(name = "weekly_goal") val weeklyGoal: Int? = null,
    /** A [WeightDirection] name; null = no goal. */
    @ColumnInfo(name = "weight_direction") val weightDirection: String? = null,
    @ColumnInfo(name = "weight_target") val weightTarget: Double? = null,
)

fun BodySettingsEntity?.goals(): GoalsState = GoalsState(
    weekly = this?.weeklyGoal?.coerceIn(1, 7) ?: DEFAULT_WEEKLY_GOAL,
    weight = WeightDirection.entries.firstOrNull { it.name == this?.weightDirection }?.let { WeightGoal(it, this?.weightTarget) },
)

fun WeightEntity.point() = WeightPoint(LocalDate.parse(date), kg)
fun MealEntity.meal() = Meal(LocalDate.parse(date), kcal)
val SelfieEntity.localDate: LocalDate get() = LocalDate.parse(date)

/** Per-day marks: food not fully logged (left out of the burn estimate) and how you feel, 1–5. */
@Entity(tableName = "day_marks")
data class DayMarkEntity(
    @PrimaryKey val date: String,
    val incomplete: Boolean,
    val feeling: Int?,
)

@Entity(tableName = "weight_queue")
data class WeightChange(@PrimaryKey val date: String, val token: String, val session: String)

@Dao
abstract class BodyDao {
    internal var syncSession: () -> String? = { null }
    @Upsert protected abstract suspend fun queue(change: WeightChange)
    @Query("SELECT * FROM weight_queue WHERE session = :session ORDER BY date")
    abstract suspend fun pending(session: String): List<WeightChange>
    @Query("SELECT * FROM weight_queue WHERE date = :date")
    abstract suspend fun changeOn(date: String): WeightChange?
    @Query("DELETE FROM weight_queue WHERE token = :token")
    abstract suspend fun acknowledge(token: String)
    @Query("DELETE FROM weight_queue")
    abstract suspend fun clearQueue()
    @Query("SELECT date FROM weights WHERE date BETWEEN :start AND :endDate")
    protected abstract suspend fun dates(start: String, endDate: String): List<String>

    private suspend fun changed(date: String) {
        val session = syncSession() ?: return
        queue(WeightChange(date, java.util.UUID.randomUUID().toString(), session))
    }

    @Transaction
    open suspend fun queueHistory(start: String, endDate: String): Int {
        val selected = dates(start, endDate)
        selected.forEach { changed(it) }
        return selected.size
    }
    @Query("SELECT * FROM weights ORDER BY date DESC") abstract fun weights(): Flow<List<WeightEntity>>
    @Query("SELECT COUNT(*) FROM weights") abstract fun weightInvalidations(): Flow<Int>
    @Query("SELECT * FROM weights WHERE date = :date") abstract suspend fun weightOn(date: String): WeightEntity?
    @Upsert abstract suspend fun upsertWeight(w: WeightEntity)
    @Insert(onConflict = OnConflictStrategy.IGNORE) abstract suspend fun insertWeightsIfMissing(w: List<WeightEntity>)
    @Query("DELETE FROM weights WHERE date = :date") protected abstract suspend fun removeWeight(date: String)

    @Transaction
    open suspend fun deleteWeight(date: String) {
        removeWeight(date)
        changed(date)
    }

    @Transaction
    open suspend fun setWeight(date: LocalDate, kg: Double) {
        upsertWeight(WeightEntity(date.toString(), kg, System.currentTimeMillis()))
        changed(date.toString())
    }

    @Query("SELECT * FROM meals ORDER BY eaten_at DESC") abstract fun meals(): Flow<List<MealEntity>>
    @Insert abstract suspend fun insertMeal(m: MealEntity): Long
    @Update abstract suspend fun updateMeal(m: MealEntity)
    @Query("DELETE FROM meals WHERE id = :id") abstract suspend fun deleteMeal(id: Long)
    /** Recent distinct meal names with their last calories, for one-tap repeats. */
    @Query(
        """
        SELECT * FROM meals WHERE id IN (SELECT MAX(id) FROM meals WHERE name != '' GROUP BY name)
        ORDER BY eaten_at DESC LIMIT 8
        """
    )
    abstract fun recentMeals(): Flow<List<MealEntity>>

    @Query("SELECT * FROM day_marks ORDER BY date DESC") abstract fun dayMarks(): Flow<List<DayMarkEntity>>
    @Query("SELECT * FROM day_marks WHERE date = :date") abstract suspend fun dayMarkOn(date: String): DayMarkEntity?
    @Upsert protected abstract suspend fun upsertDayMark(m: DayMarkEntity)
    @Query("DELETE FROM day_marks WHERE date = :date") protected abstract suspend fun deleteDayMark(date: String)

    private suspend fun saveMark(m: DayMarkEntity) =
        if (!m.incomplete && m.feeling == null) deleteDayMark(m.date) else upsertDayMark(m)

    @Transaction
    open suspend fun setIncomplete(date: String, incomplete: Boolean) {
        saveMark((dayMarkOn(date) ?: DayMarkEntity(date, false, null)).copy(incomplete = incomplete))
    }

    @Transaction
    open suspend fun setFeeling(date: String, feeling: Int?) {
        saveMark((dayMarkOn(date) ?: DayMarkEntity(date, false, null)).copy(feeling = feeling))
    }

    @Query("SELECT * FROM selfies ORDER BY date DESC") abstract fun selfies(): Flow<List<SelfieEntity>>
    @Upsert abstract suspend fun upsertSelfie(s: SelfieEntity)
    @Query("DELETE FROM selfies WHERE date = :date") abstract suspend fun deleteSelfie(date: String)

    @Query("SELECT * FROM settings WHERE id = 1") abstract fun settings(): Flow<BodySettingsEntity?>
    @Query("SELECT * FROM settings WHERE id = 1") abstract suspend fun settingsOnce(): BodySettingsEntity?
    @Upsert abstract suspend fun upsertSettings(s: BodySettingsEntity)

    suspend fun setKcalGoal(goal: Int?) {
        val s = settingsOnce() ?: BodySettingsEntity(kcalGoal = null)
        upsertSettings(s.copy(kcalGoal = goal))
    }

    @Transaction
    open suspend fun setWeeklyGoal(days: Int) {
        val s = settingsOnce() ?: BodySettingsEntity(kcalGoal = null)
        upsertSettings(s.copy(weeklyGoal = days))
    }

    @Transaction
    open suspend fun setWeightGoal(goal: WeightGoal?) {
        val s = settingsOnce() ?: BodySettingsEntity(kcalGoal = null)
        upsertSettings(s.copy(weightDirection = goal?.direction?.name, weightTarget = goal?.targetKg))
    }
}

@Database(
    entities = [WeightEntity::class, MealEntity::class, SelfieEntity::class, BodySettingsEntity::class, WeightChange::class, DayMarkEntity::class],
    version = 4,
    exportSchema = false,
)
abstract class BodyDatabase : RoomDatabase() {
    abstract fun dao(): BodyDao

    companion object {
        fun create(context: Context, name: String = "body.db"): BodyDatabase =
            Room.databaseBuilder(context, BodyDatabase::class.java, name)
                .addMigrations(object : Migration(1, 2) {
                    override fun migrate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE IF NOT EXISTS weight_queue (date TEXT NOT NULL PRIMARY KEY, token TEXT NOT NULL, session TEXT NOT NULL)")
                    }
                }, object : Migration(2, 3) {
                    override fun migrate(db: SupportSQLiteDatabase) {
                        db.execSQL("ALTER TABLE settings ADD COLUMN weekly_goal INTEGER")
                        db.execSQL("ALTER TABLE settings ADD COLUMN weight_direction TEXT")
                        db.execSQL("ALTER TABLE settings ADD COLUMN weight_target REAL")
                    }
                }, object : Migration(3, 4) {
                    override fun migrate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE IF NOT EXISTS `day_marks` (`date` TEXT NOT NULL, `incomplete` INTEGER NOT NULL, `feeling` INTEGER, PRIMARY KEY(`date`))")
                    }
                }).build()
    }
}

/**
 * One time: body weights typed into gym days (and the notebook history) become weight-log
 * entries, so the chart starts with real data. Never overwrites a weight already logged.
 */
suspend fun importStrengthWeights(body: BodyDao, strength: com.z1makoff.sport.strength.StrengthDao) {
    val s = body.settingsOnce()
    if (s?.strengthImported == true) return
    strength.seedIfEmpty()
    val zone = java.time.ZoneId.systemDefault()
    val rows = strength.sessionBodyWeights().map {
        WeightEntity(
            date = java.time.Instant.ofEpochMilli(it.startedAt).atZone(zone).toLocalDate().toString(),
            kg = it.bodyWeightKg,
            updatedAt = it.startedAt,
        )
    }.distinctBy { it.date }
    body.insertWeightsIfMissing(rows)
    body.upsertSettings((s ?: BodySettingsEntity(kcalGoal = null)).copy(strengthImported = true))
}
