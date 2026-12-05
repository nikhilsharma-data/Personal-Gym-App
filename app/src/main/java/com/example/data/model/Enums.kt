package com.example.data.model

enum class MuscleGroup(val displayName: String, val region: String) {
    CHEST("Chest", "Upper Push"),
    FRONT_DELTOIDS("Front Deltoids", "Upper Push"),
    SIDE_DELTOIDS("Side Deltoids", "Upper Push"),
    REAR_DELTOIDS("Rear Deltoids", "Upper Pull"),
    TRICEPS("Triceps", "Upper Push"),
    BICEPS("Biceps", "Upper Pull"),
    FOREARMS("Forearms", "Upper Pull"),
    LATS("Lats", "Upper Pull"),
    UPPER_BACK("Upper Back", "Upper Pull"),
    TRAPS("Traps", "Upper Pull"),
    LOWER_BACK("Lower Back / Spinal Erectors", "Posterior Chain"),
    QUADRICEPS("Quadriceps", "Lower Body"),
    HAMSTRINGS("Hamstrings", "Lower Body"),
    GLUTES("Glutes", "Lower Body"),
    CALVES("Calves", "Lower Body"),
    ABDOMINALS("Abdominals", "Core"),
    OBLIQUES("Obliques", "Core")
}

enum class MovementPattern(val displayName: String, val balanceCategory: String) {
    HORIZONTAL_PUSH("Horizontal Push", "PUSH"),
    VERTICAL_PUSH("Vertical Push", "PUSH"),
    HORIZONTAL_PULL("Horizontal Pull", "PULL"),
    VERTICAL_PULL("Vertical Pull", "PULL"),
    SQUAT("Squat", "LOWER"),
    HIP_HINGE("Hip Hinge", "LOWER"),
    SINGLE_LEG("Single-Leg Movement", "LOWER"),
    KNEE_FLEXION("Knee Flexion", "LOWER"),
    HIP_EXTENSION("Hip Extension", "LOWER"),
    CORE_ANTI_EXTENSION("Core Anti-Extension", "CORE"),
    CORE_ANTI_ROTATION("Core Anti-Rotation", "CORE"),
    LOADED_CARRY("Loaded Carry", "CORE"),
    CARDIOVASCULAR("Cardiovascular Conditioning", "CARDIO"),
    ELBOW_FLEXION("Elbow Flexion (Biceps)", "ISOLATION"),
    ELBOW_EXTENSION("Elbow Extension (Triceps)", "ISOLATION"),
    SHOULDER_ABDUCTION("Shoulder Abduction (Side Delts)", "ISOLATION"),
    ANKLE_PLANTARFLEXION("Ankle Plantarflexion (Calves)", "ISOLATION")
}

enum class EquipmentCategory(val displayName: String) {
    MACHINES("Machines"),
    CABLES("Cables"),
    DUMBBELLS("Dumbbells"),
    BARBELLS("Barbells"),
    BODYWEIGHT("Bodyweight"),
    CARDIO("Cardio")
}

enum class WorkoutStatus(val displayName: String) {
    PLANNED("Planned"),
    IN_PROGRESS("In Progress"),
    COMPLETED("Completed"),
    SKIPPED("Skipped")
}

enum class EvidenceLevel(val displayName: String) {
    STRONG_GUIDELINE("Recognized Professional Guideline"),
    SYSTEMATIC_REVIEW_META_ANALYSIS("Systematic Review / Meta-Analysis"),
    RCT("Randomized Controlled Trial"),
    LIMITED_UNCERTAIN("Limited / Emerging Evidence"),
    PRACTICAL_HEURISTIC("Practical Coaching Heuristic")
}

enum class RecommendationStatus(val displayName: String) {
    PENDING("Pending Review"),
    APPROVED("Approved"),
    MODIFIED("Modified"),
    REJECTED("Rejected")
}

enum class ProgressionSignal(val displayName: String) {
    INSUFFICIENT_DATA("Insufficient Data"),
    PROGRESS_LOAD("Ready for Small Load Increase"),
    PROGRESS_REPS("Build Reps at Current Load"),
    MAINTAIN_NORMAL_VARIATION("Maintain — Normal Session Variation"),
    FATIGUE_CAUTION("Fatigue Caution — Review Recovery"),
    REPEATED_REGRESSION("Repeated Regression — Adjust Load/Volume")
}

enum class CardioActivityType(val displayName: String) {
    RUNNING("Running"),
    WALKING("Walking"),
    CYCLING("Cycling"),
    OTHER("Other");

    companion object {
        fun fromNameOrNull(raw: String?): CardioActivityType? {
            if (raw.isNullOrBlank()) return null
            return entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) }
        }
    }
}
