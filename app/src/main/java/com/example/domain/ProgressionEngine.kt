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

    private const val READINESS_LOOKBACK_DAYS = 7L

    /**
     * Deterministic Double-Progression analysis strictly grouped by (exerciseId + normalized equipmentUsed).
     *
     * Rules enforced:
     * 1. Readiness records are explicitly sorted by dateEpochDay DESC, id DESC before selecting recent entries.
     * 2. Never compares loads across different machines/equipment.
     * 3. Evaluates load, reps, RIR, target rep range, and completed set count together.
     * 4. Never treats missing (null) RIR as evidence of easy effort.
     * 5. Requires 2 consecutive qualifying sessions at the top of the rep range before recommending a load jump
     *    (never jumps weight based on a single unusually good session).
     * 6. Normalizes performance per working set when comparing across sessions so deliberate set-count changes
     *    are not misclassified as regression; distinguishes isolated day-to-day variation from repeated decline.
     */
    fun evaluateExercise(
        exerciseId: String,
        equipmentUsed: String,
        allSessions: List<SessionWithDetails>,
        recentReadiness: List<ReadinessCheckInEntity>
    ): ProgressionRecommendation {
        val normalizedEq = equipmentUsed.trim()
        val matchingHistory = allSessions
            .filter { it.session.status == WorkoutStatus.COMPLETED.name }
            .sortedWith(compareBy<SessionWithDetails> { it.session.scheduledDateEpochDay }.thenBy { it.session.id })
            .mapNotNull { swd ->
                val match = swd.exercises.firstOrNull {
                    it.sessionExercise.exerciseId == exerciseId &&
                        it.sessionExercise.equipmentUsed.trim().equals(normalizedEq, ignoreCase = true) &&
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
                equipmentUsed = normalizedEq,
                signal = ProgressionSignal.INSUFFICIENT_DATA,
                observed = "No completed sessions recorded yet for $exerciseName on $normalizedEq.",
                supportingData = "0 completed sessions.",
                recommendation = "Log your target working sets with resistance (kg), reps, and RIR (aim for 2–3 RIR with controlled technique).",
                reasoning = "Progression targets require real baseline performance data on the specific machine or free weight used.",
                evidenceBasis = "Practical Heuristic",
                citation = "ACSM 2026 Overview of Reviews (PMID: 41843416)"
            )
        }

        val latestPair = matchingHistory.last()
        val latestSession = latestPair.first
        val latestEx = latestPair.second
        val latestSets = latestEx.sets.filter { !it.isWarmup && it.isCompleted }
        val weightedLatest = latestSets.filter {
            it.weightKg != null && it.weightKg.isFinite() && it.weightKg > 0.0 && (it.reps ?: 0) > 0
        }

        // 1. Check pain flag first — NEVER push load through moderate or sharp pain
        if (latestEx.sessionExercise.painSeverity >= 2) {
            return ProgressionRecommendation(
                exerciseId = exerciseId,
                exerciseName = exerciseName,
                equipmentUsed = normalizedEq,
                signal = ProgressionSignal.FATIGUE_CAUTION,
                observed = "Moderate or sharp discomfort was logged during your last $exerciseName session (${latestEx.sessionExercise.painOrDiscomfort.ifBlank { "pain reported" }}).",
                supportingData = "Pain severity: ${latestEx.sessionExercise.painSeverity}/3 on ${latestSession.title}.",
                recommendation = "Do not increase load. Reduce resistance, adjust setup/range of motion, or swap to a pain-free equivalent movement pattern. Seek medical evaluation if sharp or worsening pain persists.",
                reasoning = "Training through sharp or worsening pain risks tissue irritation without improving adaptation.",
                evidenceBasis = "Practical Heuristic",
                citation = "Clinical safety principle & ACSM 2026 resistance training guidelines (PMID: 41843416)"
            )
        }

        // 2. Counterweight-assisted exercises invert stack load (higher kg = more assistance = easier)
        val isCounterweightAssisted = exerciseId == "assisted_pull_up" ||
            normalizedEq.contains("assisted", ignoreCase = true)
        if (isCounterweightAssisted && weightedLatest.isNotEmpty()) {
            val minAssist = weightedLatest.minOf { it.weightKg!! }
            val avgReps = weightedLatest.mapNotNull { it.reps }.average()
            val reqSets = latestEx.sessionExercise.targetSets.coerceAtLeast(1)
            val repCeiling = latestEx.sessionExercise.targetRepMax
            val rirFloor = latestEx.sessionExercise.targetRirMin.coerceAtLeast(1)

            fun assistedSessionQualifies(ex: ExerciseWithSets, maxAssistKg: Double): Boolean {
                val valid = ex.sets.filter {
                    !it.isWarmup && it.isCompleted && it.weightKg != null && it.weightKg.isFinite() && it.weightKg > 0.0 && (it.reps ?: 0) > 0
                }
                val comparable = valid.filter { it.weightKg!! <= maxAssistKg * 1.05 }
                if (comparable.size < ex.sessionExercise.targetSets.coerceAtLeast(1)) return false
                if (!comparable.all { (it.reps ?: 0) >= ex.sessionExercise.targetRepMax }) return false
                val rirs = comparable.mapNotNull { it.rir }
                return rirs.size >= comparable.size && rirs.min() >= 1 && rirs.average() >= ex.sessionExercise.targetRirMin.coerceAtLeast(1).toDouble()
            }

            val weightedAssisted = matchingHistory.filter { (_, ex) ->
                ex.sets.any { !it.isWarmup && it.isCompleted && it.weightKg != null && it.weightKg > 0.0 && (it.reps ?: 0) > 0 }
            }
            val latestQualifies = assistedSessionQualifies(latestEx, minAssist)
            val prevQualifies = weightedAssisted.size >= 2 &&
                weightedAssisted[weightedAssisted.size - 2].second.sessionExercise.painSeverity < 2 &&
                assistedSessionQualifies(weightedAssisted[weightedAssisted.size - 2].second, minAssist)

            val setsWithRir = weightedLatest.mapNotNull { it.rir }
            val rirSummary = if (setsWithRir.isNotEmpty()) String.format("%.1f RIR", setsWithRir.average()) else "RIR not logged"

            if (latestQualifies && prevQualifies) {
                val nextAssist = (minAssist - 2.5).coerceAtLeast(0.0)
                return ProgressionRecommendation(
                    exerciseId = exerciseId,
                    exerciseName = exerciseName,
                    equipmentUsed = normalizedEq,
                    signal = ProgressionSignal.PROGRESS_LOAD,
                    observed = "Confirmed across 2 consecutive sessions on $exerciseName: hit $repCeiling+ reps across all $reqSets sets at ${AnalyticsEngine.formatKg(minAssist)} kg assistance ($rirSummary).",
                    supportingData = "Lower counterweight increases effective bodyweight lifted.",
                    recommendation = "Reduce counterweight assistance by 2.5 kg to ${AnalyticsEngine.formatKg(nextAssist)} kg next session and aim for ${latestEx.sessionExercise.targetRepMin}–$repCeiling controlled reps (≥$rirFloor RIR).",
                    reasoning = "Counterweight-assisted machines progress by lowering stack assistance after confirming clean top-end rep mastery across two sessions.",
                    evidenceBasis = "Practical Heuristic",
                    citation = "Double-progression principle adapted for counterbalanced assistance machines",
                    suggestedNextWeightKg = nextAssist
                )
            }

            return ProgressionRecommendation(
                exerciseId = exerciseId,
                exerciseName = exerciseName,
                equipmentUsed = normalizedEq,
                signal = ProgressionSignal.PROGRESS_REPS,
                observed = "Counterweight-assisted $exerciseName logged at ${AnalyticsEngine.formatKg(minAssist)} kg assistance (avg ${String.format("%.1f", avgReps)} reps, $rirSummary).",
                supportingData = "Remember: lower counterweight = greater bodyweight load lifted.",
                recommendation = "Once you hit $repCeiling clean reps across all $reqSets sets with ≥$rirFloor RIR for 2 consecutive sessions, reduce assistance counterweight by 2.5 kg.",
                reasoning = "Assisted machines unload bodyweight via a counterweight; progression means gradually decreasing assistance toward unassisted pull-ups.",
                evidenceBasis = "Practical Heuristic",
                citation = "Double-progression principle adapted for counterbalanced assistance machines",
                suggestedNextWeightKg = minAssist
            )
        }

        if (weightedLatest.isEmpty()) {
            val repsSummary = latestSets.mapNotNull { it.reps }.joinToString(", ")
            return ProgressionRecommendation(
                exerciseId = exerciseId,
                exerciseName = exerciseName,
                equipmentUsed = normalizedEq,
                signal = ProgressionSignal.INSUFFICIENT_DATA,
                observed = "Previous session(s) on $exerciseName have reps recorded (${repsSummary.ifBlank { "none" }}) but resistance load is marked 'Not recorded'.",
                supportingData = "${matchingHistory.size} session(s) logged; 0 weighted working sets on $normalizedEq.",
                recommendation = "Record exact weight/stack pin (kg), reps, and RIR on your next session before making load progression decisions.",
                reasoning = "Accurate double progression requires verified load, repetition, and effort data rather than assumed weights.",
                evidenceBasis = "Practical Heuristic",
                citation = "Currier et al. 2023 BJSM (PMID: 37414459)"
            )
        }

        val targetSets = latestEx.sessionExercise.targetSets.coerceAtLeast(1)
        val targetMin = latestEx.sessionExercise.targetRepMin
        val targetMax = latestEx.sessionExercise.targetRepMax
        val targetRirMin = latestEx.sessionExercise.targetRirMin.coerceAtLeast(1)
        val latestTopWeight = weightedLatest.maxOf { it.weightKg!! }
        val latestAvgReps = weightedLatest.mapNotNull { it.reps }.average()
        val setsWithRir = weightedLatest.mapNotNull { it.rir }
        val latestAvgRir = setsWithRir.takeIf { it.isNotEmpty() }?.average()

        // 3. Explicitly sort readiness records by date DESC, id DESC and scope to recent window
        val sortedRecentReadiness = recentReadiness
            .filter { it.dateEpochDay >= latestSession.scheduledDateEpochDay - READINESS_LOOKBACK_DAYS }
            .sortedWith(compareByDescending<ReadinessCheckInEntity> { it.dateEpochDay }.thenByDescending { it.id })
            .take(2)

        val recentLowRecovery = sortedRecentReadiness.any {
            it.hasRedFlagSymptoms ||
                it.energyLevel <= 4 ||
                it.sleepHours < 6.0 ||
                it.stressLevel >= 8 ||
                it.muscleSoreness >= 8
        }

        // Weighted sessions strictly on the SAME equipment
        val weightedSessions = matchingHistory.filter { (_, ex) ->
            ex.sets.any { !it.isWarmup && it.isCompleted && it.weightKg != null && it.weightKg > 0.0 && (it.reps ?: 0) > 0 }
        }

        // Helper: per-set normalized performance score (avoids false regression when set count changes intentionally)
        fun normalizedSessionPerformance(ex: ExerciseWithSets): Double {
            val valid = ex.sets.filter {
                !it.isWarmup && it.isCompleted && it.weightKg != null && it.weightKg > 0.0 && (it.reps ?: 0) > 0
            }
            if (valid.isEmpty()) return 0.0
            return valid.sumOf { it.weightKg!! * it.reps!! } / valid.size.toDouble()
        }

        // 4. Repeated regression check (3+ comparable sessions with consecutive >3% per-set declines)
        if (weightedSessions.size >= 3) {
            val lastThree = weightedSessions.takeLast(3)
            val perSetScores = lastThree.map { (_, ex) -> normalizedSessionPerformance(ex) }
            val topWeights = lastThree.map { (_, ex) ->
                ex.sets.filter { !it.isWarmup && it.isCompleted && it.weightKg != null && it.weightKg > 0.0 }
                    .maxOfOrNull { it.weightKg!! } ?: 0.0
            }
            val consecutiveDecline = perSetScores[2] < perSetScores[1] * 0.97 &&
                perSetScores[1] < perSetScores[0] * 0.97 &&
                topWeights[2] <= topWeights[1]

            if (consecutiveDecline) {
                return ProgressionRecommendation(
                    exerciseId = exerciseId,
                    exerciseName = exerciseName,
                    equipmentUsed = normalizedEq,
                    signal = ProgressionSignal.REPEATED_REGRESSION,
                    observed = "Per-set working output on $exerciseName ($normalizedEq) declined across two consecutive sessions.",
                    supportingData = "Mean set load×reps across last 3 sessions: ${perSetScores.joinToString(" → ") { "${AnalyticsEngine.formatKg(it)} kg·reps/set" }}.",
                    recommendation = "Hold or reduce load by 5–10% (to ~${AnalyticsEngine.formatKg(roundToIncrement(latestTopWeight * 0.925, 2.5))} kg) or trim 1 set, and review sleep, rest intervals, and weekly fatigue before progressing again.",
                    reasoning = "Multi-session consecutive decline in normalized per-set output indicates accumulated fatigue or under-recovery rather than a single off day.",
                    evidenceBasis = "Practical Heuristic",
                    citation = "ACSM 2026 Overview of Reviews (PMID: 41843416) — autoregulated load & fatigue management",
                    suggestedNextWeightKg = roundToIncrement(latestTopWeight * 0.925, 2.5)
                )
            }
        }

        // 5. Single-session dip: distinguish recovery-linked fatigue from normal biological variation
        if (weightedSessions.size >= 2) {
            val prevEx = weightedSessions[weightedSessions.size - 2].second
            val prevMeanScore = normalizedSessionPerformance(prevEx)
            val currMeanScore = normalizedSessionPerformance(latestEx)
            val prevTopWeight = prevEx.sets
                .filter { !it.isWarmup && it.isCompleted && it.weightKg != null && it.weightKg > 0.0 }
                .maxOfOrNull { it.weightKg!! } ?: 0.0

            // Only treat as a dip when load wasn't just increased (a planned weight jump naturally drops reps initially)
            if (prevMeanScore > 0.0 && currMeanScore < prevMeanScore * 0.92 && latestTopWeight <= prevTopWeight) {
                return if (recentLowRecovery) {
                    ProgressionRecommendation(
                        exerciseId = exerciseId,
                        exerciseName = exerciseName,
                        equipmentUsed = normalizedEq,
                        signal = ProgressionSignal.FATIGUE_CAUTION,
                        observed = "Per-set output dipped on $exerciseName alongside low recent readiness/sleep check-ins.",
                        supportingData = "Mean set output ${AnalyticsEngine.formatKg(prevMeanScore)} → ${AnalyticsEngine.formatKg(currMeanScore)} kg·reps/set; recent readiness flagged low recovery.",
                        recommendation = "Maintain ${AnalyticsEngine.formatKg(latestTopWeight)} kg and consider reducing by 1 working set if warm-up sets feel unusually heavy.",
                        reasoning = "Temporary dips coinciding with poor sleep, high soreness, or high life stress are best managed by keeping technique sharp rather than forcing overload.",
                        evidenceBasis = "Practical Heuristic",
                        citation = "Autoregulated training load management heuristic",
                        suggestedNextWeightKg = latestTopWeight
                    )
                } else {
                    ProgressionRecommendation(
                        exerciseId = exerciseId,
                        exerciseName = exerciseName,
                        equipmentUsed = normalizedEq,
                        signal = ProgressionSignal.MAINTAIN_NORMAL_VARIATION,
                        observed = "Isolated single-session dip observed on $exerciseName ($normalizedEq).",
                        supportingData = "Mean set output ${AnalyticsEngine.formatKg(prevMeanScore)} → ${AnalyticsEngine.formatKg(currMeanScore)} kg·reps/set (single occurrence, normal readiness).",
                        recommendation = "Keep ${AnalyticsEngine.formatKg(latestTopWeight)} kg next session and focus on consistent rest intervals (${latestEx.sessionExercise.defaultRestSeconds}s) and crisp execution.",
                        reasoning = "An isolated single-session fluctuation is normal day-to-day biological variation and does not indicate true regression.",
                        evidenceBasis = "Practical Heuristic",
                        citation = "Exercise science autoregulation principles",
                        suggestedNextWeightKg = latestTopWeight
                    )
                }
            }
        }

        // 6. Evaluate Double-Progression criteria together:
        //    set count, load uniformity, rep target, verified RIR (never assume null RIR is easy), and 2-session confirmation
        fun sessionMeetsTopRepCriteria(ex: ExerciseWithSets, requiredLoadKg: Double): Pair<Boolean, Boolean> {
            val valid = ex.sets.filter {
                !it.isWarmup && it.isCompleted && it.weightKg != null && it.weightKg > 0.0 && (it.reps ?: 0) > 0
            }
            val reqSets = ex.sessionExercise.targetSets.coerceAtLeast(1)
            val repCeiling = ex.sessionExercise.targetRepMax
            val rirFloor = ex.sessionExercise.targetRirMin.coerceAtLeast(1)

            // Equivalent working sets must be at or very close to the working load (>= 95% of requiredLoadKg)
            val comparableSets = valid.filter { it.weightKg!! >= requiredLoadKg * 0.95 }
            val metSetAndRepTargets = comparableSets.size >= reqSets &&
                comparableSets.all { (it.reps ?: 0) >= repCeiling }

            // RIR must be explicitly logged on all comparable working sets and >= rirFloor (never treat null as easy)
            val rirValues = comparableSets.mapNotNull { it.rir }
            val hasVerifiedControlledRir = rirValues.size >= reqSets &&
                rirValues.min() >= 1 &&
                rirValues.average() >= rirFloor.toDouble()

            return metSetAndRepTargets to hasVerifiedControlledRir
        }

        val (latestMetSetAndReps, latestVerifiedRir) = sessionMeetsTopRepCriteria(latestEx, latestTopWeight)

        val isLowerBody = latestEx.libraryExercise?.movementPattern in listOf(
            MovementPattern.SQUAT.name,
            MovementPattern.HIP_HINGE.name,
            MovementPattern.HIP_EXTENSION.name
        )
        val increment = if (isLowerBody) 2.5 else 1.25

        if (latestMetSetAndReps) {
            // Case A: Hit top reps, but RIR was NOT logged -> NEVER assume effort was easy
            if (setsWithRir.size < targetSets) {
                return ProgressionRecommendation(
                    exerciseId = exerciseId,
                    exerciseName = exerciseName,
                    equipmentUsed = normalizedEq,
                    signal = ProgressionSignal.PROGRESS_REPS,
                    observed = "You reached $targetMax+ reps across ${weightedLatest.size} sets at ${AnalyticsEngine.formatKg(latestTopWeight)} kg, but RIR was not logged on all working sets.",
                    supportingData = "Logged RIR on ${setsWithRir.size}/${weightedLatest.size} working sets (missing RIR cannot be treated as easy effort).",
                    recommendation = "Hold ${AnalyticsEngine.formatKg(latestTopWeight)} kg next session and record RIR on every working set. Increase load once you confirm $targetMax reps with ≥$targetRirMin RIR.",
                    reasoning = "Missing effort ratings could conceal near-failure grinding (0 RIR). Verifying reps in reserve prevents premature load jumps and form breakdown.",
                    evidenceBasis = "Practical Heuristic",
                    citation = "ACSM 2026 Overview of Reviews (PMID: 41843416) — RIR-guided load progression",
                    suggestedNextWeightKg = latestTopWeight
                )
            }

            // Case B: Hit top reps, but RIR was too close to failure (< targetRirMin or 0 RIR)
            if (!latestVerifiedRir) {
                return ProgressionRecommendation(
                    exerciseId = exerciseId,
                    exerciseName = exerciseName,
                    equipmentUsed = normalizedEq,
                    signal = ProgressionSignal.PROGRESS_REPS,
                    observed = "You reached $targetMax reps at ${AnalyticsEngine.formatKg(latestTopWeight)} kg, but logged effort was very close to failure (${String.format("%.1f", latestAvgRir ?: 0.0)} avg RIR).",
                    supportingData = "Completed sets: ${weightedLatest.joinToString(", ") { "${AnalyticsEngine.formatKg(it.weightKg!!)}kg×${it.reps} (RIR ${it.rir})" }}.",
                    recommendation = "Maintain ${AnalyticsEngine.formatKg(latestTopWeight)} kg until all $targetSets sets reach $targetMax reps with clean control and ≥$targetRirMin RIR.",
                    reasoning = "Consistent progression without mandatory failure manages fatigue and protects technique quality across a multi-week block.",
                    evidenceBasis = "Scientific Research",
                    citation = "ACSM 2026 Overview of Reviews (PMID: 41843416); Currier et al. 2023 (PMID: 37414459)",
                    suggestedNextWeightKg = latestTopWeight
                )
            }

            // Case C: Recent low recovery -> hold load rather than pushing heavier on a fatigued week
            if (recentLowRecovery) {
                return ProgressionRecommendation(
                    exerciseId = exerciseId,
                    exerciseName = exerciseName,
                    equipmentUsed = normalizedEq,
                    signal = ProgressionSignal.FATIGUE_CAUTION,
                    observed = "Target reps and RIR were met on $exerciseName, but recent readiness check-ins indicate elevated fatigue or low sleep.",
                    supportingData = "Latest sets met $targetMax reps at ${AnalyticsEngine.formatKg(latestTopWeight)} kg; low-recovery readiness logged within $READINESS_LOOKBACK_DAYS days.",
                    recommendation = "Hold ${AnalyticsEngine.formatKg(latestTopWeight)} kg for one more session while recovery stabilizes, then progress by +${AnalyticsEngine.formatKg(increment)} kg.",
                    reasoning = "Delaying load increases during poor recovery windows preserves movement quality and consistency.",
                    evidenceBasis = "Practical Heuristic",
                    citation = "Autoregulated training load management heuristic",
                    suggestedNextWeightKg = latestTopWeight
                )
            }

            // Case D: Confirm across 2 consecutive comparable weighted sessions before increasing load
            val prevWeightedEx = if (weightedSessions.size >= 2) weightedSessions[weightedSessions.size - 2].second else null
            val confirmedTwoSessions = prevWeightedEx != null &&
                prevWeightedEx.sessionExercise.painSeverity < 2 &&
                sessionMeetsTopRepCriteria(prevWeightedEx, latestTopWeight).let { (met, rirOk) -> met && rirOk }

            if (confirmedTwoSessions) {
                val nextLoad = latestTopWeight + increment
                return ProgressionRecommendation(
                    exerciseId = exerciseId,
                    exerciseName = exerciseName,
                    equipmentUsed = normalizedEq,
                    signal = ProgressionSignal.PROGRESS_LOAD,
                    observed = "Confirmed across 2 consecutive sessions on $exerciseName ($normalizedEq): all $targetSets+ working sets hit $targetMax+ reps at ${AnalyticsEngine.formatKg(latestTopWeight)} kg with ${String.format("%.1f", latestAvgRir!!)} avg RIR.",
                    supportingData = "Latest sets: ${weightedLatest.joinToString(", ") { "${AnalyticsEngine.formatKg(it.weightKg!!)}kg×${it.reps} (RIR ${it.rir})" }}.",
                    recommendation = "Increase load modestly to ${AnalyticsEngine.formatKg(nextLoad)} kg next session (+${AnalyticsEngine.formatKg(increment)} kg) and let reps settle near $targetMin–${targetMin + 1} at 1–3 RIR.",
                    reasoning = "Confirming top-end rep mastery across two consecutive sessions prevents jumping weight after a single standout day while driving sustainable strength and hypertrophy.",
                    evidenceBasis = "Scientific Research",
                    citation = "ACSM 2026 Overview of Reviews (PMID: 41843416); Currier et al. 2023 (PMID: 37414459)",
                    suggestedNextWeightKg = nextLoad
                )
            } else {
                return ProgressionRecommendation(
                    exerciseId = exerciseId,
                    exerciseName = exerciseName,
                    equipmentUsed = normalizedEq,
                    signal = ProgressionSignal.PROGRESS_REPS,
                    observed = "Strong session! You reached $targetMax+ reps across all $targetSets sets at ${AnalyticsEngine.formatKg(latestTopWeight)} kg (${String.format("%.1f", latestAvgRir!!)} avg RIR) for the first time.",
                    supportingData = "1 qualifying session at ${AnalyticsEngine.formatKg(latestTopWeight)} kg (2 consecutive sessions required before load jump).",
                    recommendation = "Repeat ${AnalyticsEngine.formatKg(latestTopWeight)} kg on your next session to confirm consistent readiness before adding +${AnalyticsEngine.formatKg(increment)} kg.",
                    reasoning = "Requiring two consecutive sessions at the top of the rep range separates genuine adaptation from a single unusually good day.",
                    evidenceBasis = "Practical Heuristic",
                    citation = "Double-progression confirmation heuristic; ACSM 2026 (PMID: 41843416)",
                    suggestedNextWeightKg = latestTopWeight
                )
            }
        }

        // 7. Default: Build reps / complete target set count at current load
        val rirDisplay = latestAvgRir?.let { String.format("%.1f RIR", it) } ?: "RIR not logged"
        val setNote = if (weightedLatest.size < targetSets) {
            " (${weightedLatest.size}/$targetSets target sets completed)"
        } else ""
        return ProgressionRecommendation(
            exerciseId = exerciseId,
            exerciseName = exerciseName,
            equipmentUsed = normalizedEq,
            signal = ProgressionSignal.PROGRESS_REPS,
            observed = "Working performance on $exerciseName ($normalizedEq) at ${AnalyticsEngine.formatKg(latestTopWeight)} kg (avg ${String.format("%.1f", latestAvgReps)} reps, $rirDisplay)$setNote.",
            supportingData = "Target: $targetSets sets × $targetMin–$targetMax reps at $targetRirMin–${latestEx.sessionExercise.targetRirMax} RIR.",
            recommendation = "Keep ${AnalyticsEngine.formatKg(latestTopWeight)} kg and work toward completing all $targetSets sets at $targetMax reps with logged RIR before adding weight.",
            reasoning = "Progressing repetitions and set consistency across your target range builds work capacity and guarantees earned load increases.",
            evidenceBasis = "Scientific Research",
            citation = "Currier et al. 2023 BJSM (PMID: 37414459) — multi-set progressive overload",
            suggestedNextWeightKg = latestTopWeight
        )
    }

    private fun roundToIncrement(value: Double, step: Double): Double {
        return kotlin.math.round(value / step) * step
    }
}
