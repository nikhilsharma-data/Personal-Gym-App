package com.example.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface GymDao {
    // User Profile
    @Query("SELECT * FROM user_profile WHERE id = 1")
    fun observeProfile(): Flow<UserProfileEntity?>

    @Query("SELECT * FROM user_profile WHERE id = 1")
    suspend fun getProfileOnce(): UserProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProfile(profile: UserProfileEntity)

    // Equipment Inventory
    @Query("SELECT * FROM equipment_inventory ORDER BY category, name")
    fun observeEquipment(): Flow<List<EquipmentItemEntity>>

    @Query("SELECT * FROM equipment_inventory")
    suspend fun getEquipmentOnce(): List<EquipmentItemEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEquipment(item: EquipmentItemEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAllEquipment(items: List<EquipmentItemEntity>)

    @Delete
    suspend fun deleteEquipment(item: EquipmentItemEntity)

    // Exercise Library
    @Query("SELECT * FROM exercises ORDER BY name")
    fun observeExercises(): Flow<List<ExerciseEntity>>

    @Query("SELECT * FROM exercises")
    suspend fun getExercisesOnce(): List<ExerciseEntity>

    @Query("SELECT * FROM exercises WHERE id = :id")
    suspend fun getExerciseById(id: String): ExerciseEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertExercise(exercise: ExerciseEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAllExercises(exercises: List<ExerciseEntity>)

    // Training Blocks
    @Query("SELECT * FROM training_blocks ORDER BY id DESC")
    fun observeTrainingBlocks(): Flow<List<TrainingBlockEntity>>

    @Query("SELECT * FROM training_blocks")
    suspend fun getTrainingBlocksOnce(): List<TrainingBlockEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTrainingBlock(block: TrainingBlockEntity): Long

    @Update
    suspend fun updateTrainingBlock(block: TrainingBlockEntity)

    // Workout Sessions
    @Query("SELECT * FROM workout_sessions ORDER BY scheduledDateEpochDay ASC, sessionNumber ASC")
    fun observeSessions(): Flow<List<WorkoutSessionEntity>>

    @Query("SELECT * FROM workout_sessions ORDER BY scheduledDateEpochDay ASC, sessionNumber ASC")
    suspend fun getSessionsOnce(): List<WorkoutSessionEntity>

    @Query("SELECT * FROM workout_sessions WHERE id = :sessionId")
    suspend fun getSessionById(sessionId: Long): WorkoutSessionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSession(session: WorkoutSessionEntity): Long

    @Update
    suspend fun updateSession(session: WorkoutSessionEntity)

    @Query("UPDATE workout_sessions SET updatedAtMillis = :updatedAtMillis WHERE id = :sessionId")
    suspend fun touchSessionUpdatedAt(sessionId: Long, updatedAtMillis: Long)

    @Query("DELETE FROM workout_sessions WHERE id = :sessionId")
    suspend fun deleteSession(sessionId: Long)

    // Session Exercises
    @Query("SELECT * FROM session_exercises ORDER BY sessionId ASC, orderIndex ASC")
    fun observeAllSessionExercises(): Flow<List<SessionExerciseEntity>>

    @Query("SELECT * FROM session_exercises WHERE sessionId = :sessionId ORDER BY orderIndex ASC")
    fun observeSessionExercises(sessionId: Long): Flow<List<SessionExerciseEntity>>

    @Query("SELECT * FROM session_exercises WHERE sessionId = :sessionId ORDER BY orderIndex ASC")
    suspend fun getSessionExercisesOnce(sessionId: Long): List<SessionExerciseEntity>

    @Query("SELECT * FROM session_exercises")
    suspend fun getAllSessionExercisesOnce(): List<SessionExerciseEntity>

    @Query("SELECT sessionId FROM session_exercises WHERE id = :sessionExerciseId LIMIT 1")
    suspend fun getSessionIdForSessionExercise(sessionExerciseId: Long): Long?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSessionExercise(item: SessionExerciseEntity): Long

    @Update
    suspend fun updateSessionExercise(item: SessionExerciseEntity)

    @Query("DELETE FROM session_exercises WHERE id = :id")
    suspend fun deleteSessionExercise(id: Long)

    // Workout Sets
    @Query("SELECT * FROM workout_sets ORDER BY sessionExerciseId ASC, setNumber ASC")
    fun observeAllSets(): Flow<List<WorkoutSetEntity>>

    @Query("SELECT * FROM workout_sets")
    suspend fun getAllSetsOnce(): List<WorkoutSetEntity>

    @Query("SELECT * FROM workout_sets WHERE sessionExerciseId = :sessionExerciseId ORDER BY setNumber ASC")
    suspend fun getSetsForSessionExercise(sessionExerciseId: Long): List<WorkoutSetEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSet(set: WorkoutSetEntity): Long

    @Update
    suspend fun updateSet(set: WorkoutSetEntity)

    @Query("DELETE FROM workout_sets WHERE id = :setId")
    suspend fun deleteSet(setId: Long)

    @Query("DELETE FROM workout_sets WHERE sessionExerciseId = :sessionExerciseId")
    suspend fun deleteSetsForSessionExercise(sessionExerciseId: Long)

    // Readiness Check-Ins
    @Query("SELECT * FROM readiness_checkins ORDER BY dateEpochDay DESC, id DESC")
    fun observeReadinessCheckIns(): Flow<List<ReadinessCheckInEntity>>

    @Query("SELECT * FROM readiness_checkins ORDER BY dateEpochDay DESC, id DESC")
    suspend fun getReadinessCheckInsOnce(): List<ReadinessCheckInEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertReadiness(checkIn: ReadinessCheckInEntity): Long

    // Body Measurements
    @Query("SELECT * FROM body_measurements ORDER BY dateEpochDay DESC, id DESC")
    fun observeMeasurements(): Flow<List<BodyMeasurementEntity>>

    @Query("SELECT * FROM body_measurements")
    suspend fun getMeasurementsOnce(): List<BodyMeasurementEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMeasurement(measurement: BodyMeasurementEntity): Long

    @Update
    suspend fun updateMeasurement(measurement: BodyMeasurementEntity)

    @Query("DELETE FROM body_measurements WHERE id = :id")
    suspend fun deleteMeasurement(id: Long)

    // Evidence Sources
    @Query("SELECT * FROM evidence_sources ORDER BY year DESC, id ASC")
    fun observeEvidenceSources(): Flow<List<EvidenceSourceEntity>>

    @Query("SELECT * FROM evidence_sources")
    suspend fun getEvidenceSourcesOnce(): List<EvidenceSourceEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEvidenceSource(source: EvidenceSourceEntity): Long

    @Query("DELETE FROM evidence_sources WHERE id = :id")
    suspend fun deleteEvidenceSource(id: Long)

    // AI Recommendations
    @Query("SELECT * FROM ai_recommendations ORDER BY createdAtMillis DESC")
    fun observeRecommendations(): Flow<List<AiRecommendationEntity>>

    @Query("SELECT * FROM ai_recommendations")
    suspend fun getRecommendationsOnce(): List<AiRecommendationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRecommendation(rec: AiRecommendationEntity): Long

    @Update
    suspend fun updateRecommendation(rec: AiRecommendationEntity)

    @Query("DELETE FROM ai_recommendations WHERE id = :id")
    suspend fun deleteRecommendation(id: Long)

    // Wipe all user data (for Reset / Restore)
    @Query("DELETE FROM workout_sets")
    suspend fun clearSets()

    @Query("DELETE FROM session_exercises")
    suspend fun clearSessionExercises()

    @Query("DELETE FROM workout_sessions")
    suspend fun clearSessions()

    @Query("DELETE FROM training_blocks")
    suspend fun clearTrainingBlocks()

    @Query("DELETE FROM readiness_checkins")
    suspend fun clearReadiness()

    @Query("DELETE FROM body_measurements")
    suspend fun clearMeasurements()

    @Query("DELETE FROM ai_recommendations")
    suspend fun clearRecommendations()

    @Query("DELETE FROM evidence_sources")
    suspend fun clearEvidenceSources()

    @Query("DELETE FROM equipment_inventory")
    suspend fun clearEquipment()

    @Query("DELETE FROM exercises")
    suspend fun clearExercises()

    @Query("DELETE FROM user_profile")
    suspend fun clearProfile()

    @Transaction
    suspend fun replaceAllBackupData(
        profile: UserProfileEntity?,
        equipment: List<EquipmentItemEntity>,
        exercisesIfEmpty: List<ExerciseEntity>,
        trainingBlocks: List<TrainingBlockEntity>,
        sessions: List<WorkoutSessionEntity>,
        sessionExercises: List<SessionExerciseEntity>,
        sets: List<WorkoutSetEntity>,
        readiness: List<ReadinessCheckInEntity>,
        measurements: List<BodyMeasurementEntity>,
        evidenceSources: List<EvidenceSourceEntity>,
        recommendations: List<AiRecommendationEntity>
    ) {
        clearSets()
        clearSessionExercises()
        clearSessions()
        clearTrainingBlocks()
        clearReadiness()
        clearMeasurements()
        clearRecommendations()
        clearEvidenceSources()
        clearEquipment()
        clearProfile()

        if (getExercisesOnce().isEmpty() && exercisesIfEmpty.isNotEmpty()) {
            upsertAllExercises(exercisesIfEmpty)
        }
        profile?.let { upsertProfile(it) }
        if (equipment.isNotEmpty()) upsertAllEquipment(equipment)
        trainingBlocks.forEach { insertTrainingBlock(it) }
        sessions.forEach { insertSession(it) }
        sessionExercises.forEach { insertSessionExercise(it) }
        sets.forEach { insertSet(it) }
        readiness.forEach { insertReadiness(it) }
        measurements.forEach { insertMeasurement(it) }
        evidenceSources.forEach { insertEvidenceSource(it) }
        recommendations.forEach { insertRecommendation(it) }
    }

    @Transaction
    suspend fun replaceSessionExerciseAtomically(
        updatedExercise: SessionExerciseEntity,
        newSets: List<WorkoutSetEntity>,
        updatedAtMillis: Long
    ) {
        require(updatedExercise.id > 0L) { "Cannot replace unsaved session exercise (id=${updatedExercise.id})." }
        require(newSets.isNotEmpty()) { "Replacement exercise must contain at least one set." }
        require(newSets.all { it.sessionExerciseId == updatedExercise.id }) {
            "All replacement sets must reference sessionExerciseId=${updatedExercise.id}."
        }
        updateSessionExercise(updatedExercise)
        deleteSetsForSessionExercise(updatedExercise.id)
        newSets.forEach { insertSet(it) }
        touchSessionUpdatedAt(updatedExercise.sessionId, updatedAtMillis)
    }

    @Transaction
    suspend fun createTrainingBlockAtomically(
        blocksToArchive: List<TrainingBlockEntity>,
        newBlock: TrainingBlockEntity,
        sessionSpecs: List<PlannedSessionSpec>
    ): Long {
        require(sessionSpecs.isNotEmpty()) { "Training block must contain at least one planned session." }
        blocksToArchive.forEach { updateTrainingBlock(it) }
        val blockId = insertTrainingBlock(newBlock)
        for (sessionSpec in sessionSpecs) {
            val sessionId = insertSession(sessionSpec.session.copy(blockId = blockId))
            for (exerciseSpec in sessionSpec.exercises) {
                require(exerciseSpec.sets.isNotEmpty()) {
                    "Planned exercise '${exerciseSpec.exercise.exerciseId}' must have at least one set."
                }
                val seId = insertSessionExercise(exerciseSpec.exercise.copy(sessionId = sessionId))
                for (set in exerciseSpec.sets) {
                    insertSet(set.copy(sessionExerciseId = seId))
                }
            }
        }
        return blockId
    }

    @Transaction
    suspend fun addExerciseToSessionAtomically(
        exercise: SessionExerciseEntity,
        sets: List<WorkoutSetEntity>,
        updatedAtMillis: Long
    ): Long {
        require(sets.isNotEmpty()) { "Exercise must contain at least one set." }
        val seId = insertSessionExercise(exercise)
        sets.forEach { insertSet(it.copy(sessionExerciseId = seId)) }
        touchSessionUpdatedAt(exercise.sessionId, updatedAtMillis)
        return seId
    }

    @Transaction
    suspend fun copyPreviousWorkoutExerciseAtomically(
        sessionExerciseId: Long,
        currentSessionId: Long,
        newSets: List<WorkoutSetEntity>,
        updatedAtMillis: Long
    ) {
        require(newSets.isNotEmpty()) { "Copied sets cannot be empty." }
        deleteSetsForSessionExercise(sessionExerciseId)
        newSets.forEach { insertSet(it.copy(sessionExerciseId = sessionExerciseId)) }
        touchSessionUpdatedAt(currentSessionId, updatedAtMillis)
    }

    @Transaction
    suspend fun applyReducedVolumeAtomically(
        updatedSession: WorkoutSessionEntity,
        updatedExercises: List<SessionExerciseEntity>,
        setIdsToDelete: List<Long>
    ) {
        setIdsToDelete.forEach { deleteSet(it) }
        updatedExercises.forEach { updateSessionExercise(it) }
        updateSession(updatedSession)
    }
}

data class PlannedExerciseSpec(
    val exercise: SessionExerciseEntity,
    val sets: List<WorkoutSetEntity>
)

data class PlannedSessionSpec(
    val session: WorkoutSessionEntity,
    val exercises: List<PlannedExerciseSpec>
)
