package com.example.ai

import android.util.Log
import com.example.data.local.*
import com.example.data.model.WorkoutStatus
import com.example.domain.AnalyticsEngine
import com.example.domain.SessionWithDetails
import com.example.domain.WeeklyVolumeAnalytics
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.time.LocalDate

private const val TAG = "GeminiTrainingAnalyst"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded"
)

data class ProposedNextBlock(
    val blockName: String,
    val description: String,
    val rationale: String,
    val evidenceBasis: String,
    val citation: String,
    val recommendedSetsPrimary: Int,
    val recommendedSetsAccessory: Int,
    val cardioStartMinutes: Int,
    val coachingNotes: String
)

class GeminiTrainingAnalyst {

    private val analystSystemInstruction = content {
        text(
            """
            You are an evidence-based personal sports-science training analyst for a single user.
            STRICT RULES:
            1. Base every observation ONLY on the exact logged data provided. Never invent workouts, weights, reps, or statistics.
            2. If weights are marked "Not recorded", acknowledge that explicitly — never guess loads.
            3. Prefer systematic reviews, meta-analyses, RCTs, and recognized guidelines (ACSM 2026 PMID 41843416, WHO Physical Activity Guidelines, Currier et al. 2023 BJSM PMID 37414459) and any user-provided evidence sources.
            4. Never invent research papers, authors, DOIs, PMIDs, or statistics.
            5. Clearly label whether each recommendation is "Scientific Research" or "Practical Heuristic".
            6. Never treat soreness as proof of workout effectiveness. Never require failure on every set. Never recommend training through pain or make medical diagnoses.
            7. Never claim one exercise is universally superior; respect equipment availability and user limitations.
            8. Keep recommendations concise, actionable, and grounded in actual data.
            """.trimIndent()
        )
    }

