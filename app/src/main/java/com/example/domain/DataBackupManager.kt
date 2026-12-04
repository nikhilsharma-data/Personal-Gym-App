package com.example.domain

import com.example.data.local.*
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

object DataBackupManager {

    private const val BACKUP_VERSION = 1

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

    suspend fun importFullJson(dao: GymDao, jsonText: String): Result<String> {
        return runCatching {
            val root = JSONObject(jsonText)
            if (!root.has("backupVersion") || !root.has("sessions")) {
                throw IllegalArgumentException("Invalid Gym Companion backup file.")
            }

            // Clear current data before restore
            dao.clearSets()
            dao.clearSessionExercises()
            dao.clearSessions()
            dao.clearTrainingBlocks()
            dao.clearReadiness()
            dao.clearMeasurements()
            dao.clearRecommendations()
            dao.clearEvidenceSources()
            dao.clearEquipment()
            dao.clearProfile()

            // Ensure exercise library is populated
            if (dao.getExercisesOnce().isEmpty()) {
                dao.upsertAllExercises(SeedExercises.all)
            }

            root.optJSONObject("profile")?.let { p ->
                dao.upsertProfile(
                    UserProfileEntity(
                        id = 1,
                        age = p.optInt("age", 25),
                        heightCm = p.optDouble("heightCm", 160.0),
                        currentWeightKg = p.optDouble("currentWeightKg", 60.0),
                        trainingDaysPerWeek = p.optInt("trainingDaysPerWeek", 3),
                        sessionDurationMin = p.optInt("sessionDurationMin", 45),
                        sessionDurationMax = p.optInt("sessionDurationMax", 70),
                        primaryGoal = p.optString("primaryGoal"),
                        secondaryGoals = p.optString("secondaryGoals"),
                        benchmarkRun1600mSec = p.optInt("benchmarkRun1600mSec", 420),
                        benchmarkRun5kSec = p.optInt("benchmarkRun5kSec", 1620),
                        benchmarkPushUps = p.optInt("benchmarkPushUps", 25),
                        benchmarkPullUps = p.optInt("benchmarkPullUps", 6),
                        benchmarkBodyweightSquats = p.optInt("benchmarkBodyweightSquats", 40),
                        benchmarkPlankSec = p.optInt("benchmarkPlankSec", 60),
                        trainingBackground = p.optString("trainingBackground"),
                        currentInjuries = p.optString("currentInjuries"),
                        painTriggers = p.optString("painTriggers"),
                        exercisesToAvoid = p.optString("exercisesToAvoid"),
                        medicalRestrictions = p.optString("medicalRestrictions"),
                        professionalAdvice = p.optString("professionalAdvice")
                    )
                )
            }

            root.optJSONArray("equipment")?.let { arr ->
                val list = (0 until arr.length()).map { i ->
                    val o = arr.getJSONObject(i)
                    EquipmentItemEntity(
                        id = o.getString("id"),
                        name = o.getString("name"),
                        category = o.getString("category"),
                        isAvailable = o.optBoolean("isAvailable", true),
                        notes = o.optString("notes")
                    )
                }
                dao.upsertAllEquipment(list)
            }

            root.optJSONArray("trainingBlocks")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    dao.insertTrainingBlock(
                        TrainingBlockEntity(
                            id = o.getLong("id"),
                            name = o.getString("name"),
                            description = o.optString("description"),
                            startDateEpochDay = o.getLong("startDateEpochDay"),
                            durationWeeks = o.optInt("durationWeeks", 4),
                            sessionsPerWeek = o.optInt("sessionsPerWeek", 3),
                            isActive = o.optBoolean("isActive", true),
                            status = o.optString("status", "ACTIVE"),
                            rationale = o.optString("rationale"),
                            evidenceCitation = o.optString("evidenceCitation")
                        )
                    )
                }
            }

