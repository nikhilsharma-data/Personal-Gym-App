package com.example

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
import com.example.data.model.WorkoutStatus
import com.example.domain.AnalyticsEngine
import com.example.domain.DataBackupManager
import com.example.domain.WeeklyVolumeAnalytics
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate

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

            // 1. Export full JSON backup
            val backupJson = repo.exportJsonBackup()
            assertTrue(backupJson.contains("\"backupVersion\": 2"))

            // 2. Attempt to restore corrupted/truncated JSON — existing DB must remain 100% intact!
            val badResult = repo.importJsonBackup("{ \"backupVersion\": 2, \"sessions\": [BROKEN")
            assertTrue(badResult.isFailure)
            assertEquals("Corrupted backup must NEVER wipe existing sessions", originalSessionsCount, dao.getSessionsOnce().size)
            assertEquals(originalSetsCount, dao.getAllSetsOnce().size)

            // 3. Attempt to restore backup with invalid schema version — existing DB must remain intact!
            val unsupportedVersion = repo.importJsonBackup("""{"backupVersion": 99}""")
            assertTrue(unsupportedVersion.isFailure)
            assertEquals(originalSessionsCount, dao.getSessionsOnce().size)

            // 4. Wipe personal data and restore cleanly from valid backup
            repo.deleteAllPersonalData(reseedDefaults = false)
            assertEquals(0, dao.getSessionsOnce().size)

            val okResult = repo.importJsonBackup(backupJson)
            assertTrue("Valid backup restore failed: ${okResult.exceptionOrNull()?.message}", okResult.isSuccess)
            assertEquals(originalSessionsCount, dao.getSessionsOnce().size)
            assertEquals(originalSetsCount, dao.getAllSetsOnce().size)
            assertEquals(1, dao.getReadinessCheckInsOnce().size)

            // 5. Verify CSV export handles missing weights and commas cleanly
            val csv = repo.exportCsvHistory()
            assertTrue(csv.contains("Not recorded"))
            assertTrue(csv.startsWith("date,week,session_title,status,exercise,equipment,"))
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
}
