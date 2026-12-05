package com.example.domain

import com.example.data.local.EquipmentItemEntity
import com.example.data.local.ExerciseEntity
import com.example.data.local.UserProfileEntity

data class SubstitutionSuggestion(
    val exercise: ExerciseEntity,
    val matchReason: String,
    val equipmentAvailable: Boolean
)

object ExerciseSubstitutionEngine {

    /**
     * Suggests movement-pattern equivalent exercises based on:
     * 1. Exact MovementPattern match (required for primary substitutions; falls back to explicit
     *    similarExerciseIds only if no exact-pattern candidates exist)
     * 2. Overlapping primary target muscles
     * 3. Equipment availability in the user's gym inventory
     * 4. Respecting user's recorded exercisesToAvoid safety limitations
     */
    fun suggestAlternatives(
        currentExercise: ExerciseEntity,
        allExercises: List<ExerciseEntity>,
        equipmentInventory: List<EquipmentItemEntity>,
        profile: UserProfileEntity?
    ): List<SubstitutionSuggestion> {
        val hasConfiguredInventory = equipmentInventory.isNotEmpty()
        val availableIds = equipmentInventory.filter { it.isAvailable }.map { it.id }.toSet()
        val avoidedTerms = profile?.exercisesToAvoid
            ?.split(",", "\n", ";")
            ?.map { it.trim().lowercase() }
            ?.filter { it.isNotBlank() }
            .orEmpty()

        val currentPrimaries = AnalyticsEngine.parseMuscles(currentExercise.primaryMusclesCsv).toSet()
        val explicitSimilar = currentExercise.similarExerciseIdsCsv
            .split(",")
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .toSet()

        val eligibleCandidates = allExercises.filter { candidate ->
            candidate.id != currentExercise.id &&
                avoidedTerms.none { term -> candidate.name.lowercase().contains(term) }
        }

        val samePatternExists = eligibleCandidates.any {
            it.movementPattern == currentExercise.movementPattern
        }

        return eligibleCandidates
            .mapNotNull { candidate ->
                val samePattern = candidate.movementPattern == currentExercise.movementPattern
                val candPrimaries = AnalyticsEngine.parseMuscles(candidate.primaryMusclesCsv).toSet()
                val muscleOverlap = currentPrimaries.intersect(candPrimaries)
                val isSimilar = candidate.id in explicitSimilar

                // Enforce strict movement-pattern preservation when exact-pattern alternatives exist;
                // only include explicit similar equivalents if same-pattern or no same-pattern exists.
                if (!samePattern && (!isSimilar || (samePatternExists && muscleOverlap.isEmpty()))) {
                    return@mapNotNull null
                }

                val isAvailable = !hasConfiguredInventory || candidate.equipmentRequired in availableIds

                val reason = buildString {
                    if (samePattern) append("Exact movement pattern match")
                    else append("Close movement equivalent")
                    if (muscleOverlap.isNotEmpty()) {
                        append(" • Targets ${muscleOverlap.joinToString(", ") { it.displayName }}")
                    }
                    if (!isAvailable) append(" • (Equipment marked unavailable)")
                }

                val score = (if (isAvailable) 100 else 0) +
                    (if (samePattern) 80 else 0) +
                    (if (isSimilar) 30 else 0) +
                    (muscleOverlap.size * 15)

                score to SubstitutionSuggestion(
                    exercise = candidate,
                    matchReason = reason,
                    equipmentAvailable = isAvailable
                )
            }
            .sortedByDescending { it.first }
            .map { it.second }
    }
}
