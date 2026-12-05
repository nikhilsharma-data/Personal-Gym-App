package com.example.data

import com.example.ai.ProposedNextBlock
import com.example.data.local.*
import com.example.data.model.RecommendationStatus
import com.example.data.model.WorkoutStatus
import com.example.domain.DataBackupManager
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate

class GymRepository(private val dao: GymDao) {

    val profile: Flow<UserProfileEntity?> = dao.observeProfile()
    val equipment: Flow<List<EquipmentItemEntity>> = dao.observeEquipment()
    val exercises: Flow<List<ExerciseEntity>> = dao.observeExercises()
    val trainingBlocks: Flow<List<TrainingBlockEntity>> = dao.observeTrainingBlocks()
    val sessions: Flow<List<WorkoutSessionEntity>> = dao.observeSessions()
    val sessionExercises: Flow<List<SessionExerciseEntity>> = dao.observeAllSessionExercises()
    val sets: Flow<List<WorkoutSetEntity>> = dao.observeAllSets()
    val readinessCheckIns: Flow<List<ReadinessCheckInEntity>> = dao.observeReadinessCheckIns()
    val measurements: Flow<List<BodyMeasurementEntity>> = dao.observeMeasurements()
    val evidenceSources: Flow<List<EvidenceSourceEntity>> = dao.observeEvidenceSources()
    val recommendations: Flow<List<AiRecommendationEntity>> = dao.observeRecommendations()

    suspend fun ensureSeeded() {
        SeedData.seedIfEmpty(dao)
        SeedData.syncMissingLibraryExercises(dao)
    }

    suspend fun saveProfile(profile: UserProfileEntity) = dao.upsertProfile(profile)

    suspend fun toggleEquipment(item: EquipmentItemEntity) {
        dao.upsertEquipment(item.copy(isAvailable = !item.isAvailable))
    }

    suspend fun addEquipment(name: String, category: String, notes: String) {
        val id = "eq_custom_${System.currentTimeMillis()}"
        dao.upsertEquipment(
            EquipmentItemEntity(
                id = id,
                name = name.trim(),
                category = category,
                isAvailable = true,
                notes = notes.trim()
            )
        )
    }

    suspend fun deleteEquipment(item: EquipmentItemEntity) = dao.deleteEquipment(item)

    suspend fun startWorkout(sessionId: Long) {
        val session = dao.getSessionById(sessionId) ?: return
        val now = System.currentTimeMillis()
        if (session.status != WorkoutStatus.COMPLETED.name) {
            dao.updateSession(
                session.copy(
                    status = WorkoutStatus.IN_PROGRESS.name,
                    startedAtMillis = session.startedAtMillis ?: now,
                    updatedAtMillis = now
                )
            )
        }
    }

    suspend fun completeWorkout(sessionId: Long, durationOverrideMin: Int? = null, notes: String? = null) {
        val session = dao.getSessionById(sessionId) ?: return
        val now = System.currentTimeMillis()
        val elapsedMin = durationOverrideMin
            ?: session.durationMinutes
            ?: session.startedAtMillis?.let { ((now - it) / 60_000L).toInt().coerceAtLeast(1) }
            ?: 50
        dao.updateSession(
            session.copy(
                status = WorkoutStatus.COMPLETED.name,
                completedAtMillis = session.completedAtMillis ?: now,
                durationMinutes = elapsedMin,
                notes = notes ?: session.notes,
                updatedAtMillis = now
            )
        )
    }

    suspend fun updateSessionNotes(sessionId: Long, notes: String) {
        val session = dao.getSessionById(sessionId) ?: return
        dao.updateSession(session.copy(notes = notes, updatedAtMillis = System.currentTimeMillis()))
    }

    suspend fun rescheduleSession(sessionId: Long, newDate: LocalDate) {
        val session = dao.getSessionById(sessionId) ?: return
        dao.updateSession(
            session.copy(
                scheduledDateEpochDay = newDate.toEpochDay(),
                updatedAtMillis = System.currentTimeMillis()
            )
        )
    }

