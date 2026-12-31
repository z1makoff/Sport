package com.z1makoff.sport.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [WorkoutEntity::class, ExerciseEntity::class, AttemptEntity::class, RunEntity::class],
    version = 4,
    exportSchema = false,
)
abstract class SportDatabase : RoomDatabase() {
    abstract fun dao(): SportDao

    companion object {
        /** v4: how hard a timed workout or a run was (RPE). */
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE attempts ADD COLUMN rpe INTEGER")
                db.execSQL("ALTER TABLE runs ADD COLUMN rpe INTEGER")
            }
        }
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("UPDATE workouts SET name='Pull-Ups' WHERE name='Pull ups'")
                db.execSQL("DELETE FROM exercises WHERE name='Latheral raise' AND workout_id IN (SELECT id FROM workouts WHERE name='Pull-Ups')")
            }
        }
        /** v2: the «Бег» section. Existing workouts and attempts are kept. */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `runs` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `started_at` INTEGER NOT NULL,
                        `duration_ms` INTEGER NOT NULL,
                        `distance_m` INTEGER NOT NULL,
                        `note` TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_runs_started_at` ON `runs` (`started_at`)")
            }
        }

        fun create(context: Context, name: String = "sport.db"): SportDatabase =
            Room.databaseBuilder(context, SportDatabase::class.java, name)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                .build()
    }
}
