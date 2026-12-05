package com.example.domain

import com.example.data.local.WorkoutSessionEntity
import com.example.data.model.ProgressionSignal

internal object BodyweightAndTimedProgression {

    private const val READINESS_LOOKBACK_DAYS = 7L

    val TIMED_EXERCISE_IDS = setOf(
        "front_plank",
        "farmers_carry",
        "suitcase_carry",
        "walk_jog",
        "stationary_bike"
    )

    val BODYWEIGHT_REP_EXERCISE_IDS = setOf(
        "push_ups",
        "pull_ups",
        "bodyweight_squat",
        "glute_bridge",
        "dead_bug",
        "bird_dog",
        "bodyweight_reverse_lunge"
    )

    /**
     * Progression engine for timed isometric holds, loaded carries, and timed conditioning
     * (e.g., Front Plank, Farmer's Carry, Suitcase Carry, Walk/Jog, Stationary Bike).
     */
    fun evaluateTimedExercise(
        exerciseId: String,
        exerciseName: String,
        normalizedEq: String,
        matchingHistory: List<Pair<WorkoutSessionEntity, ExerciseWithSets>>,
        latestEx: ExerciseWithSets,
        recentLowRecovery: Boolean
    ): ProgressionRecommendation {
        val usesMinutes = ExerciseDurationUnits.usesMinutesForDuration(latestEx.libraryExercise) ||
            (latestEx.libraryExercise == null && (exerciseId == "walk_jog" || exerciseId == "stationary_bike"))
        val targetSets = latestEx.sessionExercise.targetSets.coerceAtLeast(1)
        val targetMinSec = if (usesMinutes) latestEx.sessionExercise.targetRepMin * 60 else latestEx.sessionExercise.targetRepMin
        val targetMaxSec = if (usesMinutes) latestEx.sessionExercise.targetRepMax * 60 else latestEx.sessionExercise.targetRepMax

        fun validTimedSets(ex: ExerciseWithSets) = ex.sets.filter {
            !it.isWarmup && it.isCompleted && (it.durationSeconds ?: 0) > 0
        }

        fun meanDurationSeconds(ex: ExerciseWithSets): Double? {
            val valid = validTimedSets(ex)
            if (valid.isEmpty()) return null
            val topSets = valid
                .sortedByDescending { it.durationSeconds!! }
                .take(ex.sessionExercise.targetSets.coerceAtLeast(1))
            return topSets.sumOf { it.durationSeconds!! } / topSets.size.toDouble()
        }

        fun meetsTopDuration(ex: ExerciseWithSets): Boolean {
            val valid = validTimedSets(ex)
            val reqSets = ex.sessionExercise.targetSets.coerceAtLeast(1)
            val exUsesMin = ExerciseDurationUnits.usesMinutesForDuration(ex.libraryExercise) ||
                (ex.libraryExercise == null && (ex.sessionExercise.exerciseId == "walk_jog" || ex.sessionExercise.exerciseId == "stationary_bike"))
            val ceilingSec = if (exUsesMin) ex.sessionExercise.targetRepMax * 60 else ex.sessionExercise.targetRepMax
            return valid.size >= reqSets && valid.all { (it.durationSeconds ?: 0) >= ceilingSec }
        }

        fun formatTime(seconds: Double): String {
            val rounded = kotlin.math.round(seconds).toInt().coerceAtLeast(0)
            return if (usesMinutes) {
                if (rounded % 60 == 0) "${rounded / 60} min" else AnalyticsEngine.formatDuration(rounded)
            } else {
                AnalyticsEngine.formatDuration(rounded)
            }
        }

        val latestValid = validTimedSets(latestEx)
        if (latestValid.isEmpty()) {
            val unitLabel = if (usesMinutes) "duration (min)" else "hold duration (sec)"
            return ProgressionRecommendation(
                exerciseId = exerciseId,
                exerciseName = exerciseName,
                equipmentUsed = normalizedEq,
                signal = ProgressionSignal.INSUFFICIENT_DATA,
                observed = "Previous session(s) on $exerciseName have no completed $unitLabel recorded.",
                supportingData = "${matchingHistory.size} session(s) logged; 0 completed timed sets.",
                recommendation = "Log your completed $unitLabel across all $targetSets target set(s) so timed progression can be evaluated.",
                reasoning = "Timed holds, carries, and aerobic sessions progress by verified duration rather than external load alone.",
                evidenceBasis = "Practical Heuristic",
                citation = "ACSM 2026 Overview of Reviews (PMID: 41843416)"
            )
        }

        val timedSessions = matchingHistory.filter { (_, ex) -> meanDurationSeconds(ex) != null }
        val latestMeanSec = meanDurationSeconds(latestEx)!!

        // 1. Repeated regression across 3 consecutive timed sessions (>3% duration drop twice in a row)
        if (timedSessions.size >= 3) {
            val lastThree = timedSessions.takeLast(3).map { (_, ex) -> meanDurationSeconds(ex)!! }
            if (lastThree[2] < lastThree[1] * 0.97 && lastThree[1] < lastThree[0] * 0.97) {
                val deloadStep = if (usesMinutes) 120.0 else 5.0
                val holdTarget = (latestMeanSec - deloadStep).coerceAtLeast(if (usesMinutes) 300.0 else 15.0)
                return ProgressionRecommendation(
                    exerciseId = exerciseId,
                    exerciseName = exerciseName,
                    equipmentUsed = normalizedEq,
                    signal = ProgressionSignal.REPEATED_REGRESSION,
                    observed = "Completed duration on $exerciseName declined across two consecutive sessions.",
                    supportingData = "Mean duration/set across last 3 sessions: ${lastThree.joinToString(" → ") { formatTime(it) }}.",
                    recommendation = "Hold or briefly step back to ~${formatTime(holdTarget)} per set with crisp trunk/postural alignment and review sleep and recovery before increasing duration again.",
                    reasoning = "Consecutive declines in timed hold or conditioning duration signal accumulated fatigue rather than a single off day.",
                    evidenceBasis = "Practical Heuristic",
                    citation = "ACSM 2026 Overview of Reviews (PMID: 41843416) — fatigue-managed progression"
                )
            }
        }

        // 2. Single-session dip (>8% duration drop)
        if (timedSessions.size >= 2) {
            val prevMeanSec = meanDurationSeconds(timedSessions[timedSessions.size - 2].second)!!
            if (prevMeanSec > 0.0 && latestMeanSec < prevMeanSec * 0.92) {
                return if (recentLowRecovery) {
                    ProgressionRecommendation(
                        exerciseId = exerciseId,
                        exerciseName = exerciseName,
                        equipmentUsed = normalizedEq,
                        signal = ProgressionSignal.FATIGUE_CAUTION,
                        observed = "Completed duration dipped on $exerciseName alongside low recent readiness/sleep check-ins.",
                        supportingData = "Mean duration/set ${formatTime(prevMeanSec)} → ${formatTime(latestMeanSec)}; low-recovery readiness logged within $READINESS_LOOKBACK_DAYS days.",
                        recommendation = "Hold ~${formatTime(latestMeanSec)} per set next session and keep breathing and posture controlled while recovery stabilizes.",
                        reasoning = "Temporary duration dips during low-recovery windows are best handled by maintaining quality rather than pushing time under fatigue.",
                        evidenceBasis = "Practical Heuristic",
                        citation = "Autoregulated training load management heuristic"
                    )
                } else {
                    ProgressionRecommendation(
                        exerciseId = exerciseId,
                        exerciseName = exerciseName,
                        equipmentUsed = normalizedEq,
                        signal = ProgressionSignal.MAINTAIN_NORMAL_VARIATION,
                        observed = "Isolated single-session duration dip observed on $exerciseName.",
                        supportingData = "Mean duration/set ${formatTime(prevMeanSec)} → ${formatTime(latestMeanSec)} (single occurrence, normal readiness).",
                        recommendation = "Repeat your target hold/duration (${formatTime(prevMeanSec)}) next session with full rest intervals (${latestEx.sessionExercise.defaultRestSeconds}s) and strict form.",
                        reasoning = "A single off session is normal day-to-day variation and does not indicate true regression.",
                        evidenceBasis = "Practical Heuristic",
                        citation = "Exercise science autoregulation principles"
                    )
                }
            }
        }

        // 3. Top-end duration mastery across all target sets
        if (meetsTopDuration(latestEx)) {
            if (recentLowRecovery) {
                return ProgressionRecommendation(
                    exerciseId = exerciseId,
                    exerciseName = exerciseName,
                    equipmentUsed = normalizedEq,
                    signal = ProgressionSignal.FATIGUE_CAUTION,
                    observed = "You reached your top target duration (${formatTime(targetMaxSec.toDouble())}) on $exerciseName, but recent readiness check-ins indicate elevated fatigue or low sleep.",
                    supportingData = "Latest sets: ${latestValid.joinToString(", ") { formatTime(it.durationSeconds!!.toDouble()) }}; low recovery within $READINESS_LOOKBACK_DAYS days.",
                    recommendation = "Hold ${formatTime(targetMaxSec.toDouble())} for one more session while recovery rebounds before advancing duration or difficulty.",
                    reasoning = "Delaying progression during low-recovery windows preserves postural control and tendon tolerance.",
                    evidenceBasis = "Practical Heuristic",
                    citation = "Autoregulated training load management heuristic"
                )
            }

            val prevTimedEx = if (timedSessions.size >= 2) timedSessions[timedSessions.size - 2].second else null
            val confirmedTwoSessions = prevTimedEx != null &&
                prevTimedEx.sessionExercise.painSeverity < 2 &&
                meetsTopDuration(prevTimedEx)

            if (confirmedTwoSessions) {
                val nextDurationSec = if (usesMinutes) targetMaxSec + 120 else targetMaxSec + 10
                val harderOptions = latestEx.libraryExercise?.advancedAlternatives?.takeIf { it.isNotBlank() }
                val stepGuidance = if (usesMinutes) {
                    "Increase duration modestly by +2 min (to ${formatTime(nextDurationSec.toDouble())}) or introduce slightly brisker aerobic intervals while maintaining conversational effort."
                } else {
                    buildString {
                        append("Extend holds/carries by +5–10s (toward ${formatTime(nextDurationSec.toDouble())})")
                        if (harderOptions != null) {
                            append(" or progress to a harder variation ($harderOptions)")
                        }
                        append(" while keeping trunk bracing and posture strict.")
                    }
                }
                return ProgressionRecommendation(
                    exerciseId = exerciseId,
                    exerciseName = exerciseName,
                    equipmentUsed = normalizedEq,
                    signal = ProgressionSignal.PROGRESS_LOAD,
                    observed = "Confirmed across 2 consecutive sessions on $exerciseName: hit ${formatTime(targetMaxSec.toDouble())}+ across all $targetSets set(s).",
                    supportingData = "Latest timed sets: ${latestValid.joinToString(", ") { formatTime(it.durationSeconds!!.toDouble()) }}.",
                    recommendation = stepGuidance,
                    reasoning = "Confirming top-end duration mastery across two consecutive sessions verifies muscular endurance and postural control before raising duration or difficulty.",
                    evidenceBasis = "Practical Heuristic",
                    citation = "ACSM 2026 Overview of Reviews (PMID: 41843416); WHO 2020 Physical Activity Guidelines"
                )
            } else {
                return ProgressionRecommendation(
                    exerciseId = exerciseId,
                    exerciseName = exerciseName,
                    equipmentUsed = normalizedEq,
                    signal = ProgressionSignal.PROGRESS_REPS,
                    observed = "Strong timed session! You reached ${formatTime(targetMaxSec.toDouble())}+ across all $targetSets set(s) on $exerciseName for the first time.",
                    supportingData = "1 qualifying session at ${formatTime(targetMaxSec.toDouble())} (2 consecutive sessions required before progressing).",
                    recommendation = "Repeat ${formatTime(targetMaxSec.toDouble())} next session with clean bracing and breathing to confirm consistency before increasing duration or difficulty.",
                    reasoning = "Requiring two consecutive qualifying sessions separates genuine endurance adaptation from a single standout day.",
                    evidenceBasis = "Practical Heuristic",
                    citation = "Progressive overload confirmation heuristic; ACSM 2026 (PMID: 41843416)"
                )
            }
        }

        // 4. Default: build duration cleanly within target range
        val setNote = if (latestValid.size < targetSets) " (${latestValid.size}/$targetSets target sets completed)" else ""
        val nextStepLabel = if (usesMinutes) "+1–2 min" else "+5s"
        return ProgressionRecommendation(
            exerciseId = exerciseId,
            exerciseName = exerciseName,
            equipmentUsed = normalizedEq,
            signal = ProgressionSignal.PROGRESS_REPS,
            observed = "Timed performance on $exerciseName averaged ${formatTime(latestMeanSec)} per set$setNote.",
            supportingData = "Target: $targetSets set(s) × ${formatTime(targetMinSec.toDouble())}–${formatTime(targetMaxSec.toDouble())}.",
            recommendation = "Add $nextStepLabel gradually until you complete all $targetSets set(s) at ${formatTime(targetMaxSec.toDouble())} with strict technique for 2 consecutive sessions.",
            reasoning = "Incremental duration progression builds isometric trunk endurance and aerobic work capacity without compromising form.",
            evidenceBasis = "Practical Heuristic",
            citation = "ACSM 2026 Overview of Reviews (PMID: 41843416)"
        )
    }