    private val recommendationSchema = Schema.obj(
        properties = mapOf(
            "recommendations" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "category" to Schema.enumeration(
                            values = listOf("PROGRESSION", "RECOVERY", "WORKOUT_ADJUSTMENT", "BLOCK_PROPOSAL"),
                            description = "Recommendation category"
                        ),
                        "title" to Schema.string(description = "Short, clear recommendation title"),
                        "observed" to Schema.string(description = "1. What the analyst observed from actual logged data"),
                        "supportingData" to Schema.string(description = "2. Exact logged numbers/dates supporting the observation"),
                        "recommendation" to Schema.string(description = "3. Concrete actionable recommendation"),
                        "reasoning" to Schema.string(description = "4. Clear sports-science or coaching rationale"),
                        "evidenceBasis" to Schema.enumeration(
                            values = listOf("Scientific Research", "Practical Heuristic"),
                            description = "5. Whether based on established research or a practical coaching heuristic"
                        ),
                        "citation" to Schema.string(description = "Source citation from the provided evidence library only")
                    )
                ),
                description = "2 to 3 focused, evidence-based training recommendations"
            )
        )
    )

    private val nextBlockSchema = Schema.obj(
        properties = mapOf(
            "blockName" to Schema.string(description = "Name for the proposed next 4-week training block"),
            "description" to Schema.string(description = "Summary of block structure and focus"),
            "rationale" to Schema.string(description = "Data-backed explanation of why these changes are proposed"),
            "evidenceBasis" to Schema.enumeration(
                values = listOf("Scientific Research", "Practical Heuristic")
            ),
            "citation" to Schema.string(description = "Evidence source citation from the provided library"),
            "recommendedSetsPrimary" to Schema.integer(description = "Target sets for primary compound lifts (2 to 4)"),
            "recommendedSetsAccessory" to Schema.integer(description = "Target sets for accessory/core movements (2 to 3)"),
            "cardioStartMinutes" to Schema.integer(description = "Starting cardio conditioning minutes per session (12 to 25)"),
            "coachingNotes" to Schema.string(description = "Key focus cues and progression strategy for the next 4 weeks")
        )
    )

    private fun buildRecConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = recommendationSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig { thinkingLevel = level }
    }

    private fun buildBlockConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = nextBlockSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig { thinkingLevel = level }
    }

    private val primaryRecModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = buildRecConfig(ThinkingLevel.LOW),
            systemInstruction = analystSystemInstruction
        )
    }

    private val fallbackRecModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = buildRecConfig(ThinkingLevel.MINIMAL),
            systemInstruction = analystSystemInstruction
        )
    }

    private val primaryBlockModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = buildBlockConfig(ThinkingLevel.LOW),
            systemInstruction = analystSystemInstruction
        )
    }

    private val fallbackBlockModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = buildBlockConfig(ThinkingLevel.MINIMAL),
            systemInstruction = analystSystemInstruction
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { it in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    fun buildDataDisclosureSummary(
        completedCount: Int,
        readinessCount: Int,
        unavailableEquipmentCount: Int,
        hasLimitations: Boolean
    ): String {
        return "Minimal data sent to Gemini via Firebase AI Logic (no name, email, or account identifiers): " +
            "your training goals, $completedCount completed workout summaries (sets/reps/recorded weights/RIR/pain notes), " +
            "weekly push/pull/lower volume totals, ${minOf(readinessCount, 3)} recent readiness check-in(s), " +
            "$unavailableEquipmentCount unavailable equipment flag(s), and " +
            if (hasLimitations) "your recorded injury/exercise limitations." else "no recorded injury limitations."
    }

    suspend fun analyzeTrainingAndRecommend(
        profile: UserProfileEntity,
        sessions: List<SessionWithDetails>,
        volume: WeeklyVolumeAnalytics,
        readiness: List<ReadinessCheckInEntity>,
        equipment: List<EquipmentItemEntity>,
        evidenceSources: List<EvidenceSourceEntity>
    ): Result<List<AiRecommendationEntity>> {
        return try {
            val prompt = buildContextPrompt(profile, sessions, volume, readiness, equipment, evidenceSources) +
                "\n\nGenerate 2 to 3 concrete, data-backed training recommendations following the JSON schema."

            val jsonText = runWithFallback(primaryRecModel, fallbackRecModel) { model ->
                val buffer = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    buffer.append(chunk.text.orEmpty())
                }
                buffer.toString()
            }

            if (jsonText.isBlank()) {
                return Result.failure(IllegalStateException("Gemini returned an empty response."))
            }

            val root = JSONObject(jsonText)
            val arr = root.getJSONArray("recommendations")
            val results = (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                AiRecommendationEntity(
                    createdAtMillis = System.currentTimeMillis() + i,
                    category = o.optString("category", "PROGRESSION"),
                    title = o.getString("title"),
                    observed = o.getString("observed"),
                    supportingData = o.getString("supportingData"),
                    recommendation = o.getString("recommendation"),
                    reasoning = o.getString("reasoning"),
                    evidenceBasis = o.optString("evidenceBasis", "Practical Heuristic"),
                    citation = o.optString("citation", "ACSM 2026 Overview of Reviews (PMID: 41843416)"),
                    status = "PENDING"
                )
            }
            Result.success(results)
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "AI analysis timed out after fallback attempt", e)
            Result.failure(Exception("AI coaching request timed out. Offline logging and deterministic analytics remain fully available."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "AI analysis failed", e)
            Result.failure(Exception(e.localizedMessage ?: "Unable to reach Gemini AI right now. Offline analytics remain available."))
        }
    }

    suspend fun proposeNextTrainingBlock(
        profile: UserProfileEntity,
        currentBlock: TrainingBlockEntity?,
        sessions: List<SessionWithDetails>,
        volume: WeeklyVolumeAnalytics,
        readiness: List<ReadinessCheckInEntity>,
        equipment: List<EquipmentItemEntity>,
        evidenceSources: List<EvidenceSourceEntity>
    ): Result<ProposedNextBlock> {
        return try {
            val prompt = buildContextPrompt(profile, sessions, volume, readiness, equipment, evidenceSources) +
                "\nCurrent Training Block: ${currentBlock?.name ?: "Block 1"}" +
                "\n\nPropose the NEXT 4-week training block tailored to this user's actual completed performance, recovery, goals, and available equipment. Do not change exercises randomly — explain why any set volume or progression adjustments are proposed."

            val jsonText = runWithFallback(primaryBlockModel, fallbackBlockModel) { model ->
                val buffer = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    buffer.append(chunk.text.orEmpty())
                }
                buffer.toString()
            }

            if (jsonText.isBlank()) {
                return Result.failure(IllegalStateException("Gemini returned an empty block proposal."))
            }

            val o = JSONObject(jsonText)
            Result.success(
                ProposedNextBlock(
                    blockName = o.getString("blockName"),
                    description = o.getString("description"),
                    rationale = o.getString("rationale"),
                    evidenceBasis = o.optString("evidenceBasis", "Scientific Research"),
                    citation = o.optString("citation", "ACSM 2026 Overview of Reviews (PMID: 41843416)"),
                    recommendedSetsPrimary = o.optInt("recommendedSetsPrimary", 3).coerceIn(2, 4),
                    recommendedSetsAccessory = o.optInt("recommendedSetsAccessory", 2).coerceIn(2, 3),
                    cardioStartMinutes = o.optInt("cardioStartMinutes", 15).coerceIn(10, 30),
                    coachingNotes = o.optString("coachingNotes")
                )
            )
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Next block proposal timed out", e)
            Result.failure(Exception("Block analysis timed out. You can still build the next block deterministically offline."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Next block proposal failed", e)
            Result.failure(Exception(e.localizedMessage ?: "Failed to generate AI block proposal."))
        }
    }

    private fun buildContextPrompt(
        profile: UserProfileEntity,
        sessions: List<SessionWithDetails>,
        volume: WeeklyVolumeAnalytics,
        readiness: List<ReadinessCheckInEntity>,
        equipment: List<EquipmentItemEntity>,
        evidenceSources: List<EvidenceSourceEntity>
    ): String {
        val completed = sessions
            .filter { it.session.status == WorkoutStatus.COMPLETED.name }
            .sortedByDescending { it.session.scheduledDateEpochDay }
            .take(6)

        val unavailableEq = equipment.filter { !it.isAvailable }.map { it.name }

        return buildString {
            appendLine("=== USER GOALS & CONSTRAINTS (ANONYMIZED) ===")
            appendLine("Primary Goal: ${profile.primaryGoal}")
            appendLine("Schedule: ${profile.trainingDaysPerWeek} sessions/week, ${profile.sessionDurationMin}-${profile.sessionDurationMax} min")
            appendLine("Benchmarks: 1.6km < ${AnalyticsEngine.formatDuration(profile.benchmarkRun1600mSec)}, 5km < ${AnalyticsEngine.formatDuration(profile.benchmarkRun5kSec)}, ${profile.benchmarkPushUps}+ push-ups, ${profile.benchmarkPullUps}+ pull-ups, ${profile.benchmarkBodyweightSquats}+ squats, ${profile.benchmarkPlankSec}s plank")
            if (profile.currentInjuries.isNotBlank()) appendLine("Injuries: ${profile.currentInjuries}")
            if (profile.painTriggers.isNotBlank()) appendLine("Pain Triggers: ${profile.painTriggers}")
            if (profile.exercisesToAvoid.isNotBlank()) appendLine("Exercises to Avoid: ${profile.exercisesToAvoid}")
            if (profile.medicalRestrictions.isNotBlank()) appendLine("Medical Restrictions: ${profile.medicalRestrictions}")
            if (unavailableEq.isNotEmpty()) appendLine("Unavailable Gym Equipment: ${unavailableEq.joinToString(", ")}")

            appendLine("\n=== RECENT COMPLETED WORKOUTS (${completed.size} logged) ===")
            if (completed.isEmpty()) {
                appendLine("No completed workouts logged yet.")
            } else {
                completed.forEach { swd ->
                    val date = LocalDate.ofEpochDay(swd.session.scheduledDateEpochDay)
                    appendLine("Session: ${swd.session.title} ($date, Week ${swd.session.weekNumber}, Duration: ${swd.session.durationMinutes ?: "N/A"} min)")
                    swd.exercises.forEach { ex ->
                        if (ex.sessionExercise.isSkipped) {
                            appendLine("  - ${ex.sessionExercise.exerciseNameSnapshot}: SKIPPED (${ex.sessionExercise.skipReason})")
                        } else {
                            val setSummaries = ex.sets.filter { !it.isWarmup && it.isCompleted }.joinToString("; ") { s ->
                                val w = s.weightKg?.let { "${AnalyticsEngine.formatKg(it)}kg" } ?: "Not recorded"
                                val r = s.reps?.let { "${it}r" } ?: s.durationSeconds?.let { AnalyticsEngine.formatDuration(it) } ?: "-"
                                val rir = s.rir?.let { " RIR $it" } ?: ""
                                "$w × $r$rir"
                            }
                            val pain = if (ex.sessionExercise.painSeverity > 0) " [PAIN ${ex.sessionExercise.painSeverity}/3: ${ex.sessionExercise.painOrDiscomfort}]" else ""
                            appendLine("  - ${ex.sessionExercise.exerciseNameSnapshot} (${ex.sessionExercise.equipmentUsed}): $setSummaries$pain")
                        }
                    }
                }
            }

            appendLine("\n=== WEEKLY VOLUME SUMMARY ===")
            appendLine("Push/Pull: ${volume.pushPullRatioText}")
            appendLine("Lower patterns: ${volume.lowerPatternSets.entries.joinToString(", ") { "${it.key.displayName}=${it.value} sets" }}")

            appendLine("\n=== RECENT READINESS CHECK-INS ===")
            if (readiness.isEmpty()) {
                appendLine("None logged yet.")
            } else {
                readiness.take(3).forEach { r ->
                    appendLine("${LocalDate.ofEpochDay(r.dateEpochDay)}: Energy ${r.energyLevel}/10, Sleep ${r.sleepHours}h (Quality ${r.sleepQuality}/10), Soreness ${r.muscleSoreness}/10, Stress ${r.stressLevel}/10, Pain: ${r.painOrDiscomfort.ifBlank { "None" }}")
                }
            }

            appendLine("\n=== APPROVED EVIDENCE LIBRARY ===")
            evidenceSources.forEach { src ->
                appendLine("- ${src.title} (${src.authorsOrOrg}, ${src.year}) [${src.url}]")
            }
        }
    }
}