    suspend fun applyReducedVolume(sessionId: Long) {
        val session = dao.getSessionById(sessionId) ?: return
        if (session.reducedVolumeApplied) return
        val exercises = dao.getSessionExercisesOnce(sessionId)
        val updatedExercises = mutableListOf<SessionExerciseEntity>()
        val setIdsToDelete = mutableListOf<Long>()
        for (ex in exercises) {
            val sets = dao.getSetsForSessionExercise(ex.id).sortedBy { it.setNumber }
            if (sets.size > 1) {
                val lastUncompleted = sets.lastOrNull { !it.isCompleted }
                if (lastUncompleted != null) {
                    setIdsToDelete.add(lastUncompleted.id)
                    updatedExercises.add(ex.copy(targetSets = (ex.targetSets - 1).coerceAtLeast(1)))
                }
            }
        }
        val updatedSession = session.copy(
            reducedVolumeApplied = true,
            notes = (session.notes + "\n[Reduced-volume readiness option applied]").trim(),
            updatedAtMillis = System.currentTimeMillis()
        )
        dao.applyReducedVolumeAtomically(
            updatedSession = updatedSession,
            updatedExercises = updatedExercises,
            setIdsToDelete = setIdsToDelete
        )
    }

    suspend fun addSet(sessionExerciseId: Long) {
        val existing = dao.getSetsForSessionExercise(sessionExerciseId)
        val last = existing.lastOrNull()
        dao.insertSet(
            WorkoutSetEntity(
                sessionExerciseId = sessionExerciseId,
                setNumber = (last?.setNumber ?: 0) + 1,
                weightKg = last?.weightKg,
                reps = last?.reps,
                durationSeconds = last?.durationSeconds,
                distanceKm = last?.distanceKm,
                cardioActivityType = last?.cardioActivityType,
                rir = last?.rir,
                restSeconds = last?.restSeconds,
                isCompleted = false
            )
        )
    }

    suspend fun copyPreviousSet(sessionExerciseId: Long) {
        val existing = dao.getSetsForSessionExercise(sessionExerciseId)
        val prev = existing.lastOrNull() ?: return
        dao.insertSet(
            prev.copy(
                id = 0,
                setNumber = prev.setNumber + 1,
                isCompleted = false
            )
        )
    }

    suspend fun copyPreviousWorkoutExercise(sessionExerciseId: Long, currentSessionId: Long, exerciseId: String): Boolean {
        val currentSe = dao.getSessionExercisesOnce(currentSessionId).firstOrNull { it.id == sessionExerciseId }
        val allSessions = dao.getSessionsOnce()
            .filter { it.status == WorkoutStatus.COMPLETED.name && it.id != currentSessionId }
            .sortedByDescending { it.scheduledDateEpochDay }

        val allSe = dao.getAllSessionExercisesOnce()
        // Prefer matching the exact same equipment first; if only a different machine exists, never copy weightKg across machines
        val sameEquipmentMatch = allSessions.firstNotNullOfOrNull { s ->
            allSe.firstOrNull {
                it.sessionId == s.id &&
                    it.exerciseId == exerciseId &&
                    !it.isSkipped &&
                    (currentSe == null || it.equipmentUsed.trim().equals(currentSe.equipmentUsed.trim(), ignoreCase = true))
            }
        }
        val prevMatch = sameEquipmentMatch ?: allSessions.firstNotNullOfOrNull { s ->
            allSe.firstOrNull { it.sessionId == s.id && it.exerciseId == exerciseId && !it.isSkipped }
        } ?: return false
        val sameEquipment = currentSe == null || prevMatch.equipmentUsed.trim().equals(currentSe.equipmentUsed.trim(), ignoreCase = true)

        val prevSets = dao.getSetsForSessionExercise(prevMatch.id).filter { !it.isWarmup }
        if (prevSets.isEmpty()) return false

        val copiedSets = prevSets.mapIndexed { index, set ->
            set.copy(
                id = 0,
                sessionExerciseId = sessionExerciseId,
                setNumber = index + 1,
                weightKg = if (sameEquipment) set.weightKg else null,
                isCompleted = false
            )
        }
        dao.copyPreviousWorkoutExerciseAtomically(
            sessionExerciseId = sessionExerciseId,
            currentSessionId = currentSessionId,
            newSets = copiedSets,
            updatedAtMillis = System.currentTimeMillis()
        )
        return true
    }

    suspend fun updateSet(set: WorkoutSetEntity) {
        dao.updateSet(set)
        dao.getSessionIdForSessionExercise(set.sessionExerciseId)?.let { sid ->
            dao.touchSessionUpdatedAt(sid, System.currentTimeMillis())
        }
    }

