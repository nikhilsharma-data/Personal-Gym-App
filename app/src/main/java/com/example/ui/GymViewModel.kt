package com.example.ui

import android.app.Application
import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.GeminiTrainingAnalyst
import com.example.ai.GeneralFitnessAnswer
import com.example.ai.ProposedNextBlock
import com.example.ai.isFirebaseConfigured
import com.example.data.GymRepository
import com.example.data.local.*
import com.example.data.model.RecommendationStatus
import com.example.data.model.WorkoutStatus
import com.example.domain.*
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.LocalDate

sealed interface AiTaskState {
    data object Idle : AiTaskState
    data object Loading : AiTaskState
    data class Success(val message: String) : AiTaskState
    data class Error(val message: String) : AiTaskState
}

data class RestTimerState(
    val isRunning: Boolean = false,
    val remainingSeconds: Int = 0,
    val totalSeconds: Int = 90,
    val exerciseName: String = ""
)

data class GymAppUiState(
    val isReady: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.DARK,
    val profile: UserProfileEntity = UserProfileEntity(),
    val equipment: List<EquipmentItemEntity> = emptyList(),
    val exercises: List<ExerciseEntity> = emptyList(),
    val trainingBlocks: List<TrainingBlockEntity> = emptyList(),
    val sessionsWithDetails: List<SessionWithDetails> = emptyList(),
    val readinessCheckIns: List<ReadinessCheckInEntity> = emptyList(),
    val measurements: List<BodyMeasurementEntity> = emptyList(),
    val evidenceSources: List<EvidenceSourceEntity> = emptyList(),
    val recommendations: List<AiRecommendationEntity> = emptyList(),
    val weeklyVolume: WeeklyVolumeAnalytics = WeeklyVolumeAnalytics("", emptyList(), 0, 0, "", emptyMap(), emptyList()),
    val availableVolumeWeeks: List<Int> = emptyList(),
    val selectedVolumeWeek: Int = 1,
    val activeBlockAdherence: AdherenceMetrics = AdherenceMetrics(0, 0, 0, 0.0),
    val activeBlockTotalSessions: Int = 0,
    val fitnessAnalytics: FitnessAnalytics = FitnessAnalytics(
        weightPoints = emptyList(),
        waistPoints = emptyList(),
        pushUpPoints = emptyList(),
        pullUpPoints = emptyList(),
        squatPoints = emptyList(),
        plankPoints = emptyList(),
        run1600mPoints = emptyList(),
        run5kPoints = emptyList(),
        totalCardioMinutes = 0.0,
        totalCardioDistanceKm = 0.0,
        averageRunPaceMinPerKm = null,
        latestWeightKg = null,
        latestWaistCm = null,
        latestPushUps = null,
        latestPullUps = null,
        latestSquats = null,
        latestPlankSec = null,
        latestRun1600mSec = null,
        latestRun5kSec = null
    ),
    val activeSessionId: Long? = null,
    val restTimer: RestTimerState = RestTimerState(),
    val isAiConfigured: Boolean = false,
    val cloudAiEnabled: Boolean = true,
    val aiConsentAccepted: Boolean = false,
    val freeTierPrivacyMode: Boolean = true,
    val aiAnalysisState: AiTaskState = AiTaskState.Idle,
    val generalQaState: AiTaskState = AiTaskState.Idle,
    val generalQaAnswer: GeneralFitnessAnswer? = null,
    val proposedNextBlock: ProposedNextBlock? = null,
    val nextBlockState: AiTaskState = AiTaskState.Idle,
    val snackbarMessage: String? = null
) {
    val activeBlock: TrainingBlockEntity?
        get() = trainingBlocks.firstOrNull { it.isActive } ?: trainingBlocks.firstOrNull()

    val todayOrNextPlannedSession: SessionWithDetails?
        get() {
            val inProgress = sessionsWithDetails.firstOrNull { it.session.status == WorkoutStatus.IN_PROGRESS.name }
            if (inProgress != null) return inProgress
            val planned = sessionsWithDetails
                .filter { it.session.status == WorkoutStatus.PLANNED.name }
                .sortedBy { it.session.scheduledDateEpochDay }
            return planned.firstOrNull() ?: sessionsWithDetails.lastOrNull()
        }

    val activeSession: SessionWithDetails?
        get() = activeSessionId?.let { id -> sessionsWithDetails.firstOrNull { it.session.id == id } }
            ?: todayOrNextPlannedSession

    val completedSessions: List<SessionWithDetails>
        get() = sessionsWithDetails
            .filter { it.session.status == WorkoutStatus.COMPLETED.name }
            .sortedByDescending { it.session.scheduledDateEpochDay }
}

