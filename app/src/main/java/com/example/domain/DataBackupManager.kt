package com.example.domain

import com.example.data.local.*
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

data class ParsedBackupPayload(
    val backupVersion: Int,
    val profile: UserProfileEntity?,
    val equipment: List<EquipmentItemEntity>,
    val trainingBlocks: List<TrainingBlockEntity>,
    val sessions: List<WorkoutSessionEntity>,
    val sessionExercises: List<SessionExerciseEntity>,
    val sets: List<WorkoutSetEntity>,
    val readiness: List<ReadinessCheckInEntity>,
    val measurements: List<BodyMeasurementEntity>,
    val evidenceSources: List<EvidenceSourceEntity>,
    val recommendations: List<AiRecommendationEntity>
)

object DataBackupManager {

    private const val BACKUP_VERSION = 3
    private val SUPPORTED_BACKUP_VERSIONS = 1..3

    suspend fun exportFullJson(dao: GymDao): String {
        val root = JSONObject()
        root.put("backupVersion", BACKUP_VERSION)
        root.put("appName", "Gym Companion")
        root.put("exportedAtMillis", System.currentTimeMillis())

        dao.getProfileOnce()?.let { p ->
            root.put("profile", JSONObject().apply {
                put("age", p.age)
                put("heightCm", p.heightCm)
                put("currentWeightKg", p.currentWeightKg)
                put("trainingDaysPerWeek", p.trainingDaysPerWeek)
                put("sessionDurationMin", p.sessionDurationMin)
                put("sessionDurationMax", p.sessionDurationMax)
                put("primaryGoal", p.primaryGoal)
                put("secondaryGoals", p.secondaryGoals)
                put("benchmarkRun1600mSec", p.benchmarkRun1600mSec)
                put("benchmarkRun5kSec", p.benchmarkRun5kSec)
                put("benchmarkPushUps", p.benchmarkPushUps)
                put("benchmarkPullUps", p.benchmarkPullUps)
                put("benchmarkBodyweightSquats", p.benchmarkBodyweightSquats)
                put("benchmarkPlankSec", p.benchmarkPlankSec)
                put("trainingBackground", p.trainingBackground)
                put("currentInjuries", p.currentInjuries)
                put("painTriggers", p.painTriggers)
                put("exercisesToAvoid", p.exercisesToAvoid)
                put("medicalRestrictions", p.medicalRestrictions)
                put("professionalAdvice", p.professionalAdvice)
            })
        }

        root.put("equipment", JSONArray().apply {
            dao.getEquipmentOnce().forEach { eq ->
                put(JSONObject().apply {
                    put("id", eq.id)
                    put("name", eq.name)
                    put("category", eq.category)
                    put("isAvailable", eq.isAvailable)
                    put("notes", eq.notes)
                })
            }
        })

        root.put("trainingBlocks", JSONArray().apply {
            dao.getTrainingBlocksOnce().forEach { b ->
                put(JSONObject().apply {
                    put("id", b.id)
                    put("name", b.name)
                    put("description", b.description)
                    put("startDateEpochDay", b.startDateEpochDay)
                    put("durationWeeks", b.durationWeeks)
                    put("sessionsPerWeek", b.sessionsPerWeek)
                    put("isActive", b.isActive)
                    put("status", b.status)
                    put("rationale", b.rationale)
                    put("evidenceCitation", b.evidenceCitation)
                })
            }
        })

        root.put("sessions", JSONArray().apply {
            dao.getSessionsOnce().forEach { s ->
                put(JSONObject().apply {
                    put("id", s.id)
                    put("blockId", s.blockId)
                    put("sessionNumber", s.sessionNumber)
                    put("weekNumber", s.weekNumber)
                    put("templateCode", s.templateCode)
                    put("title", s.title)
                    put("scheduledDateEpochDay", s.scheduledDateEpochDay)
                    put("startedAtMillis", s.startedAtMillis ?: JSONObject.NULL)
                    put("completedAtMillis", s.completedAtMillis ?: JSONObject.NULL)
                    put("durationMinutes", s.durationMinutes ?: JSONObject.NULL)
                    put("status", s.status)
                    put("notes", s.notes)
                    put("reducedVolumeApplied", s.reducedVolumeApplied)
                    put("updatedAtMillis", s.updatedAtMillis)
                })
            }
        })

        root.put("sessionExercises", JSONArray().apply {
            dao.getAllSessionExercisesOnce().forEach { se ->
                put(JSONObject().apply {
                    put("id", se.id)
                    put("sessionId", se.sessionId)
                    put("exerciseId", se.exerciseId)
                    put("exerciseNameSnapshot", se.exerciseNameSnapshot)
                    put("equipmentUsed", se.equipmentUsed)
                    put("orderIndex", se.orderIndex)
                    put("targetSets", se.targetSets)
                    put("targetRepMin", se.targetRepMin)
                    put("targetRepMax", se.targetRepMax)
                    put("targetRirMin", se.targetRirMin)
                    put("targetRirMax", se.targetRirMax)
                    put("defaultRestSeconds", se.defaultRestSeconds)
                    put("isCompleted", se.isCompleted)
                    put("isSkipped", se.isSkipped)
                    put("skipReason", se.skipReason)
                    put("replacedFromExerciseName", se.replacedFromExerciseName ?: JSONObject.NULL)
                    put("difficultyRating", se.difficultyRating ?: JSONObject.NULL)
                    put("painOrDiscomfort", se.painOrDiscomfort)
                    put("painSeverity", se.painSeverity)
                    put("notes", se.notes)
                })
            }
        })

        root.put("sets", JSONArray().apply {
            dao.getAllSetsOnce().forEach { st ->
                put(JSONObject().apply {
                    put("id", st.id)
                    put("sessionExerciseId", st.sessionExerciseId)
                    put("setNumber", st.setNumber)
                    put("weightKg", st.weightKg ?: JSONObject.NULL)
                    put("reps", st.reps ?: JSONObject.NULL)
                    put("durationSeconds", st.durationSeconds ?: JSONObject.NULL)
                    put("distanceKm", st.distanceKm ?: JSONObject.NULL)
                    put("cardioActivityType", st.cardioActivityType ?: JSONObject.NULL)
                    put("rir", st.rir ?: JSONObject.NULL)
                    put("restSeconds", st.restSeconds ?: JSONObject.NULL)
                    put("isCompleted", st.isCompleted)
                    put("isWarmup", st.isWarmup)
                    put("notes", st.notes)
                })
            }
        })

        root.put("readiness", JSONArray().apply {
            dao.getReadinessCheckInsOnce().forEach { r ->
                put(JSONObject().apply {
                    put("id", r.id)
                    put("sessionId", r.sessionId ?: JSONObject.NULL)
                    put("dateEpochDay", r.dateEpochDay)
                    put("energyLevel", r.energyLevel)
                    put("sleepHours", r.sleepHours)
                    put("sleepQuality", r.sleepQuality)
                    put("muscleSoreness", r.muscleSoreness)
                    put("stressLevel", r.stressLevel)
                    put("painOrDiscomfort", r.painOrDiscomfort)
                    put("hasRedFlagSymptoms", r.hasRedFlagSymptoms)
                    put("motivationLevel", r.motivationLevel)
                    put("notes", r.notes)
                })
            }
        })

        root.put("measurements", JSONArray().apply {
            dao.getMeasurementsOnce().forEach { m ->
                put(JSONObject().apply {
                    put("id", m.id)
                    put("dateEpochDay", m.dateEpochDay)
                    put("weightKg", m.weightKg ?: JSONObject.NULL)
                    put("waistCm", m.waistCm ?: JSONObject.NULL)
                    put("run1600mSeconds", m.run1600mSeconds ?: JSONObject.NULL)
                    put("run5kSeconds", m.run5kSeconds ?: JSONObject.NULL)
                    put("maxPushUps", m.maxPushUps ?: JSONObject.NULL)
                    put("maxPullUps", m.maxPullUps ?: JSONObject.NULL)
                    put("maxSquats", m.maxSquats ?: JSONObject.NULL)
                    put("plankSeconds", m.plankSeconds ?: JSONObject.NULL)
                    put("cardioDistanceKm", m.cardioDistanceKm ?: JSONObject.NULL)
                    put("cardioDurationMin", m.cardioDurationMin ?: JSONObject.NULL)
                    put("cardioActivityType", m.cardioActivityType ?: JSONObject.NULL)
                    put("notes", m.notes)
                })
            }
        })

        root.put("evidenceSources", JSONArray().apply {
            dao.getEvidenceSourcesOnce().forEach { e ->
                put(JSONObject().apply {
                    put("id", e.id)
                    put("title", e.title)
                    put("authorsOrOrg", e.authorsOrOrg)
                    put("year", e.year)
                    put("studyType", e.studyType)
                    put("evidenceLevel", e.evidenceLevel)
                    put("url", e.url)
                    put("keyFindings", e.keyFindings)
                    put("practicalApplication", e.practicalApplication)
                    put("limitations", e.limitations)
                    put("isDefault", e.isDefault)
                })
            }
        })

        root.put("recommendations", JSONArray().apply {
            dao.getRecommendationsOnce().forEach { rec ->
                put(JSONObject().apply {
                    put("id", rec.id)
                    put("createdAtMillis", rec.createdAtMillis)
                    put("category", rec.category)
                    put("title", rec.title)
                    put("observed", rec.observed)
                    put("supportingData", rec.supportingData)
                    put("recommendation", rec.recommendation)
                    put("reasoning", rec.reasoning)
                    put("evidenceBasis", rec.evidenceBasis)
                    put("citation", rec.citation)
                    put("status", rec.status)
                    put("proposedNotes", rec.proposedNotes)
                })
            }
        })

        return root.toString(2)
    }

