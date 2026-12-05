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

    private fun normalizeToken(raw: String): String =
        raw.lowercase()
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()

    private fun compactToken(raw: String): String =
        normalizeToken(raw).replace(" ", "")

    private fun singularizeVariant(compact: String): String = when {
        compact.length > 3 && compact.endsWith("es") -> compact.dropLast(2)
        compact.length > 3 && compact.endsWith("s") -> compact.dropLast(1)
        else -> compact
    }

    /**
     * Parses the user's free-text exercisesToAvoid field into normalized restriction tokens
     * and checks whether [exercise] (by name or ID) should be excluded.
     */
    fun isExerciseRestricted(
        exercise: ExerciseEntity,
        profile: UserProfileEntity?
    ): Boolean {
        val rawRestrictions = profile?.exercisesToAvoid.orEmpty()
        if (rawRestrictions.isBlank()) return false

        val avoidedTerms = rawRestrictions
            .split(",", "\n", ";")
            .map { it.trim() }
            .filter { it.isNotBlank() }

        if (avoidedTerms.isEmpty()) return false

        val nameNorm = normalizeToken(exercise.name)
        val nameCompact = compactToken(exercise.name)
        val nameSingular = singularizeVariant(nameCompact)
        val idNorm = normalizeToken(exercise.id)
        val idCompact = compactToken(exercise.id)
        val idSingular = singularizeVariant(idCompact)

        return avoidedTerms.any { rawTerm ->
            val termNorm = normalizeToken(rawTerm)
            val termCompact = compactToken(rawTerm)
            if (termCompact.length < 2) return@any false
            val termSingular = singularizeVariant(termCompact)

            nameNorm.contains(termNorm) ||
                idNorm.contains(termNorm) ||
                nameCompact.contains(termCompact) ||
                idCompact.contains(termCompact) ||
                nameSingular.contains(termSingular) ||
                idSingular.contains(termSingular)
        }
    }

    /**
     * Suggests strictly movement-pattern compatible substitute exercises based on:
     * 1. Exact MovementPattern match (required — never crosses into a different movement pattern)
     * 2. Respecting user's recorded exercisesToAvoid safety limitations (normalized matching)
     * 3. Equipment availability in the user's gym inventory (unavailable equipment is excluded
     *    whenever at least one available same-pattern alternative exists, or always excluded
     *    when [allowUnavailableFallback] is false)
     * 4. Overlapping primary target muscles and curated explicit similar equivalents
     */
    fun suggestAlternatives(
        currentExercise: ExerciseEntity,
        allExercises: List<ExerciseEntity>,
        equipmentInventory: List<EquipmentItemEntity>,
        profile: UserProfileEntity?,
        allowUnavailableFallback: Boolean = true
    ): List<SubstitutionSuggestion> {
        val hasConfiguredInventory = equipmentInventory.isNotEmpty()
        val availableIds = equipmentInventory.filter { it.isAvailable }.map { it.id }.toSet()

        val currentPrimaries = AnalyticsEngine.parseMuscles(currentExercise.primaryMusclesCsv).toSet()
        val explicitSimilar = currentExercise.similarExerciseIdsCsv
            .split(",")
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .toSet()

        val samePatternEligible = allExercises.filter { candidate ->
            candidate.id != currentExercise.id &&
                candidate.movementPattern == currentExercise.movementPattern &&
                !isExerciseRestricted(candidate, profile)
        }

        if (samePatternEligible.isEmpty()) return emptyList()

        val scored = samePatternEligible.map { candidate ->
            val candPrimaries = AnalyticsEngine.parseMuscles(candidate.primaryMusclesCsv).toSet()
            val muscleOverlap = currentPrimaries.intersect(candPrimaries)
            val isSimilar = candidate.id in explicitSimilar
            val isAvailable = !hasConfiguredInventory || candidate.equipmentRequired in availableIds

            val reason = buildString {
                append("Exact movement pattern match")
                if (muscleOverlap.isNotEmpty()) {
                    append(" • Targets ${muscleOverlap.joinToString(", ") { it.displayName }}")
                }
                if (!isAvailable) append(" • (Equipment marked unavailable)")
            }

            val score = (if (isAvailable) 100 else 0) +
                80 +
                (if (isSimilar) 30 else 0) +
                (muscleOverlap.size * 15)

            score to SubstitutionSuggestion(
                exercise = candidate,
                matchReason = reason,
                equipmentAvailable = isAvailable
            )
        }

        val availableOnly = scored.filter { it.second.equipmentAvailable }
        val filtered = when {
            availableOnly.isNotEmpty() -> availableOnly
            allowUnavailableFallback -> scored
            else -> emptyList()
        }

        return filtered
            .sortedWith(compareByDescending<Pair<Int, SubstitutionSuggestion>> { it.first }.thenBy { it.second.exercise.name })
            .map { it.second }
    }
}