    /**
     * Progression engine for un-weighted bodyweight exercises (e.g., Push-Ups, Bodyweight Pull-Ups,
     * Bodyweight Squats, Glute Bridge, Dead Bug, Bird Dog, Reverse Lunge).
     * Evaluates reps, set count, verified RIR (missing RIR is never treated as easy), readiness,
     * 2-session confirmation, and recommends leverage/variation progression or modest external load.
     */
    fun evaluateBodyweightExercise(
        exerciseId: String,
        exerciseName: String,
        normalizedEq: String,
        matchingHistory: List<Pair<WorkoutSessionEntity, ExerciseWithSets>>,
        latestEx: ExerciseWithSets,
        recentLowRecovery: Boolean
    ): ProgressionRecommendation {
        val targetSets = latestEx.sessionExercise.targetSets.coerceAtLeast(1)
        val targetMin = latestEx.sessionExercise.targetRepMin
        val targetMax = latestEx.sessionExercise.targetRepMax
        val targetRirMin = latestEx.sessionExercise.targetRirMin.coerceAtLeast(1)

        fun validRepSets(ex: ExerciseWithSets) = ex.sets.filter {
            !it.isWarmup && it.isCompleted && (it.reps ?: 0) > 0
        }

        fun meanRepsPerSet(ex: ExerciseWithSets): Double? {
            val valid = validRepSets(ex)
            if (valid.isEmpty()) return null
            val topSets = valid
                .sortedByDescending { it.reps!! }
                .take(ex.sessionExercise.targetSets.coerceAtLeast(1))
            return topSets.sumOf { it.reps!! } / topSets.size.toDouble()
        }

        fun sessionCriteria(ex: ExerciseWithSets): Triple<Boolean, Boolean, Int> {
            val valid = validRepSets(ex)
            val reqSets = ex.sessionExercise.targetSets.coerceAtLeast(1)
            val repCeiling = ex.sessionExercise.targetRepMax
            val rirFloor = ex.sessionExercise.targetRirMin.coerceAtLeast(1)
            val metReps = valid.size >= reqSets && valid.all { (it.reps ?: 0) >= repCeiling }
            val rirs = valid.mapNotNull { it.rir }
            val rirOk = rirs.size >= valid.size &&
                rirs.size >= reqSets &&
                rirs.min() >= 1 &&
                rirs.average() >= rirFloor.toDouble()
            return Triple(metReps, rirOk, rirs.size)
        }

        val latestValid = validRepSets(latestEx)
        if (latestValid.isEmpty()) {
            return ProgressionRecommendation(
                exerciseId = exerciseId,
                exerciseName = exerciseName,
                equipmentUsed = normalizedEq,
                signal = ProgressionSignal.INSUFFICIENT_DATA,
                observed = "No completed bodyweight repetitions recorded yet for $exerciseName.",
                supportingData = "${matchingHistory.size} session(s) logged; 0 completed rep sets.",
                recommendation = "Log your completed reps and RIR (target $targetMin–$targetMax reps at $targetRirMin–${latestEx.sessionExercise.targetRirMax} RIR) to track bodyweight progression.",
                reasoning = "Bodyweight progression tracks repetition mastery and effort across working sets before advancing leverage or adding external weight.",
                evidenceBasis = "Practical Heuristic",
                citation = "ACSM 2026 Overview of Reviews (PMID: 41843416)"
            )
        }

        val repSessions = matchingHistory.filter { (_, ex) -> meanRepsPerSet(ex) != null }
        val latestMeanReps = meanRepsPerSet(latestEx)!!
        val latestRirs = latestValid.mapNotNull { it.rir }
        val latestAvgRir = latestRirs.takeIf { it.isNotEmpty() }?.average()
        val rirSummary = latestAvgRir?.let { String.format("%.1f RIR", it) } ?: "RIR not logged"

        // 1. Repeated regression across 3 consecutive bodyweight sessions (>3% rep drop twice in a row)
        if (repSessions.size >= 3) {
            val lastThree = repSessions.takeLast(3).map { (_, ex) -> meanRepsPerSet(ex)!! }
            if (lastThree[2] < lastThree[1] * 0.97 && lastThree[1] < lastThree[0] * 0.97) {
                val easierOptions = latestEx.libraryExercise?.easierAlternatives?.takeIf { it.isNotBlank() }
                val stepBackTip = if (easierOptions != null) {
                    "Hold reps steady, trim 1 set, or briefly regress to an easier variation ($easierOptions) while sleep and recovery rebound."
                } else {
                    "Hold reps steady or trim 1 set and review sleep, soreness, and rest intervals before pushing rep volume again."
                }
                return ProgressionRecommendation(
                    exerciseId = exerciseId,
                    exerciseName = exerciseName,
                    equipmentUsed = normalizedEq,
                    signal = ProgressionSignal.REPEATED_REGRESSION,
                    observed = "Completed bodyweight reps per set on $exerciseName declined across two consecutive sessions.",
                    supportingData = "Mean reps/set across last 3 sessions: ${lastThree.joinToString(" → ") { String.format("%.1f", it) }}.",
                    recommendation = stepBackTip,
                    reasoning = "Consecutive declines in bodyweight rep output indicate accumulated fatigue rather than normal day-to-day noise.",
                    evidenceBasis = "Practical Heuristic",
                    citation = "ACSM 2026 Overview of Reviews (PMID: 41843416) — autoregulated fatigue management"
                )
            }
        }

        // 2. Single-session rep dip (>8% drop)
        if (repSessions.size >= 2) {
            val prevMeanReps = meanRepsPerSet(repSessions[repSessions.size - 2].second)!!
            if (prevMeanReps > 0.0 && latestMeanReps < prevMeanReps * 0.92) {
                return if (recentLowRecovery) {
                    ProgressionRecommendation(
                        exerciseId = exerciseId,
                        exerciseName = exerciseName,
                        equipmentUsed = normalizedEq,
                        signal = ProgressionSignal.FATIGUE_CAUTION,
                        observed = "Bodyweight rep output dipped on $exerciseName alongside low recent readiness/sleep check-ins.",
                        supportingData = "Mean reps/set ${String.format("%.1f", prevMeanReps)} → ${String.format("%.1f", latestMeanReps)}; low-recovery readiness logged within $READINESS_LOOKBACK_DAYS days.",
                        recommendation = "Maintain current variation and cap sets at crisp technical reps (2–3 RIR) until recovery improves.",
                        reasoning = "Temporary dips coinciding with low sleep or elevated stress respond best to holding volume steady rather than grinding reps.",
                        evidenceBasis = "Practical Heuristic",
                        citation = "Autoregulated training load management heuristic"
                    )
                } else {
                    ProgressionRecommendation(
                        exerciseId = exerciseId,
                        exerciseName = exerciseName,
                        equipmentUsed = normalizedEq,
                        signal = ProgressionSignal.MAINTAIN_NORMAL_VARIATION,
                        observed = "Isolated single-session rep dip observed on $exerciseName.",
                        supportingData = "Mean reps/set ${String.format("%.1f", prevMeanReps)} → ${String.format("%.1f", latestMeanReps)} (single occurrence, normal readiness).",
                        recommendation = "Keep the same bodyweight variation next session with full rest intervals (${latestEx.sessionExercise.defaultRestSeconds}s) and controlled tempo.",
                        reasoning = "An isolated single-session fluctuation is normal day-to-day variation and does not indicate true regression.",
                        evidenceBasis = "Practical Heuristic",
                        citation = "Exercise science autoregulation principles"
                    )
                }
            }
        }

        // 3. Evaluate top-end rep target + verified RIR + readiness + 2-session confirmation
        val (latestMetReps, latestRirOk, rirCount) = sessionCriteria(latestEx)
        if (latestMetReps) {
            if (rirCount < latestValid.size || rirCount < targetSets) {
                return ProgressionRecommendation(
                    exerciseId = exerciseId,
                    exerciseName = exerciseName,
                    equipmentUsed = normalizedEq,
                    signal = ProgressionSignal.PROGRESS_REPS,
                    observed = "You reached $targetMax+ reps across all $targetSets sets on $exerciseName, but RIR was not logged on every working set.",
                    supportingData = "Logged RIR on $rirCount/${latestValid.size} working sets (missing RIR cannot be treated as easy effort).",
                    recommendation = "Repeat $exerciseName next session and log RIR on every working set before advancing to a harder variation or adding external weight.",
                    reasoning = "Unlogged effort may conceal near-failure reps; verifying RIR ensures safe progression to harder bodyweight leverage or added load.",
                    evidenceBasis = "Practical Heuristic",
                    citation = "ACSM 2026 Overview of Reviews (PMID: 41843416) — RIR-guided progression"
                )
            }

            if (!latestRirOk) {
                return ProgressionRecommendation(
                    exerciseId = exerciseId,
                    exerciseName = exerciseName,
                    equipmentUsed = normalizedEq,
                    signal = ProgressionSignal.PROGRESS_REPS,
                    observed = "You reached $targetMax+ reps on $exerciseName, but effort was very close to failure ($rirSummary).",
                    supportingData = "Target ≥$targetRirMin RIR across all $targetSets sets before advancing variation or adding external load.",
                    recommendation = "Stay on $exerciseName and refine tempo/control until all $targetSets sets hit $targetMax clean reps with ≥$targetRirMin RIR.",
                    reasoning = "Leaving 1–3 reps in reserve maintains full range of motion and joint recovery during bodyweight progression.",
                    evidenceBasis = "Scientific Research",
                    citation = "ACSM 2026 Overview of Reviews (PMID: 41843416); Currier et al. 2023 (PMID: 37414459)"
                )
            }

            if (recentLowRecovery) {
                return ProgressionRecommendation(
                    exerciseId = exerciseId,
                    exerciseName = exerciseName,
                    equipmentUsed = normalizedEq,
                    signal = ProgressionSignal.FATIGUE_CAUTION,
                    observed = "Target bodyweight reps and RIR were met on $exerciseName, but recent readiness check-ins show elevated fatigue or low sleep.",
                    supportingData = "Latest sets met $targetMax reps ($rirSummary); low-recovery readiness logged within $READINESS_LOOKBACK_DAYS days.",
                    recommendation = "Hold $exerciseName for one more session while recovery stabilizes, then advance to a harder variation or add modest external load.",
                    reasoning = "Delaying harder leverage progressions during low-recovery windows protects shoulders, elbows, and knees.",
                    evidenceBasis = "Practical Heuristic",
                    citation = "Autoregulated training load management heuristic"
                )
            }

            val prevRepEx = if (repSessions.size >= 2) repSessions[repSessions.size - 2].second else null
            val confirmedTwoSessions = prevRepEx != null &&
                prevRepEx.sessionExercise.painSeverity < 2 &&
                sessionCriteria(prevRepEx).let { (m, r, _) -> m && r }

            if (confirmedTwoSessions) {
                val harderOptions = latestEx.libraryExercise?.advancedAlternatives?.takeIf { it.isNotBlank() }
                val advanceTip = buildString {
                    append("Progress difficulty next session: ")
                    if (harderOptions != null) {
                        append("move to a harder variation ($harderOptions)")
                    } else {
                        append("slow eccentric tempo (3s lowering) or advance leverage")
                    }
                    append(", or add modest external load (+2.5 kg backpack/vest/dumbbell) and rebuild from $targetMin reps at $targetRirMin–${latestEx.sessionExercise.targetRirMax} RIR.")
                }
                return ProgressionRecommendation(
                    exerciseId = exerciseId,
                    exerciseName = exerciseName,
                    equipmentUsed = normalizedEq,
                    signal = ProgressionSignal.PROGRESS_LOAD,
                    observed = "Confirmed across 2 consecutive sessions on $exerciseName: hit $targetMax+ clean bodyweight reps across all $targetSets sets ($rirSummary).",
                    supportingData = "Latest sets: ${latestValid.joinToString(", ") { "${it.reps} reps (RIR ${it.rir})" }}.",
                    recommendation = advanceTip,
                    reasoning = "Confirming top-end bodyweight rep mastery across two consecutive sessions justifies progressing mechanical leverage or adding external load.",
                    evidenceBasis = "Scientific Research",
                    citation = "ACSM 2026 Overview of Reviews (PMID: 41843416); Currier et al. 2023 (PMID: 37414459)"
                )
            } else {
                return ProgressionRecommendation(
                    exerciseId = exerciseId,
                    exerciseName = exerciseName,
                    equipmentUsed = normalizedEq,
                    signal = ProgressionSignal.PROGRESS_REPS,
                    observed = "Strong bodyweight session! You hit $targetMax+ reps across all $targetSets sets on $exerciseName ($rirSummary) for the first time.",
                    supportingData = "1 qualifying session at $targetMax+ reps (2 consecutive sessions required before progressing variation/load).",
                    recommendation = "Repeat $exerciseName next session at $targetMax+ clean reps with ≥$targetRirMin RIR to confirm consistency before progressing difficulty or adding weight.",
                    reasoning = "Requiring two consecutive sessions separates true strength gains from a single standout day.",
                    evidenceBasis = "Practical Heuristic",
                    citation = "Double-progression confirmation heuristic; ACSM 2026 (PMID: 41843416)"
                )
            }
        }

        // 4. Default: build bodyweight reps within target range
        val setNote = if (latestValid.size < targetSets) " (${latestValid.size}/$targetSets target sets completed)" else ""
        return ProgressionRecommendation(
            exerciseId = exerciseId,
            exerciseName = exerciseName,
            equipmentUsed = normalizedEq,
            signal = ProgressionSignal.PROGRESS_REPS,
            observed = "Bodyweight $exerciseName averaged ${String.format("%.1f", latestMeanReps)} reps/set ($rirSummary)$setNote.",
            supportingData = "Target: $targetSets sets × $targetMin–$targetMax strict reps at $targetRirMin–${latestEx.sessionExercise.targetRirMax} RIR.",
            recommendation = "Add 1–2 clean reps per set over upcoming sessions until all $targetSets sets reach $targetMax reps with logged RIR before advancing variation or adding external weight.",
            reasoning = "Repetition progression across full range of motion builds strength and muscular endurance safely before increasing mechanical difficulty.",
            evidenceBasis = "Scientific Research",
            citation = "Currier et al. 2023 BJSM (PMID: 37414459) — progressive overload across load spectrum"
        )
    }
}
