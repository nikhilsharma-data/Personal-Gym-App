package com.example

import com.example.data.local.*
import com.example.data.model.CardioActivityType
import com.example.data.model.MovementPattern
import com.example.data.model.MuscleGroup
import com.example.data.model.ProgressionSignal
import com.example.data.model.WorkoutStatus
import com.example.domain.*
import com.example.ui.screens.currentCalendarDate
import com.example.ui.screens.currentCalendarMonth
import org.junit.Assert.*
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset

class GymCompanionLogicTest {

    private val exerciseMap = SeedExercises.all.associateBy { it.id }

    private fun buildSession(
        sessionId: Long,
        epochDay: Long,
        exerciseId: String,
        exerciseName: String,
        equipmentUsed: String,
        sets: List<WorkoutSetEntity>,
        targetSets: Int = 2,
        targetRepMin: Int = 8,
        targetRepMax: Int = 12,
        targetRirMin: Int = 1,
        painSeverity: Int = 0,
        status: WorkoutStatus = WorkoutStatus.COMPLETED
    ): SessionWithDetails {
        val seId = sessionId * 100
        val session = WorkoutSessionEntity(
            id = sessionId,
            blockId = 1,
            sessionNumber = sessionId.toInt(),
            weekNumber = 1,
            templateCode = "A",
            title = "Full Body A",
            scheduledDateEpochDay = epochDay,
            status = status.name
        )
        val se = SessionExerciseEntity(
            id = seId,
            sessionId = sessionId,
            exerciseId = exerciseId,
            exerciseNameSnapshot = exerciseName,
            equipmentUsed = equipmentUsed,
            orderIndex = 0,
            targetSets = targetSets,
            targetRepMin = targetRepMin,
            targetRepMax = targetRepMax,
            targetRirMin = targetRirMin,
            painSeverity = painSeverity,
            isCompleted = status == WorkoutStatus.COMPLETED
        )
        val boundSets = sets.mapIndexed { idx, s -> s.copy(id = seId + idx + 1, sessionExerciseId = seId, setNumber = idx + 1) }
        return AnalyticsEngine.buildSessionDetails(listOf(session), listOf(se), boundSets, exerciseMap).first()
    }

    // -------------------------------------------------------------------------
    // Priority 3 & 6: Analytics, Missing Weights, Mixed Sets, Machine Isolation
    // -------------------------------------------------------------------------

    @Test
    fun missingHistoricalWeights_areNotInventedInAnalytics() {
        val details = listOf(
            buildSession(
                sessionId = 1,
                epochDay = LocalDate.of(2026, 11, 30).toEpochDay(),
                exerciseId = "leg_press",
                exerciseName = "Leg Press",
                equipmentUsed = "Leg Press Machine",
                sets = listOf(
                    WorkoutSetEntity(sessionExerciseId = 0, setNumber = 1, weightKg = null, reps = 12, isCompleted = true),
                    WorkoutSetEntity(sessionExerciseId = 0, setNumber = 2, weightKg = null, reps = 12, isCompleted = true)
                )
            )
        )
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
        val details = listOf(
            buildSession(
                sessionId = 2,
                epochDay = LocalDate.of(2026, 12, 7).toEpochDay(),
                exerciseId = "machine_chest_press",
                exerciseName = "Machine Chest Press",
                equipmentUsed = "Machine Chest Press",
                targetSets = 3,
                sets = listOf(
                    WorkoutSetEntity(sessionExerciseId = 0, setNumber = 1, weightKg = 20.0, reps = 10, rir = 3, isCompleted = true),
                    WorkoutSetEntity(sessionExerciseId = 0, setNumber = 2, weightKg = 20.0, reps = 9, rir = 2, isCompleted = true),
                    WorkoutSetEntity(sessionExerciseId = 0, setNumber = 3, weightKg = 22.5, reps = 8, rir = 1, isCompleted = true)
                )
            )
        )
        val analytics = AnalyticsEngine.computeExerciseAnalytics("machine_chest_press", "Machine Chest Press", details)

        // Expected volume: 20*10 + 20*9 + 22.5*8 = 560.0 kg
        assertEquals(560.0, analytics.totalVolumeKg!!, 0.01)
        assertEquals(27, analytics.totalReps)
        // Best Epley 1RM: 22.5 * (1 + 8/30) = 28.5 kg
        assertEquals(28.5, analytics.bestEstimated1RmKg!!, 0.05)

        val prog = ProgressionEngine.evaluateExercise("machine_chest_press", "Machine Chest Press", details, emptyList())
        assertEquals(ProgressionSignal.PROGRESS_REPS, prog.signal)
    }

    @Test
    fun estimated1Rm_excludesCounterweightAssistedHighRepsAndInvalidLoads() {
        assertNull(AnalyticsEngine.calculateEpley1Rm(0.0, 10))
        assertNull(AnalyticsEngine.calculateEpley1Rm(-10.0, 8))
        assertNull(AnalyticsEngine.calculateEpley1Rm(Double.NaN, 8))
        assertNull(AnalyticsEngine.calculateEpley1Rm(50.0, 15)) // > 12 reps unreliable
        assertEquals(100.0, AnalyticsEngine.calculateEpley1Rm(100.0, 1)!!, 0.001)

        val assistedSession = listOf(
            buildSession(
                sessionId = 3,
                epochDay = LocalDate.of(2026, 12, 2).toEpochDay(),
                exerciseId = "assisted_pull_up",
                exerciseName = "Assisted Pull-Up",
                equipmentUsed = "Assisted Pull-Up / Dip Machine",
                sets = listOf(
                    WorkoutSetEntity(sessionExerciseId = 0, setNumber = 1, weightKg = 25.0, reps = 8, rir = 2, isCompleted = true),
                    WorkoutSetEntity(sessionExerciseId = 0, setNumber = 2, weightKg = 25.0, reps = 8, rir = 2, isCompleted = true)
                )
            )
        )
        val analytics = AnalyticsEngine.computeExerciseAnalytics("assisted_pull_up", "Assisted Pull-Up", assistedSession)
        assertNull(analytics.bestEstimated1RmKg)
        assertTrue(analytics.estimated1RmFormulaNote.contains("counterweight", ignoreCase = true))
    }