    suspend fun removeSet(setId: Long, sessionExerciseId: Long) {
        dao.deleteSet(setId)
        val remaining = dao.getSetsForSessionExercise(sessionExerciseId).sortedBy { it.setNumber }
        remaining.forEachIndexed { idx, s ->
            if (s.setNumber != idx + 1) {
                dao.updateSet(s.copy(setNumber = idx + 1))
            }
        }
        dao.getSessionIdForSessionExercise(sessionExerciseId)?.let { sid ->
            dao.touchSessionUpdatedAt(sid, System.currentTimeMillis())
        }
    }

    suspend fun updateSessionExercise(item: SessionExerciseEntity) {
        dao.updateSessionExercise(item)
        dao.touchSessionUpdatedAt(item.sessionId, System.currentTimeMillis())
    }

    suspend fun replaceSessionExercise(
        current: SessionExerciseEntity,
        replacement: ExerciseEntity,
        equipmentName: String
    ) {
        val existingSets = dao.getSetsForSessionExercise(current.id)
            .filter { !it.isWarmup }
            .sortedBy { it.setNumber }
        val isCardioMinutes = com.example.domain.ExerciseDurationUnits.usesMinutesForDuration(replacement)
        val newTargetSets = if (isCardioMinutes) {
            1
        } else {
            existingSets.size.takeIf { it > 0 } ?: current.targetSets.coerceAtLeast(1)
        }

        val updatedExercise = current.copy(
            exerciseId = replacement.id,
            exerciseNameSnapshot = replacement.name,
            equipmentUsed = equipmentName,
            replacedFromExerciseName = current.replacedFromExerciseName ?: current.exerciseNameSnapshot,
            targetSets = newTargetSets,
            targetRepMin = replacement.defaultRepMin,
            targetRepMax = replacement.defaultRepMax,
            defaultRestSeconds = replacement.defaultRestSeconds,
            isCompleted = false,
            isSkipped = false,
            skipReason = "",
            painOrDiscomfort = "",
            painSeverity = 0
        )

        // Reset sets atomically to prevent incompatible weights, reps, duration, or distance from carrying over
        val defaultDurationSec = com.example.domain.ExerciseDurationUnits.defaultDurationSeconds(replacement)
        val defaultActivityType = SeedData.defaultCardioActivityType(replacement.id, isCardioMinutes)
        val newSets = (1..newTargetSets).map { setNumber ->
            WorkoutSetEntity(
                sessionExerciseId = current.id,
                setNumber = setNumber,
                weightKg = null,
                reps = if (replacement.isTimeBased) null else replacement.defaultRepMin,
                durationSeconds = defaultDurationSec,
                distanceKm = null,
                cardioActivityType = defaultActivityType,
                rir = null,
                restSeconds = null,
                isCompleted = false,
                isWarmup = false
            )
        }

        dao.replaceSessionExerciseAtomically(
            updatedExercise = updatedExercise,
            newSets = newSets,
            updatedAtMillis = System.currentTimeMillis()
        )
    }

    suspend fun addExerciseToSession(sessionId: Long, exercise: ExerciseEntity, equipmentName: String) {
        val current = dao.getSessionExercisesOnce(sessionId)
        val isCardioMinutes = com.example.domain.ExerciseDurationUnits.usesMinutesForDuration(exercise)
        val setCount = if (isCardioMinutes) 1 else exercise.defaultSets.coerceAtLeast(1)
        val defaultDurationSec = com.example.domain.ExerciseDurationUnits.defaultDurationSeconds(exercise)
        val defaultActivityType = SeedData.defaultCardioActivityType(exercise.id, isCardioMinutes)

        val newExercise = SessionExerciseEntity(
            sessionId = sessionId,
            exerciseId = exercise.id,
            exerciseNameSnapshot = exercise.name,
            equipmentUsed = equipmentName,
            orderIndex = current.size,
            targetSets = setCount,
            targetRepMin = exercise.defaultRepMin,
            targetRepMax = exercise.defaultRepMax,
            defaultRestSeconds = exercise.defaultRestSeconds
        )
        val newSets = (1..setCount).map { setNumber ->
            WorkoutSetEntity(
                sessionExerciseId = 0L,
                setNumber = setNumber,
                weightKg = null,
                reps = if (exercise.isTimeBased) null else exercise.defaultRepMin,
                durationSeconds = defaultDurationSec,
                cardioActivityType = defaultActivityType
            )
        }
        dao.addExerciseToSessionAtomically(
            exercise = newExercise,
            sets = newSets,
            updatedAtMillis = System.currentTimeMillis()
        )
    }

    suspend fun saveReadiness(checkIn: ReadinessCheckInEntity) = dao.insertReadiness(checkIn)

