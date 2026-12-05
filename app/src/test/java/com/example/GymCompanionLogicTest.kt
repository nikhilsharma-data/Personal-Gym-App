package com.example

import com.example.data.local.*
import com.example.data.model.MovementPattern
import com.example.data.model.MuscleGroup
import com.example.data.model.ProgressionSignal
import com.example.data.model.WorkoutStatus
import com.example.domain.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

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
    fun fitnessAnalytics_runPaceExcludesStationaryBikeAndDistancelessCardio() {
        val d1 = LocalDate.of(2026, 12, 1).toEpochDay()
        val d2 = LocalDate.of(2026, 12, 3).toEpochDay()
        val d3 = LocalDate.of(2026, 12, 5).toEpochDay()

        val walkNoDist = buildSession(
            sessionId = 10, epochDay = d1, exerciseId = "walk_jog", exerciseName = "Walk/Jog",
            equipmentUsed = "Treadmill / Track", targetSets = 1,
            sets = listOf(
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 1, durationSeconds = 1440, distanceKm = null, isCompleted = true)
            )
        )
        val bikeWithDist = buildSession(
            sessionId = 11, epochDay = d2, exerciseId = "stationary_bike", exerciseName = "Stationary Bike",
            equipmentUsed = "Stationary Bike", targetSets = 1,
            sets = listOf(
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 1, durationSeconds = 1200, distanceKm = 8.0, isCompleted = true)
            )
        )
        val runWithDist = buildSession(
            sessionId = 12, epochDay = d3, exerciseId = "walk_jog", exerciseName = "Walk/Jog",
            equipmentUsed = "Treadmill / Track", targetSets = 1,
            sets = listOf(
                WorkoutSetEntity(sessionExerciseId = 0, setNumber = 1, durationSeconds = 720, distanceKm = 2.0, isCompleted = true)
            )
        )
        val extraMeasurementNoDist = BodyMeasurementEntity(
            id = 1, dateEpochDay = d3, cardioDurationMin = 15.0, cardioDistanceKm = null
        )

        val fitness = AnalyticsEngine.computeFitnessAnalytics(
            measurements = listOf(extraMeasurementNoDist),
            allSessions = listOf(walkNoDist, bikeWithDist, runWithDist)
        )

        // Total cardio includes all cardio time (24 + 20 + 12 + 15 = 71 min) and all distance (8 + 2 = 10 km)
        assertEquals(71.0, fitness.totalCardioMinutes, 0.01)
        assertEquals(10.0, fitness.totalCardioDistanceKm, 0.01)
        // Average RUN pace uses ONLY paired non-cycling run duration & distance: 12 min / 2.0 km = 6.0 min/km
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
}