    @Test
    fun machineLoads_areNeverCombinedAcrossDifferentMachines_unlessFiltered() {
        val s1 = buildSession(
            sessionId = 1,
            epochDay = LocalDate.of(2026, 12, 1).toEpochDay(),
            exerciseId = "leg_press",
            exerciseName = "Leg Press",
            equipmentUsed = "45° Plate-Loaded Leg Press",
            sets = listOf(
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 1, weightKg = 80.0, reps = 10, rir = 2, isCompleted = true)
            )
        )
        val s2 = buildSession(
            sessionId = 2,
            epochDay = LocalDate.of(2026, 12, 5).toEpochDay(),
            exerciseId = "leg_press",
            exerciseName = "Leg Press",
            equipmentUsed = "Horizontal Pin-Stack Leg Press",
            sets = listOf(
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 1, weightKg = 50.0, reps = 10, rir = 2, isCompleted = true)
            )
        )

        val combined = AnalyticsEngine.computeExerciseAnalytics("leg_press", "Leg Press", listOf(s1, s2))
        assertEquals(2, combined.equipmentGroups.size)
        assertNull("Must not aggregate load volume across different machines", combined.totalVolumeKg)
        assertNull("Must not combine 1RM across different machines", combined.bestEstimated1RmKg)
        assertTrue(combined.loadTrendSummary.contains("select one machine", ignoreCase = true))
        assertTrue(combined.estimated1RmFormulaNote.contains("not equivalent", ignoreCase = true))

        val filtered = AnalyticsEngine.computeExerciseAnalytics(
            exerciseId = "leg_press",
            exerciseName = "Leg Press",
            allSessions = listOf(s1, s2),
            selectedEquipmentFilter = "45° Plate-Loaded Leg Press"
        )
        assertEquals(800.0, filtered.totalVolumeKg!!, 0.01)
        assertNotNull(filtered.bestEstimated1RmKg)
        assertEquals(1, filtered.historyPoints.size)
    }

    @Test
    fun weeklyVolume_separatesDirectFromFractionalIndirect_andExcludesCardio() {
        val session = WorkoutSessionEntity(
            id = 1, blockId = 1, sessionNumber = 1, weekNumber = 1,
            templateCode = "A", title = "Full Body A",
            scheduledDateEpochDay = LocalDate.of(2026, 12, 1).toEpochDay(),
            status = WorkoutStatus.COMPLETED.name
        )
        val chestEx = SessionExerciseEntity(
            id = 10, sessionId = 1, exerciseId = "machine_chest_press",
            exerciseNameSnapshot = "Machine Chest Press", equipmentUsed = "Machine Chest Press", orderIndex = 0
        )
        val cardioEx = SessionExerciseEntity(
            id = 11, sessionId = 1, exerciseId = "walk_jog",
            exerciseNameSnapshot = "Walk/Jog", equipmentUsed = "Treadmill / Track", orderIndex = 1
        )
        val sets = listOf(
            WorkoutSetEntity(id = 1, sessionExerciseId = 10, setNumber = 1, weightKg = 30.0, reps = 10, isCompleted = true),
            WorkoutSetEntity(id = 2, sessionExerciseId = 10, setNumber = 2, weightKg = 30.0, reps = 10, isCompleted = true),
            WorkoutSetEntity(id = 3, sessionExerciseId = 10, setNumber = 3, weightKg = 15.0, reps = 10, isWarmup = true, isCompleted = true),
            WorkoutSetEntity(id = 4, sessionExerciseId = 11, setNumber = 1, durationSeconds = 720, isCompleted = true)
        )
        val details = AnalyticsEngine.buildSessionDetails(listOf(session), listOf(chestEx, cardioEx), sets, exerciseMap)
        val vol = AnalyticsEngine.computeWeeklyVolume(details, "Week 1")

        val chest = vol.muscleMetrics.first { it.muscle == MuscleGroup.CHEST }
        val triceps = vol.muscleMetrics.first { it.muscle == MuscleGroup.TRICEPS }
        val quads = vol.muscleMetrics.first { it.muscle == MuscleGroup.QUADRICEPS }

        // Warmup excluded -> 2 direct chest sets, 0 indirect
        assertEquals(2, chest.directSets)
        assertEquals(0, chest.indirectSets)
        assertEquals(2.0, chest.fractionalSets, 0.001)

        // Triceps are secondary on Machine Chest Press -> 0 direct, 2 indirect (1.0 fractional eq)
        assertEquals(0, triceps.directSets)
        assertEquals(2, triceps.indirectSets)
        assertEquals(1.0, triceps.fractionalIndirectSets, 0.001)
        assertEquals(1.0, triceps.fractionalSets, 0.001)

        // Walk/Jog cardio must NOT count as resistance sets for quads
        assertEquals(0, quads.directSets)
        assertEquals(0, quads.indirectSets)
    }

    @Test
    fun adherenceAndWorkoutSummary_computeAccurateRates() {
        val today = LocalDate.of(2026, 12, 10).toEpochDay()
        val s1 = buildSession(
            sessionId = 1,
            epochDay = LocalDate.of(2026, 12, 1).toEpochDay(),
            exerciseId = "leg_press",
            exerciseName = "Leg Press",
            equipmentUsed = "Leg Press Machine",
            sets = listOf(WorkoutSetEntity(sessionExerciseId = 0, setNumber = 1, weightKg = 60.0, reps = 10, rir = 2, isCompleted = true)),
            status = WorkoutStatus.COMPLETED
        )
        val s2 = buildSession(
            sessionId = 2,
            epochDay = LocalDate.of(2026, 12, 5).toEpochDay(),
            exerciseId = "leg_press",
            exerciseName = "Leg Press",
            equipmentUsed = "Leg Press Machine",
            sets = emptyList(),
            status = WorkoutStatus.SKIPPED
        )
        val s3Future = buildSession(
            sessionId = 3,
            epochDay = LocalDate.of(2026, 12, 20).toEpochDay(),
            exerciseId = "leg_press",
            exerciseName = "Leg Press",
            equipmentUsed = "Leg Press Machine",
            sets = emptyList(),
            status = WorkoutStatus.PLANNED
        )

        val adherence = AnalyticsEngine.computeAdherence(listOf(s1, s2, s3Future), asOfEpochDay = today)
        assertEquals(1, adherence.completedSessions)
        assertEquals(2, adherence.dueSessions)
        assertEquals(1, adherence.skippedSessions)
        assertEquals(50.0, adherence.adherencePercent, 0.01)

        val summary = AnalyticsEngine.computeWorkoutSummary(s1, emptyList())
        assertEquals(100, summary.completionRatePercent)
        assertEquals(600.0, summary.recordedVolumeKg!!, 0.01)
    }

    // -------------------------------------------------------------------------
    // Priority 2 & 6: Progression Engine Scenarios
    // -------------------------------------------------------------------------

    @Test
    fun progression_sortsUnsortedReadinessByDateBeforeEvaluating() {
        val d1 = LocalDate.of(2026, 12, 1).toEpochDay()
        val d2 = LocalDate.of(2026, 12, 5).toEpochDay()
        val sessions = listOf(
            buildSession(
                sessionId = 1, epochDay = d1, exerciseId = "leg_press", exerciseName = "Leg Press",
                equipmentUsed = "Leg Press Machine",
                sets = listOf(
                    WorkoutSetEntity(sessionExerciseId = 0, setNumber = 1, weightKg = 60.0, reps = 12, rir = 2, isCompleted = true),
                    WorkoutSetEntity(sessionExerciseId = 0, setNumber = 2, weightKg = 60.0, reps = 12, rir = 2, isCompleted = true)
                )
            ),
            buildSession(
                sessionId = 2, epochDay = d2, exerciseId = "leg_press", exerciseName = "Leg Press",
                equipmentUsed = "Leg Press Machine",
                sets = listOf(
                    WorkoutSetEntity(sessionExerciseId = 0, setNumber = 1, weightKg = 60.0, reps = 12, rir = 2, isCompleted = true),
                    WorkoutSetEntity(sessionExerciseId = 0, setNumber = 2, weightKg = 60.0, reps = 12, rir = 2, isCompleted = true)
                )
            )
        )

        // Intentionally unsorted: old poor check-in first, recent healthy check-in second
        val unsortedReadiness = listOf(
            ReadinessCheckInEntity(id = 1, dateEpochDay = LocalDate.of(2026, 11, 1).toEpochDay(), energyLevel = 2, sleepHours = 4.0, sleepQuality = 2, stressLevel = 9),
            ReadinessCheckInEntity(id = 2, dateEpochDay = d2, energyLevel = 8, sleepHours = 8.0, sleepQuality = 8, stressLevel = 3)
        )

        val prog = ProgressionEngine.evaluateExercise("leg_press", "Leg Press Machine", sessions, unsortedReadiness)
        assertEquals(ProgressionSignal.PROGRESS_LOAD, prog.signal)
    }

    @Test
    fun progression_missingRirIsNeverTreatedAsEasyEffort() {
        val d1 = LocalDate.of(2026, 12, 1).toEpochDay()
        val d2 = LocalDate.of(2026, 12, 5).toEpochDay()
        val sessions = listOf(
            buildSession(
                sessionId = 1, epochDay = d1, exerciseId = "leg_press", exerciseName = "Leg Press",
                equipmentUsed = "Leg Press Machine",
                sets = listOf(
                    WorkoutSetEntity(sessionExerciseId = 0, setNumber = 1, weightKg = 60.0, reps = 12, rir = null, isCompleted = true),
                    WorkoutSetEntity(sessionExerciseId = 0, setNumber = 2, weightKg = 60.0, reps = 12, rir = null, isCompleted = true)
                )
            ),
            buildSession(
                sessionId = 2, epochDay = d2, exerciseId = "leg_press", exerciseName = "Leg Press",
                equipmentUsed = "Leg Press Machine",
                sets = listOf(
                    WorkoutSetEntity(sessionExerciseId = 0, setNumber = 1, weightKg = 60.0, reps = 12, rir = null, isCompleted = true),
                    WorkoutSetEntity(sessionExerciseId = 0, setNumber = 2, weightKg = 60.0, reps = 12, rir = null, isCompleted = true)
                )
            )
        )

        val prog = ProgressionEngine.evaluateExercise("leg_press", "Leg Press Machine", sessions, emptyList())
        assertEquals(ProgressionSignal.PROGRESS_REPS, prog.signal)
        assertEquals(60.0, prog.suggestedNextWeightKg!!, 0.01)
        assertTrue(prog.recommendation.contains("RIR", ignoreCase = true))
    }

    @Test
    fun progression_singleGoodSessionHoldsLoad_twoConsecutiveQualifyingSessionsProgressLoad() {
        val d1 = LocalDate.of(2026, 12, 10).toEpochDay()
        val d2 = LocalDate.of(2026, 12, 14).toEpochDay()
        val session1 = buildSession(
            sessionId = 1, epochDay = d1, exerciseId = "leg_press", exerciseName = "Leg Press",
            equipmentUsed = "Leg Press Machine",
            sets = listOf(
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 1, weightKg = 60.0, reps = 12, rir = 2, isCompleted = true),
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 2, weightKg = 60.0, reps = 12, rir = 2, isCompleted = true)
            )
        )

        // Single standout session should NOT jump load yet
        val singleResult = ProgressionEngine.evaluateExercise("leg_press", "Leg Press Machine", listOf(session1), emptyList())
        assertEquals(ProgressionSignal.PROGRESS_REPS, singleResult.signal)
        assertEquals(60.0, singleResult.suggestedNextWeightKg!!, 0.01)

        // Second consecutive qualifying session confirms readiness for small load increase
        val session2 = buildSession(
            sessionId = 2, epochDay = d2, exerciseId = "leg_press", exerciseName = "Leg Press",
            equipmentUsed = "Leg Press Machine",
            sets = listOf(
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 1, weightKg = 60.0, reps = 12, rir = 2, isCompleted = true),
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 2, weightKg = 60.0, reps = 12, rir = 2, isCompleted = true)
            )
        )
        val confirmedResult = ProgressionEngine.evaluateExercise("leg_press", "Leg Press Machine", listOf(session1, session2), emptyList())
        assertEquals(ProgressionSignal.PROGRESS_LOAD, confirmedResult.signal)
        assertEquals(62.5, confirmedResult.suggestedNextWeightKg!!, 0.01)
    }

    @Test
    fun progression_zeroRirHoldsLoadInsteadOfIncreasing() {
        val d1 = LocalDate.of(2026, 12, 1).toEpochDay()
        val d2 = LocalDate.of(2026, 12, 5).toEpochDay()
        val sessions = listOf(
            buildSession(
                sessionId = 1, epochDay = d1, exerciseId = "leg_press", exerciseName = "Leg Press",
                equipmentUsed = "Leg Press Machine",
                sets = listOf(
                    WorkoutSetEntity(sessionExerciseId = 0, setNumber = 1, weightKg = 60.0, reps = 12, rir = 2, isCompleted = true),
                    WorkoutSetEntity(sessionExerciseId = 0, setNumber = 2, weightKg = 60.0, reps = 12, rir = 2, isCompleted = true)
                )
            ),
            buildSession(
                sessionId = 2, epochDay = d2, exerciseId = "leg_press", exerciseName = "Leg Press",
                equipmentUsed = "Leg Press Machine",
                sets = listOf(
                    WorkoutSetEntity(sessionExerciseId = 0, setNumber = 1, weightKg = 60.0, reps = 12, rir = 0, isCompleted = true),
                    WorkoutSetEntity(sessionExerciseId = 0, setNumber = 2, weightKg = 60.0, reps = 12, rir = 0, isCompleted = true)
                )
            )
        )
        val prog = ProgressionEngine.evaluateExercise("leg_press", "Leg Press Machine", sessions, emptyList())
        assertEquals(ProgressionSignal.PROGRESS_REPS, prog.signal)
        assertEquals(60.0, prog.suggestedNextWeightKg!!, 0.01)
    }

    @Test
    fun progression_normalVariationVsFatigueCautionVsRepeatedRegression() {
        val d1 = LocalDate.of(2026, 12, 1).toEpochDay()
        val d2 = LocalDate.of(2026, 12, 5).toEpochDay()
        val d3 = LocalDate.of(2026, 12, 9).toEpochDay()

        val s1 = buildSession(
            sessionId = 1, epochDay = d1, exerciseId = "machine_chest_press", exerciseName = "Machine Chest Press",
            equipmentUsed = "Machine Chest Press",
            sets = listOf(
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 1, weightKg = 40.0, reps = 11, rir = 2, isCompleted = true),
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 2, weightKg = 40.0, reps = 11, rir = 2, isCompleted = true)
            )
        )
        val s2 = buildSession(
            sessionId = 2, epochDay = d2, exerciseId = "machine_chest_press", exerciseName = "Machine Chest Press",
            equipmentUsed = "Machine Chest Press",
            sets = listOf(
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 1, weightKg = 40.0, reps = 10, rir = 2, isCompleted = true),
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 2, weightKg = 40.0, reps = 10, rir = 2, isCompleted = true)
            )
        )
        val s3 = buildSession(
            sessionId = 3, epochDay = d3, exerciseId = "machine_chest_press", exerciseName = "Machine Chest Press",
            equipmentUsed = "Machine Chest Press",
            sets = listOf(
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 1, weightKg = 40.0, reps = 8, rir = 1, isCompleted = true),
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 2, weightKg = 40.0, reps = 8, rir = 1, isCompleted = true)
            )
        )

        // Single-session dip with normal readiness -> MAINTAIN_NORMAL_VARIATION
        val normalDip = ProgressionEngine.evaluateExercise("machine_chest_press", "Machine Chest Press", listOf(s1, s2), emptyList())
        assertEquals(ProgressionSignal.MAINTAIN_NORMAL_VARIATION, normalDip.signal)

        // Single-session dip with poor recent sleep/readiness -> FATIGUE_CAUTION
        val lowReadiness = listOf(
            ReadinessCheckInEntity(id = 1, dateEpochDay = d2, energyLevel = 3, sleepHours = 5.0, sleepQuality = 4, stressLevel = 8)
        )
        val fatigueDip = ProgressionEngine.evaluateExercise("machine_chest_press", "Machine Chest Press", listOf(s1, s2), lowReadiness)
        assertEquals(ProgressionSignal.FATIGUE_CAUTION, fatigueDip.signal)

        // 3 consecutive sessions declining -> REPEATED_REGRESSION
        val repeated = ProgressionEngine.evaluateExercise("machine_chest_press", "Machine Chest Press", listOf(s1, s2, s3), emptyList())
        assertEquals(ProgressionSignal.REPEATED_REGRESSION, repeated.signal)
    }

    @Test
    fun progression_deliberateSetCountReductionNotFlaggedAsRegression() {
        val d1 = LocalDate.of(2026, 12, 1).toEpochDay()
        val d2 = LocalDate.of(2026, 12, 5).toEpochDay()
        val s1ThreeSets = buildSession(
            sessionId = 1, epochDay = d1, exerciseId = "leg_press", exerciseName = "Leg Press",
            equipmentUsed = "Leg Press Machine", targetSets = 3,
            sets = listOf(
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 1, weightKg = 60.0, reps = 10, rir = 2, isCompleted = true),
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 2, weightKg = 60.0, reps = 10, rir = 2, isCompleted = true),
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 3, weightKg = 60.0, reps = 10, rir = 2, isCompleted = true)
            )
        )
        val s2TwoSetsSameQuality = buildSession(
            sessionId = 2, epochDay = d2, exerciseId = "leg_press", exerciseName = "Leg Press",
            equipmentUsed = "Leg Press Machine", targetSets = 2,
            sets = listOf(
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 1, weightKg = 60.0, reps = 10, rir = 2, isCompleted = true),
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 2, weightKg = 60.0, reps = 10, rir = 2, isCompleted = true)
            )
        )
        val prog = ProgressionEngine.evaluateExercise("leg_press", "Leg Press Machine", listOf(s1ThreeSets, s2TwoSetsSameQuality), emptyList())
        assertEquals(ProgressionSignal.PROGRESS_REPS, prog.signal)
    }

    @Test
    fun progression_assistedPullUpReducesCounterweightToProgress_andPainBlocksProgression() {
        val d1 = LocalDate.of(2026, 12, 1).toEpochDay()
        val d2 = LocalDate.of(2026, 12, 5).toEpochDay()
        val s1 = buildSession(
            sessionId = 1, epochDay = d1, exerciseId = "assisted_pull_up", exerciseName = "Assisted Pull-Up",
            equipmentUsed = "Assisted Pull-Up / Dip Machine", targetRepMin = 6, targetRepMax = 10,
            sets = listOf(
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 1, weightKg = 25.0, reps = 10, rir = 2, isCompleted = true),
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 2, weightKg = 25.0, reps = 10, rir = 2, isCompleted = true)
            )
        )
        val s2 = buildSession(
            sessionId = 2, epochDay = d2, exerciseId = "assisted_pull_up", exerciseName = "Assisted Pull-Up",
            equipmentUsed = "Assisted Pull-Up / Dip Machine", targetRepMin = 6, targetRepMax = 10,
            sets = listOf(
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 1, weightKg = 25.0, reps = 10, rir = 2, isCompleted = true),
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 2, weightKg = 25.0, reps = 10, rir = 2, isCompleted = true)
            )
        )
        val prog = ProgressionEngine.evaluateExercise("assisted_pull_up", "Assisted Pull-Up / Dip Machine", listOf(s1, s2), emptyList())
        assertEquals(ProgressionSignal.PROGRESS_LOAD, prog.signal)
        assertTrue("Counterweight assistance must DECREASE to progress", prog.suggestedNextWeightKg!! < 25.0)

        // Pain severity >= 2 must immediately block load progression
        val painSession = buildSession(
            sessionId = 3, epochDay = d2 + 4, exerciseId = "assisted_pull_up", exerciseName = "Assisted Pull-Up",
            equipmentUsed = "Assisted Pull-Up / Dip Machine", targetRepMin = 6, targetRepMax = 10, painSeverity = 2,
            sets = listOf(
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 1, weightKg = 25.0, reps = 10, rir = 2, isCompleted = true),
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 2, weightKg = 25.0, reps = 10, rir = 2, isCompleted = true)
            )
        )
        val painResult = ProgressionEngine.evaluateExercise("assisted_pull_up", "Assisted Pull-Up / Dip Machine", listOf(s1, s2, painSession), emptyList())
        assertEquals(ProgressionSignal.FATIGUE_CAUTION, painResult.signal)
    }

    // -------------------------------------------------------------------------
    // Priority 5 & 6: Exercise Substitution & Library Integrity
    // -------------------------------------------------------------------------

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

    @Test
    fun substitutionEngine_isolationExercisePreservesExactPattern_andNeverSuggestsCompound() {
        val curl = exerciseMap["dumbbell_biceps_curl"]!!
        val alts = ExerciseSubstitutionEngine.suggestAlternatives(curl, SeedExercises.all, SeedData.defaultEquipment, UserProfileEntity())
        assertTrue(alts.isNotEmpty())
        assertTrue(alts.all { it.exercise.movementPattern == MovementPattern.ELBOW_FLEXION.name })
        assertEquals("cable_biceps_curl", alts.first().exercise.id)

        val calf = exerciseMap["calf_raise"]!!
        val calfAlts = ExerciseSubstitutionEngine.suggestAlternatives(calf, SeedExercises.all, SeedData.defaultEquipment, UserProfileEntity())
        assertTrue(calfAlts.all { it.exercise.movementPattern == MovementPattern.ANKLE_PLANTARFLEXION.name })
        assertEquals("standing_dumbbell_calf_raise", calfAlts.first().exercise.id)
    }

    @Test
    fun substitutionEngine_handlesAllUnavailableEquipmentAndAvoidList() {
        val chestPress = exerciseMap["machine_chest_press"]!!
        val noneAvailable = SeedData.defaultEquipment.map { it.copy(isAvailable = false) }
        val profile = UserProfileEntity(exercisesToAvoid = "Push-Up")
        val alts = ExerciseSubstitutionEngine.suggestAlternatives(chestPress, SeedExercises.all, noneAvailable, profile)

        assertTrue(alts.isNotEmpty())
        assertTrue("When all equipment is marked unavailable, no substitute should falsely report available", alts.none { it.equipmentAvailable })
        assertTrue("Exercises in avoid list must be excluded", alts.none { it.exercise.id == "push_ups" })
    }

    @Test
    fun exerciseLibrary_integrity_urlsSimilarIdsEquipmentAndGuidance() {
        val allIds = SeedExercises.all.map { it.id }.toSet()
        val equipIds = SeedData.defaultEquipment.map { it.id }.toSet()
        val allowedHosts = listOf("https://exrx.net/", "https://www.acefitness.org/", "https://www.who.int/")

        for (ex in SeedExercises.all) {
            assertTrue("${ex.id} URL must be verified https authoritative reference: ${ex.referenceUrl}", allowedHosts.any { ex.referenceUrl.startsWith(it) })
            assertTrue("${ex.id} must have machineSetup guidance", ex.machineSetup.isNotBlank())
            assertTrue("${ex.id} must have startingPosition", ex.startingPosition.isNotBlank())
            assertTrue("${ex.id} must have executionSteps", ex.executionSteps.isNotBlank())
            assertTrue("${ex.id} must have safetyConsiderations", ex.safetyConsiderations.isNotBlank())
            assertTrue("${ex.id} equipmentRequired '${ex.equipmentRequired}' must exist", ex.equipmentRequired in equipIds)
            assertNotNull("${ex.id} must map to a valid MovementPattern", MovementPattern.entries.find { it.name == ex.movementPattern })

            val similarIds = ex.similarExerciseIdsCsv.split(",").map { it.trim() }.filter { it.isNotBlank() }
            for (simId in similarIds) {
                assertTrue("${ex.id} references unknown similarExerciseId '$simId'", simId in allIds)
            }
        }
    }

    // -------------------------------------------------------------------------
    // Regression Tests (P0 / P1 Audit Fixes)
    // -------------------------------------------------------------------------

    @Test
    fun exerciseDurationUnits_handlesMinutesForCardioAndSecondsForTimedCoreAndClearReentry() {
        val walkJog = exerciseMap["walk_jog"]!!
        val bike = exerciseMap["stationary_bike"]!!
        val plank = exerciseMap["front_plank"]!!
        val carry = exerciseMap["farmers_carry"]!!

        assertTrue(ExerciseDurationUnits.usesMinutesForDuration(walkJog))
        assertTrue(ExerciseDurationUnits.usesMinutesForDuration(bike))
        assertFalse(ExerciseDurationUnits.usesMinutesForDuration(plank))
        assertFalse(ExerciseDurationUnits.usesMinutesForDuration(carry))

        assertEquals(720, ExerciseDurationUnits.defaultDurationSeconds(walkJog))
        assertEquals(720, ExerciseDurationUnits.defaultDurationSeconds(bike))
        assertEquals(30, ExerciseDurationUnits.defaultDurationSeconds(plank))
        assertEquals(30, ExerciseDurationUnits.defaultDurationSeconds(carry))

        // Clearing duration to blank and re-entering "15" for cardio must stay in minutes (900s)
        assertNull(ExerciseDurationUnits.parseDurationInputToSeconds("", useMinutes = true))
        assertEquals(900, ExerciseDurationUnits.parseDurationInputToSeconds("15", useMinutes = true))
        assertEquals("15", ExerciseDurationUnits.displayDurationInput(900, useMinutes = true))
        assertEquals("1", ExerciseDurationUnits.displayDurationInput(60, useMinutes = true))

        // Timed core stays in seconds even when cleared and re-entered
        assertEquals(45, ExerciseDurationUnits.parseDurationInputToSeconds("45", useMinutes = false))
        assertEquals("45", ExerciseDurationUnits.displayDurationInput(45, useMinutes = false))
        assertEquals(" min", ExerciseDurationUnits.targetRangeSuffix(walkJog))
        assertEquals("s", ExerciseDurationUnits.targetRangeSuffix(plank))
    }

    @Test
    fun fitnessAnalytics_runPaceUsesOnlyExplicitRunningRecords() {
        val d1 = LocalDate.of(2026, 12, 1).toEpochDay()
        val d2 = LocalDate.of(2026, 12, 3).toEpochDay()
        val d3 = LocalDate.of(2026, 12, 5).toEpochDay()
        val d4 = LocalDate.of(2026, 12, 6).toEpochDay()

        val walkWithDist = buildSession(
            sessionId = 10, epochDay = d1, exerciseId = "walk_jog", exerciseName = "Walk/Jog",
            equipmentUsed = "Treadmill / Track", targetSets = 1,
            sets = listOf(
                WorkoutSetEntity(
                    sessionExerciseId = 0, setNumber = 1, durationSeconds = 1800, distanceKm = 2.5,
                    cardioActivityType = CardioActivityType.WALKING.name, isCompleted = true
                )
            )
        )
        val bikeWithDist = buildSession(
            sessionId = 11, epochDay = d2, exerciseId = "stationary_bike", exerciseName = "Stationary Bike",
            equipmentUsed = "Stationary Bike", targetSets = 1,
            sets = listOf(
                WorkoutSetEntity(
                    sessionExerciseId = 0, setNumber = 1, durationSeconds = 1200, distanceKm = 8.0,
                    cardioActivityType = CardioActivityType.CYCLING.name, isCompleted = true
                )
            )
        )
        val untaggedOther = buildSession(
            sessionId = 13, epochDay = d4, exerciseId = "walk_jog", exerciseName = "Walk/Jog",
            equipmentUsed = "Treadmill / Track", targetSets = 1,
            sets = listOf(
                WorkoutSetEntity(
                    sessionExerciseId = 0, setNumber = 1, durationSeconds = 900, distanceKm = 1.5,
                    cardioActivityType = CardioActivityType.OTHER.name, isCompleted = true
                )
            )
        )
        val runWithDist = buildSession(
            sessionId = 12, epochDay = d3, exerciseId = "walk_jog", exerciseName = "Walk/Jog",
            equipmentUsed = "Treadmill / Track", targetSets = 1,
            sets = listOf(
                WorkoutSetEntity(
                    sessionExerciseId = 0, setNumber = 1, durationSeconds = 720, distanceKm = 2.0,
                    cardioActivityType = CardioActivityType.RUNNING.name, isCompleted = true
                )
            )
        )
        val extraMeasurementWalk = BodyMeasurementEntity(
            id = 1, dateEpochDay = d3, cardioDurationMin = 15.0, cardioDistanceKm = 1.0,
            cardioActivityType = CardioActivityType.WALKING.name
        )
        val extraMeasurementUntagged = BodyMeasurementEntity(
            id = 2, dateEpochDay = d4, cardioDurationMin = 10.0, cardioDistanceKm = 1.0,
            cardioActivityType = null
        )

        val fitness = AnalyticsEngine.computeFitnessAnalytics(
            measurements = listOf(extraMeasurementWalk, extraMeasurementUntagged),
            allSessions = listOf(walkWithDist, bikeWithDist, untaggedOther, runWithDist)
        )

        // Total cardio includes all cardio time (30 + 20 + 15 + 12 + 15 + 10 = 102 min) and distance (2.5 + 8 + 1.5 + 2 + 1 + 1 = 16 km)
        assertEquals(102.0, fitness.totalCardioMinutes, 0.01)
        assertEquals(16.0, fitness.totalCardioDistanceKm, 0.01)
        // Average RUN pace uses ONLY explicit RUNNING records with distance & duration: 12 min / 2.0 km = 6.0 min/km
        assertNotNull(fitness.averageRunPaceMinPerKm)
        assertEquals(6.0, fitness.averageRunPaceMinPerKm!!, 0.01)
    }

    @Test
    fun progression_assistedPullUpRespectsLowReadinessMissingRirAndRepeatedRegression() {
        val d1 = LocalDate.of(2026, 12, 1).toEpochDay()
        val d2 = LocalDate.of(2026, 12, 5).toEpochDay()
        val d3 = LocalDate.of(2026, 12, 9).toEpochDay()

        val s1Ready = buildSession(
            sessionId = 1, epochDay = d1, exerciseId = "assisted_pull_up", exerciseName = "Assisted Pull-Up",
            equipmentUsed = "Assisted Pull-Up / Dip Machine", targetRepMin = 6, targetRepMax = 10,
            sets = listOf(
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 1, weightKg = 25.0, reps = 10, rir = 2, isCompleted = true),
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 2, weightKg = 25.0, reps = 10, rir = 2, isCompleted = true)
            )
        )
        val s2Ready = buildSession(
            sessionId = 2, epochDay = d2, exerciseId = "assisted_pull_up", exerciseName = "Assisted Pull-Up",
            equipmentUsed = "Assisted Pull-Up / Dip Machine", targetRepMin = 6, targetRepMax = 10,
            sets = listOf(
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 1, weightKg = 25.0, reps = 10, rir = 2, isCompleted = true),
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 2, weightKg = 25.0, reps = 10, rir = 2, isCompleted = true)
            )
        )

        // 1. Low recent readiness MUST hold assistance instead of making exercise harder
        val lowReadiness = listOf(
            ReadinessCheckInEntity(id = 1, dateEpochDay = d2, energyLevel = 3, sleepHours = 5.0, sleepQuality = 4, stressLevel = 8)
        )
        val lowRecProg = ProgressionEngine.evaluateExercise(
            "assisted_pull_up", "Assisted Pull-Up / Dip Machine", listOf(s1Ready, s2Ready), lowReadiness, asOfEpochDay = d2
        )
        assertEquals(ProgressionSignal.FATIGUE_CAUTION, lowRecProg.signal)
        assertEquals(25.0, lowRecProg.suggestedNextWeightKg!!, 0.01)

        // 2. Missing RIR MUST NOT reduce counterweight assistance
        val s2MissingRir = buildSession(
            sessionId = 20, epochDay = d2, exerciseId = "assisted_pull_up", exerciseName = "Assisted Pull-Up",
            equipmentUsed = "Assisted Pull-Up / Dip Machine", targetRepMin = 6, targetRepMax = 10,
            sets = listOf(
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 1, weightKg = 25.0, reps = 10, rir = null, isCompleted = true),
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 2, weightKg = 25.0, reps = 10, rir = null, isCompleted = true)
            )
        )
        val missingRirProg = ProgressionEngine.evaluateExercise(
            "assisted_pull_up", "Assisted Pull-Up / Dip Machine", listOf(s1Ready, s2MissingRir), emptyList(), asOfEpochDay = d2
        )
        assertEquals(ProgressionSignal.PROGRESS_REPS, missingRirProg.signal)
        assertEquals(25.0, missingRirProg.suggestedNextWeightKg!!, 0.01)
        assertTrue(missingRirProg.recommendation.contains("RIR", ignoreCase = true))

        // 3. Three consecutive declining sessions at same assistance -> REPEATED_REGRESSION
        val r1 = buildSession(
            sessionId = 31, epochDay = d1, exerciseId = "assisted_pull_up", exerciseName = "Assisted Pull-Up",
            equipmentUsed = "Assisted Pull-Up / Dip Machine", targetRepMin = 6, targetRepMax = 10,
            sets = listOf(
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 1, weightKg = 25.0, reps = 9, rir = 2, isCompleted = true),
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 2, weightKg = 25.0, reps = 9, rir = 2, isCompleted = true)
            )
        )
        val r2 = buildSession(
            sessionId = 32, epochDay = d2, exerciseId = "assisted_pull_up", exerciseName = "Assisted Pull-Up",
            equipmentUsed = "Assisted Pull-Up / Dip Machine", targetRepMin = 6, targetRepMax = 10,
            sets = listOf(
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 1, weightKg = 25.0, reps = 8, rir = 2, isCompleted = true),
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 2, weightKg = 25.0, reps = 8, rir = 2, isCompleted = true)
            )
        )
        val r3 = buildSession(
            sessionId = 33, epochDay = d3, exerciseId = "assisted_pull_up", exerciseName = "Assisted Pull-Up",
            equipmentUsed = "Assisted Pull-Up / Dip Machine", targetRepMin = 6, targetRepMax = 10,
            sets = listOf(
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 1, weightKg = 25.0, reps = 6, rir = 1, isCompleted = true),
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 2, weightKg = 25.0, reps = 6, rir = 1, isCompleted = true)
            )
        )
        val regProg = ProgressionEngine.evaluateExercise(
            "assisted_pull_up", "Assisted Pull-Up / Dip Machine", listOf(r1, r2, r3), emptyList(), asOfEpochDay = d3
        )
        assertEquals(ProgressionSignal.REPEATED_REGRESSION, regProg.signal)

        // 4. Planned reduction in assistance (25 kg x 10 -> 22.5 kg x 8) is harder, NOT regression
        val sHarder = buildSession(
            sessionId = 40, epochDay = d2, exerciseId = "assisted_pull_up", exerciseName = "Assisted Pull-Up",
            equipmentUsed = "Assisted Pull-Up / Dip Machine", targetRepMin = 6, targetRepMax = 10,
            sets = listOf(
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 1, weightKg = 22.5, reps = 8, rir = 2, isCompleted = true),
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 2, weightKg = 22.5, reps = 8, rir = 2, isCompleted = true)
            )
        )
        val harderProg = ProgressionEngine.evaluateExercise(
            "assisted_pull_up", "Assisted Pull-Up / Dip Machine", listOf(s1Ready, sHarder), emptyList(), asOfEpochDay = d2
        )
        assertEquals(ProgressionSignal.PROGRESS_REPS, harderProg.signal)
    }

    @Test
    fun progression_mixedWeightDropSetWithRirDoesNotMaskMissingRirOnTopSet() {
        val d1 = LocalDate.of(2026, 12, 1).toEpochDay()
        val d2 = LocalDate.of(2026, 12, 5).toEpochDay()
        val s1 = buildSession(
            sessionId = 1, epochDay = d1, exerciseId = "leg_press", exerciseName = "Leg Press",
            equipmentUsed = "Leg Press Machine", targetSets = 2, targetRepMin = 8, targetRepMax = 12,
            sets = listOf(
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 1, weightKg = 60.0, reps = 12, rir = 2, isCompleted = true),
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 2, weightKg = 60.0, reps = 12, rir = 2, isCompleted = true)
            )
        )
        // Top working sets at 60 kg have NO RIR, while a lighter 40 kg back-off set has RIR 0
        val s2 = buildSession(
            sessionId = 2, epochDay = d2, exerciseId = "leg_press", exerciseName = "Leg Press",
            equipmentUsed = "Leg Press Machine", targetSets = 2, targetRepMin = 8, targetRepMax = 12,
            sets = listOf(
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 1, weightKg = 60.0, reps = 12, rir = null, isCompleted = true),
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 2, weightKg = 60.0, reps = 12, rir = null, isCompleted = true),
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 3, weightKg = 40.0, reps = 12, rir = 0, isCompleted = true)
            )
        )
        val prog = ProgressionEngine.evaluateExercise(
            "leg_press", "Leg Press Machine", listOf(s1, s2), emptyList(), asOfEpochDay = d2
        )
        assertEquals(ProgressionSignal.PROGRESS_REPS, prog.signal)
        assertEquals(60.0, prog.suggestedNextWeightKg!!, 0.01)
        assertTrue(
            "Missing RIR on top working sets should prompt recording RIR, not misreport close-to-failure",
            prog.recommendation.contains("record RIR", ignoreCase = true)
        )
    }

    @Test
    fun progression_readinessWindowRespectsAsOfBoundAndIncludesFreshTodayCheckIn() {
        val d1 = LocalDate.of(2026, 12, 1).toEpochDay()
        val d2 = LocalDate.of(2026, 12, 5).toEpochDay()
        val today = LocalDate.of(2026, 12, 7).toEpochDay()
        val sessions = listOf(
            buildSession(
                sessionId = 1, epochDay = d1, exerciseId = "leg_press", exerciseName = "Leg Press",
                equipmentUsed = "Leg Press Machine",
                sets = listOf(
                    WorkoutSetEntity(sessionExerciseId = 0, setNumber = 1, weightKg = 60.0, reps = 12, rir = 2, isCompleted = true),
                    WorkoutSetEntity(sessionExerciseId = 0, setNumber = 2, weightKg = 60.0, reps = 12, rir = 2, isCompleted = true)
                )
            ),
            buildSession(
                sessionId = 2, epochDay = d2, exerciseId = "leg_press", exerciseName = "Leg Press",
                equipmentUsed = "Leg Press Machine",
                sets = listOf(
                    WorkoutSetEntity(sessionExerciseId = 0, setNumber = 1, weightKg = 60.0, reps = 12, rir = 2, isCompleted = true),
                    WorkoutSetEntity(sessionExerciseId = 0, setNumber = 2, weightKg = 60.0, reps = 12, rir = 2, isCompleted = true)
                )
            )
        )

        // Fresh check-in logged TODAY (after latest session d2) must hold load progression
        val freshLow = listOf(
            ReadinessCheckInEntity(id = 1, dateEpochDay = today, energyLevel = 3, sleepHours = 4.5, sleepQuality = 3, stressLevel = 8)
        )
        val heldByToday = ProgressionEngine.evaluateExercise(
            "leg_press", "Leg Press Machine", sessions, freshLow, asOfEpochDay = today
        )
        assertEquals(ProgressionSignal.FATIGUE_CAUTION, heldByToday.signal)

        // Stale low check-in from 3 weeks ago must NOT block progression today
        val staleLow = listOf(
            ReadinessCheckInEntity(id = 2, dateEpochDay = LocalDate.of(2026, 11, 15).toEpochDay(), energyLevel = 2, sleepHours = 4.0, sleepQuality = 2, stressLevel = 9)
        )
        val ignoresStale = ProgressionEngine.evaluateExercise(
            "leg_press", "Leg Press Machine", sessions, staleLow, asOfEpochDay = today
        )
        assertEquals(ProgressionSignal.PROGRESS_LOAD, ignoresStale.signal)
    }

    @Test
    fun adherence_activeBlockIsolationIgnoresArchivedBlocksAndFutureSessions() {
        val today = LocalDate.of(2026, 12, 10).toEpochDay()
        val archivedDone = buildSession(
            sessionId = 1, epochDay = LocalDate.of(2026, 11, 10).toEpochDay(),
            exerciseId = "leg_press", exerciseName = "Leg Press", equipmentUsed = "Leg Press Machine",
            sets = listOf(WorkoutSetEntity(sessionExerciseId = 0, setNumber = 1, weightKg = 60.0, reps = 10, isCompleted = true)),
            status = WorkoutStatus.COMPLETED
        )
        val activeCompleted = buildSession(
            sessionId = 2, epochDay = LocalDate.of(2026, 12, 8).toEpochDay(),
            exerciseId = "leg_press", exerciseName = "Leg Press", equipmentUsed = "Leg Press Machine",
            sets = listOf(WorkoutSetEntity(sessionExerciseId = 0, setNumber = 1, weightKg = 62.5, reps = 10, isCompleted = true)),
            status = WorkoutStatus.COMPLETED
        ).let { it.copy(session = it.session.copy(blockId = 2)) }
        val activeDuePlanned = buildSession(
            sessionId = 3, epochDay = today,
            exerciseId = "leg_press", exerciseName = "Leg Press", equipmentUsed = "Leg Press Machine",
            sets = emptyList(), status = WorkoutStatus.PLANNED
        ).let { it.copy(session = it.session.copy(blockId = 2)) }
        val activeFuturePlanned = buildSession(
            sessionId = 4, epochDay = LocalDate.of(2026, 12, 20).toEpochDay(),
            exerciseId = "leg_press", exerciseName = "Leg Press", equipmentUsed = "Leg Press Machine",
            sets = emptyList(), status = WorkoutStatus.PLANNED
        ).let { it.copy(session = it.session.copy(blockId = 2)) }

        val all = listOf(archivedDone, activeCompleted, activeDuePlanned, activeFuturePlanned)
        val activeBlockOnly = all.filter { it.session.blockId == 2L }
        val adherence = AnalyticsEngine.computeAdherence(activeBlockOnly, asOfEpochDay = today)

        assertEquals(1, adherence.completedSessions)
        assertEquals(2, adherence.dueSessions)
        assertEquals(50.0, adherence.adherencePercent, 0.01)
    }

    // -------------------------------------------------------------------------
    // Code Review Sprint: Bodyweight/Timed Progression, Strict Substitutions,
    // Squat/1.6k/5k Trends, and Current Calendar Month
    // -------------------------------------------------------------------------

    @Test
    fun progression_bodyweightExercisesProgressRepsHoldOnMissingRirLowReadinessAndDetectRegression() {
        val d1 = LocalDate.of(2027, 1, 4).toEpochDay()
        val d2 = LocalDate.of(2027, 1, 8).toEpochDay()
        val d3 = LocalDate.of(2027, 1, 12).toEpochDay()

        // 1. Push-ups: single qualifying top-rep session -> hold 1 session to confirm
        val push1 = buildSession(
            sessionId = 1, epochDay = d1, exerciseId = "push_ups", exerciseName = "Push-Ups",
            equipmentUsed = "Floor Mat & Open Bodyweight Space", targetSets = 3, targetRepMin = 8, targetRepMax = 15,
            sets = listOf(
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 1, weightKg = null, reps = 15, rir = 2, isCompleted = true),
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 2, weightKg = null, reps = 15, rir = 2, isCompleted = true),
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 3, weightKg = null, reps = 15, rir = 2, isCompleted = true)
            )
        )
        val pushSingle = ProgressionEngine.evaluateExercise("push_ups", "Floor Mat & Open Bodyweight Space", listOf(push1), emptyList(), asOfEpochDay = d1)
        assertEquals(ProgressionSignal.PROGRESS_REPS, pushSingle.signal)

        // 2. Push-ups: 2 consecutive qualifying sessions with verified RIR -> PROGRESS_LOAD (harder variation / external load)
        val push2 = buildSession(
            sessionId = 2, epochDay = d2, exerciseId = "push_ups", exerciseName = "Push-Ups",
            equipmentUsed = "Floor Mat & Open Bodyweight Space", targetSets = 3, targetRepMin = 8, targetRepMax = 15,
            sets = listOf(
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 1, weightKg = null, reps = 15, rir = 2, isCompleted = true),
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 2, weightKg = null, reps = 15, rir = 2, isCompleted = true),
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 3, weightKg = null, reps = 16, rir = 2, isCompleted = true)
            )
        )
        val pushConfirmed = ProgressionEngine.evaluateExercise("push_ups", "Floor Mat & Open Bodyweight Space", listOf(push1, push2), emptyList(), asOfEpochDay = d2)
        assertEquals(ProgressionSignal.PROGRESS_LOAD, pushConfirmed.signal)
        assertTrue(pushConfirmed.recommendation.contains("variation", ignoreCase = true))

        // 3. Bodyweight Squat: missing RIR must NEVER advance difficulty
        val sqMissingRir = buildSession(
            sessionId = 3, epochDay = d2, exerciseId = "bodyweight_squat", exerciseName = "Bodyweight Squat",
            equipmentUsed = "Floor Mat & Open Bodyweight Space", targetSets = 2, targetRepMin = 12, targetRepMax = 20,
            sets = listOf(
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 1, weightKg = null, reps = 20, rir = null, isCompleted = true),
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 2, weightKg = null, reps = 20, rir = null, isCompleted = true)
            )
        )
        val sqMissingRes = ProgressionEngine.evaluateExercise("bodyweight_squat", "Floor Mat & Open Bodyweight Space", listOf(sqMissingRir), emptyList(), asOfEpochDay = d2)
        assertEquals(ProgressionSignal.PROGRESS_REPS, sqMissingRes.signal)
        assertTrue(sqMissingRes.recommendation.contains("RIR", ignoreCase = true))

        // 4. Low readiness blocks bodyweight progression
        val lowReadiness = listOf(
            ReadinessCheckInEntity(id = 1, dateEpochDay = d2, energyLevel = 3, sleepHours = 5.0, sleepQuality = 4, stressLevel = 8)
        )
        val pushHeldLowRec = ProgressionEngine.evaluateExercise("push_ups", "Floor Mat & Open Bodyweight Space", listOf(push1, push2), lowReadiness, asOfEpochDay = d2)
        assertEquals(ProgressionSignal.FATIGUE_CAUTION, pushHeldLowRec.signal)

        // 5. Bodyweight Pull-Up: 3 consecutive declining sessions -> REPEATED_REGRESSION
        val pu1 = buildSession(
            sessionId = 10, epochDay = d1, exerciseId = "pull_ups", exerciseName = "Bodyweight Pull-Up",
            equipmentUsed = "Overhead Pull-Up Bar", targetSets = 2, targetRepMin = 4, targetRepMax = 8,
            sets = listOf(
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 1, weightKg = null, reps = 7, rir = 2, isCompleted = true),
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 2, weightKg = null, reps = 7, rir = 2, isCompleted = true)
            )
        )
        val pu2 = buildSession(
            sessionId = 11, epochDay = d2, exerciseId = "pull_ups", exerciseName = "Bodyweight Pull-Up",
            equipmentUsed = "Overhead Pull-Up Bar", targetSets = 2, targetRepMin = 4, targetRepMax = 8,
            sets = listOf(
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 1, weightKg = null, reps = 6, rir = 1, isCompleted = true),
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 2, weightKg = null, reps = 6, rir = 1, isCompleted = true)
            )
        )
        val pu3 = buildSession(
            sessionId = 12, epochDay = d3, exerciseId = "pull_ups", exerciseName = "Bodyweight Pull-Up",
            equipmentUsed = "Overhead Pull-Up Bar", targetSets = 2, targetRepMin = 4, targetRepMax = 8,
            sets = listOf(
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 1, weightKg = null, reps = 5, rir = 1, isCompleted = true),
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 2, weightKg = null, reps = 4, rir = 0, isCompleted = true)
            )
        )
        val puNormalDip = ProgressionEngine.evaluateExercise("pull_ups", "Overhead Pull-Up Bar", listOf(pu1, pu2), emptyList(), asOfEpochDay = d2)
        assertEquals(ProgressionSignal.MAINTAIN_NORMAL_VARIATION, puNormalDip.signal)

        val puReg = ProgressionEngine.evaluateExercise("pull_ups", "Overhead Pull-Up Bar", listOf(pu1, pu2, pu3), emptyList(), asOfEpochDay = d3)
        assertEquals(ProgressionSignal.REPEATED_REGRESSION, puReg.signal)
    }

    @Test
    fun progression_timedExercisesProgressHoldsCarriesAndCardioSeparately() {
        val d1 = LocalDate.of(2027, 1, 4).toEpochDay()
        val d2 = LocalDate.of(2027, 1, 8).toEpochDay()
        val d3 = LocalDate.of(2027, 1, 12).toEpochDay()

        // 1. Front Plank (seconds-based): 1 session at 45s -> confirm next session; 2 sessions at 45s -> PROGRESS_LOAD
        val plank1 = buildSession(
            sessionId = 20, epochDay = d1, exerciseId = "front_plank", exerciseName = "Front Plank",
            equipmentUsed = "Floor Mat & Open Bodyweight Space", targetSets = 2, targetRepMin = 25, targetRepMax = 45,
            sets = listOf(
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 1, weightKg = null, reps = null, durationSeconds = 45, isCompleted = true),
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 2, weightKg = null, reps = null, durationSeconds = 45, isCompleted = true)
            )
        )
        val plank2 = buildSession(
            sessionId = 21, epochDay = d2, exerciseId = "front_plank", exerciseName = "Front Plank",
            equipmentUsed = "Floor Mat & Open Bodyweight Space", targetSets = 2, targetRepMin = 25, targetRepMax = 45,
            sets = listOf(
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 1, weightKg = null, reps = null, durationSeconds = 45, isCompleted = true),
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 2, weightKg = null, reps = null, durationSeconds = 50, isCompleted = true)
            )
        )

        val plankSingle = ProgressionEngine.evaluateExercise("front_plank", "Floor Mat & Open Bodyweight Space", listOf(plank1), emptyList(), asOfEpochDay = d1)
        assertEquals(ProgressionSignal.PROGRESS_REPS, plankSingle.signal)

        val plankDouble = ProgressionEngine.evaluateExercise("front_plank", "Floor Mat & Open Bodyweight Space", listOf(plank1, plank2), emptyList(), asOfEpochDay = d2)
        assertEquals(ProgressionSignal.PROGRESS_LOAD, plankDouble.signal)
        assertTrue(plankDouble.recommendation.contains("+5–10s"))

        // Low readiness holds plank progression
        val lowReadiness = listOf(
            ReadinessCheckInEntity(id = 1, dateEpochDay = d2, energyLevel = 3, sleepHours = 5.0, sleepQuality = 4, stressLevel = 8)
        )
        val plankLowRec = ProgressionEngine.evaluateExercise("front_plank", "Floor Mat & Open Bodyweight Space", listOf(plank1, plank2), lowReadiness, asOfEpochDay = d2)
        assertEquals(ProgressionSignal.FATIGUE_CAUTION, plankLowRec.signal)

        // 3 consecutive declining plank holds -> REPEATED_REGRESSION
        val pDrop1 = buildSession(
            sessionId = 22, epochDay = d1, exerciseId = "front_plank", exerciseName = "Front Plank",
            equipmentUsed = "Floor Mat & Open Bodyweight Space", targetSets = 2, targetRepMin = 25, targetRepMax = 45,
            sets = listOf(
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 1, durationSeconds = 40, isCompleted = true),
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 2, durationSeconds = 40, isCompleted = true)
            )
        )
        val pDrop2 = buildSession(
            sessionId = 23, epochDay = d2, exerciseId = "front_plank", exerciseName = "Front Plank",
            equipmentUsed = "Floor Mat & Open Bodyweight Space", targetSets = 2, targetRepMin = 25, targetRepMax = 45,
            sets = listOf(
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 1, durationSeconds = 35, isCompleted = true),
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 2, durationSeconds = 35, isCompleted = true)
            )
        )
        val pDrop3 = buildSession(
            sessionId = 24, epochDay = d3, exerciseId = "front_plank", exerciseName = "Front Plank",
            equipmentUsed = "Floor Mat & Open Bodyweight Space", targetSets = 2, targetRepMin = 25, targetRepMax = 45,
            sets = listOf(
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 1, durationSeconds = 28, isCompleted = true),
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 2, durationSeconds = 28, isCompleted = true)
            )
        )
        val plankReg = ProgressionEngine.evaluateExercise("front_plank", "Floor Mat & Open Bodyweight Space", listOf(pDrop1, pDrop2, pDrop3), emptyList(), asOfEpochDay = d3)
        assertEquals(ProgressionSignal.REPEATED_REGRESSION, plankReg.signal)

        // 2. Minute-based cardio (Walk/Jog): 2 consecutive 20-min sessions -> PROGRESS_LOAD (+2 min)
        val cardio1 = buildSession(
            sessionId = 30, epochDay = d1, exerciseId = "walk_jog", exerciseName = "Walk/Jog",
            equipmentUsed = "Treadmill / Track", targetSets = 1, targetRepMin = 12, targetRepMax = 20,
            sets = listOf(
                WorkoutSetEntity(
                    sessionExerciseId = 0, setNumber = 1, durationSeconds = 1200, distanceKm = 3.0,
                    cardioActivityType = CardioActivityType.RUNNING.name, isCompleted = true
                )
            )
        )
        val cardio2 = buildSession(
            sessionId = 31, epochDay = d2, exerciseId = "walk_jog", exerciseName = "Walk/Jog",
            equipmentUsed = "Treadmill / Track", targetSets = 1, targetRepMin = 12, targetRepMax = 20,
            sets = listOf(
                WorkoutSetEntity(
                    sessionExerciseId = 0, setNumber = 1, durationSeconds = 1200, distanceKm = 3.1,
                    cardioActivityType = CardioActivityType.RUNNING.name, isCompleted = true
                )
            )
        )
        val cardioProg = ProgressionEngine.evaluateExercise("walk_jog", "Treadmill / Track", listOf(cardio1, cardio2), emptyList(), asOfEpochDay = d2)
        assertEquals(ProgressionSignal.PROGRESS_LOAD, cardioProg.signal)
        assertTrue(cardioProg.recommendation.contains("+2 min"))
    }

    @Test
    fun substitutionEngine_strictlyEnforcesMovementPatternEquipmentAndNormalizedRestrictions() {
        // 1. Even if similarExerciseIdsCsv mentions cross-pattern exercises, ONLY exact movementPattern is allowed
        val legPress = exerciseMap["leg_press"]!! // similarExerciseIdsCsv contains dumbbell_split_squat (SINGLE_LEG)
        val squatAlts = ExerciseSubstitutionEngine.suggestAlternatives(
            currentExercise = legPress,
            allExercises = SeedExercises.all,
            equipmentInventory = SeedData.defaultEquipment,
            profile = UserProfileEntity()
        )
        assertTrue(squatAlts.isNotEmpty())
        assertTrue(
            "Every substitute MUST strictly match movementPattern=${legPress.movementPattern}",
            squatAlts.all { it.exercise.movementPattern == legPress.movementPattern }
        )
        assertTrue(squatAlts.none { it.exercise.id == "dumbbell_split_squat" })

        // 2. When available same-pattern alternatives exist, unavailable equipment is excluded
        val noBarbellOrSmith = SeedData.defaultEquipment.map {
            if (it.id in setOf("eq_barbell_rack", "eq_smith_machine")) it.copy(isAvailable = false) else it
        }
        val availableSquatAlts = ExerciseSubstitutionEngine.suggestAlternatives(
            currentExercise = legPress,
            allExercises = SeedExercises.all,
            equipmentInventory = noBarbellOrSmith,
            profile = UserProfileEntity()
        )
        assertTrue(availableSquatAlts.isNotEmpty())
        assertTrue("Unavailable equipment must be filtered out when available options exist", availableSquatAlts.all { it.equipmentAvailable })
        assertTrue(availableSquatAlts.any { it.exercise.id == "bodyweight_squat" })
        assertTrue(availableSquatAlts.none { it.exercise.id == "barbell_back_squat" })

        // 3. Normalized exercisesToAvoid excludes hyphen/underscore/plural variants
        val chestPress = exerciseMap["machine_chest_press"]!!
        val restrictedProfile = UserProfileEntity(exercisesToAvoid = "push-up, dumbbell_bench_press")
        val restrictedAlts = ExerciseSubstitutionEngine.suggestAlternatives(
            currentExercise = chestPress,
            allExercises = SeedExercises.all,
            equipmentInventory = SeedData.defaultEquipment,
            profile = restrictedProfile
        )
        assertTrue(restrictedAlts.none { it.exercise.id == "push_ups" })
        assertTrue(restrictedAlts.none { it.exercise.id == "dumbbell_bench_press" })
        assertTrue(restrictedAlts.any { it.exercise.id == "incline_dumbbell_press" })

        // 4. Every MovementPattern in SeedExercises has at least 2 exercises for safe same-pattern swaps
        val byPattern = SeedExercises.all.groupBy { it.movementPattern }
        for (pattern in MovementPattern.entries) {
            val count = byPattern[pattern.name]?.size ?: 0
            assertTrue("MovementPattern ${pattern.name} should have >= 2 exercises (found $count)", count >= 2)
        }
    }

    @Test
    fun fitnessAnalytics_buildsSquat1600mAnd5kRunTrendsInChronologicalOrder() {
        val d1 = LocalDate.of(2027, 1, 1).toEpochDay()
        val d2 = LocalDate.of(2027, 1, 15).toEpochDay()
        val d3 = LocalDate.of(2027, 2, 1).toEpochDay()

        // Intentionally unsorted input
        val measurements = listOf(
            BodyMeasurementEntity(id = 3, dateEpochDay = d3, maxSquats = 65, run1600mSeconds = 405, run5kSeconds = 1560),
            BodyMeasurementEntity(id = 1, dateEpochDay = d1, maxSquats = 40, run1600mSeconds = 450, run5kSeconds = 1740),
            BodyMeasurementEntity(id = 2, dateEpochDay = d2, maxSquats = 52, run1600mSeconds = 420, run5kSeconds = 1650)
        )

        val fitness = AnalyticsEngine.computeFitnessAnalytics(measurements, emptyList())

        assertEquals(listOf(40.0, 52.0, 65.0), fitness.squatPoints.map { it.value })
        assertEquals(listOf(7.5, 7.0, 6.75), fitness.run1600mPoints.map { it.value })
        assertEquals(listOf(29.0, 27.5, 26.0), fitness.run5kPoints.map { it.value })
        assertEquals(65, fitness.latestSquats)
        assertEquals(405, fitness.latestRun1600mSec)
        assertEquals(1560, fitness.latestRun5kSec)
    }

    @Test
    fun calendarInitialMonth_matchesCurrentClockMonth() {
        val julyClock = Clock.fixed(Instant.parse("2026-07-15T10:00:00Z"), ZoneOffset.UTC)
        assertEquals(YearMonth.of(2026, 7), currentCalendarMonth(julyClock))
        assertEquals(LocalDate.of(2026, 7, 15), currentCalendarDate(julyClock))

        val febClock = Clock.fixed(Instant.parse("2027-02-03T18:30:00Z"), ZoneOffset.UTC)
        assertEquals(YearMonth.of(2027, 2), currentCalendarMonth(febClock))
        assertEquals(LocalDate.of(2027, 2, 3), currentCalendarDate(febClock))
    }
}
