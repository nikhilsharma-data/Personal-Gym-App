package com.example.domain

import com.example.data.local.BodyMeasurementEntity
import com.example.data.local.ExerciseEntity
import com.example.data.local.SessionExerciseEntity
import com.example.data.local.WorkoutSessionEntity
import com.example.data.local.WorkoutSetEntity
import com.example.data.model.MovementPattern
import com.example.data.model.MuscleGroup
import com.example.data.model.WorkoutStatus
import java.time.LocalDate
import kotlin.math.roundToInt

data class ExerciseWithSets(
    val sessionExercise: SessionExerciseEntity,
    val sets: List<WorkoutSetEntity>,
    val libraryExercise: ExerciseEntity?
)

data class SessionWithDetails(
    val session: WorkoutSessionEntity,
    val exercises: List<ExerciseWithSets>
)

data class ExercisePerformancePoint(
    val epochDay: Long,
    val sessionTitle: String,
    val equipmentUsed: String,
    val topWeightKg: Double?,
    val totalReps: Int,
    val totalVolumeKg: Double?,
    val estimated1RmKg: Double?,
    val avgRir: Double?
)

data class ExerciseAnalytics(
    val exerciseId: String,
    val exerciseName: String,
    val equipmentGroups: List<String>,
    val totalSessionsCompleted: Int,
    val totalPlannedOccurrences: Int,
    val consistencyPercent: Double,
    val totalSets: Int,
    val totalReps: Int,
    val totalVolumeKg: Double?, // Null if no sets have recorded weights
    val setsWithRecordedWeight: Int,
    val setsWithoutRecordedWeight: Int,
    val bestSetSummary: String,
    val bestEstimated1RmKg: Double?,
    val estimated1RmFormulaNote: String,
    val loadTrendSummary: String,
    val repTrendSummary: String,
    val historyPoints: List<ExercisePerformancePoint>
)

data class MuscleVolumeMetric(
    val muscle: MuscleGroup,
    val directSets: Int,
    val fractionalSets: Double,
    val totalReps: Int,
    val volumeLoadKg: Double?,
    val weeklyFrequency: Int
)

data class WeeklyVolumeAnalytics(
    val weekLabel: String,
    val muscleMetrics: List<MuscleVolumeMetric>,
    val pushSets: Int,
    val pullSets: Int,
    val pushPullRatioText: String,
    val lowerPatternSets: Map<MovementPattern, Int>,
    val balanceObservations: List<String>
)

data class WorkoutSummaryMetrics(
    val sessionId: Long,
    val durationMinutes: Int?,
    val exercisesCompleted: Int,
    val totalExercises: Int,
    val setsCompleted: Int,
    val recordedVolumeKg: Double?,
    val unrecordedWeightSets: Int,
    val avgRir: Double?,
    val completionRatePercent: Int,
    val comparisonWithPrevious: String
)

data class TrendPoint(
    val epochDay: Long,
    val value: Double
)

data class FitnessAnalytics(
    val weightPoints: List<TrendPoint>,
    val waistPoints: List<TrendPoint>,
    val pushUpPoints: List<TrendPoint>,
    val pullUpPoints: List<TrendPoint>,
    val squatPoints: List<TrendPoint>,
    val plankPoints: List<TrendPoint>,
    val totalCardioMinutes: Double,
    val totalCardioDistanceKm: Double,
    val averageRunPaceMinPerKm: Double?,
    val latestWeightKg: Double?,
    val latestWaistCm: Double?,
    val latestPushUps: Int?,
    val latestPullUps: Int?,
    val latestSquats: Int?,
    val latestPlankSec: Int?,
    val latestRun1600mSec: Int?,
    val latestRun5kSec: Int?
)

object AnalyticsEngine {

