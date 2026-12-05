package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "user_profile")
data class UserProfileEntity(
    @PrimaryKey val id: Int = 1,
    val age: Int = 30,
    val heightCm: Double = 170.0,
    val currentWeightKg: Double = 70.0,
    val trainingDaysPerWeek: Int = 3,
    val sessionDurationMin: Int = 45,
    val sessionDurationMax: Int = 60,
    val primaryGoal: String = "Build balanced strength, muscle, and aerobic fitness",
    val secondaryGoals: String = listOf(
        "Build full-body muscular strength",
        "Develop balanced upper- and lower-body muscle",
        "Improve cardiovascular endurance",
        "Maintain sustainable training consistency"
    ).joinToString("\n"),
    val benchmarkRun1600mSec: Int = 420,
    val benchmarkRun5kSec: Int = 1620,
    val benchmarkPushUps: Int = 25,
    val benchmarkPullUps: Int = 6,
    val benchmarkBodyweightSquats: Int = 40,
    val benchmarkPlankSec: Int = 60,
    val trainingBackground: String = "Structured 3-day/week full-body training template (sample defaults — customize in Settings).",
    val currentInjuries: String = "",
    val painTriggers: String = "",
    val exercisesToAvoid: String = "",
    val medicalRestrictions: String = "",
    val professionalAdvice: String = ""
)

@Entity(tableName = "equipment_inventory")
data class EquipmentItemEntity(
    @PrimaryKey val id: String,
    val name: String,
    val category: String, // EquipmentCategory.name
    val isAvailable: Boolean = true,
    val notes: String = ""
)

@Entity(tableName = "exercises")
data class ExerciseEntity(
    @PrimaryKey val id: String,
    val name: String,
    val primaryMusclesCsv: String,
    val secondaryMusclesCsv: String,
    val movementPattern: String, // MovementPattern.name
    val equipmentRequired: String, // EquipmentItemEntity.id or descriptive key
    val equipmentCategory: String, // EquipmentCategory.name
    val machineSetup: String,
    val startingPosition: String,
    val executionSteps: String,
    val breathingGuidance: String,
    val romGuidance: String,
    val tempoGuidance: String,
    val formCues: String,
    val commonMistakes: String,
    val safetyConsiderations: String,
    val beginnerModifications: String,
    val easierAlternatives: String,
    val advancedAlternatives: String,
    val similarExerciseIdsCsv: String,
    val referenceTitle: String,
    val referenceUrl: String,
    val isTimeBased: Boolean = false,
    val isPerSide: Boolean = false,
    val defaultRepMin: Int = 8,
    val defaultRepMax: Int = 12,
    val defaultRestSeconds: Int = 90,
    val defaultSets: Int = 2
)

@Entity(tableName = "training_blocks")
data class TrainingBlockEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val description: String,
    val startDateEpochDay: Long,
    val durationWeeks: Int = 4,
    val sessionsPerWeek: Int = 3,
    val isActive: Boolean = true,
    val status: String = "ACTIVE", // ACTIVE, PROPOSED, COMPLETED, REJECTED
    val rationale: String = "",
    val evidenceCitation: String = ""
)

@Entity(
    tableName = "workout_sessions",
    indices = [Index(value = ["blockId", "scheduledDateEpochDay"])]
)
data class WorkoutSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val blockId: Long,
    val sessionNumber: Int,
    val weekNumber: Int,
    val templateCode: String, // "A", "B", "C", "CUSTOM"
    val title: String,
    val scheduledDateEpochDay: Long,
    val startedAtMillis: Long? = null,
    val completedAtMillis: Long? = null,
    val durationMinutes: Int? = null,
    val status: String = "PLANNED", // WorkoutStatus.name
    val notes: String = "",
    val reducedVolumeApplied: Boolean = false,
    val updatedAtMillis: Long = 0L
)

@Entity(
    tableName = "session_exercises",
    indices = [Index(value = ["sessionId"])]
)
data class SessionExerciseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val exerciseId: String,
    val exerciseNameSnapshot: String,
    val equipmentUsed: String,
    val orderIndex: Int,
    val targetSets: Int = 2,
    val targetRepMin: Int = 8,
    val targetRepMax: Int = 12,
    val targetRirMin: Int = 1,
    val targetRirMax: Int = 3,
    val defaultRestSeconds: Int = 90,
    val isCompleted: Boolean = false,
    val isSkipped: Boolean = false,
    val skipReason: String = "",
    val replacedFromExerciseName: String? = null,
    val difficultyRating: Int? = null, // 1-10
    val painOrDiscomfort: String = "",
    val painSeverity: Int = 0, // 0 = none, 1 = mild, 2 = moderate, 3 = sharp/severe
    val notes: String = ""
)

@Entity(
    tableName = "workout_sets",
    indices = [Index(value = ["sessionExerciseId"])]
)
data class WorkoutSetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionExerciseId: Long,
    val setNumber: Int,
    val weightKg: Double? = null, // NULL strictly means "Not recorded"
    val reps: Int? = null,
    val durationSeconds: Int? = null,
    val distanceKm: Double? = null,
    val cardioActivityType: String? = null, // CardioActivityType.name for cardiovascular sets
    val rir: Int? = null,
    val restSeconds: Int? = null,
    val isCompleted: Boolean = false,
    val isWarmup: Boolean = false,
    val notes: String = ""
)

@Entity(
    tableName = "readiness_checkins",
    indices = [Index(value = ["dateEpochDay"])]
)
data class ReadinessCheckInEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long? = null,
    val dateEpochDay: Long,
    val energyLevel: Int = 7, // 1-10
    val sleepHours: Double = 7.5,
    val sleepQuality: Int = 7, // 1-10
    val muscleSoreness: Int = 3, // 1-10 (10 = very sore)
    val stressLevel: Int = 4, // 1-10 (10 = very stressed)
    val painOrDiscomfort: String = "",
    val hasRedFlagSymptoms: Boolean = false,
    val motivationLevel: Int = 7, // 1-10
    val notes: String = ""
)

@Entity(tableName = "body_measurements")
data class BodyMeasurementEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val dateEpochDay: Long,
    val weightKg: Double? = null,
    val waistCm: Double? = null,
    val run1600mSeconds: Int? = null,
    val run5kSeconds: Int? = null,
    val maxPushUps: Int? = null,
    val maxPullUps: Int? = null,
    val maxSquats: Int? = null,
    val plankSeconds: Int? = null,
    val cardioDistanceKm: Double? = null,
    val cardioDurationMin: Double? = null,
    val cardioActivityType: String? = null, // CardioActivityType.name for logged cardio entries
    val notes: String = ""
)

@Entity(tableName = "evidence_sources")
data class EvidenceSourceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val authorsOrOrg: String,
    val year: Int,
    val studyType: String,
    val evidenceLevel: String, // EvidenceLevel.name
    val url: String,
    val keyFindings: String,
    val practicalApplication: String,
    val limitations: String,
    val isDefault: Boolean = false
)

@Entity(tableName = "ai_recommendations")
data class AiRecommendationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val category: String, // WORKOUT_ADJUSTMENT, BLOCK_PROPOSAL, RECOVERY, PROGRESSION
    val title: String,
    val observed: String,
    val supportingData: String,
    val recommendation: String,
    val reasoning: String,
    val evidenceBasis: String, // "Scientific Research" or "Practical Heuristic"
    val citation: String,
    val status: String = "PENDING", // RecommendationStatus.name
    val proposedNotes: String = ""
)
