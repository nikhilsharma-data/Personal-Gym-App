package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        UserProfileEntity::class,
        EquipmentItemEntity::class,
        ExerciseEntity::class,
        TrainingBlockEntity::class,
        WorkoutSessionEntity::class,
        SessionExerciseEntity::class,
        WorkoutSetEntity::class,
        ReadinessCheckInEntity::class,
        BodyMeasurementEntity::class,
        EvidenceSourceEntity::class,
        AiRecommendationEntity::class
    ],
    version = 2,
    exportSchema = true
)
abstract class GymDatabase : RoomDatabase() {
    abstract fun gymDao(): GymDao

    companion object {
        const val DATABASE_NAME = "gym_companion_private.db"

        /**
         * Non-destructive migration from v1 to v2:
         * - Preserves all existing workout history, sets, readiness logs, measurements, and plans.
         * - Adds updatedAtMillis column to workout_sessions for autosave auditability.
         * - Creates query lookup indexes for sessions, session exercises, sets, and readiness dates.
         */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE workout_sessions ADD COLUMN updatedAtMillis INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "UPDATE workout_sessions SET updatedAtMillis = COALESCE(completedAtMillis, startedAtMillis, 0) WHERE updatedAtMillis = 0"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_workout_sessions_blockId_scheduledDateEpochDay ON workout_sessions(blockId, scheduledDateEpochDay)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_session_exercises_sessionId ON session_exercises(sessionId)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_workout_sets_sessionExerciseId ON workout_sets(sessionExerciseId)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_readiness_checkins_dateEpochDay ON readiness_checkins(dateEpochDay)"
                )
            }
        }

        val ALL_MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_1_2)

        @Volatile
        private var INSTANCE: GymDatabase? = null

        fun getInstance(context: Context): GymDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    GymDatabase::class.java,
                    DATABASE_NAME
                )
                    .addMigrations(*ALL_MIGRATIONS)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