    /**
     * Parses and validates the entire JSON backup in memory BEFORE modifying the database.
     * Prevents partial/corrupted files from wiping existing workout history.
     */
    fun parseAndValidateBackup(jsonText: String): ParsedBackupPayload {
        if (jsonText.isBlank()) {
            throw IllegalArgumentException("Backup file is empty.")
        }
        val root = JSONObject(jsonText)
        if (!root.has("backupVersion") || !root.has("sessions")) {
            throw IllegalArgumentException("Invalid Gym Companion backup file: missing required header fields.")
        }
        val version = root.getInt("backupVersion")
        if (version !in SUPPORTED_BACKUP_VERSIONS) {
            throw IllegalArgumentException("Unsupported backup version $version (supported: ${SUPPORTED_BACKUP_VERSIONS.first}..${SUPPORTED_BACKUP_VERSIONS.last}).")
        }

        val profile = root.optJSONObject("profile")?.let { p ->
            UserProfileEntity(
                id = 1,
                age = p.optInt("age", 30).coerceIn(13, 120),
                heightCm = p.optDouble("heightCm", 170.0).coerceIn(80.0, 260.0),
                currentWeightKg = p.optDouble("currentWeightKg", 70.0).coerceIn(25.0, 350.0),
                trainingDaysPerWeek = p.optInt("trainingDaysPerWeek", 3).coerceIn(1, 7),
                sessionDurationMin = p.optInt("sessionDurationMin", 45).coerceIn(10, 240),
                sessionDurationMax = p.optInt("sessionDurationMax", 70).coerceIn(15, 300),
                primaryGoal = p.optString("primaryGoal"),
                secondaryGoals = p.optString("secondaryGoals"),
                benchmarkRun1600mSec = p.optInt("benchmarkRun1600mSec", 420).coerceAtLeast(180),
                benchmarkRun5kSec = p.optInt("benchmarkRun5kSec", 1620).coerceAtLeast(600),
                benchmarkPushUps = p.optInt("benchmarkPushUps", 25).coerceAtLeast(1),
                benchmarkPullUps = p.optInt("benchmarkPullUps", 6).coerceAtLeast(1),
                benchmarkBodyweightSquats = p.optInt("benchmarkBodyweightSquats", 40).coerceAtLeast(1),
                benchmarkPlankSec = p.optInt("benchmarkPlankSec", 60).coerceAtLeast(10),
                trainingBackground = p.optString("trainingBackground"),
                currentInjuries = p.optString("currentInjuries"),
                painTriggers = p.optString("painTriggers"),
                exercisesToAvoid = p.optString("exercisesToAvoid"),
                medicalRestrictions = p.optString("medicalRestrictions"),
                professionalAdvice = p.optString("professionalAdvice")
            )
        }

        val equipment = root.optJSONArray("equipment")?.let { arr ->
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                EquipmentItemEntity(
                    id = o.getString("id"),
                    name = o.getString("name"),
                    category = o.getString("category"),
                    isAvailable = o.optBoolean("isAvailable", true),
                    notes = o.optString("notes")
                )
            }
        }.orEmpty()