    /**
     * Deterministic Epley Estimated 1RM calculation.
     * Only computed for valid resistance sets: weightKg > 0 and reps in 1..12.
     * Clearly labeled as an estimate, never actual tested 1RM.
     */
    fun calculateEpley1Rm(weightKg: Double?, reps: Int?): Double? {
        if (weightKg == null || reps == null) return null
        if (weightKg <= 0.0 || reps !in 1..12) return null
        return if (reps == 1) weightKg else weightKg * (1.0 + reps / 30.0)
    }

    fun buildSessionDetails(
        sessions: List<WorkoutSessionEntity>,
        sessionExercises: List<SessionExerciseEntity>,
        sets: List<WorkoutSetEntity>,
        library: Map<String, ExerciseEntity>
    ): List<SessionWithDetails> {
        val setsByExercise = sets.groupBy { it.sessionExerciseId }
        val exercisesBySession = sessionExercises.groupBy { it.sessionId }
        return sessions.map { session ->
            val items = exercisesBySession[session.id].orEmpty()
                .sortedBy { it.orderIndex }
                .map { se ->
                    ExerciseWithSets(
                        sessionExercise = se,
                        sets = setsByExercise[se.id].orEmpty().sortedBy { it.setNumber },
                        libraryExercise = library[se.exerciseId]
                    )
                }
            SessionWithDetails(session, items)
        }
    }

