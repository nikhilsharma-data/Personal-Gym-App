package com.example.domain

import com.example.data.model.MovementPattern

data class WarmupCooldownStep(
    val title: String,
    val durationOrReps: String,
    val purpose: String,
    val instructions: String,
    val preparesFor: String
)

data class SessionPrepGuide(
    val warmupSteps: List<WarmupCooldownStep>,
    val cooldownSteps: List<WarmupCooldownStep>,
    val cooldownEvidenceNote: String
)

object WarmupCooldownGenerator {

    fun generateForSession(session: SessionWithDetails): SessionPrepGuide {
        val patterns = session.exercises
            .mapNotNull { it.libraryExercise?.movementPattern }
            .mapNotNull { runCatching { MovementPattern.valueOf(it) }.getOrNull() }
            .toSet()

        val firstCompound = session.exercises.firstOrNull {
            val p = it.libraryExercise?.movementPattern
            p != MovementPattern.CARDIOVASCULAR.name &&
                p != MovementPattern.CORE_ANTI_EXTENSION.name &&
                p != MovementPattern.CORE_ANTI_ROTATION.name
        }?.sessionExercise?.exerciseNameSnapshot ?: "First Major Exercise"

        val warmup = mutableListOf(
            WarmupCooldownStep(
                title = "General Pulse Raiser (Treadmill Walk or Easy Bike)",
                durationOrReps = "4–5 minutes",
                purpose = "Gradually raises muscle temperature, joint lubrication, and heart rate without creating fatigue.",
                instructions = "Walk briskly or pedal at an easy conversational pace (RPE 3–4/10). Skip lengthy passive static stretching before lifting.",
                preparesFor = "Full-body circulation & cardiovascular readiness"
            )
        )

        if (patterns.any { it in setOf(MovementPattern.SQUAT, MovementPattern.SINGLE_LEG, MovementPattern.HIP_HINGE, MovementPattern.KNEE_FLEXION) }) {
            warmup.add(
                WarmupCooldownStep(
                    title = "Dynamic Hip & Ankle Mobility Flow",
                    durationOrReps = "8 reps/side + 8 bodyweight squats",
                    purpose = "Prepares hip capsule, ankle dorsiflexion, and knee tracking through active range of motion.",
                    instructions = "Perform controlled leg swings (front-to-back), world's greatest stretch or hip circles, followed by slow bodyweight squats.",
                    preparesFor = "Squat, Hip Hinge & Single-Leg patterns"
                )
            )
        }

        if (patterns.any { it in setOf(MovementPattern.HORIZONTAL_PUSH, MovementPattern.VERTICAL_PUSH, MovementPattern.HORIZONTAL_PULL, MovementPattern.VERTICAL_PULL) }) {
            warmup.add(
                WarmupCooldownStep(
                    title = "Scapular & Shoulder Dynamic Prep",
                    durationOrReps = "10–12 reps each",
                    purpose = "Rehearses shoulder blade retraction/depression and smooth glenohumeral motion.",
                    instructions = "Perform arm circles, band pull-aparts (or scapular wall slides), and controlled thoracic rotations.",
                    preparesFor = "Upper-body Pressing & Pulling patterns"
                )
            )
        }

        warmup.add(
            WarmupCooldownStep(
                title = "Specific Ramp-Up Sets — $firstCompound",
                durationOrReps = "2 light sets (50% × 8, 75% × 4–5)",
                purpose = "Grooves exact movement pattern, seat/pin setup, and neural readiness for your first working load.",
                instructions = "Perform 1–2 non-fatiguing rehearsal sets using the exact movement and machine/weights planned, resting 60 seconds before Working Set 1.",
                preparesFor = firstCompound
            )
        )

        val cooldown = listOf(
            WarmupCooldownStep(
                title = "Gradual Down-Regulation Walk or Spin",
                durationOrReps = "3–5 minutes",
                purpose = "Transitions heart rate and breathing smoothly from training intensity back toward resting baseline.",
                instructions = "Walk slowly on treadmill or spin lightly on stationary bike while letting breathing settle into slow nasal inhales and long exhales.",
                preparesFor = "Post-session autonomic transition"
            ),
            WarmupCooldownStep(
                title = "Optional Comfortable Mobility & Stretching",
                durationOrReps = "2–4 minutes (optional)",
                purpose = "Provides subjective relaxation for areas that feel tight (hips, chest, lats, calves).",
                instructions = "Hold gentle, pain-free positions for 20–30 seconds each (e.g., doorway chest stretch, child's pose lat stretch, standing calf stretch). Keep intensity mild.",
                preparesFor = "Comfort & relaxation"
            ),
            WarmupCooldownStep(
                title = "Post-Session Recovery Check",
                durationOrReps = "1 minute",
                purpose = "Supports hydration, nutrition, and honest session notes for next workout adaptation.",
                instructions = "Drink water, plan a protein-containing meal within your normal routine, and note any exercise setup tweaks or discomfort in your log.",
                preparesFor = "48-hour recovery before next session"
            )
        )

        return SessionPrepGuide(
            warmupSteps = warmup,
            cooldownSteps = cooldown,
            cooldownEvidenceNote = "Evidence note: A brief cool-down can help comfortably transition heart rate and breathing from exercise back to rest, but current exercise science does not show that cool-downs guarantee injury prevention or eliminate delayed-onset muscle soreness (DOMS). Keep it practical and optional."
        )
    }
}
