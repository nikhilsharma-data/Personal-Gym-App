package com.example.data.local

import com.example.data.model.EquipmentCategory
import com.example.data.model.EvidenceLevel
import com.example.data.model.WorkoutStatus
import java.time.LocalDate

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
            practicalApplication = "Anchor your 3-day full-body structure around compound patterns, progress gradually from 2 to 3 quality working sets per exercise, keep most working sets around 1–3 RIR (avoiding mandatory failure on every set), and rest 1.5–3 minutes on multi-joint lifts.",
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
            practicalApplication = "Pair 3 weekly full-body strength sessions with progressive walk/jog or cycling conditioning so both muscular capacity and aerobic benchmarks (1.6 km < 7 min, 5 km < 27 min) advance safely.",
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
            practicalApplication = "Supports double progression across moderate rep ranges (8–12 reps, 1–3 RIR) for balanced strength and hypertrophy during your return to training without needing risky 1RM testing or forced reps.",
            limitations = "Network meta-analyses pool diverse protocols and untrained/trained cohorts; machine loads cannot be compared directly across different machines due to pulley/lever mechanics.",
            isDefault = true
        )
    )

    suspend fun seedIfEmpty(dao: GymDao) {
        if (dao.getProfileOnce() != null) return

        dao.upsertProfile(UserProfileEntity())
        dao.upsertAllEquipment(defaultEquipment)
        dao.upsertAllExercises(SeedExercises.all)
        defaultEvidenceSources.forEach { dao.insertEvidenceSource(it) }

        // Baseline body weight from profile (no invented trend)
        dao.insertMeasurement(
            BodyMeasurementEntity(
                dateEpochDay = LocalDate.of(2026, 11, 30).toEpochDay(),
                weightKg = 60.0,
                notes = "Initial baseline body weight from personal profile (~60 kg)."
            )
        )

        // Initial 4-Week Block (12 scheduled sessions: Mon/Wed/Fri with recovery days between)
        val blockStart = LocalDate.of(2026, 11, 30)
        val blockId = dao.insertTrainingBlock(
            TrainingBlockEntity(
                name = "Block 1 — Foundation Full Body (4 Weeks)",
                description = "Structured 3-day/week full-body progression (Workouts A, B, C) to rebuild strength, movement competency, balanced upper/lower volume, and aerobic base in 45–70 min sessions.",
                startDateEpochDay = blockStart.toEpochDay(),
                durationWeeks = 4,
                sessionsPerWeek = 3,
                isActive = true,
                status = "ACTIVE",
                rationale = "3×/week full-body training distributes weekly volume across major muscle groups with 48-hour recovery intervals between sessions, ideal for returning to structured training.",
                evidenceCitation = "ACSM 2026 Overview of Reviews (PMID: 41843416); Currier et al. 2023 BJSM (PMID: 37414459); WHO 2020 Guidelines"
            )
        )

        val exerciseMap = SeedExercises.all.associateBy { it.id }

        // Schedule dates for 4 weeks (Mon/Wed/Fri starting Nov 30, 2026)
        data class ScheduleSlot(val num: Int, val week: Int, val code: String, val date: LocalDate)
        val slots = listOf(
            ScheduleSlot(1, 1, "A", LocalDate.of(2026, 11, 30)),
            ScheduleSlot(2, 1, "B", LocalDate.of(2026, 12, 2)),
            ScheduleSlot(3, 1, "C", LocalDate.of(2026, 12, 4)),
            ScheduleSlot(4, 2, "A", LocalDate.of(2026, 12, 7)),
            ScheduleSlot(5, 2, "B", LocalDate.of(2026, 12, 9)),
            ScheduleSlot(6, 2, "C", LocalDate.of(2026, 12, 11)),
            ScheduleSlot(7, 3, "A", LocalDate.of(2026, 12, 14)),
            ScheduleSlot(8, 3, "B", LocalDate.of(2026, 12, 16)),
            ScheduleSlot(9, 3, "C", LocalDate.of(2026, 12, 18)),
            ScheduleSlot(10, 4, "A", LocalDate.of(2026, 12, 21)),
            ScheduleSlot(11, 4, "B", LocalDate.of(2026, 12, 23)),
            ScheduleSlot(12, 4, "C", LocalDate.of(2026, 12, 25))
        )

        for (slot in slots) {
            when (slot.num) {
                1 -> seedSession1(dao, blockId, slot.date, exerciseMap)
                2 -> seedSession2(dao, blockId, slot.date, exerciseMap)
                else -> seedPlannedSession(dao, blockId, slot.num, slot.week, slot.code, slot.date, exerciseMap)
            }
        }

        // Initial evidence-based insight card grounded in real seeded history (Sessions 1 & 2)
        dao.insertRecommendation(
            AiRecommendationEntity(
                category = "PROGRESSION",
                title = "Establish Baseline Loads Across Full Body A, B & C",
                observed = "Sessions 1 (30 Nov 2026) and 2 (2 Dec 2026) were completed consistently with 2 working sets per exercise and 12 minutes of walk/jog, without resistance loads recorded yet.",
                supportingData = "2/2 completed sessions; 14 completed resistance exercises (all sets marked 'Not recorded' for load); 24 total cardio minutes logged.",
                recommendation = "During Session 3 (Full Body C) and Week 2, record exact resistance (kg), reps, and RIR (target 2–3 RIR) for every set so the double-progression engine can calculate real trends.",
                reasoning = "Multi-set training performed with moderate proximity to failure drives reliable strength and hypertrophy while minimizing excessive early-block fatigue. Tracking machine-specific loads prevents comparing non-equivalent pulley stacks.",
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

    private suspend fun seedSession1(
        dao: GymDao,
        blockId: Long,
        date: LocalDate,
        exercises: Map<String, ExerciseEntity>
    ) {
        val sessionId = dao.insertSession(
            WorkoutSessionEntity(
                blockId = blockId,
                sessionNumber = 1,
                weekNumber = 1,
                templateCode = "A",
                title = "Full Body A",
                scheduledDateEpochDay = date.toEpochDay(),
                completedAtMillis = date.toEpochDay() * 86_400_000L + 64_800_000L,
                durationMinutes = 52,
                status = WorkoutStatus.COMPLETED.name,
                notes = "Historical Session 1 imported. Resistance weights were not recorded — tap Edit to add loads anytime."
            )
        )

        data class HistItem(val exId: String, val sets: Int, val reps: Int?, val durationSec: Int? = null)
        val items = listOf(
            HistItem("leg_press", 2, 12),
            HistItem("seated_leg_curl", 2, 12),
            HistItem("chest_supported_row", 2, 12),
            HistItem("machine_chest_press", 2, 10),
            HistItem("lat_pulldown", 2, 10),
            HistItem("glute_bridge", 2, 12),
            HistItem("dead_bug", 2, 8),
            HistItem("walk_jog", 1, null, 720)
        )

        items.forEachIndexed { idx, item ->
            val ex = exercises[item.exId] ?: return@forEachIndexed
            val seId = dao.insertSessionExercise(
                SessionExerciseEntity(
                    sessionId = sessionId,
                    exerciseId = ex.id,
                    exerciseNameSnapshot = ex.name,
                    equipmentUsed = defaultEquipment.find { it.id == ex.equipmentRequired }?.name ?: ex.equipmentCategory,
                    orderIndex = idx,
                    targetSets = item.sets,
                    targetRepMin = ex.defaultRepMin,
                    targetRepMax = ex.defaultRepMax,
                    defaultRestSeconds = ex.defaultRestSeconds,
                    isCompleted = true
                )
            )
            for (s in 1..item.sets) {
                dao.insertSet(
                    WorkoutSetEntity(
                        sessionExerciseId = seId,
                        setNumber = s,
                        weightKg = null, // Explicitly NOT recorded — never invented
                        reps = item.reps,
                        durationSeconds = item.durationSec,
                        rir = null,
                        isCompleted = true
                    )
                )
            }
        }
    }

    private suspend fun seedSession2(
        dao: GymDao,
        blockId: Long,
        date: LocalDate,
        exercises: Map<String, ExerciseEntity>
    ) {
        val sessionId = dao.insertSession(
            WorkoutSessionEntity(
                blockId = blockId,
                sessionNumber = 2,
                weekNumber = 1,
                templateCode = "B",
                title = "Full Body B",
                scheduledDateEpochDay = date.toEpochDay(),
                completedAtMillis = date.toEpochDay() * 86_400_000L + 64_800_000L,
                durationMinutes = 54,
                status = WorkoutStatus.COMPLETED.name,
                notes = "Historical Session 2 imported. Resistance weights were not recorded — tap Edit to add loads anytime."
            )
        )

        data class HistItem(val exId: String, val sets: Int, val reps: Int?, val durationSec: Int? = null)
        val items = listOf(
            HistItem("smith_goblet_squat", 2, 10),
            HistItem("seated_cable_row", 2, 12),
            HistItem("dumbbell_rdl", 2, 10),
            HistItem("assisted_pull_up", 2, 8),
            HistItem("dumbbell_biceps_curl", 2, 12),
            HistItem("calf_raise", 2, 12),
            HistItem("bird_dog", 2, 8),
            HistItem("walk_jog", 1, null, 720)
        )

        items.forEachIndexed { idx, item ->
            val ex = exercises[item.exId] ?: return@forEachIndexed
            val seId = dao.insertSessionExercise(
                SessionExerciseEntity(
                    sessionId = sessionId,
                    exerciseId = ex.id,
                    exerciseNameSnapshot = ex.name,
                    equipmentUsed = defaultEquipment.find { it.id == ex.equipmentRequired }?.name ?: ex.equipmentCategory,
                    orderIndex = idx,
                    targetSets = item.sets,
                    targetRepMin = ex.defaultRepMin,
                    targetRepMax = ex.defaultRepMax,
                    defaultRestSeconds = ex.defaultRestSeconds,
                    isCompleted = true
                )
            )
            for (s in 1..item.sets) {
                dao.insertSet(
                    WorkoutSetEntity(
                        sessionExerciseId = seId,
                        setNumber = s,
                        weightKg = null, // Explicitly NOT recorded — never invented
                        reps = item.reps,
                        durationSeconds = item.durationSec,
                        rir = null,
                        isCompleted = true
                    )
                )
            }
        }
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
        equipmentOverride: List<EquipmentItemEntity> = defaultEquipment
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
        // Gradual evidence-based volume ramp: Weeks 1-2 use 2 sets; Weeks 3-4 progress primary compounds to 3 sets
        exIds.forEachIndexed { idx, exId ->
            val ex = exercises[exId] ?: return@forEachIndexed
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

            val seId = dao.insertSessionExercise(
                SessionExerciseEntity(
                    sessionId = sessionId,
                    exerciseId = ex.id,
                    exerciseNameSnapshot = ex.name,
                    equipmentUsed = eqName,
                    orderIndex = idx,
                    targetSets = plannedSets,
                    targetRepMin = ex.defaultRepMin,
                    targetRepMax = ex.defaultRepMax,
                    targetRirMin = if (weekNumber >= 3) 1 else 2,
                    targetRirMax = 3,
                    defaultRestSeconds = ex.defaultRestSeconds,
                    isCompleted = false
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
                        rir = null,
                        isCompleted = false
                    )
                )
            }
        }
        return sessionId
    }
}