    fun computeExerciseAnalytics(
        exerciseId: String,
        exerciseName: String,
        allSessions: List<SessionWithDetails>
    ): ExerciseAnalytics {
        val completedSessions = allSessions
            .filter { it.session.status == WorkoutStatus.COMPLETED.name }
            .sortedBy { it.session.scheduledDateEpochDay }

        val occurrences = completedSessions.flatMap { swd ->
            swd.exercises
                .filter { it.sessionExercise.exerciseId == exerciseId && !it.sessionExercise.isSkipped }
                .map { swd.session to it }
        }

        val plannedOccurrences = allSessions
            .filter { it.session.status != WorkoutStatus.PLANNED.name || it.session.scheduledDateEpochDay <= LocalDate.now().toEpochDay() }
            .count { swd -> swd.exercises.any { it.sessionExercise.exerciseId == exerciseId } }

        val workingSets = occurrences.flatMap { (_, ex) ->
            ex.sets.filter { !it.isWarmup && it.isCompleted }
        }

        val setsWithWeight = workingSets.filter { it.weightKg != null && it.weightKg > 0.0 }
        val setsWithoutWeight = workingSets.count { it.weightKg == null }
        val totalReps = workingSets.sumOf { it.reps ?: 0 }

        val totalVolume = if (setsWithWeight.isNotEmpty()) {
            setsWithWeight.sumOf { (it.weightKg ?: 0.0) * (it.reps ?: 0) }
        } else null

        val points = occurrences.map { (session, exWithSets) ->
            val validSets = exWithSets.sets.filter { !it.isWarmup && it.isCompleted }
            val topWeight = validSets.mapNotNull { it.weightKg }.maxOrNull()
            val sessionReps = validSets.sumOf { it.reps ?: 0 }
            val sessionVol = validSets
                .filter { it.weightKg != null && it.reps != null }
                .takeIf { it.isNotEmpty() }
                ?.sumOf { (it.weightKg ?: 0.0) * (it.reps ?: 0) }
            val bestE1rm = validSets.mapNotNull { calculateEpley1Rm(it.weightKg, it.reps) }.maxOrNull()
            val avgRir = validSets.mapNotNull { it.rir }.takeIf { it.isNotEmpty() }?.average()

            ExercisePerformancePoint(
                epochDay = session.scheduledDateEpochDay,
                sessionTitle = session.title,
                equipmentUsed = exWithSets.sessionExercise.equipmentUsed,
                topWeightKg = topWeight,
                totalReps = sessionReps,
                totalVolumeKg = sessionVol,
                estimated1RmKg = bestE1rm,
                avgRir = avgRir
            )
        }

        val equipmentGroups = occurrences.map { it.second.sessionExercise.equipmentUsed }.distinct()
        val bestWeightedSet = setsWithWeight.maxByOrNull { (it.weightKg ?: 0.0) * (1.0 + (it.reps ?: 0) / 30.0) }
        val bestRepSet = workingSets.maxByOrNull { it.reps ?: 0 }

        val bestSetSummary = when {
            bestWeightedSet != null -> "${formatKg(bestWeightedSet.weightKg!!)} kg × ${bestWeightedSet.reps ?: 0} reps"
            bestRepSet?.reps != null -> "Not recorded kg × ${bestRepSet.reps} reps"
            workingSets.any { it.durationSeconds != null } -> {
                val maxSec = workingSets.mapNotNull { it.durationSeconds }.maxOrNull() ?: 0
                formatDuration(maxSec)
            }
            else -> "Not enough data yet"
        }

        // Only calculate estimated 1RM when valid weighted sets (1-12 reps) exist on a single comparable equipment group
        val comparableEquipment = equipmentGroups.size <= 1
        val bestE1Rm = if (comparableEquipment) {
            points.mapNotNull { it.estimated1RmKg }.maxOrNull()
        } else null

        val e1RmNote = when {
            !comparableEquipment -> "Estimated 1RM not combined across different equipment (${equipmentGroups.joinToString(", ")}) because machine lever/pulley ratios are not equivalent."
            bestE1Rm != null -> "Epley estimate: weight × (1 + reps / 30), valid for 1–12 rep sets only. Estimates are directional trends, not tested true 1RM."
            else -> "Not enough valid weighted sets (1–12 reps) yet to estimate 1RM."
        }

        // Load trend strictly within same equipment
        val weightedPointsByEquipment = points.filter { it.topWeightKg != null }.groupBy { it.equipmentUsed }
        val primaryEqPoints = weightedPointsByEquipment.maxByOrNull { it.value.size }?.value.orEmpty()
        val loadTrend = when {
            primaryEqPoints.size < 2 -> "Not enough weighted sessions on the same equipment yet."
            else -> {
                val delta = (primaryEqPoints.last().topWeightKg!! - primaryEqPoints.first().topWeightKg!!)
                val sign = if (delta > 0) "+" else ""
                "${sign}${formatKg(delta)} kg on ${primaryEqPoints.first().equipmentUsed} across ${primaryEqPoints.size} sessions"
            }
        }

        val repTrend = when {
            points.size < 2 -> "Complete at least 2 sessions to establish a rep trend."
            else -> {
                val delta = points.last().totalReps - points.first().totalReps
                val sign = if (delta > 0) "+" else ""
                "${sign}$delta total reps (${points.first().totalReps} → ${points.last().totalReps})"
            }
        }

        val consistency = if (plannedOccurrences > 0) {
            (occurrences.size.toDouble() / plannedOccurrences.toDouble() * 100.0).coerceAtMost(100.0)
        } else 0.0

        return ExerciseAnalytics(
            exerciseId = exerciseId,
            exerciseName = exerciseName,
            equipmentGroups = equipmentGroups,
            totalSessionsCompleted = occurrences.size,
            totalPlannedOccurrences = plannedOccurrences,
            consistencyPercent = consistency,
            totalSets = workingSets.size,
            totalReps = totalReps,
            totalVolumeKg = totalVolume,
            setsWithRecordedWeight = setsWithWeight.size,
            setsWithoutRecordedWeight = setsWithoutWeight,
            bestSetSummary = bestSetSummary,
            bestEstimated1RmKg = bestE1Rm,
            estimated1RmFormulaNote = e1RmNote,
            loadTrendSummary = loadTrend,
            repTrendSummary = repTrend,
            historyPoints = points
        )
    }

