package com.example.domain

import com.example.data.local.BodyMeasurementEntity
import com.example.data.local.ExerciseEntity
import com.example.data.local.SessionExerciseEntity
import com.example.data.local.WorkoutSessionEntity
import com.example.data.local.WorkoutSetEntity
import com.example.data.model.CardioActivityType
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
    val selectedEquipment: String?,
    val totalSessionsCompleted: Int,
    val totalPlannedOccurrences: Int,
    val consistencyPercent: Double,
    val totalSets: Int,
    val totalReps: Int,
    val totalVolumeKg: Double?, // Null if no sets have recorded weights OR mixed incomparable machines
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
    val indirectSets: Int = 0,
    val fractionalIndirectSets: Double = indirectSets * 0.5,
    val fractionalSets: Double = directSets + (indirectSets * 0.5),
    val totalReps: Int,
    val volumeLoadKg: Double?,
    val directFrequency: Int = 0,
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
    val skippedExercises: Int = 0,
    val setsCompleted: Int,
    val recordedVolumeKg: Double?,
    val unrecordedWeightSets: Int,
    val avgRir: Double?,
    val completionRatePercent: Int,
    val comparisonWithPrevious: String
)

data class AdherenceMetrics(
    val completedSessions: Int,
    val dueSessions: Int,
    val skippedSessions: Int,
    val adherencePercent: Double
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
    val run1600mPoints: List<TrendPoint> = emptyList(),
    val run5kPoints: List<TrendPoint> = emptyList(),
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
     * Only computed for valid resistance sets: finite weightKg > 0 and reps in 1..12.
     * Excluded for counterweight-assisted exercises (where higher stack weight = easier) and time-based drills.
     */
    fun calculateEpley1Rm(
        weightKg: Double?,
        reps: Int?,
        isCounterweightAssisted: Boolean = false
    ): Double? {
        if (isCounterweightAssisted) return null
        if (weightKg == null || reps == null) return null
        if (!weightKg.isFinite() || weightKg <= 0.0 || reps !in 1..12) return null
        return if (reps == 1) weightKg else weightKg * (1.0 + reps / 30.0)
    }

    fun isCounterweightExercise(exerciseId: String, equipmentUsed: String = ""): Boolean {
        return exerciseId == "assisted_pull_up" ||
            equipmentUsed.contains("assisted", ignoreCase = true)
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

    fun computeAdherence(
        sessions: List<SessionWithDetails>,
        asOfEpochDay: Long = LocalDate.now().toEpochDay()
    ): AdherenceMetrics {
        val completed = sessions.count { it.session.status == WorkoutStatus.COMPLETED.name }
        val skipped = sessions.count { it.session.status == WorkoutStatus.SKIPPED.name }
        val due = sessions.count {
            it.session.status == WorkoutStatus.COMPLETED.name ||
                it.session.status == WorkoutStatus.SKIPPED.name ||
                it.session.scheduledDateEpochDay <= asOfEpochDay
        }
        val pct = if (due > 0) (completed.toDouble() / due.toDouble() * 100.0).coerceIn(0.0, 100.0) else 0.0
        return AdherenceMetrics(
            completedSessions = completed,
            dueSessions = due,
            skippedSessions = skipped,
            adherencePercent = pct
        )
    }

    fun computeExerciseAnalytics(
        exerciseId: String,
        exerciseName: String,
        allSessions: List<SessionWithDetails>,
        selectedEquipmentFilter: String? = null,
        asOfEpochDay: Long = LocalDate.now().toEpochDay()
    ): ExerciseAnalytics {
        val completedSessions = allSessions
            .filter { it.session.status == WorkoutStatus.COMPLETED.name }
            .sortedWith(compareBy<SessionWithDetails> { it.session.scheduledDateEpochDay }.thenBy { it.session.id })

        val allOccurrences = completedSessions.flatMap { swd ->
            swd.exercises
                .filter { it.sessionExercise.exerciseId == exerciseId && !it.sessionExercise.isSkipped }
                .map { swd.session to it }
        }

        // Preserve canonical display names of distinct equipment (case-insensitive, trimmed)
        val equipmentGroups = allOccurrences
            .map { it.second.sessionExercise.equipmentUsed.trim() }
            .filter { it.isNotBlank() }
            .fold(mutableListOf<String>()) { acc, eq ->
                if (acc.none { it.equals(eq, ignoreCase = true) }) acc.add(eq)
                acc
            }

        val normalizedFilter = selectedEquipmentFilter?.trim()?.takeIf { it.isNotBlank() }
        val occurrences = if (normalizedFilter != null) {
            allOccurrences.filter { it.second.sessionExercise.equipmentUsed.trim().equals(normalizedFilter, ignoreCase = true) }
        } else {
            allOccurrences
        }

        val plannedOccurrences = allSessions
            .filter {
                it.session.status == WorkoutStatus.COMPLETED.name ||
                    it.session.status == WorkoutStatus.SKIPPED.name ||
                    it.session.scheduledDateEpochDay <= asOfEpochDay
            }
            .count { swd ->
                swd.exercises.any { ex ->
                    ex.sessionExercise.exerciseId == exerciseId &&
                        (normalizedFilter == null || ex.sessionExercise.equipmentUsed.trim().equals(normalizedFilter, ignoreCase = true))
                }
            }

        val workingSets = occurrences.flatMap { (_, ex) ->
            ex.sets.filter { !it.isWarmup && it.isCompleted }
        }

        val comparableEquipment = normalizedFilter != null || equipmentGroups.size <= 1
        val isCounterweight = isCounterweightExercise(
            exerciseId = exerciseId,
            equipmentUsed = normalizedFilter ?: equipmentGroups.firstOrNull().orEmpty()
        )
        val isTimeBased = occurrences.firstOrNull()?.second?.libraryExercise?.isTimeBased == true

        val setsWithWeight = workingSets.filter {
            it.weightKg != null && it.weightKg.isFinite() && it.weightKg > 0.0
        }
        val setsWithoutWeight = workingSets.count { it.weightKg == null }
        val totalReps = workingSets.sumOf { it.reps ?: 0 }

        // NEVER sum load tonnage across incomparable machines or counterweight stacks
        val totalVolume = if (comparableEquipment && !isCounterweight && setsWithWeight.isNotEmpty()) {
            setsWithWeight.sumOf { (it.weightKg ?: 0.0) * (it.reps ?: 0) }
        } else null

        val points = occurrences.map { (session, exWithSets) ->
            val validSets = exWithSets.sets.filter { !it.isWarmup && it.isCompleted }
            val eq = exWithSets.sessionExercise.equipmentUsed.trim()
            val eqCounterweight = isCounterweightExercise(exerciseId, eq)
            val topWeight = validSets.mapNotNull { it.weightKg?.takeIf { w -> w.isFinite() && w > 0.0 } }.maxOrNull()
            val sessionReps = validSets.sumOf { it.reps ?: 0 }
            val sessionVol = if (!eqCounterweight) {
                validSets
                    .filter { it.weightKg != null && it.weightKg.isFinite() && it.weightKg > 0.0 && (it.reps ?: 0) > 0 }
                    .takeIf { it.isNotEmpty() }
                    ?.sumOf { it.weightKg!! * it.reps!! }
            } else null
            val bestE1rm = if (!isTimeBased) {
                validSets.mapNotNull { calculateEpley1Rm(it.weightKg, it.reps, eqCounterweight) }.maxOrNull()
            } else null
            val avgRir = validSets.mapNotNull { it.rir }.takeIf { it.isNotEmpty() }?.average()

            ExercisePerformancePoint(
                epochDay = session.scheduledDateEpochDay,
                sessionTitle = session.title,
                equipmentUsed = eq,
                topWeightKg = topWeight,
                totalReps = sessionReps,
                totalVolumeKg = sessionVol,
                estimated1RmKg = bestE1rm,
                avgRir = avgRir
            )
        }

        val bestWeightedSet = if (comparableEquipment) {
            if (isCounterweight) {
                // Lower assistance counterweight = harder
                setsWithWeight.minByOrNull { it.weightKg ?: Double.MAX_VALUE }
            } else {
                setsWithWeight.maxByOrNull {
                    calculateEpley1Rm(it.weightKg, it.reps) ?: ((it.weightKg ?: 0.0) * (it.reps ?: 0))
                }
            }
        } else null
        val bestRepSet = workingSets.maxByOrNull { it.reps ?: 0 }

        val bestSetSummary = when {
            !comparableEquipment -> "Select 1 machine (${equipmentGroups.size} logged)"
            bestWeightedSet != null && isCounterweight -> "${formatKg(bestWeightedSet.weightKg!!)} kg assist × ${bestWeightedSet.reps ?: 0} reps"
            bestWeightedSet != null -> "${formatKg(bestWeightedSet.weightKg!!)} kg × ${bestWeightedSet.reps ?: 0} reps"
            bestRepSet?.reps != null -> "Not recorded kg × ${bestRepSet.reps} reps"
            workingSets.any { it.durationSeconds != null } -> {
                val maxSec = workingSets.mapNotNull { it.durationSeconds }.maxOrNull() ?: 0
                formatDuration(maxSec)
            }
            else -> "Not enough data yet"
        }

        val bestE1Rm = if (comparableEquipment && !isCounterweight && !isTimeBased) {
            points.mapNotNull { it.estimated1RmKg }.maxOrNull()
        } else null

        val e1RmNote = when {
            isCounterweight -> "Estimated 1RM is not calculated for counterweight-assisted movements because higher stack weight reduces net bodyweight load."
            isTimeBased -> "Estimated 1RM does not apply to time-based or conditioning exercises."
            !comparableEquipment -> "Machine loads and estimated 1RM are NOT combined across different equipment (${equipmentGroups.joinToString(", ")}) because lever/pulley ratios are not equivalent. Select a single machine to compare loads."
            bestE1Rm != null -> "Epley estimate: weight × (1 + reps / 30), valid for 1–12 rep resistance sets only. Directional estimate, not tested true 1RM."
            else -> "Not enough valid weighted sets (1–12 reps) yet to estimate 1RM."
        }

        // Load trend strictly within a single comparable equipment group
        val loadTrend = when {
            !comparableEquipment -> "Multiple machines logged (${equipmentGroups.joinToString(", ")}) — select one machine to compare loads."
            else -> {
                val weightedPts = points.filter { it.topWeightKg != null }
                if (weightedPts.size < 2) {
                    "Not enough weighted sessions on the same equipment yet."
                } else {
                    val delta = weightedPts.last().topWeightKg!! - weightedPts.first().topWeightKg!!
                    val sign = if (delta > 0) "+" else ""
                    val eqLabel = normalizedFilter ?: weightedPts.first().equipmentUsed
                    val suffix = if (isCounterweight) " assistance (lower = stronger)" else ""
                    "${sign}${formatKg(delta)} kg$suffix on $eqLabel across ${weightedPts.size} sessions"
                }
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
            (occurrences.size.toDouble() / plannedOccurrences.toDouble() * 100.0).coerceIn(0.0, 100.0)
        } else 0.0

        return ExerciseAnalytics(
            exerciseId = exerciseId,
            exerciseName = exerciseName,
            equipmentGroups = equipmentGroups,
            selectedEquipment = normalizedFilter ?: if (equipmentGroups.size == 1) equipmentGroups.first() else null,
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

    /**
     * Computes weekly resistance training volume per muscle group, strictly separating:
     * - Direct sets (primary target muscles = 1.0×)
     * - Indirect synergist sets (secondary muscles = 0.5× fractional credit)
     * Cardiovascular conditioning sessions are excluded from resistance set counts so Walk/Jog
     * does not inflate leg resistance volume.
     */
    fun computeWeeklyVolume(
        sessions: List<SessionWithDetails>,
        weekLabel: String = "Active Training Week"
    ): WeeklyVolumeAnalytics {
        val completed = sessions.filter { it.session.status == WorkoutStatus.COMPLETED.name }
        val directSets = mutableMapOf<MuscleGroup, Int>()
        val indirectSets = mutableMapOf<MuscleGroup, Int>()
        val repsMap = mutableMapOf<MuscleGroup, Int>()
        val volumeMap = mutableMapOf<MuscleGroup, Double>()
        val directFreqSessionIds = mutableMapOf<MuscleGroup, MutableSet<Long>>()
        val totalFreqSessionIds = mutableMapOf<MuscleGroup, MutableSet<Long>>()

        var pushSets = 0
        var pullSets = 0
        val lowerPatterns = mutableMapOf<MovementPattern, Int>()

        for (swd in completed) {
            for (ex in swd.exercises) {
                if (ex.sessionExercise.isSkipped) continue
                val lib = ex.libraryExercise ?: continue
                val pattern = runCatching { MovementPattern.valueOf(lib.movementPattern) }.getOrNull()

                // Exclude cardiovascular conditioning from resistance-training muscle set counts
                if (pattern == MovementPattern.CARDIOVASCULAR) continue

                val validSets = ex.sets.filter { !it.isWarmup && it.isCompleted }
                if (validSets.isEmpty()) continue
                val setCount = validSets.size
                val exReps = validSets.sumOf { it.reps ?: 0 }
                val isCounterweight = isCounterweightExercise(lib.id, ex.sessionExercise.equipmentUsed)
                val exVol = if (!isCounterweight) {
                    validSets
                        .filter { it.weightKg != null && it.weightKg.isFinite() && it.weightKg > 0.0 && (it.reps ?: 0) > 0 }
                        .sumOf { it.weightKg!! * it.reps!! }
                } else 0.0

                when (pattern?.balanceCategory) {
                    "PUSH" -> pushSets += setCount
                    "PULL" -> pullSets += setCount
                    "LOWER" -> lowerPatterns[pattern] = (lowerPatterns[pattern] ?: 0) + setCount
                }

                val primaries = parseMuscles(lib.primaryMusclesCsv).distinct()
                val primarySet = primaries.toSet()
                val secondaries = parseMuscles(lib.secondaryMusclesCsv).distinct().filterNot { it in primarySet }

                primaries.forEach { m ->
                    directSets[m] = (directSets[m] ?: 0) + setCount
                    repsMap[m] = (repsMap[m] ?: 0) + exReps
                    if (exVol > 0.0) volumeMap[m] = (volumeMap[m] ?: 0.0) + exVol
                    directFreqSessionIds.getOrPut(m) { mutableSetOf() }.add(swd.session.id)
                    totalFreqSessionIds.getOrPut(m) { mutableSetOf() }.add(swd.session.id)
                }
                secondaries.forEach { m ->
                    indirectSets[m] = (indirectSets[m] ?: 0) + setCount
                    totalFreqSessionIds.getOrPut(m) { mutableSetOf() }.add(swd.session.id)
                }
            }
        }

        val metrics = MuscleGroup.entries.map { m ->
            val direct = directSets[m] ?: 0
            val indirect = indirectSets[m] ?: 0
            val fracIndirect = indirect * 0.5
            MuscleVolumeMetric(
                muscle = m,
                directSets = direct,
                indirectSets = indirect,
                fractionalIndirectSets = fracIndirect,
                fractionalSets = direct + fracIndirect,
                totalReps = repsMap[m] ?: 0,
                volumeLoadKg = volumeMap[m],
                directFrequency = directFreqSessionIds[m]?.size ?: 0,
                weeklyFrequency = totalFreqSessionIds[m]?.size ?: 0
            )
        }

        val observations = mutableListOf<String>()
        if (completed.isEmpty()) {
            observations.add("Not enough data yet. Complete a few workouts to evaluate weekly muscle-group balance.")
        } else {
            if (pullSets < pushSets) {
                observations.add("Compound pulling volume ($pullSets sets) is currently below compound pushing volume ($pushSets sets). Ensure horizontal/vertical pulls match or exceed presses for shoulder balance.")
            } else if (pullSets >= pushSets && (pushSets + pullSets) > 0) {
                observations.add("Compound push-to-pull balance looks healthy ($pushSets push vs $pullSets pull sets).")
            }

            val totalLower = lowerPatterns.values.sum()
            if (totalLower < 4) {
                observations.add("Lower-body resistance volume is currently low ($totalLower sets). Aim for balanced squat, hip-hinge, and knee-flexion work across Full Body A/B/C.")
            }
            if ((lowerPatterns[MovementPattern.SQUAT] ?: 0) > 0 && (lowerPatterns[MovementPattern.HIP_HINGE] ?: 0) == 0 && completed.size >= 2) {
                observations.add("No direct hip-hinge pattern logged yet in this window; Dumbbell RDL in Full Body B balances anterior knee-dominant work.")
            }
            val sideDelts = metrics.firstOrNull { it.muscle == MuscleGroup.SIDE_DELTOIDS }?.fractionalSets ?: 0.0
            if (sideDelts == 0.0 && completed.size >= 2) {
                observations.add("Side deltoids have not received direct overhead/lateral work yet — Full Body C addresses shoulders directly.")
            }
            observations.add("Direct sets count 1.0× for primary target muscles; indirect synergist sets are tracked separately at 0.5× fractional credit. Cardio sessions are tracked separately from resistance volume.")
        }

        val ratioText = when {
            pushSets == 0 && pullSets == 0 -> "No compound push/pull sets logged yet"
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
        val skippedEx = target.exercises.count { it.sessionExercise.isSkipped }
        val completedEx = target.exercises.count { ex ->
            !ex.sessionExercise.isSkipped &&
                (ex.sessionExercise.isCompleted || ex.sets.any { !it.isWarmup && it.isCompleted })
        }
        val activeExercises = target.exercises.filterNot { it.sessionExercise.isSkipped }
        val completedSets = activeExercises.flatMap { it.sets }.filter { !it.isWarmup && it.isCompleted }
        val weightedSets = activeExercises.flatMap { ex ->
            val isCounterweight = isCounterweightExercise(ex.sessionExercise.exerciseId, ex.sessionExercise.equipmentUsed)
            if (isCounterweight) emptyList()
            else ex.sets.filter { !it.isWarmup && it.isCompleted && it.weightKg != null && it.weightKg.isFinite() && it.weightKg > 0.0 && (it.reps ?: 0) > 0 }
        }
        val unrecordedCount = completedSets.count { it.weightKg == null && it.durationSeconds == null }
        val volume = if (weightedSets.isNotEmpty()) {
            weightedSets.sumOf { it.weightKg!! * it.reps!! }
        } else null
        val avgRir = completedSets.mapNotNull { it.rir }.takeIf { it.isNotEmpty() }?.average()
        val rate = if (totalEx > 0) ((completedEx.toDouble() / totalEx) * 100.0).roundToInt().coerceIn(0, 100) else 0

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
            val prevSets = previousSameTemplate.exercises
                .filterNot { it.sessionExercise.isSkipped }
                .flatMap { it.sets }
                .filter { !it.isWarmup && it.isCompleted }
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
            skippedExercises = skippedEx,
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
        val sorted = measurements.sortedWith(compareBy<BodyMeasurementEntity> { it.dateEpochDay }.thenBy { it.id })
        val weightPoints = sorted.mapNotNull { m -> m.weightKg?.takeIf { it.isFinite() && it > 0.0 }?.let { TrendPoint(m.dateEpochDay, it) } }
        val waistPoints = sorted.mapNotNull { m -> m.waistCm?.takeIf { it.isFinite() && it > 0.0 }?.let { TrendPoint(m.dateEpochDay, it) } }
        val pushUpPoints = sorted.mapNotNull { m -> m.maxPushUps?.let { TrendPoint(m.dateEpochDay, it.toDouble()) } }
        val pullUpPoints = sorted.mapNotNull { m -> m.maxPullUps?.let { TrendPoint(m.dateEpochDay, it.toDouble()) } }
        val squatPoints = sorted.mapNotNull { m -> m.maxSquats?.let { TrendPoint(m.dateEpochDay, it.toDouble()) } }
        val plankPoints = sorted.mapNotNull { m -> m.plankSeconds?.let { TrendPoint(m.dateEpochDay, it.toDouble()) } }
        val run1600mPoints = sorted.mapNotNull { m -> m.run1600mSeconds?.takeIf { it > 0 }?.let { TrendPoint(m.dateEpochDay, it / 60.0) } }
        val run5kPoints = sorted.mapNotNull { m -> m.run5kSeconds?.takeIf { it > 0 }?.let { TrendPoint(m.dateEpochDay, it / 60.0) } }

        val completedCardioExercises = allSessions
            .filter { it.session.status == WorkoutStatus.COMPLETED.name }
            .flatMap { it.exercises }
            .filter { !it.sessionExercise.isSkipped && it.libraryExercise?.movementPattern == MovementPattern.CARDIOVASCULAR.name }

        val workoutCardioSets = completedCardioExercises
            .flatMap { it.sets }
            .filter { it.isCompleted }

        val workoutCardioMin = workoutCardioSets.sumOf { (it.durationSeconds ?: 0).coerceAtLeast(0) / 60.0 }
        val workoutCardioKm = workoutCardioSets.sumOf { it.distanceKm?.takeIf { d -> d.isFinite() && d >= 0.0 } ?: 0.0 }
        val measCardioMin = sorted.sumOf { it.cardioDurationMin?.takeIf { d -> d.isFinite() && d >= 0.0 } ?: 0.0 }
        val measCardioKm = sorted.sumOf { it.cardioDistanceKm?.takeIf { d -> d.isFinite() && d >= 0.0 } ?: 0.0 }

        val totalMin = workoutCardioMin + measCardioMin
        val totalKm = workoutCardioKm + measCardioKm

        // Average running pace MUST only use records explicitly classified as RUNNING with BOTH valid
        // positive time and distance. Walking, Cycling, Other, and untagged historical entries still count
        // toward total cardio volume, never toward running pace.
        val pairedRunWorkoutSets = workoutCardioSets.filter { set ->
            set.cardioActivityType == CardioActivityType.RUNNING.name &&
                (set.durationSeconds ?: 0) > 0 &&
                set.distanceKm != null &&
                set.distanceKm.isFinite() &&
                set.distanceKm > 0.0
        }
        val pairedRunWorkoutMin = pairedRunWorkoutSets.sumOf { it.durationSeconds!! / 60.0 }
        val pairedRunWorkoutKm = pairedRunWorkoutSets.sumOf { it.distanceKm!! }

        val pairedMeasEntries = sorted.filter { m ->
            val dMin = m.cardioDurationMin
            val dKm = m.cardioDistanceKm
            m.cardioActivityType == CardioActivityType.RUNNING.name &&
                dMin != null && dMin.isFinite() && dMin > 0.0 &&
                dKm != null && dKm.isFinite() && dKm > 0.0
        }
        val pairedMeasMin = pairedMeasEntries.sumOf { it.cardioDurationMin!! }
        val pairedMeasKm = pairedMeasEntries.sumOf { it.cardioDistanceKm!! }

        val pairedRunMin = pairedRunWorkoutMin + pairedMeasMin
        val pairedRunKm = pairedRunWorkoutKm + pairedMeasKm
        val avgPace = if (pairedRunKm >= 0.1 && pairedRunMin > 0.0) pairedRunMin / pairedRunKm else null

        return FitnessAnalytics(
            weightPoints = weightPoints,
            waistPoints = waistPoints,
            pushUpPoints = pushUpPoints,
            pullUpPoints = pullUpPoints,
            squatPoints = squatPoints,
            plankPoints = plankPoints,
            run1600mPoints = run1600mPoints,
            run5kPoints = run5kPoints,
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