        val trainingBlocks = root.optJSONArray("trainingBlocks")?.let { arr ->
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                TrainingBlockEntity(
                    id = o.getLong("id"),
                    name = o.getString("name"),
                    description = o.optString("description"),
                    startDateEpochDay = o.getLong("startDateEpochDay"),
                    durationWeeks = o.optInt("durationWeeks", 4).coerceIn(1, 52),
                    sessionsPerWeek = o.optInt("sessionsPerWeek", 3).coerceIn(1, 7),
                    isActive = o.optBoolean("isActive", true),
                    status = o.optString("status", "ACTIVE"),
                    rationale = o.optString("rationale"),
                    evidenceCitation = o.optString("evidenceCitation")
                )
            }
        }.orEmpty()

        val validBlockIds = trainingBlocks.map { it.id }.toSet()

        val sessionsArr = root.getJSONArray("sessions")
        val sessions = (0 until sessionsArr.length()).map { i ->
            val o = sessionsArr.getJSONObject(i)
            val blockId = o.getLong("blockId")
            if (blockId !in validBlockIds) {
                throw IllegalArgumentException("Backup integrity error: session references missing blockId=$blockId.")
            }
            val started = o.optNullableLong("startedAtMillis")
            val completed = o.optNullableLong("completedAtMillis")
            WorkoutSessionEntity(
                id = o.getLong("id"),
                blockId = blockId,
                sessionNumber = o.optInt("sessionNumber", i + 1),
                weekNumber = o.optInt("weekNumber", 1),
                templateCode = o.optString("templateCode", "A"),
                title = o.getString("title"),
                scheduledDateEpochDay = o.getLong("scheduledDateEpochDay"),
                startedAtMillis = started,
                completedAtMillis = completed,
                durationMinutes = o.optNullableInt("durationMinutes"),
                status = o.optString("status", "PLANNED"),
                notes = o.optString("notes"),
                reducedVolumeApplied = o.optBoolean("reducedVolumeApplied", false),
                updatedAtMillis = o.optLong("updatedAtMillis", completed ?: started ?: 0L)
            )
        }
        val validSessionIds = sessions.map { it.id }.toSet()

        val sessionExercises = root.optJSONArray("sessionExercises")?.let { arr ->
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val sessionId = o.getLong("sessionId")
                if (sessionId !in validSessionIds) {
                    throw IllegalArgumentException("Backup integrity error: session exercise references missing sessionId=$sessionId.")
                }
                SessionExerciseEntity(
                    id = o.getLong("id"),
                    sessionId = sessionId,
                    exerciseId = o.getString("exerciseId"),
                    exerciseNameSnapshot = o.getString("exerciseNameSnapshot"),
                    equipmentUsed = o.optString("equipmentUsed"),
                    orderIndex = o.optInt("orderIndex", i),
                    targetSets = o.optInt("targetSets", 2),
                    targetRepMin = o.optInt("targetRepMin", 8),
                    targetRepMax = o.optInt("targetRepMax", 12),
                    targetRirMin = o.optInt("targetRirMin", 1),
                    targetRirMax = o.optInt("targetRirMax", 3),
                    defaultRestSeconds = o.optInt("defaultRestSeconds", 90),
                    isCompleted = o.optBoolean("isCompleted", false),
                    isSkipped = o.optBoolean("isSkipped", false),
                    skipReason = o.optString("skipReason"),
                    replacedFromExerciseName = o.optNullableString("replacedFromExerciseName"),
                    difficultyRating = o.optNullableInt("difficultyRating"),
                    painOrDiscomfort = o.optString("painOrDiscomfort"),
                    painSeverity = o.optInt("painSeverity", 0).coerceIn(0, 3),
                    notes = o.optString("notes")
                )
            }
        }.orEmpty()
        val validSeIds = sessionExercises.map { it.id }.toSet()

        val sets = root.optJSONArray("sets")?.let { arr ->
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val seId = o.getLong("sessionExerciseId")
                if (seId !in validSeIds) {
                    throw IllegalArgumentException("Backup integrity error: set references missing sessionExerciseId=$seId.")
                }
                val parsedWeight = o.optNullableDouble("weightKg")?.takeIf { it.isFinite() && it >= 0.0 }
                WorkoutSetEntity(
                    id = o.getLong("id"),
                    sessionExerciseId = seId,
                    setNumber = o.optInt("setNumber", 1).coerceAtLeast(1),
                    weightKg = parsedWeight,
                    reps = o.optNullableInt("reps")?.takeIf { it >= 0 },
                    durationSeconds = o.optNullableInt("durationSeconds")?.takeIf { it >= 0 },
                    distanceKm = o.optNullableDouble("distanceKm")?.takeIf { it.isFinite() && it >= 0.0 },
                    cardioActivityType = com.example.data.model.CardioActivityType.fromNameOrNull(o.optNullableString("cardioActivityType"))?.name,
                    rir = o.optNullableInt("rir")?.coerceIn(0, 10),
                    restSeconds = o.optNullableInt("restSeconds")?.takeIf { it >= 0 },
                    isCompleted = o.optBoolean("isCompleted", false),
                    isWarmup = o.optBoolean("isWarmup", false),
                    notes = o.optString("notes")
                )
            }
        }.orEmpty()

        val readiness = root.optJSONArray("readiness")?.let { arr ->
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val linkedSessionId = o.optNullableLong("sessionId")
                if (linkedSessionId != null && linkedSessionId !in validSessionIds) {
                    throw IllegalArgumentException("Backup integrity error: readiness check-in references missing sessionId=$linkedSessionId.")
                }
                ReadinessCheckInEntity(
                    id = o.getLong("id"),
                    sessionId = linkedSessionId,
                    dateEpochDay = o.getLong("dateEpochDay"),
                    energyLevel = o.optInt("energyLevel", 7).coerceIn(1, 10),
                    sleepHours = o.optDouble("sleepHours", 7.5).coerceIn(0.0, 24.0),
                    sleepQuality = o.optInt("sleepQuality", 7).coerceIn(1, 10),
                    muscleSoreness = o.optInt("muscleSoreness", 3).coerceIn(1, 10),
                    stressLevel = o.optInt("stressLevel", 4).coerceIn(1, 10),
                    painOrDiscomfort = o.optString("painOrDiscomfort"),
                    hasRedFlagSymptoms = o.optBoolean("hasRedFlagSymptoms", false),
                    motivationLevel = o.optInt("motivationLevel", 7).coerceIn(1, 10),
                    notes = o.optString("notes")
                )
            }
        }.orEmpty()

        val measurements = root.optJSONArray("measurements")?.let { arr ->
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                BodyMeasurementEntity(
                    id = o.getLong("id"),
                    dateEpochDay = o.getLong("dateEpochDay"),
                    weightKg = o.optNullableDouble("weightKg")?.takeIf { it.isFinite() && it > 0.0 },
                    waistCm = o.optNullableDouble("waistCm")?.takeIf { it.isFinite() && it > 0.0 },
                    run1600mSeconds = o.optNullableInt("run1600mSeconds")?.takeIf { it > 0 },
                    run5kSeconds = o.optNullableInt("run5kSeconds")?.takeIf { it > 0 },
                    maxPushUps = o.optNullableInt("maxPushUps")?.takeIf { it >= 0 },
                    maxPullUps = o.optNullableInt("maxPullUps")?.takeIf { it >= 0 },
                    maxSquats = o.optNullableInt("maxSquats")?.takeIf { it >= 0 },
                    plankSeconds = o.optNullableInt("plankSeconds")?.takeIf { it >= 0 },
                    cardioDistanceKm = o.optNullableDouble("cardioDistanceKm")?.takeIf { it.isFinite() && it >= 0.0 },
                    cardioDurationMin = o.optNullableDouble("cardioDurationMin")?.takeIf { it.isFinite() && it >= 0.0 },
                    cardioActivityType = com.example.data.model.CardioActivityType.fromNameOrNull(o.optNullableString("cardioActivityType"))?.name,
                    notes = o.optString("notes")
                )
            }
        }.orEmpty()

        val evidenceSources = root.optJSONArray("evidenceSources")?.let { arr ->
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                EvidenceSourceEntity(
                    id = o.getLong("id"),
                    title = o.getString("title"),
                    authorsOrOrg = o.optString("authorsOrOrg"),
                    year = o.optInt("year", 2026),
                    studyType = o.optString("studyType"),
                    evidenceLevel = o.optString("evidenceLevel"),
                    url = o.optString("url"),
                    keyFindings = o.optString("keyFindings"),
                    practicalApplication = o.optString("practicalApplication"),
                    limitations = o.optString("limitations"),
                    isDefault = o.optBoolean("isDefault", false)
                )
            }
        }.orEmpty()

        val recommendations = root.optJSONArray("recommendations")?.let { arr ->
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                AiRecommendationEntity(
                    id = o.getLong("id"),
                    createdAtMillis = o.optLong("createdAtMillis", System.currentTimeMillis()),
                    category = o.optString("category"),
                    title = o.optString("title"),
                    observed = o.optString("observed"),
                    supportingData = o.optString("supportingData"),
                    recommendation = o.optString("recommendation"),
                    reasoning = o.optString("reasoning"),
                    evidenceBasis = o.optString("evidenceBasis"),
                    citation = o.optString("citation"),
                    status = o.optString("status", "PENDING"),
                    proposedNotes = o.optString("proposedNotes")
                )
            }
        }.orEmpty()

        return ParsedBackupPayload(
            backupVersion = version,
            profile = profile,
            equipment = equipment,
            trainingBlocks = trainingBlocks,
            sessions = sessions,
            sessionExercises = sessionExercises,
            sets = sets,
            readiness = readiness,
            measurements = measurements,
            evidenceSources = evidenceSources,
            recommendations = recommendations
        )
    }

    suspend fun importFullJson(dao: GymDao, jsonText: String): Result<String> {
        return runCatching {
            // Phase 1: Fully parse & validate in memory before modifying any database rows
            val payload = parseAndValidateBackup(jsonText)

            // Phase 2: Replace all tables atomically inside a single Room @Transaction
            dao.replaceAllBackupData(
                profile = payload.profile,
                equipment = payload.equipment,
                exercisesIfEmpty = SeedExercises.all,
                trainingBlocks = payload.trainingBlocks,
                sessions = payload.sessions,
                sessionExercises = payload.sessionExercises,
                sets = payload.sets,
                readiness = payload.readiness,
                measurements = payload.measurements,
                evidenceSources = payload.evidenceSources,
                recommendations = payload.recommendations
            )

            "Restored backup v${payload.backupVersion} atomically (${payload.sessions.size} workout sessions, ${payload.sets.size} sets)."
        }
    }

    suspend fun exportWorkoutHistoryCsv(dao: GymDao): String {
        val sessions = dao.getSessionsOnce()
        val exercisesBySession = dao.getAllSessionExercisesOnce().groupBy { it.sessionId }
        val setsByExercise = dao.getAllSetsOnce().groupBy { it.sessionExerciseId }

        val sb = StringBuilder()
        sb.appendLine("date,week,session_title,status,exercise,equipment,set_number,weight_kg,reps,duration_sec,distance_km,cardio_activity_type,rir,rest_sec,completed,notes")

        for (session in sessions) {
            val dateStr = LocalDate.ofEpochDay(session.scheduledDateEpochDay).toString()
            val exList = exercisesBySession[session.id].orEmpty().sortedBy { it.orderIndex }
            for (ex in exList) {
                val sets = setsByExercise[ex.id].orEmpty().sortedBy { it.setNumber }
                for (set in sets) {
                    val weightText = set.weightKg?.let { AnalyticsEngine.formatKg(it) } ?: "Not recorded"
                    val row = listOf(
                        dateStr,
                        session.weekNumber.toString(),
                        csvEscape(session.title),
                        session.status,
                        csvEscape(ex.exerciseNameSnapshot),
                        csvEscape(ex.equipmentUsed),
                        set.setNumber.toString(),
                        csvEscape(weightText),
                        set.reps?.toString() ?: "",
                        set.durationSeconds?.toString() ?: "",
                        set.distanceKm?.toString() ?: "",
                        set.cardioActivityType ?: "",
                        set.rir?.toString() ?: "",
                        set.restSeconds?.toString() ?: "",
                        set.isCompleted.toString(),
                        csvEscape(set.notes.ifBlank { ex.notes })
                    )
                    sb.appendLine(row.joinToString(","))
                }
            }
        }
        return sb.toString()
    }

    private fun csvEscape(raw: String): String {
        val flattened = raw.replace("\r", " ").replace("\n", " ")
        val neutralized = if (flattened.isNotEmpty() && flattened[0] in charArrayOf('=', '+', '-', '@', '\t')) {
            "'$flattened"
        } else {
            flattened
        }
        val clean = neutralized.replace("\"", "\"\"")
        return if (clean.contains(",") || clean.contains("\"")) "\"$clean\"" else clean
    }

    private fun JSONObject.optNullableLong(key: String): Long? =
        if (isNull(key) || !has(key)) null else optLong(key)

    private fun JSONObject.optNullableInt(key: String): Int? =
        if (isNull(key) || !has(key)) null else optInt(key)

    private fun JSONObject.optNullableDouble(key: String): Double? =
        if (isNull(key) || !has(key)) null else optDouble(key)

    private fun JSONObject.optNullableString(key: String): String? =
        if (isNull(key) || !has(key)) null else optString(key)
}
