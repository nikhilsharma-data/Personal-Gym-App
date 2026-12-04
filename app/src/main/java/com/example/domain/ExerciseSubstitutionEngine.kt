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
     * 1. Same MovementPattern (primary match)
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

        return allExercises
            .filter { candidate ->
                candidate.id != currentExercise.id &&
                    avoidedTerms.none { term -> candidate.name.lowercase().contains(term) }
            }
            .mapNotNull { candidate ->
                val samePattern = candidate.movementPattern == currentExercise.movementPattern
                val candPrimaries = AnalyticsEngine.parseMuscles(candidate.primaryMusclesCsv).toSet()
                val muscleOverlap = currentPrimaries.intersect(candPrimaries)
                val isSimilar = candidate.id in explicitSimilar

                if (!samePattern && !isSimilar && muscleOverlap.isEmpty()) return@mapNotNull null

                val isAvailable = candidate.equipmentRequired in availableIds ||
                    availableIds.isEmpty()

                val reason = buildString {
                    if (samePattern) append("Exact movement pattern match")
                    else if (isSimilar) append("Direct movement equivalent")
                    else append("Shared primary target muscles")
                    if (muscleOverlap.isNotEmpty()) {
                        append(" • Targets ${muscleOverlap.joinToString(", ") { it.displayName }}")
                    }
                    if (!isAvailable) append(" • (Equipment marked unavailable)")
                }

                val score = (if (isAvailable) 100 else 0) +
                    (if (samePattern) 50 else 0) +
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
