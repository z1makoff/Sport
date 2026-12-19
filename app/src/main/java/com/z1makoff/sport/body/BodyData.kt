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
import com.z1makoff.sport.core.Meal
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

/** Single-row settings: the daily calorie goal. */
@Entity(tableName = "settings")
data class BodySettingsEntity(
    @PrimaryKey val id: Int = 1,
    @ColumnInfo(name = "kcal_goal") val kcalGoal: Int?,
    @ColumnInfo(name = "strength_imported") val strengthImported: Boolean = false,
)

fun WeightEntity.point() = WeightPoint(LocalDate.parse(date), kg)
fun MealEntity.meal() = Meal(LocalDate.parse(date), kcal)
val SelfieEntity.localDate: LocalDate get() = LocalDate.parse(date)

@Dao
abstract class BodyDao {
    @Query("SELECT * FROM weights ORDER BY date DESC") abstract fun weights(): Flow<List<WeightEntity>>
    @Query("SELECT * FROM weights WHERE date = :date") abstract suspend fun weightOn(date: String): WeightEntity?
    @Upsert abstract suspend fun upsertWeight(w: WeightEntity)
    @Insert(onConflict = OnConflictStrategy.IGNORE) abstract suspend fun insertWeightsIfMissing(w: List<WeightEntity>)
    @Query("DELETE FROM weights WHERE date = :date") abstract suspend fun deleteWeight(date: String)

    suspend fun setWeight(date: LocalDate, kg: Double) =
        upsertWeight(WeightEntity(date.toString(), kg, System.currentTimeMillis()))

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
}

@Database(
    entities = [WeightEntity::class, MealEntity::class, SelfieEntity::class, BodySettingsEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class BodyDatabase : RoomDatabase() {
    abstract fun dao(): BodyDao

    companion object {
        fun create(context: Context, name: String = "body.db"): BodyDatabase =
            Room.databaseBuilder(context, BodyDatabase::class.java, name).build()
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