    suspend fun saveMeasurement(measurement: BodyMeasurementEntity) {
        dao.insertMeasurement(measurement)
        measurement.weightKg?.let { latestWeight ->
            dao.getProfileOnce()?.let { profile ->
                dao.upsertProfile(profile.copy(currentWeightKg = latestWeight))
            }
        }
    }

    suspend fun deleteMeasurement(id: Long) = dao.deleteMeasurement(id)

    suspend fun addEvidenceSource(source: EvidenceSourceEntity) = dao.insertEvidenceSource(source)

    suspend fun deleteEvidenceSource(id: Long) = dao.deleteEvidenceSource(id)

    suspend fun saveRecommendations(list: List<AiRecommendationEntity>) {
        list.forEach { dao.insertRecommendation(it) }
    }

    suspend fun updateRecommendationStatus(
        rec: AiRecommendationEntity,
        status: RecommendationStatus,
        notes: String = rec.proposedNotes
    ) {
        dao.updateRecommendation(rec.copy(status = status.name, proposedNotes = notes))
    }

    /**
     * Atomically creates a new 4-week (12-session) training block after explicit user approval,
     * preserving all historical blocks and completed sessions. If any insert fails, the entire
     * transaction rolls back so previous active blocks remain untouched and no partial sessions exist.
     */
    suspend fun createApprovedNextBlock(proposal: ProposedNextBlock, startDate: LocalDate) {
        val safeProposal = com.example.ai.GeminiTrainingAnalyst.validateBlockProposal(proposal).getOrThrow()

        val blocksToArchive = dao.getTrainingBlocksOnce()
            .filter { it.isActive }
            .map { it.copy(isActive = false, status = "COMPLETED") }

        val newBlock = TrainingBlockEntity(
            name = safeProposal.blockName,
            description = safeProposal.description,
            startDateEpochDay = startDate.toEpochDay(),
            durationWeeks = 4,
            sessionsPerWeek = 3,
            isActive = true,
            status = "ACTIVE",
            rationale = safeProposal.rationale,
            evidenceCitation = "${safeProposal.evidenceBasis}: ${safeProposal.citation}"
        )

        val exerciseMap = dao.getExercisesOnce().associateBy { it.id }
        val allExercises = exerciseMap.values.toList()
        val equipment = dao.getEquipmentOnce()
        val hasConfiguredInventory = equipment.isNotEmpty()
        val availableIds = equipment.filter { it.isAvailable }.map { it.id }.toSet()
        val profile = dao.getProfileOnce()

        val templates = listOf("A", "B", "C")
        val existingMaxNum = dao.getSessionsOnce().maxOfOrNull { it.sessionNumber } ?: 0
        var sessionCounter = existingMaxNum + 1
        val now = System.currentTimeMillis()
        val sessionSpecs = mutableListOf<PlannedSessionSpec>()

        for (week in 1..4) {
            val dayOffsets = listOf(0L, 2L, 4L) // Recovery days between sessions
            for (dayIdx in 0..2) {
                val date = startDate.plusWeeks((week - 1).toLong()).plusDays(dayOffsets[dayIdx])
                val code = templates[dayIdx]
                val sessionEntity = WorkoutSessionEntity(
                    blockId = 0L,
                    sessionNumber = sessionCounter++,
                    weekNumber = week,
                    templateCode = code,
                    title = "Full Body $code",
                    scheduledDateEpochDay = date.toEpochDay(),
                    status = WorkoutStatus.PLANNED.name,
                    notes = safeProposal.coachingNotes,
                    updatedAtMillis = now
                )

                val exIds = SeedData.templateExerciseIds(code)
                val plannedExercises = mutableListOf<PlannedExerciseSpec>()
                exIds.forEachIndexed { idx, exId ->
                    val baseEx = exerciseMap[exId] ?: return@forEachIndexed
                    val baseAvailable = !hasConfiguredInventory || baseEx.equipmentRequired in availableIds
                    val baseRestricted = com.example.domain.ExerciseSubstitutionEngine.isExerciseRestricted(baseEx, profile)

                    // Automatically respect both unavailable equipment and user exercise restrictions
                    val resolvedEx = if (baseAvailable && !baseRestricted) {
                        baseEx
                    } else {
                        com.example.domain.ExerciseSubstitutionEngine
                            .suggestAlternatives(
                                currentExercise = baseEx,
                                allExercises = allExercises,
                                equipmentInventory = equipment,
                                profile = profile,
                                allowUnavailableFallback = false
                            )
                            .firstOrNull()?.exercise
                            ?: if (baseRestricted) return@forEachIndexed else baseEx
                    }

                    val isCardioMinutes = com.example.domain.ExerciseDurationUnits.usesMinutesForDuration(resolvedEx)
                    val isPrimary = idx < 4 && !resolvedEx.isTimeBased
                    val setsCount = when {
                        isCardioMinutes -> 1
                        isPrimary -> safeProposal.recommendedSetsPrimary
                        else -> safeProposal.recommendedSetsAccessory
                    }
                    val cardioSec = if (isCardioMinutes) {
                        (safeProposal.cardioStartMinutes + (week - 1) * 2) * 60
                    } else null
                    val eqName = equipment.find { it.id == resolvedEx.equipmentRequired }?.name
                        ?: resolvedEx.equipmentCategory
                    val defaultActivityType = SeedData.defaultCardioActivityType(resolvedEx.id, isCardioMinutes)

                    val seEntity = SessionExerciseEntity(
                        sessionId = 0L,
                        exerciseId = resolvedEx.id,
                        exerciseNameSnapshot = resolvedEx.name,
                        equipmentUsed = eqName,
                        orderIndex = plannedExercises.size,
                        targetSets = setsCount,
                        targetRepMin = resolvedEx.defaultRepMin,
                        targetRepMax = resolvedEx.defaultRepMax,
                        targetRirMin = 1,
                        targetRirMax = 3,
                        defaultRestSeconds = resolvedEx.defaultRestSeconds,
                        replacedFromExerciseName = if (resolvedEx.id != baseEx.id) baseEx.name else null
                    )
                    val sets = (1..setsCount).map { s ->
                        WorkoutSetEntity(
                            sessionExerciseId = 0L,
                            setNumber = s,
                            weightKg = null,
                            reps = if (resolvedEx.isTimeBased) null else resolvedEx.defaultRepMin,
                            durationSeconds = cardioSec ?: com.example.domain.ExerciseDurationUnits.defaultDurationSeconds(resolvedEx),
                            cardioActivityType = defaultActivityType
                        )
                    }
                    plannedExercises.add(PlannedExerciseSpec(exercise = seEntity, sets = sets))
                }
                sessionSpecs.add(PlannedSessionSpec(session = sessionEntity, exercises = plannedExercises))
            }
        }

        dao.createTrainingBlockAtomically(
            blocksToArchive = blocksToArchive,
            newBlock = newBlock,
            sessionSpecs = sessionSpecs
        )
    }