    fun computeWeeklyVolume(
        sessions: List<SessionWithDetails>,
        weekLabel: String = "Current 7-Day / Active Week"
    ): WeeklyVolumeAnalytics {
        val completed = sessions.filter { it.session.status == WorkoutStatus.COMPLETED.name }
        val directSets = mutableMapOf<MuscleGroup, Int>()
        val fractionalSets = mutableMapOf<MuscleGroup, Double>()
        val repsMap = mutableMapOf<MuscleGroup, Int>()
        val volumeMap = mutableMapOf<MuscleGroup, Double>()
        val freqSessionIds = mutableMapOf<MuscleGroup, MutableSet<Long>>()

        var pushSets = 0
        var pullSets = 0
        val lowerPatterns = mutableMapOf<MovementPattern, Int>()

        for (swd in completed) {
            for (ex in swd.exercises) {
                if (ex.sessionExercise.isSkipped) continue
                val lib = ex.libraryExercise ?: continue
                val validSets = ex.sets.filter { !it.isWarmup && it.isCompleted }
                if (validSets.isEmpty()) continue
                val setCount = validSets.size
                val exReps = validSets.sumOf { it.reps ?: 0 }
                val exVol = validSets
                    .filter { it.weightKg != null && it.reps != null }
                    .sumOf { (it.weightKg ?: 0.0) * (it.reps ?: 0) }

                val pattern = runCatching { MovementPattern.valueOf(lib.movementPattern) }.getOrNull()
                when (pattern?.balanceCategory) {
                    "PUSH" -> pushSets += setCount
                    "PULL" -> pullSets += setCount
                    "LOWER" -> lowerPatterns[pattern] = (lowerPatterns[pattern] ?: 0) + setCount
                }

                val primaries = parseMuscles(lib.primaryMusclesCsv)
                val secondaries = parseMuscles(lib.secondaryMusclesCsv)

                primaries.forEach { m ->
                    directSets[m] = (directSets[m] ?: 0) + setCount
                    fractionalSets[m] = (fractionalSets[m] ?: 0.0) + setCount.toDouble()
                    repsMap[m] = (repsMap[m] ?: 0) + exReps
                    if (exVol > 0) volumeMap[m] = (volumeMap[m] ?: 0.0) + exVol
                    freqSessionIds.getOrPut(m) { mutableSetOf() }.add(swd.session.id)
                }
                secondaries.forEach { m ->
                    fractionalSets[m] = (fractionalSets[m] ?: 0.0) + setCount * 0.5
                    freqSessionIds.getOrPut(m) { mutableSetOf() }.add(swd.session.id)
                }
            }
        }

        val metrics = MuscleGroup.entries.map { m ->
            MuscleVolumeMetric(
                muscle = m,
                directSets = directSets[m] ?: 0,
                fractionalSets = fractionalSets[m] ?: 0.0,
                totalReps = repsMap[m] ?: 0,
                volumeLoadKg = volumeMap[m],
                weeklyFrequency = freqSessionIds[m]?.size ?: 0
            )
        }

        val observations = mutableListOf<String>()
        if (completed.isEmpty()) {
            observations.add("Not enough data yet. Complete a few workouts to evaluate weekly muscle-group balance.")
        } else {
            if (pullSets < pushSets) {
                observations.add("Pulling volume ($pullSets sets) is currently below pushing volume ($pushSets sets). Ensure horizontal/vertical pulls match or exceed presses for shoulder balance.")
            } else if (pullSets >= pushSets && (pushSets + pullSets) > 0) {
                observations.add("Push-to-pull balance looks healthy ($pushSets push vs $pullSets pull sets).")
            }

            val totalLower = lowerPatterns.values.sum()
            if (totalLower < 4) {
                observations.add("Lower-body resistance volume is currently low ($totalLower sets). Aim for balanced squat, hip-hinge, and knee-flexion work across Full Body A/B/C.")
            }
            if ((lowerPatterns[MovementPattern.SQUAT] ?: 0) > 0 && (lowerPatterns[MovementPattern.HIP_HINGE] ?: 0) == 0 && completed.size >= 2) {
                observations.add("No direct hip-hinge pattern logged yet in this window; Dumbbell RDL in Full Body B balances anterior knee-dominant work.")
            }
            val sideDelts = fractionalSets[MuscleGroup.SIDE_DELTOIDS] ?: 0.0
            if (sideDelts == 0.0 && completed.size >= 2) {
                observations.add("Side deltoids have not received direct overhead/lateral work yet — Full Body C addresses shoulders directly.")
            }
            observations.add("Note: Compound lifts train multiple synergists simultaneously; not every muscle group requires separate isolation work.")
        }

        val ratioText = when {
            pushSets == 0 && pullSets == 0 -> "No push/pull sets logged yet"
            pushSets == 0 -> "$pullSets pull / 0 push sets"
            else -> {
                val ratio = pullSets.toDouble() / pushSets.toDouble()
                String.format("%.2f : 1 (Pull : Push) — %d pull vs %d push sets", ratio, pullSets, pushSets)
            }
        }

        return WeeklyVolumeAnalytics(
            weekLabel = weekLabel,
            muscleMetrics = metrics,
            pushSets = pushSets,
            pullSets = pullSets,
            pushPullRatioText = ratioText,
            lowerPatternSets = lowerPatterns,
            balanceObservations = observations
        )
    }

