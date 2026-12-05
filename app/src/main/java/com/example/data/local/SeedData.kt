package com.example.data.local

import com.example.data.model.CardioActivityType
import com.example.data.model.EquipmentCategory
import com.example.data.model.EvidenceLevel
import com.example.data.model.WorkoutStatus
import java.time.Clock
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

object SeedData {

    val defaultEquipment: List<EquipmentItemEntity> = listOf(
        EquipmentItemEntity("eq_leg_press", "Leg Press Machine", EquipmentCategory.MACHINES.name, true),
        EquipmentItemEntity("eq_seated_leg_curl", "Seated Leg Curl Machine", EquipmentCategory.MACHINES.name, true),
        EquipmentItemEntity("eq_lying_leg_curl", "Lying Leg Curl Machine", EquipmentCategory.MACHINES.name, true),
        EquipmentItemEntity("eq_chest_supported_row", "Chest-Supported Row Machine", EquipmentCategory.MACHINES.name, true),
        EquipmentItemEntity("eq_chest_press_machine", "Machine Chest Press", EquipmentCategory.MACHINES.name, true),
        EquipmentItemEntity("eq_shoulder_press_machine", "Machine Shoulder Press", EquipmentCategory.MACHINES.name, true),
        EquipmentItemEntity("eq_smith_machine", "Smith Machine", EquipmentCategory.MACHINES.name, true),
        EquipmentItemEntity("eq_assisted_pullup", "Assisted Pull-Up / Dip Machine", EquipmentCategory.MACHINES.name, true),
        EquipmentItemEntity("eq_calf_raise", "Standing Calf Raise Machine", EquipmentCategory.MACHINES.name, true),
        EquipmentItemEntity("eq_lat_pulldown", "Lat Pulldown Cable Station", EquipmentCategory.CABLES.name, true),
        EquipmentItemEntity("eq_cable_row", "Seated Cable Row Station", EquipmentCategory.CABLES.name, true),
        EquipmentItemEntity("eq_cable_tower", "Adjustable Dual Cable Tower", EquipmentCategory.CABLES.name, true),
        EquipmentItemEntity("eq_dumbbells", "Dumbbells & Adjustable Bench", EquipmentCategory.DUMBBELLS.name, true),
        EquipmentItemEntity("eq_barbell_rack", "Barbell & Power Rack", EquipmentCategory.BARBELLS.name, true),
        EquipmentItemEntity("eq_pullup_bar", "Overhead Pull-Up Bar", EquipmentCategory.BODYWEIGHT.name, true),
        EquipmentItemEntity("eq_bodyweight_mat", "Floor Mat & Open Bodyweight Space", EquipmentCategory.BODYWEIGHT.name, true),
        EquipmentItemEntity("eq_treadmill", "Treadmill / Track", EquipmentCategory.CARDIO.name, true),
        EquipmentItemEntity("eq_stationary_bike", "Stationary Bike", EquipmentCategory.CARDIO.name, true)
    )

