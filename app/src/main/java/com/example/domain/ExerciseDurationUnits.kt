package com.example.domain

import com.example.data.local.ExerciseEntity
import com.example.data.model.MovementPattern

/**
 * Deterministic duration unit rules for time-based exercises.
 *
 * Cardiovascular exercises (e.g., Walk/Jog, Stationary Bike) store defaultRepMin/Max in minutes
 * and present minute inputs to the user while persisting canonical seconds in WorkoutSetEntity.durationSeconds.
 * Isometric / timed carries (e.g., Front Plank, Farmer's Carry) use seconds throughout.
 */
object ExerciseDurationUnits {

    fun usesMinutesForDuration(exercise: ExerciseEntity?): Boolean {
        if (exercise == null || !exercise.isTimeBased) return false
        return exercise.movementPattern == MovementPattern.CARDIOVASCULAR.name ||
            exercise.id == "walk_jog" ||
            exercise.id == "stationary_bike"
    }

    fun defaultDurationSeconds(exercise: ExerciseEntity): Int? {
        if (!exercise.isTimeBased) return null
        val base = exercise.defaultRepMin.coerceAtLeast(1)
        return if (usesMinutesForDuration(exercise)) base * 60 else base
    }

    fun displayDurationInput(durationSeconds: Int?, useMinutes: Boolean): String {
        if (durationSeconds == null) return ""
        return if (useMinutes) {
            (durationSeconds / 60).toString()
        } else {
            durationSeconds.toString()
        }
    }

    fun parseDurationInputToSeconds(input: String, useMinutes: Boolean): Int? {
        val cleaned = input.filter { it.isDigit() }
        val parsed = cleaned.toIntOrNull() ?: return null
        return if (useMinutes) parsed * 60 else parsed
    }

    fun targetRangeSuffix(exercise: ExerciseEntity?): String = when {
        exercise?.isPerSide == true -> "/side"
        usesMinutesForDuration(exercise) -> " min"
        exercise?.isTimeBased == true -> "s"
        else -> " reps"
    }
}