    fun computeWorkoutSummary(
        target: SessionWithDetails,
        allSessions: List<SessionWithDetails>
    ): WorkoutSummaryMetrics {
        val totalEx = target.exercises.size
        val completedEx = target.exercises.count { it.sessionExercise.isCompleted && !it.sessionExercise.isSkipped }
        val completedSets = target.exercises.flatMap { it.sets }.filter { !it.isWarmup && it.isCompleted }
        val weightedSets = completedSets.filter { it.weightKg != null && it.reps != null }
        val unrecordedCount = completedSets.count { it.weightKg == null && it.durationSeconds == null }
        val volume = if (weightedSets.isNotEmpty()) {
            weightedSets.sumOf { (it.weightKg ?: 0.0) * (it.reps ?: 0) }
        } else null
        val avgRir = completedSets.mapNotNull { it.rir }.takeIf { it.isNotEmpty() }?.average()
        val rate = if (totalEx > 0) ((completedEx.toDouble() / totalEx) * 100.0).roundToInt() else 0

        val previousSameTemplate = allSessions
            .filter {
                it.session.status == WorkoutStatus.COMPLETED.name &&
                    it.session.templateCode == target.session.templateCode &&
                    it.session.id != target.session.id &&
                    it.session.scheduledDateEpochDay < target.session.scheduledDateEpochDay
            }
            .maxByOrNull { it.session.scheduledDateEpochDay }

        val comparison = if (previousSameTemplate == null) {
            "First logged ${target.session.title} session — establishes your baseline."
        } else {
            val prevSets = previousSameTemplate.exercises.flatMap { it.sets }.filter { !it.isWarmup && it.isCompleted }
            val prevReps = prevSets.sumOf { it.reps ?: 0 }
            val currReps = completedSets.sumOf { it.reps ?: 0 }
            val deltaReps = currReps - prevReps
            val sign = if (deltaReps >= 0) "+" else ""
            "Vs previous ${previousSameTemplate.session.title}: ${completedSets.size} vs ${prevSets.size} sets, ${sign}$deltaReps total reps."
        }

        return WorkoutSummaryMetrics(
            sessionId = target.session.id,
            durationMinutes = target.session.durationMinutes,
            exercisesCompleted = completedEx,
            totalExercises = totalEx,
            setsCompleted = completedSets.size,
            recordedVolumeKg = volume,
            unrecordedWeightSets = unrecordedCount,
            avgRir = avgRir,
            completionRatePercent = rate,
            comparisonWithPrevious = comparison
        )
    }