class GymViewModel @JvmOverloads constructor(
    application: Application,
    private val clock: Clock = Clock.systemDefaultZone(),
    private val repository: GymRepository = GymRepository(GymDatabase.getInstance(application).gymDao()),
    private val analyst: GeminiTrainingAnalyst = GeminiTrainingAnalyst()
) : AndroidViewModel(application) {
    private val themePrefs = ThemePreferences(application)

    private val _activeSessionId = MutableStateFlow<Long?>(null)
    private val _selectedVolumeWeek = MutableStateFlow<Int?>(null)
    private val _restTimer = MutableStateFlow(RestTimerState())
    private val _aiAnalysisState = MutableStateFlow<AiTaskState>(AiTaskState.Idle)
    private val _generalQaState = MutableStateFlow<AiTaskState>(AiTaskState.Idle)
    private val _generalQaAnswer = MutableStateFlow<GeneralFitnessAnswer?>(null)
    private val _nextBlockState = MutableStateFlow<AiTaskState>(AiTaskState.Idle)
    private val _proposedNextBlock = MutableStateFlow<ProposedNextBlock?>(null)
    private val _snackbar = MutableStateFlow<String?>(null)
    private val _isSeeded = MutableStateFlow(false)
    private val firebaseConfigured: Boolean = isFirebaseConfigured(application)

    private var timerJob: Job? = null

    init {
        viewModelScope.launch {
            repository.ensureSeeded()
            _isSeeded.value = true
        }
    }

    private val coreDataFlow = combine(
        repository.profile,
        repository.equipment,
        repository.exercises,
        repository.trainingBlocks,
        repository.sessions
    ) { profile, equipment, exercises, blocks, sessions ->
        CoreBundle(profile ?: UserProfileEntity(), equipment, exercises, blocks, sessions)
    }

    private val detailDataFlow = combine(
        repository.sessionExercises,
        repository.sets,
        repository.readinessCheckIns,
        repository.measurements,
        repository.evidenceSources
    ) { se, sets, readiness, measurements, evidence ->
        DetailBundle(se, sets, readiness, measurements, evidence)
    }

    private val metaDataFlow = combine(
        repository.recommendations,
        themePrefs.themeMode,
        _activeSessionId,
        _restTimer,
        _isSeeded
    ) { recs, theme, activeId, timer, seeded ->
        MetaBundle(recs, theme, activeId, timer, seeded)
    }

    private val aiQaAndPrefsFlow = combine(
        themePrefs.aiPrivacyPreferences,
        _generalQaState,
        _generalQaAnswer
    ) { prefs, qaState, qaAnswer ->
        AiPrefsAndQaBundle(prefs, qaState, qaAnswer)
    }

    private val aiFlow = combine(
        _aiAnalysisState,
        _nextBlockState,
        _proposedNextBlock,
        _snackbar,
        _selectedVolumeWeek
    ) { aiState, blockState, proposed, snack, selectedWeek ->
        AiBundle(aiState, blockState, proposed, snack, selectedWeek)
    }

    val uiState: StateFlow<GymAppUiState> = combine(
        coreDataFlow,
        detailDataFlow,
        metaDataFlow,
        aiFlow,
        aiQaAndPrefsFlow
    ) { core, detail, meta, ai, aiPrefs ->
        val exMap = core.exercises.associateBy { it.id }
        val fullSessions = AnalyticsEngine.buildSessionDetails(
            sessions = core.sessions,
            sessionExercises = detail.sessionExercises,
            sets = detail.sets,
            library = exMap
        )
        val activeBlock = core.blocks.firstOrNull { it.isActive } ?: core.blocks.firstOrNull()
        val activeBlockSessions = if (activeBlock != null) {
            fullSessions.filter { it.session.blockId == activeBlock.id }
        } else {
            fullSessions
        }
        val availableWeeks = activeBlockSessions
            .map { it.session.weekNumber }
            .distinct()
            .sorted()
        val latestCompletedWeek = activeBlockSessions
            .filter { it.session.status == WorkoutStatus.COMPLETED.name }
            .maxOfOrNull { it.session.weekNumber } ?: availableWeeks.firstOrNull() ?: 1
        val effectiveVolumeWeek = ai.selectedVolumeWeek
            ?.takeIf { it in availableWeeks }
            ?: latestCompletedWeek
        val weekSessions = activeBlockSessions.filter { it.session.weekNumber == effectiveVolumeWeek }
        val blockPrefix = activeBlock?.name?.substringBefore(" — ")?.takeIf { it.isNotBlank() } ?: "Active Block"
        val weeklyVol = AnalyticsEngine.computeWeeklyVolume(
            sessions = weekSessions,
            weekLabel = "$blockPrefix • Week $effectiveVolumeWeek (Logged)"
        )
        val activeAdherence = AnalyticsEngine.computeAdherence(activeBlockSessions)
        val fitness = AnalyticsEngine.computeFitnessAnalytics(detail.measurements, fullSessions)

        GymAppUiState(
            isReady = meta.isSeeded,
            themeMode = meta.themeMode,
            profile = core.profile,
            equipment = core.equipment,
            exercises = core.exercises,
            trainingBlocks = core.blocks,
            sessionsWithDetails = fullSessions,
            readinessCheckIns = detail.readiness,
            measurements = detail.measurements,
            evidenceSources = detail.evidence,
            recommendations = meta.recommendations,
            weeklyVolume = weeklyVol,
            availableVolumeWeeks = availableWeeks,
            selectedVolumeWeek = effectiveVolumeWeek,
            activeBlockAdherence = activeAdherence,
            activeBlockTotalSessions = activeBlockSessions.size,
            fitnessAnalytics = fitness,
            activeSessionId = meta.activeSessionId,
            restTimer = meta.restTimer,
            isAiConfigured = firebaseConfigured,
            cloudAiEnabled = aiPrefs.prefs.cloudAiEnabled,
            aiConsentAccepted = aiPrefs.prefs.aiConsentAccepted,
            freeTierPrivacyMode = aiPrefs.prefs.freeTierPrivacyMode,
            aiAnalysisState = ai.aiAnalysisState,
            generalQaState = aiPrefs.qaState,
            generalQaAnswer = aiPrefs.qaAnswer,
            proposedNextBlock = ai.proposedNextBlock,
            nextBlockState = ai.nextBlockState,
            snackbarMessage = ai.snackbarMessage
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = GymAppUiState(isAiConfigured = firebaseConfigured)
    )

    fun selectVolumeWeek(week: Int) {
        _selectedVolumeWeek.value = week
    }

    fun clearSnackbar() { _snackbar.value = null }

    fun notifyMessage(message: String) {
        _snackbar.value = message
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { themePrefs.setThemeMode(mode) }
    }

    fun selectActiveSession(sessionId: Long) {
        _activeSessionId.value = sessionId
        viewModelScope.launch { repository.startWorkout(sessionId) }
    }

    fun openSessionForEditing(sessionId: Long) {
        _activeSessionId.value = sessionId
    }

    fun completeActiveSession(sessionId: Long, durationOverrideMin: Int? = null, notes: String? = null) {
        viewModelScope.launch {
            repository.completeWorkout(sessionId, durationOverrideMin, notes)
            stopRestTimer()
            _snackbar.value = "Workout saved to history."
        }
    }

    fun updateSessionNotes(sessionId: Long, notes: String) {
        viewModelScope.launch { repository.updateSessionNotes(sessionId, notes) }
    }

    fun rescheduleSession(sessionId: Long, newDate: LocalDate) {
        viewModelScope.launch {
            repository.rescheduleSession(sessionId, newDate)
            _snackbar.value = "Session rescheduled to $newDate (history preserved)."
        }
    }

    fun applyReducedVolume(sessionId: Long) {
        viewModelScope.launch {
            repository.applyReducedVolume(sessionId)
            _snackbar.value = "Reduced-volume option applied for today's session."
        }
    }

    fun addSet(sessionExerciseId: Long) {
        viewModelScope.launch { repository.addSet(sessionExerciseId) }
    }

    fun copyPreviousSet(sessionExerciseId: Long) {
        viewModelScope.launch { repository.copyPreviousSet(sessionExerciseId) }
    }

    fun copyPreviousWorkoutExercise(sessionExerciseId: Long, sessionId: Long, exerciseId: String) {
        viewModelScope.launch {
            val copied = repository.copyPreviousWorkoutExercise(sessionExerciseId, sessionId, exerciseId)
            _snackbar.value = if (copied) {
                "Copied sets from your previous completed workout."
            } else {
                "No earlier completed workout found for this exercise."
            }
        }
    }

    fun updateSet(set: WorkoutSetEntity, startTimerOnComplete: Boolean = false, restSeconds: Int = 90, exerciseName: String = "") {
        viewModelScope.launch {
            repository.updateSet(set)
            if (startTimerOnComplete && set.isCompleted && !set.isWarmup) {
                startRestTimer(set.restSeconds ?: restSeconds, exerciseName)
            }
        }
    }

    fun removeSet(setId: Long, sessionExerciseId: Long) {
        viewModelScope.launch { repository.removeSet(setId, sessionExerciseId) }
    }

    fun updateSessionExercise(item: SessionExerciseEntity) {
        viewModelScope.launch { repository.updateSessionExercise(item) }
    }

    fun replaceExercise(current: SessionExerciseEntity, replacement: ExerciseEntity) {
        viewModelScope.launch {
            val eqName = uiState.value.equipment.find { it.id == replacement.equipmentRequired }?.name
                ?: replacement.equipmentCategory
            repository.replaceSessionExercise(current, replacement, eqName)
            _snackbar.value = "Replaced with ${replacement.name} (movement pattern preserved)."
        }
    }

    fun addExerciseToSession(sessionId: Long, exercise: ExerciseEntity) {
        viewModelScope.launch {
            val eqName = uiState.value.equipment.find { it.id == exercise.equipmentRequired }?.name
                ?: exercise.equipmentCategory
            repository.addExerciseToSession(sessionId, exercise, eqName)
            _snackbar.value = "Added ${exercise.name} to workout."
        }
    }

    fun createQuickSession(templateCode: String, date: LocalDate = LocalDate.now(clock)) {
        viewModelScope.launch {
            val id = repository.createQuickCustomSession(templateCode, date)
            _activeSessionId.value = id
            repository.startWorkout(id)
            _snackbar.value = "Created Full Body $templateCode session."
        }
    }

    // Rest Timer
    fun startRestTimer(seconds: Int, exerciseName: String) {
        val safeSec = seconds.coerceIn(15, 600)
        timerJob?.cancel()
        _restTimer.value = RestTimerState(
            isRunning = true,
            remainingSeconds = safeSec,
            totalSeconds = safeSec,
            exerciseName = exerciseName
        )
        timerJob = viewModelScope.launch {
            while (_restTimer.value.remainingSeconds > 0 && _restTimer.value.isRunning) {
                delay(1000L)
                var finishedNow = false
                _restTimer.update { st ->
                    val next = (st.remainingSeconds - 1).coerceAtLeast(0)
                    if (st.remainingSeconds > 0 && next == 0) finishedNow = true
                    st.copy(remainingSeconds = next, isRunning = next > 0)
                }
                if (finishedNow) {
                    triggerRestCompleteHaptic()
                    _snackbar.value = "Rest complete — ready for your next set."
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun triggerRestCompleteHaptic() {
        runCatching {
            val app = getApplication<Application>()
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val mgr = app.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                mgr?.defaultVibrator
            } else {
                app.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            } ?: return
            if (!vibrator.hasVibrator()) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createOneShot(180L, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                vibrator.vibrate(180L)
            }
        }
    }

    fun adjustRestTimer(deltaSeconds: Int) {
        _restTimer.update { st ->
            val updated = (st.remainingSeconds + deltaSeconds).coerceIn(0, 600)
            st.copy(
                remainingSeconds = updated,
                totalSeconds = maxOf(st.totalSeconds, updated),
                isRunning = updated > 0
            )
        }
    }

    fun stopRestTimer() {
        timerJob?.cancel()
        _restTimer.value = RestTimerState()
    }

    // Profile, Equipment, Readiness, Measurements, Evidence
    fun saveProfile(profile: UserProfileEntity) {
        viewModelScope.launch {
            repository.saveProfile(profile)
            _snackbar.value = "Personal profile & safety preferences saved."
        }
    }

    fun toggleEquipment(item: EquipmentItemEntity) {
        viewModelScope.launch { repository.toggleEquipment(item) }
    }

    fun addEquipment(name: String, category: String, notes: String) {
        if (name.isBlank()) return
        viewModelScope.launch {
            repository.addEquipment(name, category, notes)
            _snackbar.value = "Added $name to gym equipment."
        }
    }

    fun deleteEquipment(item: EquipmentItemEntity) {
        viewModelScope.launch { repository.deleteEquipment(item) }
    }

    fun saveReadiness(checkIn: ReadinessCheckInEntity) {
        viewModelScope.launch {
            repository.saveReadiness(checkIn)
            _snackbar.value = "Readiness check-in recorded."
        }
    }

    fun saveMeasurement(measurement: BodyMeasurementEntity) {
        viewModelScope.launch {
            repository.saveMeasurement(measurement)
            _snackbar.value = "Measurement / benchmark saved."
        }
    }

    fun deleteMeasurement(id: Long) {
        viewModelScope.launch { repository.deleteMeasurement(id) }
    }

    fun addEvidenceSource(source: EvidenceSourceEntity) {
        viewModelScope.launch {
            repository.addEvidenceSource(source)
            _snackbar.value = "Evidence source added to library."
        }
    }

    fun deleteEvidenceSource(id: Long) {
        viewModelScope.launch { repository.deleteEvidenceSource(id) }
    }

    fun updateRecommendationStatus(rec: AiRecommendationEntity, status: RecommendationStatus, notes: String = "") {
        viewModelScope.launch {
            repository.updateRecommendationStatus(rec, status, notes)
            _snackbar.value = "Recommendation marked ${status.displayName}."
        }
    }

    // Cloud AI Privacy Controls, Consent & General Fitness Education (Free-Tier Privacy Mode)
    fun setCloudAiEnabled(enabled: Boolean) {
        viewModelScope.launch {
            themePrefs.setCloudAiEnabled(enabled)
            if (!enabled) {
                _aiAnalysisState.value = AiTaskState.Idle
                _generalQaState.value = AiTaskState.Idle
                _nextBlockState.value = AiTaskState.Idle
                _snackbar.value = "Cloud AI disabled. All offline personalized progression and tracking remain active."
            } else {
                _snackbar.value = "Cloud AI enabled in Free-Tier Privacy Mode (no personal logs transmitted)."
            }
        }
    }

    fun acceptAiConsent() {
        viewModelScope.launch {
            themePrefs.setAiConsentAccepted(true)
        }
    }

    fun revokeAiConsent() {
        viewModelScope.launch {
            themePrefs.setAiConsentAccepted(false)
            _snackbar.value = "AI consent cleared. You will be asked before any future Gemini request."
        }
    }

    fun getAiPrivacyDisclosure(): String {
        return analyst.buildFreeTierDataDisclosureSummary()
    }

    private fun checkRemoteAiAllowed(
        consentConfirmedNow: Boolean,
        onBlocked: (String) -> Unit
    ): Boolean {
        val st = uiState.value
        if (!st.cloudAiEnabled) {
            onBlocked("Cloud AI is disabled in Settings. Offline logging, personalized progression, and analytics remain fully active.")
            return false
        }
        if (!st.aiConsentAccepted && !consentConfirmedNow) {
            onBlocked("Please review and accept the Free-Tier Privacy disclosure before making a remote Gemini request.")
            return false
        }
        if (!firebaseConfigured && !isFirebaseConfigured(getApplication())) {
            onBlocked("Cloud AI is unavailable because Firebase is not configured for this build. Offline logging, personalized progression, and analytics remain fully active.")
            return false
        }
        return true
    }

    fun runAiCoachingAnalysis(consentConfirmedNow: Boolean = false) {
        if (!checkRemoteAiAllowed(consentConfirmedNow) { msg -> _aiAnalysisState.value = AiTaskState.Error(msg) }) {
            return
        }
        val st = uiState.value
        viewModelScope.launch {
            if (consentConfirmedNow && !st.aiConsentAccepted) {
                themePrefs.setAiConsentAccepted(true)
            }
            _aiAnalysisState.value = AiTaskState.Loading
            // Strictly enforce FREE_TIER_PRIVACY_MODE so zero personal logs, weights, measurements,
            // readiness, injuries, or benchmarks are transmitted on unpaid tiers.
            val result = analyst.analyzeTrainingAndRecommend(
                profile = st.profile,
                sessions = st.sessionsWithDetails,
                volume = st.weeklyVolume,
                readiness = st.readinessCheckIns,
                equipment = st.equipment,
                evidenceSources = st.evidenceSources,
                measurements = st.measurements,
                freeTierPrivacyMode = true
            )
            result.onSuccess { recs ->
                repository.saveRecommendations(recs)
                _aiAnalysisState.value = AiTaskState.Success("Generated ${recs.size} general evidence-based fitness guides.")
                _snackbar.value = "General fitness guides updated (Free-Tier Privacy Mode)."
            }.onFailure { err ->
                _aiAnalysisState.value = AiTaskState.Error(err.message ?: "General fitness guide unavailable right now.")
            }
        }
    }

    fun askGeneralFitnessQuestion(question: String, consentConfirmedNow: Boolean = false) {
        val trimmed = question.trim()
        if (trimmed.length < 3) {
            _generalQaState.value = AiTaskState.Error("Enter a general fitness topic or question (at least 3 characters).")
            return
        }
        if (!checkRemoteAiAllowed(consentConfirmedNow) { msg -> _generalQaState.value = AiTaskState.Error(msg) }) {
            return
        }
        val st = uiState.value
        viewModelScope.launch {
            if (consentConfirmedNow && !st.aiConsentAccepted) {
                themePrefs.setAiConsentAccepted(true)
            }
            _generalQaState.value = AiTaskState.Loading
            val result = analyst.askGeneralFitnessQuestion(
                question = trimmed,
                evidenceSources = st.evidenceSources
            )
            result.onSuccess { ans ->
                _generalQaAnswer.value = ans
                _generalQaState.value = AiTaskState.Success("General educational answer ready.")
            }.onFailure { err ->
                _generalQaState.value = AiTaskState.Error(err.message ?: "Unable to fetch educational answer right now.")
            }
        }
    }

    fun requestNextBlockProposal(
        useOfflineDeterministic: Boolean = false,
        consentConfirmedNow: Boolean = false
    ) {
        val st = uiState.value
        if (useOfflineDeterministic) {
            val completedCount = st.completedSessions.size
            val nextNum = st.trainingBlocks.size + 1
            val avgRir = st.completedSessions
                .flatMap { it.exercises }
                .flatMap { it.sets }
                .mapNotNull { it.rir }
                .takeIf { it.isNotEmpty() }?.average()
            val primarySets = if (completedCount >= 6 && (avgRir == null || avgRir >= 1.5)) 3 else 2
            _proposedNextBlock.value = ProposedNextBlock(
                blockName = "Block $nextNum — Personalized Local Full Body Progression (4 Weeks)",
                description = "Next 4-week, 12-session full-body block built locally on-device from your $completedCount completed sessions, current equipment inventory, and safety profile.",
                rationale = "Based on $completedCount completed workouts (average RIR: ${avgRir?.let { String.format("%.1f", it) } ?: "not yet logged"}), maintaining core Full Body A/B/C movement patterns with $primarySets working sets on primary lifts ensures measurable progression without random exercise rotation.",
                evidenceBasis = "Scientific Research",
                citation = "ACSM 2026 Overview of Reviews (PMID: 41843416); Currier et al. 2023 BJSM (PMID: 37414459)",
                recommendedSetsPrimary = primarySets,
                recommendedSetsAccessory = 2,
                cardioStartMinutes = 15,
                coachingNotes = "Apply double progression within target rep ranges (1–3 RIR). Increase load only after achieving upper rep targets cleanly.",
                isGenericTemplate = false
            )
            _nextBlockState.value = AiTaskState.Success("Personalized offline block proposal ready for your review.")
            return
        }

        if (!checkRemoteAiAllowed(consentConfirmedNow) { msg -> _nextBlockState.value = AiTaskState.Error(msg) }) {
            return
        }

        viewModelScope.launch {
            if (consentConfirmedNow && !st.aiConsentAccepted) {
                themePrefs.setAiConsentAccepted(true)
            }
            _nextBlockState.value = AiTaskState.Loading
            // Strictly enforce FREE_TIER_PRIVACY_MODE: requests a generic educational 4-week template only.
            val result = analyst.proposeNextTrainingBlock(
                profile = st.profile,
                currentBlock = st.activeBlock,
                sessions = st.sessionsWithDetails,
                volume = st.weeklyVolume,
                readiness = st.readinessCheckIns,
                equipment = st.equipment,
                evidenceSources = st.evidenceSources,
                measurements = st.measurements,
                freeTierPrivacyMode = true
            )
            result.onSuccess { proposal ->
                _proposedNextBlock.value = proposal
                _nextBlockState.value = AiTaskState.Success("Generic AI block template ready for your review.")
            }.onFailure { err ->
                _nextBlockState.value = AiTaskState.Error(err.message ?: "Unable to generate generic AI block template.")
            }
        }
    }

    fun approveNextBlockProposal(proposal: ProposedNextBlock, startDate: LocalDate = LocalDate.now(clock).plusDays(1)) {
        val validated = GeminiTrainingAnalyst.validateBlockProposal(proposal)
        validated.onFailure { err ->
            _snackbar.value = "Cannot save invalid block proposal: ${err.message}"
            return
        }
        val safeProposal = validated.getOrThrow()
        viewModelScope.launch {
            repository.createApprovedNextBlock(safeProposal, startDate)
            _proposedNextBlock.value = null
            _nextBlockState.value = AiTaskState.Idle
            _snackbar.value = "Activated '${safeProposal.blockName}' (12 sessions scheduled)."
        }
    }

    fun rejectNextBlockProposal() {
        _proposedNextBlock.value = null
        _nextBlockState.value = AiTaskState.Idle
        _snackbar.value = "Proposed training block rejected. Current plan unchanged."
    }

    // Backup, Export, Delete
    suspend fun buildJsonBackupString(): String = repository.exportJsonBackup()
    suspend fun buildCsvHistoryString(): String = repository.exportCsvHistory()

    fun restoreJsonBackup(jsonText: String) {
        viewModelScope.launch {
            val res = repository.importJsonBackup(jsonText)
            res.onSuccess { msg -> _snackbar.value = msg }
                .onFailure { err -> _snackbar.value = "Restore failed: ${err.message}" }
        }
    }

    fun deleteAllData(reseedInitialTemplate: Boolean) {
        viewModelScope.launch {
            repository.deleteAllPersonalData(reseedInitialTemplate)
            _activeSessionId.value = null
            _proposedNextBlock.value = null
            _snackbar.value = if (reseedInitialTemplate) {
                "All personal data reset to initial profile & seed history."
            } else {
                "All workout logs, measurements, and check-ins permanently deleted."
            }
        }
    }

    fun getExerciseAnalytics(
        exerciseId: String,
        exerciseName: String,
        selectedEquipment: String? = null
    ): ExerciseAnalytics {
        return AnalyticsEngine.computeExerciseAnalytics(
            exerciseId = exerciseId,
            exerciseName = exerciseName,
            allSessions = uiState.value.sessionsWithDetails,
            selectedEquipmentFilter = selectedEquipment
        )
    }

    fun getProgressionRecommendation(exerciseId: String, equipmentUsed: String): ProgressionRecommendation {
        return ProgressionEngine.evaluateExercise(
            exerciseId = exerciseId,
            equipmentUsed = equipmentUsed,
            allSessions = uiState.value.sessionsWithDetails,
            recentReadiness = uiState.value.readinessCheckIns,
            asOfEpochDay = LocalDate.now(clock).toEpochDay()
        )
    }

    fun getSubstitutionSuggestions(exercise: ExerciseEntity): List<SubstitutionSuggestion> {
        val st = uiState.value
        return ExerciseSubstitutionEngine.suggestAlternatives(exercise, st.exercises, st.equipment, st.profile)
    }

    private data class CoreBundle(
        val profile: UserProfileEntity,
        val equipment: List<EquipmentItemEntity>,
        val exercises: List<ExerciseEntity>,
        val blocks: List<TrainingBlockEntity>,
        val sessions: List<WorkoutSessionEntity>
    )

    private data class DetailBundle(
        val sessionExercises: List<SessionExerciseEntity>,
        val sets: List<WorkoutSetEntity>,
        val readiness: List<ReadinessCheckInEntity>,
        val measurements: List<BodyMeasurementEntity>,
        val evidence: List<EvidenceSourceEntity>
    )

    private data class MetaBundle(
        val recommendations: List<AiRecommendationEntity>,
        val themeMode: ThemeMode,
        val activeSessionId: Long?,
        val restTimer: RestTimerState,
        val isSeeded: Boolean
    )

    private data class AiBundle(
        val aiAnalysisState: AiTaskState,
        val nextBlockState: AiTaskState,
        val proposedNextBlock: ProposedNextBlock?,
        val snackbarMessage: String?,
        val selectedVolumeWeek: Int?
    )

    private data class AiPrefsAndQaBundle(
        val prefs: AiPrivacyPreferences,
        val qaState: AiTaskState,
        val qaAnswer: GeneralFitnessAnswer?
    )
}
