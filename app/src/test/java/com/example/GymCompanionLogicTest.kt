package com.example

import com.example.data.local.*
import com.example.data.model.MovementPattern
import com.example.data.model.ProgressionSignal
import com.example.data.model.WorkoutStatus
import com.example.domain.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class GymCompanionLogicTest {

    private val exerciseMap = SeedExercises.all.associateBy { it.id }

    @Test
    fun missingHistoricalWeights_areNotInventedInAnalytics() {
        val session = WorkoutSessionEntity(
            id = 1, blockId = 1, sessionNumber = 1, weekNumber = 1,
            templateCode = "A", title = "Full Body A",
            scheduledDateEpochDay = LocalDate.of(2026, 11, 30).toEpochDay(),
            status = WorkoutStatus.COMPLETED.name
        )
        val se = SessionExerciseEntity(
            id = 10, sessionId = 1, exerciseId = "leg_press",
            exerciseNameSnapshot = "Leg Press", equipmentUsed = "Leg Press Machine", orderIndex = 0
        )
        val sets = listOf(
            WorkoutSetEntity(id = 1, sessionExerciseId = 10, setNumber = 1, weightKg = null, reps = 12, isCompleted = true),
            WorkoutSetEntity(id = 2, sessionExerciseId = 10, setNumber = 2, weightKg = null, reps = 12, isCompleted = true)
        )
        val details = AnalyticsEngine.buildSessionDetails(listOf(session), listOf(se), sets, exerciseMap)
        val analytics = AnalyticsEngine.computeExerciseAnalytics("leg_press", "Leg Press", details)

        assertEquals(2, analytics.totalSets)
        assertEquals(24, analytics.totalReps)
        assertNull(analytics.totalVolumeKg)
        assertNull(analytics.bestEstimated1RmKg)
        assertEquals(2, analytics.setsWithoutRecordedWeight)
        assertTrue(analytics.bestSetSummary.contains("Not recorded"))
    }

    @Test
    fun mixedSetWeightsAndReps_computeAccurateVolumeAndEpley1Rm() {
        val session = WorkoutSessionEntity(
            id = 2, blockId = 1, sessionNumber = 4, weekNumber = 2,
            templateCode = "A", title = "Full Body A",
            scheduledDateEpochDay = LocalDate.of(2026, 12, 7).toEpochDay(),
            status = WorkoutStatus.COMPLETED.name
        )
        val se = SessionExerciseEntity(
            id = 20, sessionId = 2, exerciseId = "machine_chest_press",
            exerciseNameSnapshot = "Machine Chest Press", equipmentUsed = "Machine Chest Press",
            orderIndex = 0, targetSets = 3, targetRepMin = 8, targetRepMax = 12
        )
        val sets = listOf(
            WorkoutSetEntity(id = 1, sessionExerciseId = 20, setNumber = 1, weightKg = 20.0, reps = 10, rir = 3, isCompleted = true),
            WorkoutSetEntity(id = 2, sessionExerciseId = 20, setNumber = 2, weightKg = 20.0, reps = 9, rir = 2, isCompleted = true),
            WorkoutSetEntity(id = 3, sessionExerciseId = 20, setNumber = 3, weightKg = 22.5, reps = 8, rir = 1, isCompleted = true)
        )
        val details = AnalyticsEngine.buildSessionDetails(listOf(session), listOf(se), sets, exerciseMap)
        val analytics = AnalyticsEngine.computeExerciseAnalytics("machine_chest_press", "Machine Chest Press", details)

        // Expected volume: 20*10 + 20*9 + 22.5*8 = 200 + 180 + 180 = 560.0 kg
        assertEquals(560.0, analytics.totalVolumeKg!!, 0.01)
        assertEquals(27, analytics.totalReps)
        // Best Epley 1RM: 22.5 * (1 + 8/30) = 28.5 kg
        assertEquals(28.5, analytics.bestEstimated1RmKg!!, 0.05)

        val prog = ProgressionEngine.evaluateExercise("machine_chest_press", "Machine Chest Press", details, emptyList())
        assertEquals(ProgressionSignal.PROGRESS_REPS, prog.signal)
    }

    @Test
    fun doubleProgression_recommendsSmallLoadIncreaseOnlyAtTopOfRepRange() {
        val session = WorkoutSessionEntity(
            id = 3, blockId = 1, sessionNumber = 7, weekNumber = 3,
            templateCode = "A", title = "Full Body A",
            scheduledDateEpochDay = LocalDate.of(2026, 12, 14).toEpochDay(),
            status = WorkoutStatus.COMPLETED.name
        )
        val se = SessionExerciseEntity(
            id = 30, sessionId = 3, exerciseId = "leg_press",
            exerciseNameSnapshot = "Leg Press", equipmentUsed = "Leg Press Machine",
            orderIndex = 0, targetSets = 2, targetRepMin = 8, targetRepMax = 12
        )
        val sets = listOf(
            WorkoutSetEntity(id = 1, sessionExerciseId = 30, setNumber = 1, weightKg = 60.0, reps = 12, rir = 2, isCompleted = true),
            WorkoutSetEntity(id = 2, sessionExerciseId = 30, setNumber = 2, weightKg = 60.0, reps = 12, rir = 2, isCompleted = true)
        )
        val details = AnalyticsEngine.buildSessionDetails(listOf(session), listOf(se), sets, exerciseMap)
        val prog = ProgressionEngine.evaluateExercise("leg_press", "Leg Press Machine", details, emptyList())

        assertEquals(ProgressionSignal.PROGRESS_LOAD, prog.signal)
        assertEquals(62.5, prog.suggestedNextWeightKg!!, 0.01)
    }

    @Test
    fun substitutionEngine_preservesMovementPatternAndRespectsEquipment() {
        val chestPress = exerciseMap["machine_chest_press"]!!
        val equip = SeedData.defaultEquipment.map {
            if (it.id == "eq_chest_press_machine") it.copy(isAvailable = false) else it
        }
        val alts = ExerciseSubstitutionEngine.suggestAlternatives(chestPress, SeedExercises.all, equip, UserProfileEntity())

        assertTrue(alts.isNotEmpty())
        assertEquals(MovementPattern.HORIZONTAL_PUSH.name, alts.first().exercise.movementPattern)
        assertTrue(alts.first().equipmentAvailable)
    }
}