    fun computeFitnessAnalytics(
        measurements: List<BodyMeasurementEntity>,
        allSessions: List<SessionWithDetails>
    ): FitnessAnalytics {
        val sorted = measurements.sortedBy { it.dateEpochDay }
        val weightPoints = sorted.mapNotNull { m -> m.weightKg?.let { TrendPoint(m.dateEpochDay, it) } }
        val waistPoints = sorted.mapNotNull { m -> m.waistCm?.let { TrendPoint(m.dateEpochDay, it) } }
        val pushUpPoints = sorted.mapNotNull { m -> m.maxPushUps?.let { TrendPoint(m.dateEpochDay, it.toDouble()) } }
        val pullUpPoints = sorted.mapNotNull { m -> m.maxPullUps?.let { TrendPoint(m.dateEpochDay, it.toDouble()) } }
        val squatPoints = sorted.mapNotNull { m -> m.maxSquats?.let { TrendPoint(m.dateEpochDay, it.toDouble()) } }
        val plankPoints = sorted.mapNotNull { m -> m.plankSeconds?.let { TrendPoint(m.dateEpochDay, it.toDouble()) } }

        // Combine cardio from both workout logs and measurement logs
        val workoutCardioSets = allSessions
            .filter { it.session.status == WorkoutStatus.COMPLETED.name }
            .flatMap { it.exercises }
            .filter { it.libraryExercise?.movementPattern == MovementPattern.CARDIOVASCULAR.name }
            .flatMap { it.sets }
            .filter { it.isCompleted }

        val workoutCardioMin = workoutCardioSets.sumOf { (it.durationSeconds ?: 0) / 60.0 }
        val workoutCardioKm = workoutCardioSets.sumOf { it.distanceKm ?: 0.0 }
        val measCardioMin = sorted.sumOf { it.cardioDurationMin ?: 0.0 }
        val measCardioKm = sorted.sumOf { it.cardioDistanceKm ?: 0.0 }

        val totalMin = workoutCardioMin + measCardioMin
        val totalKm = workoutCardioKm + measCardioKm
        val avgPace = if (totalKm > 0.1 && totalMin > 0.0) totalMin / totalKm else null

        return FitnessAnalytics(
            weightPoints = weightPoints,
            waistPoints = waistPoints,
            pushUpPoints = pushUpPoints,
            pullUpPoints = pullUpPoints,
            squatPoints = squatPoints,
            plankPoints = plankPoints,
            totalCardioMinutes = totalMin,
            totalCardioDistanceKm = totalKm,
            averageRunPaceMinPerKm = avgPace,
            latestWeightKg = sorted.lastOrNull { it.weightKg != null }?.weightKg,
            latestWaistCm = sorted.lastOrNull { it.waistCm != null }?.waistCm,
            latestPushUps = sorted.lastOrNull { it.maxPushUps != null }?.maxPushUps,
            latestPullUps = sorted.lastOrNull { it.maxPullUps != null }?.maxPullUps,
            latestSquats = sorted.lastOrNull { it.maxSquats != null }?.maxSquats,
            latestPlankSec = sorted.lastOrNull { it.plankSeconds != null }?.plankSeconds,
            latestRun1600mSec = sorted.lastOrNull { it.run1600mSeconds != null }?.run1600mSeconds,
            latestRun5kSec = sorted.lastOrNull { it.run5kSeconds != null }?.run5kSeconds
        )
    }

    fun parseMuscles(csv: String): List<MuscleGroup> {
        if (csv.isBlank()) return emptyList()
        return csv.split(",").mapNotNull { token ->
            runCatching { MuscleGroup.valueOf(token.trim()) }.getOrNull()
        }
    }

    fun formatKg(value: Double): String {
        return if (value % 1.0 == 0.0) value.toInt().toString() else String.format("%.1f", value)
    }

    fun formatDuration(seconds: Int): String {
        val m = seconds / 60
        val s = seconds % 60
        return if (m > 0) "${m}m ${s.toString().padStart(2, '0')}s" else "${s}s"
    }
}