    val defaultEvidenceSources: List<EvidenceSourceEntity> = listOf(
        EvidenceSourceEntity(
            title = "Resistance Training Prescription for Muscle Function, Hypertrophy, and Physical Performance in Healthy Adults: An Overview of Reviews (ACSM 2026 Position Stand)",
            authorsOrOrg = "American College of Sports Medicine (ACSM)",
            year = 2026,
            studyType = "Overview of Systematic Reviews / Position Stand",
            evidenceLevel = EvidenceLevel.STRONG_GUIDELINE.name,
            url = "https://pubmed.ncbi.nlm.nih.gov/41843416/",
            keyFindings = "Synthesizes high-level review evidence showing structured multi-joint and single-joint resistance training improves muscular strength, hypertrophy, and physical performance across a wide spectrum of loads when sets are performed with meaningful effort and progressive overload. Multi-set regimens generally outperform single-set regimens over time, and training major muscle groups 2–3×/week efficiently supports strength and hypertrophy.",
            practicalApplication = "Anchor a 3-day full-body structure around compound patterns, progress gradually from 2 to 3 quality working sets per exercise, keep most working sets around 1–3 RIR (avoiding mandatory failure on every set), and rest 1.5–3 minutes on multi-joint lifts.",
            limitations = "Individual recovery capacity, sleep, training age, and joint comfort vary; exercise selection is flexible across machines, cables, and free weights rather than one universally superior movement.",
            isDefault = true
        ),
        EvidenceSourceEntity(
            title = "WHO Guidelines on Physical Activity and Sedentary Behaviour",
            authorsOrOrg = "World Health Organization (WHO)",
            year = 2020,
            studyType = "Global Public Health Evidence Guideline",
            evidenceLevel = EvidenceLevel.STRONG_GUIDELINE.name,
            url = "https://www.who.int/publications/i/item/9789240015128",
            keyFindings = "Adults aged 18–64 should accumulate 150–300 minutes of moderate-intensity aerobic activity (or 75–150 minutes vigorous, or an equivalent combination) weekly, plus muscle-strengthening activities involving all major muscle groups on 2 or more days per week.",
            practicalApplication = "Pair 3 weekly full-body strength sessions with progressive walk/jog or cycling conditioning so both muscular capacity and aerobic endurance advance safely.",
            limitations = "Population-level minimums; athletic performance benchmarks benefit from gradual progression above minimum aerobic durations.",
            isDefault = true
        ),
        EvidenceSourceEntity(
            title = "Resistance training prescription for muscle strength and hypertrophy in healthy adults: a systematic review and Bayesian network meta-analysis",
            authorsOrOrg = "Currier BS et al. (British Journal of Sports Medicine)",
            year = 2023,
            studyType = "Systematic Review & Bayesian Network Meta-Analysis",
            evidenceLevel = EvidenceLevel.SYSTEMATIC_REVIEW_META_ANALYSIS.name,
            url = "https://pubmed.ncbi.nlm.nih.gov/37414459/",
            keyFindings = "All resistance training prescriptions outperformed no exercise for strength and hypertrophy. Higher loads maximized maximal strength gains, while both higher and lower loads produced robust hypertrophy when performed with multiple sets and sufficient proximity to fatigue. Training 2–3 days/week with multi-set prescriptions offered strong, practical returns.",
            practicalApplication = "Supports double progression across moderate rep ranges (8–12 reps, 1–3 RIR) for balanced strength and hypertrophy without needing risky 1RM testing or forced reps.",
            limitations = "Network meta-analyses pool diverse protocols and untrained/trained cohorts; machine loads cannot be compared directly across different machines due to pulley/lever mechanics.",
            isDefault = true
        )
    )

    fun defaultCardioActivityType(exerciseId: String, isCardioMinutes: Boolean): String? {
        if (!isCardioMinutes) return null
        return when (exerciseId) {
            "stationary_bike" -> CardioActivityType.CYCLING.name
            else -> CardioActivityType.OTHER.name
        }
    }

