package com.example

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.ai.AiTaskType
import com.example.ai.AiTextExecutor
import com.example.ai.GeminiTrainingAnalyst
import com.example.ai.ProposedNextBlock
import com.example.ai.TransientAiServiceException
import com.example.ai.configureAppCheck
import org.json.JSONObject
import com.example.data.GymRepository
import com.example.data.local.*
import com.example.data.model.CardioActivityType
import com.example.data.model.ProgressionSignal
import com.example.data.model.WorkoutStatus
import com.example.domain.AnalyticsEngine
import com.example.domain.DataBackupManager
import com.example.domain.WeeklyVolumeAnalytics
import com.example.ui.GymViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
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
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GymCompanionDatabaseAndAiTest {

    private fun createInMemoryDb(): GymDatabase {
        val context = ApplicationProvider.getApplicationContext<Context>()
        return Room.inMemoryDatabaseBuilder(context, GymDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    // -------------------------------------------------------------------------
    // Priority 1 & 6: Room Migration v1 -> v2 Preserving Workout History
    // -------------------------------------------------------------------------

    @Test
    fun migration1To2_preservesAllWorkoutHistoryAndSetsAndAddsUpdatedAtAndIndexes() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_test_${System.nanoTime()}.db"
        val dbFile: File = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        if (dbFile.exists()) dbFile.delete()

        // 1. Create a real v1 SQLite database matching the exact production v1 schema (no updatedAtMillis, no v2 indexes)
        val sqlite = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `user_profile` (`id` INTEGER NOT NULL, `age` INTEGER NOT NULL, `heightCm` REAL NOT NULL, `currentWeightKg` REAL NOT NULL, `trainingDaysPerWeek` INTEGER NOT NULL, `sessionDurationMin` INTEGER NOT NULL, `sessionDurationMax` INTEGER NOT NULL, `primaryGoal` TEXT NOT NULL, `secondaryGoals` TEXT NOT NULL, `benchmarkRun1600mSec` INTEGER NOT NULL, `benchmarkRun5kSec` INTEGER NOT NULL, `benchmarkPushUps` INTEGER NOT NULL, `benchmarkPullUps` INTEGER NOT NULL, `benchmarkBodyweightSquats` INTEGER NOT NULL, `benchmarkPlankSec` INTEGER NOT NULL, `trainingBackground` TEXT NOT NULL, `currentInjuries` TEXT NOT NULL, `painTriggers` TEXT NOT NULL, `exercisesToAvoid` TEXT NOT NULL, `medicalRestrictions` TEXT NOT NULL, `professionalAdvice` TEXT NOT NULL, PRIMARY KEY(`id`))"
        )
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `equipment_inventory` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `category` TEXT NOT NULL, `isAvailable` INTEGER NOT NULL, `notes` TEXT NOT NULL, PRIMARY KEY(`id`))"
        )
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `exercises` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `primaryMusclesCsv` TEXT NOT NULL, `secondaryMusclesCsv` TEXT NOT NULL, `movementPattern` TEXT NOT NULL, `equipmentRequired` TEXT NOT NULL, `equipmentCategory` TEXT NOT NULL, `machineSetup` TEXT NOT NULL, `startingPosition` TEXT NOT NULL, `executionSteps` TEXT NOT NULL, `breathingGuidance` TEXT NOT NULL, `romGuidance` TEXT NOT NULL, `tempoGuidance` TEXT NOT NULL, `formCues` TEXT NOT NULL, `commonMistakes` TEXT NOT NULL, `safetyConsiderations` TEXT NOT NULL, `beginnerModifications` TEXT NOT NULL, `easierAlternatives` TEXT NOT NULL, `advancedAlternatives` TEXT NOT NULL, `similarExerciseIdsCsv` TEXT NOT NULL, `referenceTitle` TEXT NOT NULL, `referenceUrl` TEXT NOT NULL, `isTimeBased` INTEGER NOT NULL, `isPerSide` INTEGER NOT NULL, `defaultRepMin` INTEGER NOT NULL, `defaultRepMax` INTEGER NOT NULL, `defaultRestSeconds` INTEGER NOT NULL, `defaultSets` INTEGER NOT NULL, PRIMARY KEY(`id`))"
        )
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `training_blocks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `description` TEXT NOT NULL, `startDateEpochDay` INTEGER NOT NULL, `durationWeeks` INTEGER NOT NULL, `sessionsPerWeek` INTEGER NOT NULL, `isActive` INTEGER NOT NULL, `status` TEXT NOT NULL, `rationale` TEXT NOT NULL, `evidenceCitation` TEXT NOT NULL)"
        )
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `workout_sessions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `blockId` INTEGER NOT NULL, `sessionNumber` INTEGER NOT NULL, `weekNumber` INTEGER NOT NULL, `templateCode` TEXT NOT NULL, `title` TEXT NOT NULL, `scheduledDateEpochDay` INTEGER NOT NULL, `startedAtMillis` INTEGER, `completedAtMillis` INTEGER, `durationMinutes` INTEGER, `status` TEXT NOT NULL, `notes` TEXT NOT NULL, `reducedVolumeApplied` INTEGER NOT NULL)"
        )
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `session_exercises` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `sessionId` INTEGER NOT NULL, `exerciseId` TEXT NOT NULL, `exerciseNameSnapshot` TEXT NOT NULL, `equipmentUsed` TEXT NOT NULL, `orderIndex` INTEGER NOT NULL, `targetSets` INTEGER NOT NULL, `targetRepMin` INTEGER NOT NULL, `targetRepMax` INTEGER NOT NULL, `targetRirMin` INTEGER NOT NULL, `targetRirMax` INTEGER NOT NULL, `defaultRestSeconds` INTEGER NOT NULL, `isCompleted` INTEGER NOT NULL, `isSkipped` INTEGER NOT NULL, `skipReason` TEXT NOT NULL, `replacedFromExerciseName` TEXT, `difficultyRating` INTEGER, `painOrDiscomfort` TEXT NOT NULL, `painSeverity` INTEGER NOT NULL, `notes` TEXT NOT NULL)"
        )
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `workout_sets` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `sessionExerciseId` INTEGER NOT NULL, `setNumber` INTEGER NOT NULL, `weightKg` REAL, `reps` INTEGER, `durationSeconds` INTEGER, `distanceKm` REAL, `rir` INTEGER, `restSeconds` INTEGER, `isCompleted` INTEGER NOT NULL, `isWarmup` INTEGER NOT NULL, `notes` TEXT NOT NULL)"
        )
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `readiness_checkins` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `sessionId` INTEGER, `dateEpochDay` INTEGER NOT NULL, `energyLevel` INTEGER NOT NULL, `sleepHours` REAL NOT NULL, `sleepQuality` INTEGER NOT NULL, `muscleSoreness` INTEGER NOT NULL, `stressLevel` INTEGER NOT NULL, `painOrDiscomfort` TEXT NOT NULL, `hasRedFlagSymptoms` INTEGER NOT NULL, `motivationLevel` INTEGER NOT NULL, `notes` TEXT NOT NULL)"
        )
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `body_measurements` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `dateEpochDay` INTEGER NOT NULL, `weightKg` REAL, `waistCm` REAL, `run1600mSeconds` INTEGER, `run5kSeconds` INTEGER, `maxPushUps` INTEGER, `maxPullUps` INTEGER, `maxSquats` INTEGER, `plankSeconds` INTEGER, `cardioDistanceKm` REAL, `cardioDurationMin` REAL, `notes` TEXT NOT NULL)"
        )
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `evidence_sources` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `authorsOrOrg` TEXT NOT NULL, `year` INTEGER NOT NULL, `studyType` TEXT NOT NULL, `evidenceLevel` TEXT NOT NULL, `url` TEXT NOT NULL, `keyFindings` TEXT NOT NULL, `practicalApplication` TEXT NOT NULL, `limitations` TEXT NOT NULL, `isDefault` INTEGER NOT NULL)"
        )
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `ai_recommendations` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `createdAtMillis` INTEGER NOT NULL, `category` TEXT NOT NULL, `title` TEXT NOT NULL, `observed` TEXT NOT NULL, `supportingData` TEXT NOT NULL, `recommendation` TEXT NOT NULL, `reasoning` TEXT NOT NULL, `evidenceBasis` TEXT NOT NULL, `citation` TEXT NOT NULL, `status` TEXT NOT NULL, `proposedNotes` TEXT NOT NULL)"
        )

        // Insert real user workout history into v1 DB
        val completedMillis = 1_796_000_000_000L
        sqlite.execSQL(
            "INSERT INTO `user_profile` VALUES (1, 31, 173.0, 61.5, 3, 45, 70, 'Strength', 'Endurance', 420, 1620, 25, 6, 60, 60, 'Returning', '', '', '', '', '')"
        )
        sqlite.execSQL(
            "INSERT INTO `training_blocks` VALUES (1, 'Block 1', 'Foundation', 20787, 4, 3, 1, 'ACTIVE', 'Reason', 'ACSM')"
        )
        sqlite.execSQL(
            "INSERT INTO `workout_sessions` VALUES (10, 1, 1, 1, 'A', 'Full Body A', 20787, 1795996000000, $completedMillis, 52, 'COMPLETED', 'Preserved v1 session', 0)"
        )
        sqlite.execSQL(
            "INSERT INTO `session_exercises` VALUES (100, 10, 'leg_press', 'Leg Press', 'Leg Press Machine', 0, 2, 10, 12, 1, 3, 120, 1, 0, '', NULL, NULL, '', 0, 'Good form')"
        )
        sqlite.execSQL(
            "INSERT INTO `workout_sets` VALUES (1000, 100, 1, 60.0, 12, NULL, NULL, 2, 120, 1, 0, 'Weighted set')"
        )
        sqlite.execSQL(
            "INSERT INTO `workout_sets` VALUES (1001, 100, 2, NULL, 12, NULL, NULL, NULL, 120, 1, 0, 'Unrecorded load')"
        )
        sqlite.execSQL(
            "INSERT INTO `readiness_checkins` VALUES (1, NULL, 20787, 8, 7.5, 8, 3, 3, '', 0, 8, 'Fresh')"
        )
        sqlite.version = 1
        sqlite.close()

        // 2. Reopen via Room v2 using real MIGRATION_1_2 (NO fallbackToDestructiveMigration!)
        val migratedDb = Room.databaseBuilder(context, GymDatabase::class.java, dbName)
            .addMigrations(*GymDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()

        try {
            val dao = migratedDb.gymDao()
            val profile = dao.getProfileOnce()
            assertNotNull(profile)
            assertEquals(61.5, profile!!.currentWeightKg, 0.001)

            val sessions = dao.getSessionsOnce()
            assertEquals(1, sessions.size)
            assertEquals("Preserved v1 session", sessions.first().notes)
            assertEquals(completedMillis, sessions.first().updatedAtMillis)

            val sets = dao.getSetsForSessionExercise(100)
            assertEquals(2, sets.size)
            assertEquals(60.0, sets[0].weightKg!!, 0.001)
            assertNull("Null weight must survive migration untouched", sets[1].weightKg)

            val readiness = dao.getReadinessCheckInsOnce()
            assertEquals(1, readiness.size)
            assertEquals(7.5, readiness.first().sleepHours, 0.001)
        } finally {
            migratedDb.close()
            dbFile.delete()
        }
    }

    // -------------------------------------------------------------------------
    // Priority 6: Workout Autosave & Restoration Across DB Reopen
    // -------------------------------------------------------------------------

    @Test
    fun workoutAutosave_persistsMixedSetsNullWeightsAndNotesAcrossReopen() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "autosave_test_${System.nanoTime()}.db"
        val dbFile = context.getDatabasePath(dbName)
        if (dbFile.exists()) dbFile.delete()

        val db1 = Room.databaseBuilder(context, GymDatabase::class.java, dbName)
            .addMigrations(*GymDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        val repo1 = GymRepository(db1.gymDao())
        repo1.ensureSeeded()

        // Pick planned Session 3 and start logging with mixed weights + null weight
        val planned = db1.gymDao().getSessionsOnce().first { it.status == WorkoutStatus.PLANNED.name }
        repo1.startWorkout(planned.id)
        repo1.updateSessionNotes(planned.id, "Autosave check: felt strong on first exercise")
        val firstEx = db1.gymDao().getSessionExercisesOnce(planned.id).first()
        val sets = db1.gymDao().getSetsForSessionExercise(firstEx.id)
        repo1.updateSet(sets[0].copy(weightKg = 14.0, reps = 10, rir = 2, isCompleted = true))
        repo1.updateSet(sets[1].copy(weightKg = null, reps = 11, rir = 1, isCompleted = true))
        db1.close()

        // Reopen database from disk to verify autosave restoration
        val db2 = Room.databaseBuilder(context, GymDatabase::class.java, dbName)
            .addMigrations(*GymDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        try {
            val restoredSession = db2.gymDao().getSessionById(planned.id)!!
            assertEquals(WorkoutStatus.IN_PROGRESS.name, restoredSession.status)
            assertEquals("Autosave check: felt strong on first exercise", restoredSession.notes)
            assertTrue(restoredSession.updatedAtMillis > 0L)

            val restoredSets = db2.gymDao().getSetsForSessionExercise(firstEx.id)
            assertEquals(14.0, restoredSets[0].weightKg!!, 0.001)
            assertEquals(10, restoredSets[0].reps)
            assertEquals(2, restoredSets[0].rir)
            assertTrue(restoredSets[0].isCompleted)

            assertNull(restoredSets[1].weightKg)
            assertEquals(11, restoredSets[1].reps)
            assertTrue(restoredSets[1].isCompleted)
        } finally {
            db2.close()
            dbFile.delete()
        }
    }

    // -------------------------------------------------------------------------
    // Priority 6: Recovery-Related Modifications (Reduced Volume)
    // -------------------------------------------------------------------------

    @Test
    fun applyReducedVolume_trimsOneUncompletedSetPerExerciseAndIsIdempotent() = runTest {
        val db = createInMemoryDb()
        try {
            val repo = GymRepository(db.gymDao())
            repo.ensureSeeded()
            val planned = db.gymDao().getSessionsOnce().first { it.status == WorkoutStatus.PLANNED.name }
            val beforeExercises = db.gymDao().getSessionExercisesOnce(planned.id)
            val beforeMultiSetCounts = beforeExercises.associate { ex ->
                ex.id to db.gymDao().getSetsForSessionExercise(ex.id).size
            }

            repo.applyReducedVolume(planned.id)
            val afterSession = db.gymDao().getSessionById(planned.id)!!
            assertTrue(afterSession.reducedVolumeApplied)

            for (ex in beforeExercises) {
                val beforeCount = beforeMultiSetCounts[ex.id]!!
                val afterCount = db.gymDao().getSetsForSessionExercise(ex.id).size
                if (beforeCount > 1) {
                    assertEquals("Multi-set exercise should drop by 1 set", beforeCount - 1, afterCount)
                } else {
                    assertEquals("Single-set exercise (e.g. cardio) must keep 1 set", 1, afterCount)
                }
            }

            // Calling again must be idempotent
            val snapshotAfterFirst = beforeExercises.associate { ex ->
                ex.id to db.gymDao().getSetsForSessionExercise(ex.id).size
            }
            repo.applyReducedVolume(planned.id)
            for (ex in beforeExercises) {
                assertEquals(snapshotAfterFirst[ex.id], db.gymDao().getSetsForSessionExercise(ex.id).size)
            }
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // Priority 1 & 6: Export, Atomic Restore & Malformed Backup Safety
    // -------------------------------------------------------------------------

    @Test
    fun exportAndRestoreJson_roundTripsAllData_andMalformedBackupDoesNotWipeDb() = runTest {
        val db = createInMemoryDb()
        try {
            val dao = db.gymDao()
            val repo = GymRepository(dao)
            repo.ensureSeeded()

            // Add readiness & measurement and record a set weight
            repo.saveReadiness(
                ReadinessCheckInEntity(
                    dateEpochDay = LocalDate.of(2026, 12, 3).toEpochDay(),
                    energyLevel = 7, sleepHours = 7.5, sleepQuality = 8, muscleSoreness = 3, stressLevel = 4, notes = "Good"
                )
            )
            val originalSessionsCount = dao.getSessionsOnce().size
            val originalSetsCount = dao.getAllSetsOnce().size

            // 1. Export full JSON backup (v3 with cardioActivityType)
            val backupJson = repo.exportJsonBackup()
            assertTrue(backupJson.contains("\"backupVersion\": 3"))

            // 2. Attempt to restore corrupted/truncated JSON — existing DB must remain 100% intact!
            val badResult = repo.importJsonBackup("{ \"backupVersion\": 3, \"sessions\": [BROKEN")
            assertTrue(badResult.isFailure)
            assertEquals("Corrupted backup must NEVER wipe existing sessions", originalSessionsCount, dao.getSessionsOnce().size)
            assertEquals(originalSetsCount, dao.getAllSetsOnce().size)

            // 3. Attempt to restore backup with invalid schema version — existing DB must remain intact!
            val unsupportedVersion = repo.importJsonBackup("""{"backupVersion": 99}""")
            assertTrue(unsupportedVersion.isFailure)
            assertEquals(originalSessionsCount, dao.getSessionsOnce().size)

            // 4. Wipe personal data and restore cleanly from valid v3 backup
            repo.deleteAllPersonalData(reseedDefaults = false)
            assertEquals(0, dao.getSessionsOnce().size)

            val okResult = repo.importJsonBackup(backupJson)
            assertTrue("Valid backup restore failed: ${okResult.exceptionOrNull()?.message}", okResult.isSuccess)
            assertEquals(originalSessionsCount, dao.getSessionsOnce().size)
            assertEquals(originalSetsCount, dao.getAllSetsOnce().size)
            assertEquals(1, dao.getReadinessCheckInsOnce().size)

            // 5. Backwards compatibility: v2 backup without cardioActivityType still imports cleanly
            val v2Backup = JSONObject(backupJson).apply { put("backupVersion", 2) }.toString()
            val v2Result = repo.importJsonBackup(v2Backup)
            assertTrue("v2 backup must stay backwards compatible: ${v2Result.exceptionOrNull()?.message}", v2Result.isSuccess)

            // 6. Verify CSV export handles missing weights and cardio_activity_type header cleanly
            val csv = repo.exportCsvHistory()
            assertTrue(csv.contains("Not recorded"))
            assertTrue(csv.startsWith("date,week,session_title,status,exercise,equipment,"))
            assertTrue(csv.lineSequence().first().contains(",cardio_activity_type,"))
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // Priority 4 & 6: Gemini AI Model Routing, Failover, Citations & Validation
    // -------------------------------------------------------------------------

    @Test
    fun aiAnalysis_verifiesCitationsAndDowngradesFabricatedSources() = runTest {
        val fakeExecutor = AiTextExecutor { _, _, _ ->
            """
            {
              "recommendations": [
                {
                  "category": "PROGRESSION",
                  "title": "Add 3rd Working Set on Compound Lifts",
                  "observed": "Completed 2 sessions with 2 sets each.",
                  "supportingData": "2/2 sessions completed",
                  "recommendation": "Progress primary lifts to 3 working sets in Week 3.",
                  "reasoning": "Multi-set training improves strength and hypertrophy.",
                  "evidenceBasis": "Scientific Research",
                  "citation": "ACSM 2026 Position Stand (PMID: 41843416)"
                },
                {
                  "category": "RECOVERY",
                  "title": "Sleep Hygiene Focus",
                  "observed": "Recent readiness check-in noted moderate fatigue.",
                  "supportingData": "Sleep 6.0h",
                  "recommendation": "Target 7.5+ hours before next heavy session.",
                  "reasoning": "Practical coaching guidance for recovery.",
                  "evidenceBasis": "Scientific Research",
                  "citation": "Made-Up Journal of Lifting 2025 (PMID: 99999999)"
                }
              ]
            }
            """.trimIndent()
        }

        val analyst = GeminiTrainingAnalyst(executor = fakeExecutor)
        val result = analyst.analyzeTrainingAndRecommend(
            profile = UserProfileEntity(),
            sessions = emptyList(),
            volume = WeeklyVolumeAnalytics("Week 1", emptyList(), 4, 6, "4:6", emptyMap(), emptyList()),
            readiness = emptyList(),
            equipment = SeedData.defaultEquipment,
            evidenceSources = SeedData.defaultEvidenceSources
        )

        assertTrue(result.isSuccess)
        val recs = result.getOrThrow()
        assertEquals(2, recs.size)

        // Verified PMID 41843416 stays Scientific Research
        assertEquals("Scientific Research", recs[0].evidenceBasis)
        assertTrue(recs[0].citation.contains("41843416"))

        // Fabricated PMID 99999999 MUST be downgraded to Practical Heuristic
        assertEquals("Practical Heuristic", recs[1].evidenceBasis)
        assertEquals(GeminiTrainingAnalyst.UNVERIFIED_CITATION_FALLBACK, recs[1].citation)
    }

    @Test
    fun aiAnalysis_fallsBackOnPrimaryTimeoutAndQuotaAnd503_butNotOn403() = runTest {
        val validJson = """
            {
              "recommendations": [
                {
                  "category": "PROGRESSION",
                  "title": "Track RIR Consistently",
                  "observed": "Loads were not recorded in initial sessions.",
                  "supportingData": "0 weighted sets",
                  "recommendation": "Log weights and RIR next session.",
                  "reasoning": "Enables double-progression evaluation.",
                  "evidenceBasis": "Practical Heuristic",
                  "citation": ""
                }
              ]
            }
        """.trimIndent()

        // 1. Timeout on primary -> fallback succeeds
        val timeoutCalls = mutableListOf<Boolean>()
        val timeoutAnalyst = GeminiTrainingAnalyst(
            executor = AiTextExecutor { _, useFallback, _ ->
                timeoutCalls += useFallback
                if (!useFallback) {
                    delay(500L)
                    "{}"
                } else {
                    validJson
                }
            },
            primaryTimeoutMs = 50L,
            fallbackTimeoutMs = 1_000L
        )
        val timeoutRes = timeoutAnalyst.analyzeTrainingAndRecommend(
            UserProfileEntity(), emptyList(),
            WeeklyVolumeAnalytics("W1", emptyList(), 0, 0, "", emptyMap(), emptyList()),
            emptyList(), emptyList(), SeedData.defaultEvidenceSources
        )
        assertTrue(timeoutRes.isSuccess)
        assertEquals(listOf(false, true), timeoutCalls)

        // 2. Quota 429 on primary -> fallback succeeds
        val quotaCalls = mutableListOf<Boolean>()
        val quotaAnalyst = GeminiTrainingAnalyst(
            executor = AiTextExecutor { _, useFallback, _ ->
                quotaCalls += useFallback
                if (!useFallback) throw TransientAiServiceException("HTTP 429 RESOURCE_EXHAUSTED quota exceeded")
                validJson
            }
        )
        val quotaRes = quotaAnalyst.analyzeTrainingAndRecommend(
            UserProfileEntity(), emptyList(),
            WeeklyVolumeAnalytics("W1", emptyList(), 0, 0, "", emptyMap(), emptyList()),
            emptyList(), emptyList(), SeedData.defaultEvidenceSources
        )
        assertTrue(quotaRes.isSuccess)
        assertEquals(listOf(false, true), quotaCalls)

        // 3. 503 Unavailable on primary -> fallback succeeds
        val unavailableCalls = mutableListOf<Boolean>()
        val unavailableAnalyst = GeminiTrainingAnalyst(
            executor = AiTextExecutor { _, useFallback, _ ->
                unavailableCalls += useFallback
                if (!useFallback) throw Exception("503 Service Unavailable - model overloaded")
                validJson
            }
        )
        val unavailRes = unavailableAnalyst.analyzeTrainingAndRecommend(
            UserProfileEntity(), emptyList(),
            WeeklyVolumeAnalytics("W1", emptyList(), 0, 0, "", emptyMap(), emptyList()),
            emptyList(), emptyList(), SeedData.defaultEvidenceSources
        )
        assertTrue(unavailRes.isSuccess)
        assertEquals(listOf(false, true), unavailableCalls)

        // 4. Non-transient 403 / App Check error -> must NOT fall back!
        val forbiddenCalls = mutableListOf<Boolean>()
        val forbiddenAnalyst = GeminiTrainingAnalyst(
            executor = AiTextExecutor { _, useFallback, _ ->
                forbiddenCalls += useFallback
                throw Exception("HTTP 403 App Check token rejected")
            }
        )
        val forbiddenRes = forbiddenAnalyst.analyzeTrainingAndRecommend(
            UserProfileEntity(), emptyList(),
            WeeklyVolumeAnalytics("W1", emptyList(), 0, 0, "", emptyMap(), emptyList()),
            emptyList(), emptyList(), SeedData.defaultEvidenceSources
        )
        assertTrue(forbiddenRes.isFailure)
        assertEquals("Non-transient 403 must not retry fallback", listOf(false), forbiddenCalls)
    }

    @Test
    fun aiAnalysis_handlesMalformedAndEmptyResponsesCleanly() = runTest {
        val malformedAnalyst = GeminiTrainingAnalyst(
            executor = AiTextExecutor { _, _, _ -> "{ not valid json" }
        )
        val res1 = malformedAnalyst.analyzeTrainingAndRecommend(
            UserProfileEntity(), emptyList(),
            WeeklyVolumeAnalytics("W1", emptyList(), 0, 0, "", emptyMap(), emptyList()),
            emptyList(), emptyList(), SeedData.defaultEvidenceSources
        )
        assertTrue(res1.isFailure)

        val emptyAnalyst = GeminiTrainingAnalyst(
            executor = AiTextExecutor { _, _, _ -> "   " }
        )
        val res2 = emptyAnalyst.proposeNextTrainingBlock(
            UserProfileEntity(), null, emptyList(),
            WeeklyVolumeAnalytics("W1", emptyList(), 0, 0, "", emptyMap(), emptyList()),
            emptyList(), emptyList(), SeedData.defaultEvidenceSources
        )
        assertTrue(res2.isFailure)
    }

    @Test
    fun aiBlockProposal_validatesBoundsBeforeSavingToDatabase() = runTest {
        // Out-of-bounds primary sets (10 sets) rejected by parser
        val badBlockAnalyst = GeminiTrainingAnalyst(
            executor = AiTextExecutor { task, _, _ ->
                assertEquals(AiTaskType.NEXT_BLOCK, task)
                """
                {
                  "blockName": "Extreme Volume Block",
                  "description": "Unsafe 10-set block proposal.",
                  "rationale": "Testing validation rejection.",
                  "evidenceBasis": "Practical Heuristic",
                  "citation": "",
                  "recommendedSetsPrimary": 10,
                  "recommendedSetsAccessory": 2,
                  "cardioStartMinutes": 15,
                  "coachingNotes": "None"
                }
                """.trimIndent()
            }
        )
        val parsed = badBlockAnalyst.proposeNextTrainingBlock(
            UserProfileEntity(), null, emptyList(),
            WeeklyVolumeAnalytics("W1", emptyList(), 0, 0, "", emptyMap(), emptyList()),
            emptyList(), emptyList(), SeedData.defaultEvidenceSources
        )
        assertTrue(parsed.isFailure)

        // Repository layer also refuses to save invalid proposal
        val db = createInMemoryDb()
        try {
            val repo = GymRepository(db.gymDao())
            repo.ensureSeeded()
            val blocksBefore = db.gymDao().getTrainingBlocksOnce().size

            val invalidProposal = ProposedNextBlock(
                blockName = "X",
                description = "Too short",
                rationale = "Short",
                evidenceBasis = "Practical Heuristic",
                citation = "",
                recommendedSetsPrimary = 9,
                recommendedSetsAccessory = 2,
                cardioStartMinutes = 15,
                coachingNotes = ""
            )
            val thrown = runCatching {
                repo.createApprovedNextBlock(invalidProposal, LocalDate.of(2027, 1, 1))
            }
            assertTrue(thrown.isFailure)
            assertEquals("Invalid proposal must not create a block", blocksBefore, db.gymDao().getTrainingBlocksOnce().size)
        } finally {
            db.close()
        }
    }

    @Test
    fun aiContextPrompt_sortsReadinessByDateBeforeTakingTopThree() {
        val analyst = GeminiTrainingAnalyst()
        val unsorted = listOf(
            ReadinessCheckInEntity(id = 1, dateEpochDay = LocalDate.of(2026, 11, 1).toEpochDay(), energyLevel = 2, sleepHours = 4.0, sleepQuality = 2, muscleSoreness = 8, stressLevel = 9),
            ReadinessCheckInEntity(id = 2, dateEpochDay = LocalDate.of(2026, 12, 4).toEpochDay(), energyLevel = 8, sleepHours = 8.0, sleepQuality = 8, muscleSoreness = 2, stressLevel = 2),
            ReadinessCheckInEntity(id = 3, dateEpochDay = LocalDate.of(2026, 12, 3).toEpochDay(), energyLevel = 7, sleepHours = 7.5, sleepQuality = 7, muscleSoreness = 3, stressLevel = 3),
            ReadinessCheckInEntity(id = 4, dateEpochDay = LocalDate.of(2026, 12, 2).toEpochDay(), energyLevel = 6, sleepHours = 7.0, sleepQuality = 7, muscleSoreness = 4, stressLevel = 4)
        )
        val prompt = analyst.buildContextPrompt(
            profile = UserProfileEntity(),
            sessions = emptyList(),
            volume = WeeklyVolumeAnalytics("W1", emptyList(), 0, 0, "", emptyMap(), emptyList()),
            readiness = unsorted,
            equipment = emptyList(),
            evidenceSources = SeedData.defaultEvidenceSources
        )
        assertTrue(prompt.contains("2026-12-04"))
        assertTrue(prompt.contains("2026-12-03"))
        assertTrue(prompt.contains("2026-12-02"))
        assertFalse("Oldest Nov 1 check-in should be excluded after date sorting", prompt.contains("2026-11-01"))
    }

    @Test
    fun configuredAiModelIdentifiers_matchSupportedFirebaseAiLogicModels() {
        assertEquals("gemini-4-hydrogen", GeminiTrainingAnalyst.PRIMARY_MODEL_NAME)
        assertEquals("gemini-3.5-flash-lite", GeminiTrainingAnalyst.FALLBACK_MODEL_NAME)

        val analyst = GeminiTrainingAnalyst()
        assertEquals(
            com.google.firebase.ai.type.GenerativeBackend.googleAI(),
            analyst.configuredBackend()
        )
        val appCheckError = analyst.userFriendlyErrorMessage(
            Exception("HTTP 403 App Check token rejected"),
            defaultMsg = "Unable to run AI analysis."
        )
        assertTrue(appCheckError.contains("App Check", ignoreCase = true))
        assertTrue(appCheckError.contains("offline", ignoreCase = true))
    }

    // -------------------------------------------------------------------------
    // Regression Tests (P0 / P1 Audit Fixes)
    // -------------------------------------------------------------------------

    @Test
    fun addExerciseToSession_cardioUsesMinuteDefaultsAndPlankUsesSeconds() = runTest {
        val db = createInMemoryDb()
        try {
            val dao = db.gymDao()
            val repo = GymRepository(dao)
            repo.ensureSeeded()
            val exById = SeedExercises.all.associateBy { it.id }
            val session = dao.getSessionsOnce().first { it.status == WorkoutStatus.PLANNED.name }

            repo.addExerciseToSession(session.id, exById["walk_jog"]!!, "Treadmill / Track")
            repo.addExerciseToSession(session.id, exById["stationary_bike"]!!, "Stationary Bike")
            repo.addExerciseToSession(session.id, exById["front_plank"]!!, "Bodyweight / Mat")

            val addedExercises = dao.getSessionExercisesOnce(session.id)
            val walkEx = addedExercises.last { it.exerciseId == "walk_jog" }
            val bikeEx = addedExercises.last { it.exerciseId == "stationary_bike" }
            val plankEx = addedExercises.last { it.exerciseId == "front_plank" }

            val walkSets = dao.getSetsForSessionExercise(walkEx.id)
            assertEquals(1, walkSets.size)
            assertEquals(720, walkSets.first().durationSeconds)
            assertNull(walkSets.first().reps)
            assertNull(walkSets.first().weightKg)

            val bikeSets = dao.getSetsForSessionExercise(bikeEx.id)
            assertEquals(1, bikeSets.size)
            assertEquals(720, bikeSets.first().durationSeconds)
            assertNull(bikeSets.first().reps)

            val plankSets = dao.getSetsForSessionExercise(plankEx.id)
            assertTrue(plankSets.isNotEmpty())
            assertEquals(30, plankSets.first().durationSeconds)
            assertNull(plankSets.first().reps)
        } finally {
            db.close()
        }
    }

    @Test
    fun replaceSessionExercise_sanitizesIncompatibleWeightsAndConvertsModality_andCopyIsolatesMachines() = runTest {
        val db = createInMemoryDb()
        try {
            val dao = db.gymDao()
            val repo = GymRepository(dao)
            repo.ensureSeeded()
            val exById = SeedExercises.all.associateBy { it.id }

            val plannedSessions = dao.getSessionsOnce().filter { it.status == WorkoutStatus.PLANNED.name }
            val s1 = plannedSessions.first { s -> dao.getSessionExercisesOnce(s.id).any { it.exerciseId == "leg_press" } }
            val s2 = plannedSessions.first { it.id != s1.id }

            // 1. Log weighted Leg Press on s1 then swap to Dumbbell Split Squat -> weights/RIR/completion cleared
            val legPressSe = dao.getSessionExercisesOnce(s1.id).first { it.exerciseId == "leg_press" }
            val lpSets = dao.getSetsForSessionExercise(legPressSe.id)
            lpSets.forEach { repo.updateSet(it.copy(weightKg = 95.0, reps = 11, rir = 2, isCompleted = true)) }

            repo.replaceSessionExercise(legPressSe, exById["dumbbell_split_squat"]!!, "Dumbbells")
            val updatedSe = dao.getSessionExercisesOnce(s1.id).first { it.id == legPressSe.id }
            assertEquals("dumbbell_split_squat", updatedSe.exerciseId)
            assertEquals("Leg Press", updatedSe.replacedFromExerciseName)
            assertFalse(updatedSe.isCompleted)

            val splitSquatSets = dao.getSetsForSessionExercise(legPressSe.id)
            assertEquals(lpSets.size, splitSquatSets.size)
            assertTrue("Swapped exercise must clear incompatible old weights", splitSquatSets.all { it.weightKg == null })
            assertTrue("Swapped exercise must clear old RIR", splitSquatSets.all { it.rir == null })
            assertTrue("Swapped exercise must reset completion", splitSquatSets.all { !it.isCompleted })
            assertTrue(splitSquatSets.all { it.reps == exById["dumbbell_split_squat"]!!.defaultRepMin && it.durationSeconds == null })

            // 2. Swap rep-based exercise to timed core (Front Plank) -> reps nulled, durationSeconds = 30
            repo.replaceSessionExercise(updatedSe, exById["front_plank"]!!, "Bodyweight / Mat")
            val plankSets = dao.getSetsForSessionExercise(legPressSe.id)
            assertTrue(plankSets.all { it.reps == null && it.weightKg == null && it.durationSeconds == 30 })

            // 3. Swap timed core to minute-based cardio (Walk/Jog) -> 1 set, durationSeconds = 720
            val plankSe = dao.getSessionExercisesOnce(s1.id).first { it.id == legPressSe.id }
            repo.replaceSessionExercise(plankSe, exById["walk_jog"]!!, "Treadmill / Track")
            val cardioSets = dao.getSetsForSessionExercise(legPressSe.id)
            assertEquals(1, cardioSets.size)
            assertEquals(720, cardioSets.first().durationSeconds)
            assertNull(cardioSets.first().reps)
            assertNull(cardioSets.first().weightKg)

            // 4. Verify copyPreviousWorkoutExercise never copies weight across different machines
            val completedId = dao.insertSession(
                WorkoutSessionEntity(
                    blockId = s1.blockId, sessionNumber = 99, weekNumber = 1, templateCode = "A",
                    title = "Machine Test", scheduledDateEpochDay = LocalDate.of(2026, 12, 1).toEpochDay(),
                    status = WorkoutStatus.COMPLETED.name
                )
            )
            val prevSeId = dao.insertSessionExercise(
                SessionExerciseEntity(
                    sessionId = completedId, exerciseId = "leg_press", exerciseNameSnapshot = "Leg Press",
                    equipmentUsed = "45° Plate-Loaded Leg Press", orderIndex = 0, targetSets = 2, isCompleted = true
                )
            )
            dao.insertSet(WorkoutSetEntity(sessionExerciseId = prevSeId, setNumber = 1, weightKg = 110.0, reps = 10, isCompleted = true))

            val targetSeId = dao.insertSessionExercise(
                SessionExerciseEntity(
                    sessionId = s2.id, exerciseId = "leg_press", exerciseNameSnapshot = "Leg Press",
                    equipmentUsed = "Horizontal Pin-Stack Leg Press", orderIndex = 99, targetSets = 1
                )
            )
            dao.insertSet(WorkoutSetEntity(sessionExerciseId = targetSeId, setNumber = 1, weightKg = null, reps = 10))
            val targetSe = dao.getSessionExercisesOnce(s2.id).first { it.id == targetSeId }

            val copied = repo.copyPreviousWorkoutExercise(targetSe.id, s2.id, "leg_press")
            assertTrue(copied)
            val copiedDifferentMachine = dao.getSetsForSessionExercise(targetSeId)
            assertEquals(10, copiedDifferentMachine.first().reps)
            assertNull("Must NOT copy load across different machines", copiedDifferentMachine.first().weightKg)
        } finally {
            db.close()
        }
    }

    @Test
    fun backupImport_rejectsOrphanBlockIdAndOrphanReadinessSessionId_andNeutralizesCsvFormulas() = runTest {
        val db = createInMemoryDb()
        try {
            val dao = db.gymDao()
            val repo = GymRepository(dao)
            repo.ensureSeeded()

            val firstSession = dao.getSessionsOnce().first()
            repo.updateSessionNotes(firstSession.id, "=SUM(A1:A10)")
            val firstEx = dao.getSessionExercisesOnce(firstSession.id).first()
            dao.updateSessionExercise(firstEx.copy(notes = "=CMD|' /C calc'!A0"))
            repo.saveReadiness(
                ReadinessCheckInEntity(
                    sessionId = firstSession.id,
                    dateEpochDay = firstSession.scheduledDateEpochDay,
                    energyLevel = 7, sleepHours = 7.5, sleepQuality = 7, muscleSoreness = 3, stressLevel = 4
                )
            )

            val sessionCountBefore = dao.getSessionsOnce().size
            val validJson = repo.exportJsonBackup()

            // 1. Corrupt session.blockId -> must fail validation without wiping DB
            val badBlockJson = JSONObject(validJson).apply {
                getJSONArray("sessions").getJSONObject(0).put("blockId", 999999L)
            }.toString()
            val badBlockRes = repo.importJsonBackup(badBlockJson)
            assertTrue(badBlockRes.isFailure)
            assertTrue(badBlockRes.exceptionOrNull()?.message?.contains("blockId") == true)
            assertEquals(sessionCountBefore, dao.getSessionsOnce().size)

            // 2. Corrupt readiness.sessionId -> must fail validation without wiping DB
            val badReadinessJson = JSONObject(validJson).apply {
                getJSONArray("readiness").getJSONObject(0).put("sessionId", 888888L)
            }.toString()
            val badReadinessRes = repo.importJsonBackup(badReadinessJson)
            assertTrue(badReadinessRes.isFailure)
            assertTrue(badReadinessRes.exceptionOrNull()?.message?.contains("sessionId") == true)
            assertEquals(sessionCountBefore, dao.getSessionsOnce().size)

            // 3. CSV export must neutralize spreadsheet formula prefixes
            val csv = repo.exportCsvHistory()
            assertTrue("Formula cell must be neutralized with leading apostrophe", csv.contains("'=CMD|' /C calc'!A0"))
        } finally {
            db.close()
        }
    }

    @Test
    fun firebaseSafety_configureAppCheckDoesNotCrashAndErrorMessageHandlesUninitializedFirebase() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        // Must never throw IllegalStateException even when Firebase is uninitialized in test process
        configureAppCheck(context, null)

        val friendly = GeminiTrainingAnalyst().userFriendlyErrorMessage(
            IllegalStateException("Default FirebaseApp is not initialized in this process com.aistudio.gymcompanion.k7m2px"),
            defaultMsg = "Unable to run AI analysis."
        )
        assertTrue(friendly.contains("Firebase", ignoreCase = true))
        assertTrue(friendly.contains("offline", ignoreCase = true))
    }

    // -------------------------------------------------------------------------
    // Code Review Sprint: Room v2 -> v3 Migration, Atomic Transaction Rollback,
    // Restriction-Aware Block Creation, and Neutral Seed Data
    // -------------------------------------------------------------------------

    @Test
    fun migration2To3_preservesHistoryAndBackfillsCardioActivityTypesConservatively() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_v2_v3_${System.nanoTime()}.db"
        val dbFile: File = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        if (dbFile.exists()) dbFile.delete()

        // 1. Create a real v2 SQLite database (with updatedAtMillis & v2 indexes, without cardioActivityType)
        val sqlite = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `user_profile` (`id` INTEGER NOT NULL, `age` INTEGER NOT NULL, `heightCm` REAL NOT NULL, `currentWeightKg` REAL NOT NULL, `trainingDaysPerWeek` INTEGER NOT NULL, `sessionDurationMin` INTEGER NOT NULL, `sessionDurationMax` INTEGER NOT NULL, `primaryGoal` TEXT NOT NULL, `secondaryGoals` TEXT NOT NULL, `benchmarkRun1600mSec` INTEGER NOT NULL, `benchmarkRun5kSec` INTEGER NOT NULL, `benchmarkPushUps` INTEGER NOT NULL, `benchmarkPullUps` INTEGER NOT NULL, `benchmarkBodyweightSquats` INTEGER NOT NULL, `benchmarkPlankSec` INTEGER NOT NULL, `trainingBackground` TEXT NOT NULL, `currentInjuries` TEXT NOT NULL, `painTriggers` TEXT NOT NULL, `exercisesToAvoid` TEXT NOT NULL, `medicalRestrictions` TEXT NOT NULL, `professionalAdvice` TEXT NOT NULL, PRIMARY KEY(`id`))"
        )
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `equipment_inventory` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `category` TEXT NOT NULL, `isAvailable` INTEGER NOT NULL, `notes` TEXT NOT NULL, PRIMARY KEY(`id`))"
        )
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `exercises` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `primaryMusclesCsv` TEXT NOT NULL, `secondaryMusclesCsv` TEXT NOT NULL, `movementPattern` TEXT NOT NULL, `equipmentRequired` TEXT NOT NULL, `equipmentCategory` TEXT NOT NULL, `machineSetup` TEXT NOT NULL, `startingPosition` TEXT NOT NULL, `executionSteps` TEXT NOT NULL, `breathingGuidance` TEXT NOT NULL, `romGuidance` TEXT NOT NULL, `tempoGuidance` TEXT NOT NULL, `formCues` TEXT NOT NULL, `commonMistakes` TEXT NOT NULL, `safetyConsiderations` TEXT NOT NULL, `beginnerModifications` TEXT NOT NULL, `easierAlternatives` TEXT NOT NULL, `advancedAlternatives` TEXT NOT NULL, `similarExerciseIdsCsv` TEXT NOT NULL, `referenceTitle` TEXT NOT NULL, `referenceUrl` TEXT NOT NULL, `isTimeBased` INTEGER NOT NULL, `isPerSide` INTEGER NOT NULL, `defaultRepMin` INTEGER NOT NULL, `defaultRepMax` INTEGER NOT NULL, `defaultRestSeconds` INTEGER NOT NULL, `defaultSets` INTEGER NOT NULL, PRIMARY KEY(`id`))"
        )
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `training_blocks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `description` TEXT NOT NULL, `startDateEpochDay` INTEGER NOT NULL, `durationWeeks` INTEGER NOT NULL, `sessionsPerWeek` INTEGER NOT NULL, `isActive` INTEGER NOT NULL, `status` TEXT NOT NULL, `rationale` TEXT NOT NULL, `evidenceCitation` TEXT NOT NULL)"
        )
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `workout_sessions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `blockId` INTEGER NOT NULL, `sessionNumber` INTEGER NOT NULL, `weekNumber` INTEGER NOT NULL, `templateCode` TEXT NOT NULL, `title` TEXT NOT NULL, `scheduledDateEpochDay` INTEGER NOT NULL, `startedAtMillis` INTEGER, `completedAtMillis` INTEGER, `durationMinutes` INTEGER, `status` TEXT NOT NULL, `notes` TEXT NOT NULL, `reducedVolumeApplied` INTEGER NOT NULL, `updatedAtMillis` INTEGER NOT NULL)"
        )
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `session_exercises` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `sessionId` INTEGER NOT NULL, `exerciseId` TEXT NOT NULL, `exerciseNameSnapshot` TEXT NOT NULL, `equipmentUsed` TEXT NOT NULL, `orderIndex` INTEGER NOT NULL, `targetSets` INTEGER NOT NULL, `targetRepMin` INTEGER NOT NULL, `targetRepMax` INTEGER NOT NULL, `targetRirMin` INTEGER NOT NULL, `targetRirMax` INTEGER NOT NULL, `defaultRestSeconds` INTEGER NOT NULL, `isCompleted` INTEGER NOT NULL, `isSkipped` INTEGER NOT NULL, `skipReason` TEXT NOT NULL, `replacedFromExerciseName` TEXT, `difficultyRating` INTEGER, `painOrDiscomfort` TEXT NOT NULL, `painSeverity` INTEGER NOT NULL, `notes` TEXT NOT NULL)"
        )
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `workout_sets` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `sessionExerciseId` INTEGER NOT NULL, `setNumber` INTEGER NOT NULL, `weightKg` REAL, `reps` INTEGER, `durationSeconds` INTEGER, `distanceKm` REAL, `rir` INTEGER, `restSeconds` INTEGER, `isCompleted` INTEGER NOT NULL, `isWarmup` INTEGER NOT NULL, `notes` TEXT NOT NULL)"
        )
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `readiness_checkins` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `sessionId` INTEGER, `dateEpochDay` INTEGER NOT NULL, `energyLevel` INTEGER NOT NULL, `sleepHours` REAL NOT NULL, `sleepQuality` INTEGER NOT NULL, `muscleSoreness` INTEGER NOT NULL, `stressLevel` INTEGER NOT NULL, `painOrDiscomfort` TEXT NOT NULL, `hasRedFlagSymptoms` INTEGER NOT NULL, `motivationLevel` INTEGER NOT NULL, `notes` TEXT NOT NULL)"
        )
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `body_measurements` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `dateEpochDay` INTEGER NOT NULL, `weightKg` REAL, `waistCm` REAL, `run1600mSeconds` INTEGER, `run5kSeconds` INTEGER, `maxPushUps` INTEGER, `maxPullUps` INTEGER, `maxSquats` INTEGER, `plankSeconds` INTEGER, `cardioDistanceKm` REAL, `cardioDurationMin` REAL, `notes` TEXT NOT NULL)"
        )
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `evidence_sources` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `authorsOrOrg` TEXT NOT NULL, `year` INTEGER NOT NULL, `studyType` TEXT NOT NULL, `evidenceLevel` TEXT NOT NULL, `url` TEXT NOT NULL, `keyFindings` TEXT NOT NULL, `practicalApplication` TEXT NOT NULL, `limitations` TEXT NOT NULL, `isDefault` INTEGER NOT NULL)"
        )
        sqlite.execSQL(
            "CREATE TABLE IF NOT EXISTS `ai_recommendations` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `createdAtMillis` INTEGER NOT NULL, `category` TEXT NOT NULL, `title` TEXT NOT NULL, `observed` TEXT NOT NULL, `supportingData` TEXT NOT NULL, `recommendation` TEXT NOT NULL, `reasoning` TEXT NOT NULL, `evidenceBasis` TEXT NOT NULL, `citation` TEXT NOT NULL, `status` TEXT NOT NULL, `proposedNotes` TEXT NOT NULL)"
        )
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_workout_sessions_blockId_scheduledDateEpochDay` ON `workout_sessions` (`blockId`, `scheduledDateEpochDay`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_session_exercises_sessionId` ON `session_exercises` (`sessionId`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_workout_sets_sessionExerciseId` ON `workout_sets` (`sessionExerciseId`)")
        sqlite.execSQL("CREATE INDEX IF NOT EXISTS `index_readiness_checkins_dateEpochDay` ON `readiness_checkins` (`dateEpochDay`)")

        sqlite.execSQL("INSERT INTO `training_blocks` VALUES (1, 'Block 1', 'Foundation', 20800, 4, 3, 1, 'ACTIVE', 'Reason', 'ACSM')")
        sqlite.execSQL("INSERT INTO `workout_sessions` VALUES (10, 1, 1, 1, 'A', 'Full Body A', 20800, 1000, 2000, 50, 'COMPLETED', 'v2 session', 0, 2000)")
        sqlite.execSQL("INSERT INTO `session_exercises` VALUES (100, 10, 'leg_press', 'Leg Press', 'Leg Press Machine', 0, 1, 10, 12, 1, 3, 120, 1, 0, '', NULL, NULL, '', 0, '')")
        sqlite.execSQL("INSERT INTO `session_exercises` VALUES (101, 10, 'stationary_bike', 'Stationary Bike Conditioning', 'Stationary Bike', 1, 1, 12, 20, 1, 3, 60, 1, 0, '', NULL, NULL, '', 0, '')")
        sqlite.execSQL("INSERT INTO `session_exercises` VALUES (102, 10, 'walk_jog', 'Walk/Jog', 'Treadmill / Track', 2, 1, 12, 20, 1, 3, 60, 1, 0, '', NULL, NULL, '', 0, '')")
        sqlite.execSQL("INSERT INTO `workout_sets` VALUES (1000, 100, 1, 70.0, 12, NULL, NULL, 2, 120, 1, 0, 'Strength')")
        sqlite.execSQL("INSERT INTO `workout_sets` VALUES (1001, 101, 1, NULL, NULL, 1200, 8.0, NULL, NULL, 1, 0, 'Bike')")
        sqlite.execSQL("INSERT INTO `workout_sets` VALUES (1002, 102, 1, NULL, NULL, 900, 2.0, NULL, NULL, 1, 0, 'Walk/Jog')")
        sqlite.execSQL("INSERT INTO `body_measurements` VALUES (1, 20800, 70.0, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 3.0, 20.0, 'Cardio entry')")
        sqlite.execSQL("INSERT INTO `body_measurements` VALUES (2, 20801, 69.8, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 'Weight only')")
        sqlite.version = 2
        sqlite.close()

        val migratedDb = Room.databaseBuilder(context, GymDatabase::class.java, dbName)
            .addMigrations(*GymDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()

        try {
            val dao = migratedDb.gymDao()
            val legSet = dao.getSetsForSessionExercise(100).single()
            assertEquals(70.0, legSet.weightKg!!, 0.001)
            assertNull("Strength set must keep cardioActivityType=null", legSet.cardioActivityType)

            val bikeSet = dao.getSetsForSessionExercise(101).single()
            assertEquals(CardioActivityType.CYCLING.name, bikeSet.cardioActivityType)
            assertEquals(1200, bikeSet.durationSeconds)
            assertEquals(8.0, bikeSet.distanceKm!!, 0.001)

            val walkJogSet = dao.getSetsForSessionExercise(102).single()
            assertEquals(
                "Historical walk_jog must backfill conservatively to OTHER (never fabricated as RUNNING)",
                CardioActivityType.OTHER.name,
                walkJogSet.cardioActivityType
            )
            assertEquals(900, walkJogSet.durationSeconds)

            val measurements = dao.getMeasurementsOnce().associateBy { it.id }
            assertEquals(CardioActivityType.OTHER.name, measurements[1L]!!.cardioActivityType)
            assertNull(measurements[2L]!!.cardioActivityType)
        } finally {
            migratedDb.close()
            dbFile.delete()
        }
    }

    @Test
    fun replaceSessionExercise_rollsBackAtomicallyWhenSetInsertFails() = runTest {
        val db = createInMemoryDb()
        try {
            val dao = db.gymDao()
            val repo = GymRepository(dao)
            repo.ensureSeeded()
            val exById = SeedExercises.all.associateBy { it.id }

            val session = dao.getSessionsOnce().first { s ->
                dao.getSessionExercisesOnce(s.id).any { it.exerciseId == "leg_press" }
            }
            val legPressSe = dao.getSessionExercisesOnce(session.id).first { it.exerciseId == "leg_press" }
            val originalSets = dao.getSetsForSessionExercise(legPressSe.id)
            assertTrue(originalSets.size >= 2)
            originalSets.forEach { repo.updateSet(it.copy(weightKg = 85.0, reps = 10, rir = 2, isCompleted = true)) }

            // Force SQLite to abort mid-transaction on the 2nd replacement set insert
            db.openHelper.writableDatabase.execSQL(
                """
                CREATE TEMP TRIGGER abort_second_replacement_set
                BEFORE INSERT ON workout_sets
                WHEN NEW.sessionExerciseId = ${legPressSe.id} AND NEW.setNumber = 2
                BEGIN
                    SELECT RAISE(ABORT, 'Simulated mid-swap set insert failure');
                END;
                """.trimIndent()
            )

            val result = runCatching {
                repo.replaceSessionExercise(legPressSe, exById["bodyweight_squat"]!!, "Floor Mat")
            }
            assertTrue("Expected replacement to fail under abort trigger", result.isFailure)

            db.openHelper.writableDatabase.execSQL("DROP TRIGGER IF EXISTS abort_second_replacement_set")

            // Verify FULL rollback: original exercise metadata AND original sets remain 100% intact
            val afterSe = dao.getSessionExercisesOnce(session.id).first { it.id == legPressSe.id }
            assertEquals("leg_press", afterSe.exerciseId)
            assertEquals("Leg Press", afterSe.exerciseNameSnapshot)
            val afterSets = dao.getSetsForSessionExercise(legPressSe.id)
            assertEquals(originalSets.size, afterSets.size)
            assertTrue("Original weighted sets must be completely preserved on rollback", afterSets.all { it.weightKg == 85.0 && it.isCompleted })
        } finally {
            db.close()
        }
    }

    @Test
    fun createApprovedNextBlock_rollsBackAtomicallyWhenLaterInsertFails() = runTest {
        val db = createInMemoryDb()
        try {
            val dao = db.gymDao()
            val repo = GymRepository(dao)
            repo.ensureSeeded()

            val blocksBefore = dao.getTrainingBlocksOnce()
            val sessionsBefore = dao.getSessionsOnce().size
            val exercisesBefore = dao.getAllSessionExercisesOnce().size
            val setsBefore = dao.getAllSetsOnce().size
            val originalActiveBlockId = blocksBefore.single { it.isActive }.id

            // Force SQLite to abort mid-block creation when Week 3 is inserted
            db.openHelper.writableDatabase.execSQL(
                """
                CREATE TEMP TRIGGER abort_block_week3_session
                BEFORE INSERT ON workout_sessions
                WHEN NEW.weekNumber = 3
                BEGIN
                    SELECT RAISE(ABORT, 'Simulated mid-block session insert failure');
                END;
                """.trimIndent()
            )

            val proposal = ProposedNextBlock(
                blockName = "Block 2 — Atomic Rollback Test",
                description = "Four-week structured progression block used to verify atomic rollback.",
                rationale = "Verify archiving previous block and creating 12 sessions rolls back completely on failure.",
                evidenceBasis = "Practical Heuristic",
                citation = "",
                recommendedSetsPrimary = 3,
                recommendedSetsAccessory = 2,
                cardioStartMinutes = 15,
                coachingNotes = "Atomic test"
            )

            val result = runCatching {
                repo.createApprovedNextBlock(proposal, LocalDate.of(2027, 2, 1))
            }
            assertTrue("Expected block creation to fail under abort trigger", result.isFailure)

            db.openHelper.writableDatabase.execSQL("DROP TRIGGER IF EXISTS abort_block_week3_session")

            // Verify FULL rollback: original active block is STILL active and ZERO partial rows were committed
            val blocksAfter = dao.getTrainingBlocksOnce()
            assertEquals(blocksBefore.size, blocksAfter.size)
            val restoredActive = blocksAfter.single { it.id == originalActiveBlockId }
            assertTrue("Previous active block must remain ACTIVE after rollback", restoredActive.isActive)
            assertEquals("ACTIVE", restoredActive.status)
            assertEquals(sessionsBefore, dao.getSessionsOnce().size)
            assertEquals(exercisesBefore, dao.getAllSessionExercisesOnce().size)
            assertEquals(setsBefore, dao.getAllSetsOnce().size)
        } finally {
            db.close()
        }
    }

    @Test
    fun createApprovedNextBlock_respectsUnavailableEquipmentAndUserExerciseRestrictions() = runTest {
        val db = createInMemoryDb()
        try {
            val dao = db.gymDao()
            val repo = GymRepository(dao)
            repo.ensureSeeded()

            // Mark Leg Press machine unavailable AND restrict Dumbbell RDL + Push-Ups via profile
            val legPressEq = dao.getEquipmentOnce().first { it.id == "eq_leg_press" }
            repo.toggleEquipment(legPressEq)
            repo.saveProfile(UserProfileEntity(exercisesToAvoid = "dumbbell rdl, push-up"))

            val proposal = ProposedNextBlock(
                blockName = "Block 2 — Restriction Safe",
                description = "Four-week block honoring unavailable equipment and user restrictions.",
                rationale = "Ensure every scheduled exercise uses available equipment and avoids restricted movements.",
                evidenceBasis = "Practical Heuristic",
                citation = "",
                recommendedSetsPrimary = 3,
                recommendedSetsAccessory = 2,
                cardioStartMinutes = 15,
                coachingNotes = "Respect restrictions"
            )

            repo.createApprovedNextBlock(proposal, LocalDate.of(2027, 3, 1))

            val activeBlock = dao.getTrainingBlocksOnce().single { it.isActive }
            assertEquals("Block 2 — Restriction Safe", activeBlock.name)
            val newSessions = dao.getSessionsOnce().filter { it.blockId == activeBlock.id }
            assertEquals(12, newSessions.size)

            val newSessionIds = newSessions.map { it.id }.toSet()
            val newExercises = dao.getAllSessionExercisesOnce().filter { it.sessionId in newSessionIds }

            assertTrue("Unavailable leg_press must be substituted", newExercises.none { it.exerciseId == "leg_press" })
            assertTrue("Restricted dumbbell_rdl must be substituted", newExercises.none { it.exerciseId == "dumbbell_rdl" })
            assertTrue("Restricted push_ups must never be scheduled", newExercises.none { it.exerciseId == "push_ups" })
            assertTrue("Same-pattern barbell_rdl should substitute for restricted dumbbell_rdl", newExercises.any { it.exerciseId == "barbell_rdl" })
        } finally {
            db.close()
        }
    }

    @Test
    fun seedData_usesNeutralSampleDefaultsWithoutHardcodedPersonalDatesOrHistory() = runTest {
        val db = createInMemoryDb()
        try {
            val dao = db.gymDao()
            val fixedClock = Clock.fixed(Instant.parse("2027-04-14T12:00:00Z"), ZoneOffset.UTC) // Wednesday
            SeedData.seedIfEmpty(dao, clock = fixedClock)

            val profile = dao.getProfileOnce()!!
            assertEquals(30, profile.age)
            assertEquals(170.0, profile.heightCm, 0.001)
            assertEquals(70.0, profile.currentWeightKg, 0.001)

            val sessions = dao.getSessionsOnce()
            assertEquals(12, sessions.size)
            assertTrue("Neutral seed must not fabricate personal completed workouts", sessions.all { it.status == WorkoutStatus.PLANNED.name })
            // Anchored dynamically to Monday of the current week (2027-04-12)
            assertEquals(LocalDate.of(2027, 4, 12).toEpochDay(), sessions.first().scheduledDateEpochDay)

            val measurements = dao.getMeasurementsOnce()
            assertEquals(1, measurements.size)
            assertEquals(70.0, measurements.single().weightKg!!, 0.001)
            assertEquals(LocalDate.of(2027, 4, 14).toEpochDay(), measurements.single().dateEpochDay)
            assertFalse(measurements.single().notes.contains("60 kg"))
        } finally {
            db.close()
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun viewModel_getProgressionRecommendation_usesInjectedClockAndIgnoresFutureReadiness() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val db = createInMemoryDb()
        val fixedClock = Clock.fixed(Instant.parse("2027-05-10T10:00:00Z"), ZoneOffset.UTC)
        val today = LocalDate.of(2027, 5, 10)
        Dispatchers.setMain(Dispatchers.Unconfined)
        try {
            runBlocking {
                withTimeout(10_000L) {
                    val dao = db.gymDao()
                    val repo = GymRepository(dao)
                    SeedData.seedIfEmpty(dao, clock = fixedClock)

                    val blockId = dao.getTrainingBlocksOnce().first().id
                    // Insert 2 consecutive qualifying completed sessions on Leg Press (top of 10-12 rep range @ 60 kg, RIR 2)
                    listOf(today.minusDays(4), today.minusDays(1)).forEachIndexed { idx, sessionDate ->
                        val sessionId = dao.insertSession(
                            WorkoutSessionEntity(
                                blockId = blockId,
                                sessionNumber = 100 + idx,
                                weekNumber = 1,
                                templateCode = "A",
                                title = "Full Body A #${idx + 1}",
                                scheduledDateEpochDay = sessionDate.toEpochDay(),
                                status = WorkoutStatus.COMPLETED.name
                            )
                        )
                        val seId = dao.insertSessionExercise(
                            SessionExerciseEntity(
                                sessionId = sessionId,
                                exerciseId = "leg_press",
                                exerciseNameSnapshot = "Leg Press",
                                equipmentUsed = "Leg Press Machine",
                                orderIndex = 0,
                                targetSets = 2,
                                targetRepMin = 10,
                                targetRepMax = 12,
                                targetRirMin = 1,
                                targetRirMax = 3,
                                isCompleted = true
                            )
                        )
                        dao.insertSet(
                            WorkoutSetEntity(
                                sessionExerciseId = seId,
                                setNumber = 1,
                                weightKg = 60.0,
                                reps = 12,
                                rir = 2,
                                isCompleted = true
                            )
                        )
                        dao.insertSet(
                            WorkoutSetEntity(
                                sessionExerciseId = seId,
                                setNumber = 2,
                                weightKg = 60.0,
                                reps = 12,
                                rir = 2,
                                isCompleted = true
                            )
                        )
                    }

                    // Insert a FUTURE-DATED low-recovery readiness entry (tomorrow) AND a STALE entry (10 days ago)
                    repo.saveReadiness(
                        ReadinessCheckInEntity(
                            dateEpochDay = today.plusDays(1).toEpochDay(),
                            energyLevel = 1,
                            sleepHours = 3.0,
                            sleepQuality = 2,
                            muscleSoreness = 9,
                            stressLevel = 9,
                            hasRedFlagSymptoms = true,
                            notes = "Future-dated test entry"
                        )
                    )
                    repo.saveReadiness(
                        ReadinessCheckInEntity(
                            dateEpochDay = today.minusDays(10).toEpochDay(),
                            energyLevel = 2,
                            sleepHours = 4.0,
                            sleepQuality = 3,
                            muscleSoreness = 8,
                            stressLevel = 8,
                            notes = "Stale readiness outside 7-day window"
                        )
                    )

                    val viewModel = GymViewModel(
                        application = app,
                        clock = fixedClock,
                        repository = repo
                    )
                    val collector = launch(Dispatchers.Unconfined) { viewModel.uiState.collect {} }
                    try {
                        viewModel.uiState.first {
                            it.isReady &&
                                it.completedSessions.size == 2 &&
                                it.readinessCheckIns.size == 2
                        }

                        // Production GymViewModel.getProgressionRecommendation() must ignore both future and stale readiness
                        val recIgnoringFuture = viewModel.getProgressionRecommendation("leg_press", "Leg Press Machine")
                        assertEquals(
                            "Future-dated and stale low-recovery readiness must NOT block progression in GymViewModel",
                            ProgressionSignal.PROGRESS_LOAD,
                            recIgnoringFuture.signal
                        )
                        assertTrue((recIgnoringFuture.suggestedNextWeightKg ?: 0.0) > 60.0)

                        // Adding a CURRENT-DAY low-recovery readiness entry must immediately trigger FATIGUE_CAUTION
                        repo.saveReadiness(
                            ReadinessCheckInEntity(
                                dateEpochDay = today.toEpochDay(),
                                energyLevel = 3,
                                sleepHours = 4.5,
                                sleepQuality = 4,
                                muscleSoreness = 8,
                                stressLevel = 8,
                                notes = "Current-day low recovery"
                            )
                        )
                        viewModel.uiState.first { it.readinessCheckIns.size == 3 }

                        val recWithCurrentFatigue = viewModel.getProgressionRecommendation("leg_press", "Leg Press Machine")
                        assertEquals(
                            "Current-day low-recovery readiness must trigger FATIGUE_CAUTION via GymViewModel",
                            ProgressionSignal.FATIGUE_CAUTION,
                            recWithCurrentFatigue.signal
                        )
                        assertEquals(60.0, recWithCurrentFatigue.suggestedNextWeightKg!!, 0.01)
                    } finally {
                        collector.cancel()
                    }
                }
            }
        } finally {
            Dispatchers.resetMain()
            db.close()
        }
    }

    @Test
    fun exportedRoomSchemas_v2AndV3ExistMatchMigrationsAndUpgradeNonDestructively() = runTest {
        val schemaDir = listOf(
            File("schemas/com.example.data.local.GymDatabase"),
            File("app/schemas/com.example.data.local.GymDatabase")
        ).firstOrNull { it.isDirectory }
        assertNotNull("Exported Room schema directory must exist", schemaDir)

        val v2File = File(schemaDir!!, "2.json")
        val v3File = File(schemaDir, "3.json")
        assertTrue("Exported Room v2 schema 2.json must exist", v2File.isFile)
        assertTrue("Exported Room v3 schema 3.json must exist", v3File.isFile)

        val v2Json = JSONObject(v2File.readText()).getJSONObject("database")
        val v3Json = JSONObject(v3File.readText()).getJSONObject("database")
        assertEquals(2, v2Json.getInt("version"))
        assertEquals(3, v3Json.getInt("version"))

        // Verify v3 adds cardioActivityType to workout_sets & body_measurements while v2 does not have it
        val v2Text = v2File.readText()
        val v3Text = v3File.readText()
        assertFalse("v2 schema must not contain cardioActivityType", v2Text.contains("cardioActivityType"))
        assertTrue("v3 schema must declare cardioActivityType", v3Text.contains("cardioActivityType"))

        // Build a real SQLite v2 database directly from the exported 2.json DDL & indices, then migrate to v3 via Room
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "exported_schema_v2_to_v3_${System.nanoTime()}.db"
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        if (dbFile.exists()) dbFile.delete()

        val sqlite = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        val entities = v2Json.getJSONArray("entities")
        for (i in 0 until entities.length()) {
            val entity = entities.getJSONObject(i)
            val tableName = entity.getString("tableName")
            val createSql = entity.getString("createSql").replace("\${TABLE_NAME}", tableName)
            sqlite.execSQL(createSql)
            val indices = entity.optJSONArray("indices")
            if (indices != null) {
                for (j in 0 until indices.length()) {
                    val idxSql = indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", tableName)
                    sqlite.execSQL(idxSql)
                }
            }
        }
        sqlite.execSQL("INSERT INTO `training_blocks` VALUES (1, 'Block 1', 'Foundation', 20800, 4, 3, 1, 'ACTIVE', 'Reason', 'ACSM')")
        sqlite.execSQL("INSERT INTO `workout_sessions` VALUES (10, 1, 1, 1, 'A', 'Full Body A', 20800, 1000, 2000, 50, 'COMPLETED', 'Schema v2 history', 0, 2000)")
        sqlite.execSQL("INSERT INTO `session_exercises` VALUES (100, 10, 'stationary_bike', 'Stationary Bike Conditioning', 'Stationary Bike', 0, 1, 12, 20, 1, 3, 60, 1, 0, '', NULL, NULL, '', 0, '')")
        sqlite.execSQL("INSERT INTO `workout_sets` VALUES (1000, 100, 1, NULL, NULL, 900, 5.5, NULL, NULL, 1, 0, 'Bike history')")
        sqlite.execSQL("INSERT INTO `body_measurements` VALUES (1, 20800, 70.0, NULL, NULL, NULL, NULL, NULL, NULL, NULL, 2.5, 18.0, 'Legacy cardio')")
        sqlite.version = 2
        sqlite.close()

        val migratedDb = Room.databaseBuilder(context, GymDatabase::class.java, dbName)
            .addMigrations(*GymDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        try {
            val dao = migratedDb.gymDao()
            val sessions = dao.getSessionsOnce()
            assertEquals(1, sessions.size)
            assertEquals("Schema v2 history", sessions.single().notes)

            val bikeSet = dao.getSetsForSessionExercise(100).single()
            assertEquals(CardioActivityType.CYCLING.name, bikeSet.cardioActivityType)
            assertEquals(900, bikeSet.durationSeconds)

            val meas = dao.getMeasurementsOnce().single()
            assertEquals(CardioActivityType.OTHER.name, meas.cardioActivityType)
            assertEquals(70.0, meas.weightKg!!, 0.001)
        } finally {
            migratedDb.close()
            dbFile.delete()
        }
    }

    @Test
    fun aiContextPrompt_includesMeasurementsInjuriesRestrictionsAndPrivacyDisclosure() {
        val analyst = GeminiTrainingAnalyst()
        val profile = UserProfileEntity(
            currentInjuries = "Left shoulder impingement",
            painTriggers = "Deep overhead press",
            exercisesToAvoid = "Barbell overhead press",
            medicalRestrictions = "Avoid behind-the-neck pressing"
        )
        val measurements = listOf(
            BodyMeasurementEntity(
                id = 1,
                dateEpochDay = LocalDate.of(2026, 12, 1).toEpochDay(),
                weightKg = 68.5,
                run1600mSeconds = 425,
                maxPushUps = 28,
                maxPullUps = 7,
                maxSquats = 55,
                plankSeconds = 75
            )
        )
        val prompt = analyst.buildContextPrompt(
            profile = profile,
            sessions = emptyList(),
            volume = WeeklyVolumeAnalytics("Week 1", emptyList(), 4, 6, "4:6", emptyMap(), emptyList()),
            readiness = emptyList(),
            equipment = listOf(EquipmentItemEntity("leg_press", "Leg Press", "Machine", isAvailable = false)),
            evidenceSources = SeedData.defaultEvidenceSources,
            measurements = measurements
        )

        assertTrue(prompt.contains("Left shoulder impingement"))
        assertTrue(prompt.contains("Barbell overhead press"))
        assertTrue(prompt.contains("Leg Press"))
        assertTrue(prompt.contains("Weight 68.5kg"))
        assertTrue(prompt.contains("Push-ups 28"))
        assertTrue(prompt.contains("Pull-ups 7"))
        assertTrue(prompt.contains("Plank 75s"))
        assertFalse(prompt.contains("@"))

        val disclosure = analyst.buildDataDisclosureSummary(
            completedCount = 3,
            readinessCount = 2,
            unavailableEquipmentCount = 1,
            hasLimitations = true,
            measurementsCount = 1
        )
        assertTrue(disclosure.contains("no name, email, or account identifiers", ignoreCase = true))
        assertTrue(disclosure.contains("1 recent measurement/benchmark entry", ignoreCase = true))
        assertTrue(disclosure.contains("injury/exercise limitations", ignoreCase = true))
    }

    @Test
    fun debugAppCheck_persistsIntentDebugTokenSynchronouslyWhenFirebaseInitialized() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val testToken = "00000000-0000-0000-0000-000000000001"
        val intent = android.content.Intent().putExtra("FIREBASE_APPCHECK_DEBUG_TOKEN", testToken)

        configureAppCheck(context, intent)

        val apps = com.google.firebase.FirebaseApp.getApps(context)
        if (apps.isNotEmpty()) {
            val persistenceKey = apps.first().persistenceKey
            val prefs = context.getSharedPreferences(
                "com.google.firebase.appcheck.debug.store.$persistenceKey",
                Context.MODE_PRIVATE
            )
            assertEquals(testToken, prefs.getString("com.google.firebase.appcheck.debug.DEBUG_SECRET", null))
            // Clean up synthetic test secret so it never lingers
            prefs.edit().remove("com.google.firebase.appcheck.debug.DEBUG_SECRET").commit()
        }
    }
}
