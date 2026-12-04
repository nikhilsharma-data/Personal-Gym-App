package com.example.domain

import com.example.data.local.ReadinessCheckInEntity
import com.example.data.model.MovementPattern
import com.example.data.model.ProgressionSignal
import com.example.data.model.WorkoutStatus

data class ProgressionRecommendation(
    val exerciseId: String,
    val exerciseName: String,
    val equipmentUsed: String,
    val signal: ProgressionSignal,
    val observed: String,
    val supportingData: String,
    val recommendation: String,
    val reasoning: String,
    val evidenceBasis: String, // "Scientific Research" or "Practical Heuristic"
    val citation: String,
    val suggestedNextWeightKg: Double? = null
)

object ProgressionEngine {

    /**
     * Deterministic Double-Progression analysis strictly grouped by (exerciseId + equipmentUsed).
     * Never increases load just because a new week started, never compares loads across different machines,
     * and distinguishes normal day-to-day variation from fatigue accumulation or repeated regression.
     */
    fun evaluateExercise(
        exerciseId: String,
        equipmentUsed: String,
        allSessions: List<SessionWithDetails>,
        recentReadiness: List<ReadinessCheckInEntity>
    ): ProgressionRecommendation {
        val matchingHistory = allSessions
            .filter { it.session.status == WorkoutStatus.COMPLETED.name }
            .sortedBy { it.session.scheduledDateEpochDay }
            .mapNotNull { swd ->
                val match = swd.exercises.firstOrNull {
                    it.sessionExercise.exerciseId == exerciseId &&
                        it.sessionExercise.equipmentUsed.equals(equipmentUsed, ignoreCase = true) &&
                        !it.sessionExercise.isSkipped
                }
                match?.let { swd.session to it }
            }

        val exerciseName = matchingHistory.lastOrNull()?.second?.sessionExercise?.exerciseNameSnapshot
            ?: exerciseId.replace("_", " ").replaceFirstChar { it.uppercase() }

        if (matchingHistory.isEmpty()) {
            return ProgressionRecommendation(
                exerciseId = exerciseId,
                exerciseName = exerciseName,
                equipmentUsed = equipmentUsed,
                signal = ProgressionSignal.INSUFFICIENT_DATA,
                observed = "No completed sessions recorded yet for $exerciseName on $equipmentUsed.",
                supportingData = "0 completed sessions.",
                recommendation = "Log your first 2 working sets with resistance (kg), reps, and RIR (aim for 2–3 RIR with controlled technique).",
                reasoning = "Progression targets require real baseline performance data on the specific machine or free weight used.",
                evidenceBasis = "Practical Heuristic",
                citation = "ACSM 2026 Overview of Reviews (PMID: 41843416)"
            )
        }

        val latestPair = matchingHistory.last()
        val latestEx = latestPair.second
        val latestSets = latestEx.sets.filter { !it.isWarmup && it.isCompleted }
        val weightedLatest = latestSets.filter { it.weightKg != null && it.weightKg > 0.0 }

        // Check pain flag first — NEVER push load through pain
        if (latestEx.sessionExercise.painSeverity >= 2) {
            return ProgressionRecommendation(
                exerciseId = exerciseId,
                exerciseName = exerciseName,
                equipmentUsed = equipmentUsed,
                signal = ProgressionSignal.FATIGUE_CAUTION,
                observed = "Moderate or sharp discomfort was logged during your last $exerciseName session (${latestEx.sessionExercise.painOrDiscomfort.ifBlank { "pain reported" }}).",
                supportingData = "Pain severity: ${latestEx.sessionExercise.painSeverity}/3 on ${latestPair.first.title}.",
                recommendation = "Do not increase load. Reduce resistance, adjust setup/range of motion, or swap to a pain-free equivalent movement pattern. Seek medical evaluation if sharp or worsening pain persists.",
                reasoning = "Training through sharp or worsening pain risks tissue irritation without improving adaptation.",
                evidenceBasis = "Practical Heuristic",
                citation = "Clinical safety principle & ACSM resistance training safety guidelines"
            )
        }

        if (weightedLatest.isEmpty()) {
            val repsSummary = latestSets.mapNotNull { it.reps }.joinToString(", ")
            return ProgressionRecommendation(
                exerciseId = exerciseId,
                exerciseName = exerciseName,
                equipmentUsed = equipmentUsed,
                signal = ProgressionSignal.INSUFFICIENT_DATA,
                observed = "Previous session(s) on $exerciseName have reps recorded ($repsSummary) but resistance load is marked 'Not recorded'.",
                supportingData = "${matchingHistory.size} session(s) logged; 0 weighted working sets on $equipmentUsed.",
                recommendation = "Record exact weight/stack pin (kg) and RIR on your next session before making load progression decisions.",
                reasoning = "Accurate double progression requires verified load, repetition, and effort data rather than assumed weights.",
                evidenceBasis = "Practical Heuristic",
                citation = "Currier et al. 2023 BJSM (PMID: 37414459)"
            )
        }

        val targetMin = latestEx.sessionExercise.targetRepMin
        val targetMax = latestEx.sessionExercise.targetRepMax
        val latestTopWeight = weightedLatest.maxOf { it.weightKg!! }
        val latestAvgReps = weightedLatest.mapNotNull { it.reps }.average()
        val latestAvgRir = weightedLatest.mapNotNull { it.rir }.takeIf { it.isNotEmpty() }?.average()
        val allSetsAtOrAboveMax = weightedLatest.all { (it.reps ?: 0) >= targetMax }
        val goodRir = latestAvgRir == null || latestAvgRir >= 1.0

        // Compare across last 2-3 weighted sessions on the SAME equipment
        val weightedSessions = matchingHistory.filter { (_, ex) ->
            ex.sets.any { !it.isWarmup && it.isCompleted && it.weightKg != null && it.weightKg > 0.0 }
        }

        val recentLowRecovery = recentReadiness.take(2).any {
            it.energyLevel <= 4 || it.sleepHours < 6.0 || it.stressLevel >= 8 || it.muscleSoreness >= 8
        }

        // Check repeated regression (3 sessions with declining top volume/performance)
        if (weightedSessions.size >= 3) {
            val scores = weightedSessions.takeLast(3).map { (_, ex) ->
                ex.sets.filter { !it.isWarmup && it.isCompleted && it.weightKg != null && it.reps != null }
                    .sumOf { (it.weightKg ?: 0.0) * (it.reps ?: 0) }
            }
            if (scores[2] < scores[1] && scores[1] < scores[0]) {
                return ProgressionRecommendation(
                    exerciseId = exerciseId,
                    exerciseName = exerciseName,
                    equipmentUsed = equipmentUsed,
                    signal = ProgressionSignal.REPEATED_REGRESSION,
                    observed = "Performance on $exerciseName ($equipmentUsed) declined across two consecutive sessions.",
                    supportingData = "Last 3 session volumes: ${scores.joinToString(" → ") { "${AnalyticsEngine.formatKg(it)} kg" }}.",
                    recommendation = "Hold or reduce load by 5–10% (or trim 1 set today) and review sleep, recovery, rest intervals, and exercise order before progressing again.",
                    reasoning = "Repeated regression across multiple sessions signals accumulated fatigue or under-recovery rather than a single off day.",
                    evidenceBasis = "Practical Heuristic",
                    citation = "ACSM 2026 Overview of Reviews (PMID: 41843416) — autoregulated load & fatigue management",
                    suggestedNextWeightKg = roundToIncrement(latestTopWeight * 0.925, 2.5)
                )
            }
        }

        // Check single-session dip vs normal variation / fatigue caution
        if (weightedSessions.size >= 2) {
            val prev = weightedSessions[weightedSessions.size - 2].second
            val prevVol = prev.sets.filter { !it.isWarmup && it.isCompleted && it.weightKg != null && it.reps != null }
                .sumOf { (it.weightKg ?: 0.0) * (it.reps ?: 0) }
            val currVol = weightedLatest.sumOf { (it.weightKg ?: 0.0) * (it.reps ?: 0) }

            if (currVol < prevVol * 0.92) {
                return if (recentLowRecovery) {
                    ProgressionRecommendation(
                        exerciseId = exerciseId,
                        exerciseName = exerciseName,
                        equipmentUsed = equipmentUsed,
                        signal = ProgressionSignal.FATIGUE_CAUTION,
                        observed = "Output dipped on $exerciseName alongside low logged recovery/sleep readiness.",
                        supportingData = "Volume ${AnalyticsEngine.formatKg(prevVol)} → ${AnalyticsEngine.formatKg(currVol)} kg; low energy/sleep check-in recorded.",
                        recommendation = "Maintain ${AnalyticsEngine.formatKg(latestTopWeight)} kg and consider reducing by 1 working set if warm-up sets feel unusually heavy.",
                        reasoning = "Temporary dips coinciding with poor sleep or high life stress are best handled by maintaining quality technique rather than forcing progression.",
                        evidenceBasis = "Practical Heuristic",
                        citation = "Autoregulated training load management heuristic",
                        suggestedNextWeightKg = latestTopWeight
                    )
                } else {
                    ProgressionRecommendation(
                        exerciseId = exerciseId,
                        exerciseName = exerciseName,
                        equipmentUsed = equipmentUsed,
                        signal = ProgressionSignal.MAINTAIN_NORMAL_VARIATION,
                        observed = "Single-session dip observed on $exerciseName ($equipmentUsed).",
                        supportingData = "Volume ${AnalyticsEngine.formatKg(prevVol)} → ${AnalyticsEngine.formatKg(currVol)} kg (isolated occurrence).",
                        recommendation = "Keep ${AnalyticsEngine.formatKg(latestTopWeight)} kg next session and focus on consistent rest intervals (${latestEx.sessionExercise.defaultRestSeconds}s) and crisp execution.",
                        reasoning = "Isolated 1-session fluctuations represent normal biological day-to-day variation, not true regression or lack of effort.",
                        evidenceBasis = "Practical Heuristic",
                        citation = "Exercise science autoregulation principles",
                        suggestedNextWeightKg = latestTopWeight
                    )
                }
            }
        }

        // Check readiness for double-progression load increase
        val isLowerBody = latestEx.libraryExercise?.movementPattern in listOf(
            MovementPattern.SQUAT.name,
            MovementPattern.HIP_HINGE.name,
            MovementPattern.HIP_EXTENSION.name
        )
        val increment = if (isLowerBody) 2.5 else 1.25

        if (allSetsAtOrAboveMax && goodRir && weightedLatest.size >= latestEx.sessionExercise.targetSets) {
            val nextLoad = latestTopWeight + increment
            val rirText = latestAvgRir?.let { String.format("average %.1f RIR", it) } ?: "controlled effort"
            return ProgressionRecommendation(
                exerciseId = exerciseId,
                exerciseName = exerciseName,
                equipmentUsed = equipmentUsed,
                signal = ProgressionSignal.PROGRESS_LOAD,
                observed = "You reached the top of your $targetMin–$targetMax rep range across all ${weightedLatest.size} sets on $exerciseName ($equipmentUsed) at ${AnalyticsEngine.formatKg(latestTopWeight)} kg with $rirText.",
                supportingData = "Completed sets: ${weightedLatest.joinToString(", ") { "${AnalyticsEngine.formatKg(it.weightKg!!)}kg×${it.reps}" }}.",
                recommendation = "Increase load modestly to ${AnalyticsEngine.formatKg(nextLoad)} kg next session (+${AnalyticsEngine.formatKg(increment)} kg) and allow reps to settle back near $targetMin–${targetMin + 1} reps while maintaining 1–3 RIR.",
                reasoning = "Double progression ensures connective tissue and technique adapt before load increases, driving steady strength and hypertrophy without mandatory failure.",
                evidenceBasis = "Scientific Research",
                citation = "ACSM 2026 Overview of Reviews (PMID: 41843416); Currier et al. 2023 (PMID: 37414459)",
                suggestedNextWeightKg = nextLoad
            )
        }

        // Otherwise build reps at current load
        val rirDisplay = latestAvgRir?.let { String.format("%.1f RIR", it) } ?: "RIR not logged"
        return ProgressionRecommendation(
            exerciseId = exerciseId,
            exerciseName = exerciseName,
            equipmentUsed = equipmentUsed,
            signal = ProgressionSignal.PROGRESS_REPS,
            observed = "Stable working performance on $exerciseName ($equipmentUsed) at ${AnalyticsEngine.formatKg(latestTopWeight)} kg (avg ${String.format("%.1f", latestAvgReps)} reps, $rirDisplay).",
            supportingData = "Target range: $targetMin–$targetMax reps across ${latestEx.sessionExercise.targetSets} sets.",
            recommendation = "Keep ${AnalyticsEngine.formatKg(latestTopWeight)} kg and aim to add 1–2 total reps across sets with clean form before increasing weight.",
            reasoning = "Progressing repetitions across your target range first builds work capacity and guarantees earned load increases rather than arbitrary weekly jumps.",
            evidenceBasis = "Scientific Research",
            citation = "Currier et al. 2023 BJSM (PMID: 37414459) — multi-set progressive overload",
            suggestedNextWeightKg = latestTopWeight
        )
    }

    private fun roundToIncrement(value: Double, step: Double): Double {
        return kotlin.math.round(value / step) * step
    }
}