    suspend fun seedIfEmpty(dao: GymDao, clock: Clock = Clock.systemDefaultZone()) {
        if (dao.getProfileOnce() != null) return

        val neutralProfile = UserProfileEntity()
        dao.upsertProfile(neutralProfile)
        dao.upsertAllEquipment(defaultEquipment)
        dao.upsertAllExercises(SeedExercises.all)
        defaultEvidenceSources.forEach { dao.insertEvidenceSource(it) }

        val today = LocalDate.now(clock)
        val blockStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

        // Neutral sample measurement entry (no personal health details stored in source code)
        dao.insertMeasurement(
            BodyMeasurementEntity(
                dateEpochDay = today.toEpochDay(),
                weightKg = neutralProfile.currentWeightKg,
                notes = "Sample starter entry — edit or delete in Body & Benchmarks."
            )
        )

        // Neutral starter 4-Week Block (12 planned sessions: Mon/Wed/Fri anchored to the current week)
        val blockId = dao.insertTrainingBlock(
            TrainingBlockEntity(
                name = "Block 1 — Foundation Full Body (4 Weeks)",
                description = "Sample 3-day/week full-body starter schedule (Workouts A, B, C) with balanced upper/lower patterns and conditioning in 45–60 min sessions.",
                startDateEpochDay = blockStart.toEpochDay(),
                durationWeeks = 4,
                sessionsPerWeek = 3,
                isActive = true,
                status = "ACTIVE",
                rationale = "3×/week full-body training distributes weekly volume across major muscle groups with 48-hour recovery intervals between sessions.",
                evidenceCitation = "ACSM 2026 Overview of Reviews (PMID: 41843416); Currier et al. 2023 BJSM (PMID: 37414459); WHO 2020 Guidelines"
            )
        )

        val exerciseMap = SeedExercises.all.associateBy { it.id }
        val templates = listOf("A", "B", "C")
        val dayOffsets = listOf(0L, 2L, 4L)
        var sessionNum = 1
        for (week in 1..4) {
            for (dayIdx in 0..2) {
                val date = blockStart.plusWeeks((week - 1).toLong()).plusDays(dayOffsets[dayIdx])
                seedPlannedSession(
                    dao = dao,
                    blockId = blockId,
                    sessionNumber = sessionNum++,
                    weekNumber = week,
                    templateCode = templates[dayIdx],
                    date = date,
                    exercises = exerciseMap
                )
            }
        }

        // Neutral onboarding guidance card (no fabricated workout history)
        dao.insertRecommendation(
            AiRecommendationEntity(
                category = "PROGRESSION",
                title = "Personalize Your Profile & Log Baseline Sessions",
                observed = "Your starter 4-week Full Body A/B/C block is ready with sample defaults. No personal workouts have been completed yet.",
                supportingData = "0 completed sessions logged; 12 planned starter sessions scheduled across 4 weeks.",
                recommendation = "Update your profile, gym equipment, and any movement restrictions in Settings, then record weight (kg), reps, RIR (target 2–3 RIR), and cardio activity type during your first sessions.",
                reasoning = "Multi-set training performed with moderate proximity to failure drives reliable strength and hypertrophy while keeping fatigue manageable. Tracking machine-specific loads prevents comparing non-equivalent pulley stacks.",
                evidenceBasis = "Scientific Research",
                citation = "ACSM 2026 Overview of Reviews (PMID: 41843416); Currier et al. 2023 (PMID: 37414459)",
                status = "PENDING"
            )
        )
    }

    /**
     * Non-destructively refreshes the built-in static exercise reference library on existing
     * databases (adding newly introduced isolation alternatives and verified URLs/movement patterns)
     * without touching user workout history, custom equipment, or custom exercises.
     */
    suspend fun syncMissingLibraryExercises(dao: GymDao) {
        dao.upsertAllExercises(SeedExercises.all)
    }

    fun templateExerciseIds(templateCode: String): List<String> = when (templateCode) {
        "A" -> listOf(
            "leg_press",
            "seated_leg_curl",
            "chest_supported_row",
            "machine_chest_press",
            "lat_pulldown",
            "glute_bridge",
            "dead_bug",
            "walk_jog"
        )
        "B" -> listOf(
            "smith_goblet_squat",
            "seated_cable_row",
            "dumbbell_rdl",
            "assisted_pull_up",
            "dumbbell_biceps_curl",
            "calf_raise",
            "bird_dog",
            "walk_jog"
        )
        else -> listOf(
            "dumbbell_split_squat",
            "dumbbell_overhead_press",
            "incline_dumbbell_press",
            "cable_face_pull",
            "dumbbell_lateral_raise",
            "cable_triceps_pushdown",
            "front_plank",
            "farmers_carry",
            "walk_jog"
        )
    }