            var sessionCount = 0
            root.optJSONArray("sessions")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    dao.insertSession(
                        WorkoutSessionEntity(
                            id = o.getLong("id"),
                            blockId = o.getLong("blockId"),
                            sessionNumber = o.optInt("sessionNumber", i + 1),
                            weekNumber = o.optInt("weekNumber", 1),
                            templateCode = o.optString("templateCode", "A"),
                            title = o.getString("title"),
                            scheduledDateEpochDay = o.getLong("scheduledDateEpochDay"),
                            startedAtMillis = o.optNullableLong("startedAtMillis"),
                            completedAtMillis = o.optNullableLong("completedAtMillis"),
                            durationMinutes = o.optNullableInt("durationMinutes"),
                            status = o.optString("status", "PLANNED"),
                            notes = o.optString("notes"),
                            reducedVolumeApplied = o.optBoolean("reducedVolumeApplied", false)
                        )
                    )
                    sessionCount++
                }
            }

            root.optJSONArray("sessionExercises")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    dao.insertSessionExercise(
                        SessionExerciseEntity(
                            id = o.getLong("id"),
                            sessionId = o.getLong("sessionId"),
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
                            painSeverity = o.optInt("painSeverity", 0),
                            notes = o.optString("notes")
                        )
                    )
                }
            }

            root.optJSONArray("sets")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    dao.insertSet(
                        WorkoutSetEntity(
                            id = o.getLong("id"),
                            sessionExerciseId = o.getLong("sessionExerciseId"),
                            setNumber = o.optInt("setNumber", 1),
                            weightKg = o.optNullableDouble("weightKg"),
                            reps = o.optNullableInt("reps"),
                            durationSeconds = o.optNullableInt("durationSeconds"),
                            distanceKm = o.optNullableDouble("distanceKm"),
                            rir = o.optNullableInt("rir"),
                            restSeconds = o.optNullableInt("restSeconds"),
                            isCompleted = o.optBoolean("isCompleted", false),
                            isWarmup = o.optBoolean("isWarmup", false),
                            notes = o.optString("notes")
                        )
                    )
                }
            }

            root.optJSONArray("readiness")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    dao.insertReadiness(
                        ReadinessCheckInEntity(
                            id = o.getLong("id"),
                            sessionId = o.optNullableLong("sessionId"),
                            dateEpochDay = o.getLong("dateEpochDay"),
                            energyLevel = o.optInt("energyLevel", 7),
                            sleepHours = o.optDouble("sleepHours", 7.5),
                            sleepQuality = o.optInt("sleepQuality", 7),
                            muscleSoreness = o.optInt("muscleSoreness", 3),
                            stressLevel = o.optInt("stressLevel", 4),
                            painOrDiscomfort = o.optString("painOrDiscomfort"),
                            hasRedFlagSymptoms = o.optBoolean("hasRedFlagSymptoms", false),
                            motivationLevel = o.optInt("motivationLevel", 7),
                            notes = o.optString("notes")
                        )
                    )
                }
            }

            root.optJSONArray("measurements")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    dao.insertMeasurement(
                        BodyMeasurementEntity(
                            id = o.getLong("id"),
                            dateEpochDay = o.getLong("dateEpochDay"),
                            weightKg = o.optNullableDouble("weightKg"),
                            waistCm = o.optNullableDouble("waistCm"),
                            run1600mSeconds = o.optNullableInt("run1600mSeconds"),
                            run5kSeconds = o.optNullableInt("run5kSeconds"),
                            maxPushUps = o.optNullableInt("maxPushUps"),
                            maxPullUps = o.optNullableInt("maxPullUps"),
                            maxSquats = o.optNullableInt("maxSquats"),
                            plankSeconds = o.optNullableInt("plankSeconds"),
                            cardioDistanceKm = o.optNullableDouble("cardioDistanceKm"),
                            cardioDurationMin = o.optNullableDouble("cardioDurationMin"),
                            notes = o.optString("notes")
                        )
                    )
                }
            }

            root.optJSONArray("evidenceSources")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    dao.insertEvidenceSource(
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
                    )
                }
            }

            root.optJSONArray("recommendations")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    dao.insertRecommendation(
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
                    )
                }
            }

            "Restored backup successfully ($sessionCount workout sessions)."
        }
    }

    suspend fun exportWorkoutHistoryCsv(dao: GymDao): String {
        val sessions = dao.getSessionsOnce()
        val exercisesBySession = dao.getAllSessionExercisesOnce().groupBy { it.sessionId }
        val setsByExercise = dao.getAllSetsOnce().groupBy { it.sessionExerciseId }

        val sb = StringBuilder()
        sb.appendLine("date,week,session_title,status,exercise,equipment,set_number,weight_kg,reps,duration_sec,distance_km,rir,rest_sec,completed,notes")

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
        val clean = raw.replace("\"", "\"\"").replace("\n", " ")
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
