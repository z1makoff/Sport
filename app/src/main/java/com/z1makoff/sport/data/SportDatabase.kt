package com.z1makoff.sport.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [WorkoutEntity::class, ExerciseEntity::class, AttemptEntity::class, RunEntity::class],
    version = 2,
    exportSchema = false,
)
abstract class SportDatabase : RoomDatabase() {
    abstract fun dao(): SportDao

    companion object {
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
                .addCallback(object : RoomDatabase.Callback() {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            "INSERT INTO workouts(name, rounds, rest_sec, created_at) VALUES ('Pull ups', 3, 120, ?)",
                            arrayOf(System.currentTimeMillis()),
                        )
                        db.execSQL(
                            "INSERT INTO exercises(workout_id, position, name, reps) VALUES (last_insert_rowid(), 0, 'Latheral raise', '20')"
                        )
                    }
                })
                .addMigrations(MIGRATION_1_2)
                .build()
    }
}
