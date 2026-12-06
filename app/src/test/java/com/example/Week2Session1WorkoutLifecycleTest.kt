package com.example

import android.app.Application
import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.GymRepository
import com.example.data.local.*
import com.example.data.model.CardioActivityType
import com.example.data.model.WorkoutStatus
import com.example.ui.GymViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * End-to-end verification of the normal Week 2, Session 1 gym workout lifecycle
 * using an isolated file-backed Room database (never touching production user data).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Week2Session1WorkoutLifecycleTest {

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun fullWeek2Session1Lifecycle_dashboardToCompletionReopenAnalyticsAndBackup() = runBlocking {
        Dispatchers.setMain(Dispatchers.Unconfined)
        val app = ApplicationProvider.getApplicationContext<Application>()
        val context: Context = app
        val dbName = "week2_session1_lifecycle_${System.nanoTime()}.db"
        val dbFile: File = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        if (dbFile.exists()) dbFile.delete()

        val fixedClock = Clock.fixed(Instant.parse("2026-12-07T08:30:00Z"), ZoneOffset.UTC)
        val today = LocalDate.now(fixedClock)

        var db1: GymDatabase? = null
        var db2: GymDatabase? = null
        try {
            // -----------------------------------------------------------------
            // 1. Open app & verify Dashboard / Training Block / Scheduled Sessions
            // -----------------------------------------------------------------
            db1 = Room.databaseBuilder(context, GymDatabase::class.java, dbName)
                .addMigrations(*GymDatabase.ALL_MIGRATIONS)
                .allowMainThreadQueries()
                .build()
            val repo1 = GymRepository(db1.gymDao())
            val vm1 = GymViewModel(application = app, clock = fixedClock, repository = repo1)

            val collector1 = launch { vm1.uiState.collect {} }
            try {
                val readyState = withTimeout(5_000L) { vm1.uiState.first { it.isReady } }
                assertNotNull("Active training block must load on Dashboard", readyState.activeBlock)
                assertEquals(12, readyState.activeBlockTotalSessions)
                assertTrue("Exercises library must be populated", readyState.exercises.isNotEmpty())
                assertTrue("Equipment inventory must be populated", readyState.equipment.isNotEmpty())

                // -------------------------------------------------------------
                // 2. Locate and open Week 2, Session 1
                // -------------------------------------------------------------
                val week2Sessions = readyState.sessionsWithDetails
                    .filter { it.session.weekNumber == 2 }
                    .sortedBy { it.session.sessionNumber }
                assertEquals("Week 2 should have 3 scheduled sessions", 3, week2Sessions.size)
                val week2Session1 = week2Sessions.first()
                val sessionId = week2Session1.session.id
                assertEquals("Week 2 Session 1 should be session #4", 4, week2Session1.session.sessionNumber)

                // 3. Verify every exercise in Week 2 Session 1 has full instructions
                assertTrue("Week 2 Session 1 must contain exercises", week2Session1.exercises.isNotEmpty())
                week2Session1.exercises.forEach { exWithSets ->
                    val lib = exWithSets.libraryExercise
                    assertNotNull("Library reference required for ${exWithSets.sessionExercise.exerciseNameSnapshot}", lib)
                    assertTrue("Execution steps must not be blank", lib!!.executionSteps.isNotBlank())
                    assertTrue("Form cues must not be blank", lib.formCues.isNotBlank())
                    assertTrue("Safety considerations must not be blank", lib.safetyConsiderations.isNotBlank())
                }

                // Start Week 2, Session 1
                vm1.selectActiveSession(sessionId)
                val startedState = withTimeout(5_000L) {
                    vm1.uiState.first { st ->
                        st.sessionsWithDetails.firstOrNull { it.session.id == sessionId }?.session?.status ==
                            WorkoutStatus.IN_PROGRESS.name
                    }
                }
                assertEquals(sessionId, startedState.activeSessionId)

                // -------------------------------------------------------------
                // 4. Enter sets, reps, weight, RIR & test Rest Timer countdown/reset
                // -------------------------------------------------------------
                val firstResistance = startedState.sessionsWithDetails
                    .first { it.session.id == sessionId }
                    .exercises
                    .first { it.libraryExercise?.isTimeBased == false }
                val firstExId = firstResistance.sessionExercise.exerciseId
                val firstEqUsed = firstResistance.sessionExercise.equipmentUsed
                val firstSet = firstResistance.sets.first()

                vm1.updateSet(
                    firstSet.copy(weightKg = 45.0, reps = 11, rir = 2, isCompleted = true),
                    startTimerOnComplete = true,
                    restSeconds = 90,
                    exerciseName = firstResistance.sessionExercise.exerciseNameSnapshot
                )
                val timerStarted = withTimeout(3_000L) { vm1.uiState.first { it.restTimer.isRunning } }
                assertEquals(90, timerStarted.restTimer.totalSeconds)
                assertTrue(timerStarted.restTimer.remainingSeconds in 88..90)

                // Let timer count down at least 1 second, adjust, and reset
                delay(1_150L)
                val afterTick = vm1.uiState.value.restTimer
                assertTrue("Rest timer must count down", afterTick.remainingSeconds < 90)

                vm1.adjustRestTimer(15)
                delay(50L)
                assertTrue(vm1.uiState.value.restTimer.remainingSeconds > afterTick.remainingSeconds)

                vm1.stopRestTimer()
                delay(50L)
                assertFalse("Rest timer must stop cleanly", vm1.uiState.value.restTimer.isRunning)
                assertEquals(0, vm1.uiState.value.restTimer.remainingSeconds)

                // Save mid-workout notes (pause point before reopening)
                vm1.updateSessionNotes(sessionId, "Paused after set 1 to verify resume persistence")
                withTimeout(5_000L) {
                    vm1.uiState.first { st ->
                        st.sessionsWithDetails.first { it.session.id == sessionId }.session.notes.contains("Paused after set 1")
                    }
                }
            } finally {
                collector1.cancel()
            }
            db1.close()
            db1 = null

            // -----------------------------------------------------------------
            // 5. Close & Reopen app mid-workout -> verify Pause / Resume intact
            // -----------------------------------------------------------------
            db2 = Room.databaseBuilder(context, GymDatabase::class.java, dbName)
                .addMigrations(*GymDatabase.ALL_MIGRATIONS)
                .allowMainThreadQueries()
                .build()
            val repo2 = GymRepository(db2.gymDao())
            val vm2 = GymViewModel(application = app, clock = fixedClock, repository = repo2)

            val collector2 = launch { vm2.uiState.collect {} }
            try {
                val resumedState = withTimeout(5_000L) { vm2.uiState.first { it.isReady } }
                val inProgress = resumedState.todayOrNextPlannedSession
                assertNotNull("In-progress Week 2 Session 1 must resume on reopen", inProgress)
                assertEquals(WorkoutStatus.IN_PROGRESS.name, inProgress!!.session.status)
                assertEquals(2, inProgress.session.weekNumber)
                assertEquals(4, inProgress.session.sessionNumber)
                assertTrue(inProgress.session.notes.contains("Paused after set 1"))

                val resumedSessionId = inProgress.session.id
                val firstResistance = inProgress.exercises.first { it.libraryExercise?.isTimeBased == false }
                assertEquals(45.0, firstResistance.sets.first().weightKg!!, 0.001)
                assertEquals(11, firstResistance.sets.first().reps)
                assertEquals(2, firstResistance.sets.first().rir)
                assertTrue(firstResistance.sets.first().isCompleted)

                // Log remaining sets across all exercises in Week 2 Session 1
                inProgress.exercises.forEach { ex ->
                    ex.sets.filter { !it.isCompleted }.forEach { set ->
                        val completed = if (ex.libraryExercise?.isTimeBased == true) {
                            set.copy(durationSeconds = set.durationSeconds ?: 60, isCompleted = true)
                        } else {
                            set.copy(weightKg = 45.0, reps = 11, rir = 2, isCompleted = true)
                        }
                        vm2.updateSet(completed)
                    }
                }
                delay(150L)

                // -------------------------------------------------------------
                // 6. Complete & save Week 2, Session 1
                // -------------------------------------------------------------
                vm2.completeActiveSession(resumedSessionId, durationOverrideMin = 54, notes = "Completed Week 2 Session 1 cleanly")
                val afterComplete = withTimeout(5_000L) {
                    vm2.uiState.first { st ->
                        st.completedSessions.any { it.session.id == resumedSessionId }
                    }
                }

                // 7. Verify calendar & history appearance + Week 2 analytics/volume
                val savedInHistory = afterComplete.completedSessions.first { it.session.id == resumedSessionId }
                assertEquals(WorkoutStatus.COMPLETED.name, savedInHistory.session.status)
                assertEquals(54, savedInHistory.session.durationMinutes)
                assertTrue(savedInHistory.session.scheduledDateEpochDay > 0L)

                vm2.selectVolumeWeek(2)
                val week2Analytics = withTimeout(5_000L) {
                    vm2.uiState.first { it.selectedVolumeWeek == 2 && it.weeklyVolume.muscleMetrics.isNotEmpty() }
                }
                assertTrue("Week 2 volume must include logged sets", week2Analytics.weeklyVolume.muscleMetrics.sumOf { it.directSets } > 0)
                assertTrue("Block adherence must count completed Week 2 Session 1", week2Analytics.activeBlockAdherence.completedSessions >= 1)

                // 8. Readiness check-in & body measurement persistence
                vm2.saveReadiness(
                    ReadinessCheckInEntity(
                        sessionId = resumedSessionId,
                        dateEpochDay = today.toEpochDay(),
                        energyLevel = 8,
                        sleepHours = 7.5,
                        sleepQuality = 8,
                        muscleSoreness = 3,
                        stressLevel = 3,
                        notes = "Ready for Week 2"
                    )
                )
                vm2.saveMeasurement(
                    BodyMeasurementEntity(
                        dateEpochDay = today.toEpochDay(),
                        weightKg = 69.0,
                        maxPushUps = 26,
                        cardioActivityType = CardioActivityType.RUNNING.name,
                        cardioDistanceKm = 3.0,
                        cardioDurationMin = 17.5,
                        notes = "Week 2 check"
                    )
                )
                val withLogs = withTimeout(5_000L) {
                    vm2.uiState.first { st ->
                        st.readinessCheckIns.any { it.notes == "Ready for Week 2" } &&
                            st.measurements.any { it.notes == "Week 2 check" }
                    }
                }
                val savedReadiness = withLogs.readinessCheckIns.first { it.notes == "Ready for Week 2" }
                val savedMeasurement = withLogs.measurements.first { it.notes == "Week 2 check" }
                assertEquals(7.5, savedReadiness.sleepHours, 0.001)
                assertEquals(69.0, savedMeasurement.weightKg!!, 0.001)

                // 9. Exercise substitution respects equipment availability & user restrictions
                val targetEx = withLogs.exercises.first { it.id == "leg_press" }
                val legPressEq = withLogs.equipment.first { it.id == targetEx.equipmentRequired }
                vm2.toggleEquipment(legPressEq)
                vm2.saveProfile(withLogs.profile.copy(exercisesToAvoid = "Goblet Squat"))
                val afterConstraints = withTimeout(5_000L) {
                    vm2.uiState.first { st ->
                        st.equipment.first { it.id == legPressEq.id }.isAvailable == false &&
                            st.profile.exercisesToAvoid.contains("Goblet Squat")
                    }
                }
                val subs = vm2.getSubstitutionSuggestions(targetEx)
                assertTrue("Substitutions must be suggested when equipment is unavailable", subs.isNotEmpty())
                assertTrue(
                    "Substitutions must exclude unavailable equipment and avoided exercises",
                    subs.none { it.exercise.equipmentRequired == legPressEq.id || it.exercise.name.equals("Goblet Squat", ignoreCase = true) }
                )

                // 10. Offline deterministic progression continues to work
                val progression = vm2.getProgressionRecommendation(
                    firstResistance.sessionExercise.exerciseId,
                    firstResistance.sessionExercise.equipmentUsed
                )
                assertNotNull(progression)
                assertTrue(progression.recommendation.isNotBlank())
                assertTrue(progression.reasoning.isNotBlank())

                // 11. JSON backup & atomic restore preserve completed Week 2 Session 1 + readiness + measurement
                val backupJson = vm2.buildJsonBackupString()
                assertTrue(backupJson.contains("Completed Week 2 Session 1 cleanly"))
                val expectedMeasurementCount = db2.gymDao().getMeasurementsOnce().size
                repo2.deleteAllPersonalData(reseedDefaults = false)
                assertEquals(0, db2.gymDao().getSessionsOnce().size)

                val restoreRes = repo2.importJsonBackup(backupJson)
                assertTrue("Restore failed: ${restoreRes.exceptionOrNull()?.message}", restoreRes.isSuccess)
                val restoredSession = db2.gymDao().getSessionById(resumedSessionId)
                assertNotNull("Completed Week 2 Session 1 must survive backup restore", restoredSession)
                assertEquals(WorkoutStatus.COMPLETED.name, restoredSession!!.status)
                assertEquals("Completed Week 2 Session 1 cleanly", restoredSession.notes)
                assertEquals(1, db2.gymDao().getReadinessCheckInsOnce().size)
                assertEquals(expectedMeasurementCount, db2.gymDao().getMeasurementsOnce().size)
                assertTrue(
                    "Restored measurements must contain Week 2 check (69.0 kg)",
                    db2.gymDao().getMeasurementsOnce().any { it.notes == "Week 2 check" && it.weightKg == 69.0 }
                )
            } finally {
                collector2.cancel()
            }
            db2.close()
            db2 = null

            // 12. Final cold reopen from disk verifies completed session survives app restart
            val db3 = Room.databaseBuilder(context, GymDatabase::class.java, dbName)
                .addMigrations(*GymDatabase.ALL_MIGRATIONS)
                .allowMainThreadQueries()
                .build()
            try {
                val persistedWeek2S1 = db3.gymDao().getSessionsOnce()
                    .first { it.weekNumber == 2 && it.sessionNumber == 4 }
                assertEquals(WorkoutStatus.COMPLETED.name, persistedWeek2S1.status)
                assertEquals(54, persistedWeek2S1.durationMinutes)
            } finally {
                db3.close()
            }
        } finally {
            db1?.close()
            db2?.close()
            dbFile.delete()
            File("${dbFile.absolutePath}-wal").delete()
            File("${dbFile.absolutePath}-shm").delete()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun javaTimeApis_workCorrectlyWithCoreLibraryDesugaring() {
        val date = LocalDate.of(2026, 12, 7)
        val ym = YearMonth.from(date)
        val formatted = date.format(DateTimeFormatter.ofPattern("EEE, dd MMM"))
        val roundTrip = LocalDate.ofEpochDay(date.toEpochDay())

        assertEquals(date, roundTrip)
        assertEquals(2026, ym.year)
        assertEquals(12, ym.monthValue)
        assertTrue(formatted.contains("Dec"))
    }
}