    suspend fun createQuickCustomSession(templateCode: String, date: LocalDate): Long {
        val activeBlockId = dao.getTrainingBlocksOnce().firstOrNull { it.isActive }?.id ?: 1L
        val nextNum = (dao.getSessionsOnce().maxOfOrNull { it.sessionNumber } ?: 0) + 1
        val exerciseMap = dao.getExercisesOnce().associateBy { it.id }
        val equipment = dao.getEquipmentOnce()
        val profile = dao.getProfileOnce()
        return SeedData.seedPlannedSession(
            dao = dao,
            blockId = activeBlockId,
            sessionNumber = nextNum,
            weekNumber = ((nextNum - 1) / 3) + 1,
            templateCode = templateCode,
            date = date,
            exercises = exerciseMap,
            equipmentOverride = equipment,
            profile = profile
        )
    }

    suspend fun exportJsonBackup(): String = DataBackupManager.exportFullJson(dao)

    suspend fun importJsonBackup(json: String): Result<String> = DataBackupManager.importFullJson(dao, json)

    suspend fun exportCsvHistory(): String = DataBackupManager.exportWorkoutHistoryCsv(dao)

    suspend fun deleteAllPersonalData(reseedDefaults: Boolean) {
        dao.clearSets()
        dao.clearSessionExercises()
        dao.clearSessions()
        dao.clearTrainingBlocks()
        dao.clearReadiness()
        dao.clearMeasurements()
        dao.clearRecommendations()
        dao.clearEvidenceSources()
        dao.clearEquipment()
        dao.clearExercises()
        dao.clearProfile()
        if (reseedDefaults) {
            SeedData.seedIfEmpty(dao)
        } else {
            dao.upsertProfile(UserProfileEntity())
            dao.upsertAllEquipment(SeedData.defaultEquipment)
            dao.upsertAllExercises(SeedExercises.all)
            SeedData.defaultEvidenceSources.forEach { dao.insertEvidenceSource(it) }
        }
    }
}