    suspend fun seedPlannedSession(
        dao: GymDao,
        blockId: Long,
        sessionNumber: Int,
        weekNumber: Int,
        templateCode: String,
        date: LocalDate,
        exercises: Map<String, ExerciseEntity>,
        equipmentOverride: List<EquipmentItemEntity> = defaultEquipment,
        profile: UserProfileEntity? = null
    ): Long {
        val sessionId = dao.insertSession(
            WorkoutSessionEntity(
                blockId = blockId,
                sessionNumber = sessionNumber,
                weekNumber = weekNumber,
                templateCode = templateCode,
                title = "Full Body $templateCode",
                scheduledDateEpochDay = date.toEpochDay(),
                status = WorkoutStatus.PLANNED.name
            )
        )

        val exIds = templateExerciseIds(templateCode)
        val allExercises = exercises.values.toList()
        val hasConfiguredInventory = equipmentOverride.isNotEmpty()
        val availableIds = equipmentOverride.filter { it.isAvailable }.map { it.id }.toSet()

        // Gradual evidence-based volume ramp: Weeks 1-2 use 2 sets; Weeks 3-4 progress primary compounds to 3 sets
        var orderIdx = 0
        exIds.forEachIndexed { idx, exId ->
            val baseEx = exercises[exId] ?: return@forEachIndexed
            val baseAvailable = !hasConfiguredInventory || baseEx.equipmentRequired in availableIds
            val baseRestricted = com.example.domain.ExerciseSubstitutionEngine.isExerciseRestricted(baseEx, profile)
            val ex = if (baseAvailable && !baseRestricted) {
                baseEx
            } else {
                com.example.domain.ExerciseSubstitutionEngine
                    .suggestAlternatives(baseEx, allExercises, equipmentOverride, profile, allowUnavailableFallback = false)
                    .firstOrNull()?.exercise
                    ?: if (baseRestricted) return@forEachIndexed else baseEx
            }

            val isCardioMinutes = com.example.domain.ExerciseDurationUnits.usesMinutesForDuration(ex)
            val isPrimaryCompound = idx < 4 && !ex.isTimeBased
            val plannedSets = when {
                isCardioMinutes -> 1
                weekNumber >= 3 && isPrimaryCompound -> 3
                else -> 2
            }
            val cardioSec = when {
                !isCardioMinutes -> null
                weekNumber == 1 -> 720 // 12 min
                weekNumber == 2 -> 900 // 15 min
                weekNumber == 3 -> 1080 // 18 min
                else -> 1200 // 20 min
            }
            val eqName = equipmentOverride.find { it.id == ex.equipmentRequired }?.name ?: ex.equipmentCategory
            val defaultActivityType = defaultCardioActivityType(ex.id, isCardioMinutes)

            val seId = dao.insertSessionExercise(
                SessionExerciseEntity(
                    sessionId = sessionId,
                    exerciseId = ex.id,
                    exerciseNameSnapshot = ex.name,
                    equipmentUsed = eqName,
                    orderIndex = orderIdx++,
                    targetSets = plannedSets,
                    targetRepMin = ex.defaultRepMin,
                    targetRepMax = ex.defaultRepMax,
                    targetRirMin = if (weekNumber >= 3) 1 else 2,
                    targetRirMax = 3,
                    defaultRestSeconds = ex.defaultRestSeconds,
                    isCompleted = false,
                    replacedFromExerciseName = if (ex.id != baseEx.id) baseEx.name else null
                )
            )
            for (s in 1..plannedSets) {
                dao.insertSet(
                    WorkoutSetEntity(
                        sessionExerciseId = seId,
                        setNumber = s,
                        weightKg = null,
                        reps = if (ex.isTimeBased) null else ex.defaultRepMin,
                        durationSeconds = cardioSec ?: com.example.domain.ExerciseDurationUnits.defaultDurationSeconds(ex),
                        cardioActivityType = defaultActivityType,
                        rir = null,
                        isCompleted = false
                    )
                )
            }
        }
        return sessionId
    }
}
