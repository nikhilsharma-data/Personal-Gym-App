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
import com.google.firebase.ai.type.GenerativeBackend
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
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.time.LocalDate

private const val TAG = "GeminiTrainingAnalyst"
private const val DEFAULT_PRIMARY_TIMEOUT_MS = 25_000L
private const val DEFAULT_FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val PMID_REGEX = Regex("\\b(?:pmid\\s*:?\\s*|pubmed\\.ncbi\\.nlm\\.nih\\.gov/)(\\d{5,9})\\b", RegexOption.IGNORE_CASE)
private val YEAR_REGEX = Regex("\\b(19\\d{2}|20\\d{2})\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
    "model not found",
    "temporarily"
)
private val ALLOWED_CATEGORIES = setOf("PROGRESSION", "RECOVERY", "WORKOUT_ADJUSTMENT", "BLOCK_PROPOSAL")

enum class AiTaskType {
    RECOMMENDATIONS,
    NEXT_BLOCK
}

/**
 * Abstraction over Firebase AI Logic model streaming so primary/fallback routing,
 * quota/timeout/error handling, and response validation can be tested deterministically.
 */
fun interface AiTextExecutor {
    suspend fun generateJson(task: AiTaskType, useFallback: Boolean, prompt: String): String
}

/**
 * Signals a transient model/service failure (e.g., quota exhaustion, 503 unavailable, timeout)
 * in tests or adapters that map provider-specific exceptions.
 */
class TransientAiServiceException(message: String, cause: Throwable? = null) : Exception(message, cause)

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

class GeminiTrainingAnalyst(
    private val executor: AiTextExecutor? = null,
    private val primaryTimeoutMs: Long = DEFAULT_PRIMARY_TIMEOUT_MS,
    private val fallbackTimeoutMs: Long = DEFAULT_FALLBACK_TIMEOUT_MS
) {
    companion object {
        const val PRIMARY_MODEL_NAME = "gemini-4-hydrogen"
        const val FALLBACK_MODEL_NAME = "gemini-3.5-flash-lite"
        const val UNVERIFIED_CITATION_FALLBACK =
            "No verified evidence-library citation — treated as Practical Coaching Heuristic"

        const val MIN_PRIMARY_SETS = 2
        const val MAX_PRIMARY_SETS = 4
        const val MIN_ACCESSORY_SETS = 1
        const val MAX_ACCESSORY_SETS = 3
        const val MIN_CARDIO_MINUTES = 10
        const val MAX_CARDIO_MINUTES = 30

        internal fun isTransientAiFailure(e: Exception): Boolean {
            if (e is RequestTimeoutException || e is QuotaExceededException || e is TransientAiServiceException || e is IOException) {
                return true
            }
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            if (e is ServerException) {
                return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                    TRANSIENT_SERVER_ERROR_PHRASES.any { it in message }
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { it in message }
        }

        /**
         * Verifies an AI-supplied citation against the user's verified evidence library.
         * Never invents or defaults to a research citation; unverified claims are downgraded
         * to "Practical Heuristic" with an explicit notice.
         */
        fun verifyCitation(
            rawCitation: String?,
            rawEvidenceBasis: String?,
            evidenceSources: List<EvidenceSourceEntity>
        ): Pair<String, String> {
            val cleaned = rawCitation.orEmpty().trim()
            val normalizedBasis = if (rawEvidenceBasis?.trim().equals("Scientific Research", ignoreCase = true)) {
                "Scientific Research"
            } else {
                "Practical Heuristic"
            }

            if (cleaned.isBlank() || evidenceSources.isEmpty()) {
                return "Practical Heuristic" to UNVERIFIED_CITATION_FALLBACK
            }

            val lowerCitation = cleaned.lowercase()
            val citedPmids = PMID_REGEX.findAll(cleaned).map { it.groupValues[1] }.toSet()
            val libraryPmids = evidenceSources.flatMap { src ->
                PMID_REGEX.findAll("${src.title} ${src.url} ${src.authorsOrOrg}").map { it.groupValues[1] }.toList()
            }.toSet()

            // Reject fabricated PMIDs immediately — every cited PMID must exist in the verified library.
            if (citedPmids.isNotEmpty() && !citedPmids.all { it in libraryPmids }) {
                return "Practical Heuristic" to UNVERIFIED_CITATION_FALLBACK
            }

            val matchedSource = evidenceSources.firstOrNull { src ->
                val srcPmids = PMID_REGEX.findAll("${src.title} ${src.url}").map { it.groupValues[1] }.toSet()
                if (citedPmids.isNotEmpty() && citedPmids.any { it in srcPmids }) {
                    return@firstOrNull true
                }
                if (src.url.isNotBlank() && src.url.lowercase() in lowerCitation) {
                    return@firstOrNull true
                }
                val titleLower = src.title.lowercase()
                if (titleLower.length >= 12 && titleLower.take(28) in lowerCitation) {
                    return@firstOrNull true
                }
                val authorTokens = src.authorsOrOrg
                    .lowercase()
                    .split(Regex("[^a-z0-9]+"))
                    .filter { it.length >= 3 && it !in setOf("the", "and", "for", "org", "journal", "sports", "medicine", "college", "american", "world", "health", "organization") }
                val hasAuthorMatch = authorTokens.any { token ->
                    Regex("\\b${Regex.escape(token)}\\b").containsMatchIn(lowerCitation)
                }
                val citedYears = YEAR_REGEX.findAll(cleaned).map { it.groupValues[1].toIntOrNull() }.filterNotNull().toSet()
                val yearConsistent = citedYears.isEmpty() || src.year in citedYears
                hasAuthorMatch && yearConsistent && (citedYears.isNotEmpty() || src.title.lowercase().split(" ").count { it.length >= 5 && it in lowerCitation } >= 2)
            }

            return if (matchedSource != null) {
                normalizedBasis to cleaned
            } else {
                "Practical Heuristic" to UNVERIFIED_CITATION_FALLBACK
            }
        }

        /**
         * Validates a ProposedNextBlock before it can be presented as approved or written to Room.
         */
        fun validateBlockProposal(proposal: ProposedNextBlock): Result<ProposedNextBlock> {
            val name = proposal.blockName.trim()
            val desc = proposal.description.trim()
            val rationale = proposal.rationale.trim()
            val notes = proposal.coachingNotes.trim()

            if (name.length < 3 || name.length > 120) {
                return Result.failure(IllegalArgumentException("Block name must be between 3 and 120 characters."))
            }
            if (desc.length < 10) {
                return Result.failure(IllegalArgumentException("Block description is missing or too short."))
            }
            if (rationale.length < 10) {
                return Result.failure(IllegalArgumentException("Block rationale is missing or too short."))
            }
            if (proposal.recommendedSetsPrimary !in MIN_PRIMARY_SETS..MAX_PRIMARY_SETS) {
                return Result.failure(
                    IllegalArgumentException("Primary compound sets (${proposal.recommendedSetsPrimary}) must be between $MIN_PRIMARY_SETS and $MAX_PRIMARY_SETS.")
                )
            }
            if (proposal.recommendedSetsAccessory !in MIN_ACCESSORY_SETS..MAX_ACCESSORY_SETS) {
                return Result.failure(
                    IllegalArgumentException("Accessory sets (${proposal.recommendedSetsAccessory}) must be between $MIN_ACCESSORY_SETS and $MAX_ACCESSORY_SETS.")
                )
            }
            if (proposal.cardioStartMinutes !in MIN_CARDIO_MINUTES..MAX_CARDIO_MINUTES) {
                return Result.failure(
                    IllegalArgumentException("Cardio starting minutes (${proposal.cardioStartMinutes}) must be between $MIN_CARDIO_MINUTES and $MAX_CARDIO_MINUTES.")
                )
            }
            val safeBasis = if (proposal.evidenceBasis.trim().equals("Scientific Research", ignoreCase = true)) {
                "Scientific Research"
            } else {
                "Practical Heuristic"
            }
            val safeCitation = proposal.citation.trim().ifBlank { UNVERIFIED_CITATION_FALLBACK }
            return Result.success(
                proposal.copy(
                    blockName = name,
                    description = desc,
                    rationale = rationale,
                    evidenceBasis = if (safeCitation == UNVERIFIED_CITATION_FALLBACK) "Practical Heuristic" else safeBasis,
                    citation = safeCitation,
                    coachingNotes = notes
                )
            )
        }

        internal fun stripCodeFences(raw: String): String {
            val trimmed = raw.trim()
            if (!trimmed.startsWith("```")) return trimmed
            val firstNewline = trimmed.indexOf('\n')
            val withoutOpening = if (firstNewline >= 0) trimmed.substring(firstNewline + 1) else trimmed.removePrefix("```")
            return withoutOpening.removeSuffix("```").trim()
        }

        internal fun parseAndValidateRecommendations(
            jsonText: String,
            evidenceSources: List<EvidenceSourceEntity>
        ): Result<List<AiRecommendationEntity>> {
            val cleaned = stripCodeFences(jsonText)
            if (cleaned.isBlank()) {
                return Result.failure(IllegalStateException("Gemini returned an empty response."))
            }
            return try {
                val root = JSONObject(cleaned)
                val arr = root.optJSONArray("recommendations")
                    ?: return Result.failure(IllegalArgumentException("AI response is missing the 'recommendations' array."))
                if (arr.length() == 0) {
                    return Result.failure(IllegalArgumentException("AI response contained zero recommendations."))
                }
                val now = System.currentTimeMillis()
                val results = mutableListOf<AiRecommendationEntity>()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i)
                        ?: return Result.failure(IllegalArgumentException("Malformed recommendation entry at index $i."))
                    val title = o.optString("title", "").trim()
                    val observed = o.optString("observed", "").trim()
                    val supportingData = o.optString("supportingData", "").trim()
                    val recommendation = o.optString("recommendation", "").trim()
                    val reasoning = o.optString("reasoning", "").trim()
                    if (title.isBlank() || observed.isBlank() || recommendation.isBlank() || reasoning.isBlank()) {
                        return Result.failure(IllegalArgumentException("AI recommendation at index $i is missing required fields."))
                    }
                    val rawCategory = o.optString("category", "PROGRESSION").trim().uppercase()
                    val category = if (rawCategory in ALLOWED_CATEGORIES) rawCategory else "PROGRESSION"
                    val (verifiedBasis, verifiedCitation) = verifyCitation(
                        rawCitation = o.optString("citation", ""),
                        rawEvidenceBasis = o.optString("evidenceBasis", "Practical Heuristic"),
                        evidenceSources = evidenceSources
                    )
                    results += AiRecommendationEntity(
                        createdAtMillis = now + i,
                        category = category,
                        title = title,
                        observed = observed,
                        supportingData = supportingData.ifBlank { "Derived from logged sessions provided in summary." },
                        recommendation = recommendation,
                        reasoning = reasoning,
                        evidenceBasis = verifiedBasis,
                        citation = verifiedCitation,
                        status = "PENDING"
                    )
                }
                Result.success(results)
            } catch (e: JSONException) {
                Result.failure(IllegalArgumentException("Received malformed JSON from Gemini.", e))
            }
        }

        internal fun parseAndValidateBlockProposal(
            jsonText: String,
            evidenceSources: List<EvidenceSourceEntity>
        ): Result<ProposedNextBlock> {
            val cleaned = stripCodeFences(jsonText)
            if (cleaned.isBlank()) {
                return Result.failure(IllegalStateException("Gemini returned an empty block proposal."))
            }
            return try {
                val o = JSONObject(cleaned)
                val blockName = o.optString("blockName", "").trim()
                val description = o.optString("description", "").trim()
                val rationale = o.optString("rationale", "").trim()
                if (!o.has("recommendedSetsPrimary") || !o.has("recommendedSetsAccessory") || !o.has("cardioStartMinutes")) {
                    return Result.failure(IllegalArgumentException("AI block proposal is missing required numeric prescription fields."))
                }
                val primarySets = o.getInt("recommendedSetsPrimary")
                val accessorySets = o.getInt("recommendedSetsAccessory")
                val cardioStart = o.getInt("cardioStartMinutes")
                val (verifiedBasis, verifiedCitation) = verifyCitation(
                    rawCitation = o.optString("citation", ""),
                    rawEvidenceBasis = o.optString("evidenceBasis", "Practical Heuristic"),
                    evidenceSources = evidenceSources
                )
                validateBlockProposal(
                    ProposedNextBlock(
                        blockName = blockName,
                        description = description,
                        rationale = rationale,
                        evidenceBasis = verifiedBasis,
                        citation = verifiedCitation,
                        recommendedSetsPrimary = primarySets,
                        recommendedSetsAccessory = accessorySets,
                        cardioStartMinutes = cardioStart,
                        coachingNotes = o.optString("coachingNotes", "").trim()
                    )
                )
            } catch (e: JSONException) {
                Result.failure(IllegalArgumentException("Received malformed block proposal JSON from Gemini.", e))
            }
        }
    }

    private val analystSystemInstruction = content {
        text(
            """
            You are an evidence-based personal sports-science training analyst for a single user.
            STRICT RULES:
            1. Base every observation ONLY on the exact logged data and deterministic calculations provided. Never invent workouts, weights, reps, 1RM values, or statistics.
            2. If weights are marked "Not recorded", acknowledge that explicitly — never guess loads.
            3. Only cite sources that appear verbatim in the APPROVED EVIDENCE LIBRARY section provided in the prompt. Never fabricate papers, authors, years, DOIs, or PMIDs.
            4. If a coaching suggestion is based on general practice rather than a source in the APPROVED EVIDENCE LIBRARY, set evidenceBasis to "Practical Heuristic" and leave citation empty.
            5. Never treat soreness as proof of workout effectiveness. Never require failure on every set. Never recommend training through pain or make medical diagnoses.
            6. Never compare machine loads across different machines or claim one exercise is universally superior; respect equipment availability and user limitations.
            7. Keep recommendations concise, actionable, and grounded in the actual data.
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
                            description = "5. Whether based on a verified source in the provided library or a practical coaching heuristic"
                        ),
                        "citation" to Schema.string(description = "Exact source citation from the provided evidence library only, or empty string for Practical Heuristic")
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
            "citation" to Schema.string(description = "Exact source citation from the provided library only, or empty string for Practical Heuristic"),
            "recommendedSetsPrimary" to Schema.integer(description = "Target sets for primary compound lifts (2 to 4)"),
            "recommendedSetsAccessory" to Schema.integer(description = "Target sets for accessory/core movements (1 to 3)"),
            "cardioStartMinutes" to Schema.integer(description = "Starting cardio conditioning minutes per session (10 to 30)"),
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

    internal fun configuredBackend(): GenerativeBackend = GenerativeBackend.googleAI()

    private val aiBackend by lazy {
        Firebase.ai(backend = configuredBackend())
    }

    private val primaryRecModel by lazy {
        aiBackend.generativeModel(
            modelName = PRIMARY_MODEL_NAME,
            generationConfig = buildRecConfig(ThinkingLevel.LOW),
            systemInstruction = analystSystemInstruction
        )
    }

    private val fallbackRecModel by lazy {
        aiBackend.generativeModel(
            modelName = FALLBACK_MODEL_NAME,
            generationConfig = buildRecConfig(ThinkingLevel.MINIMAL),
            systemInstruction = analystSystemInstruction
        )
    }

    private val primaryBlockModel by lazy {
        aiBackend.generativeModel(
            modelName = PRIMARY_MODEL_NAME,
            generationConfig = buildBlockConfig(ThinkingLevel.LOW),
            systemInstruction = analystSystemInstruction
        )
    }

    private val fallbackBlockModel by lazy {
        aiBackend.generativeModel(
            modelName = FALLBACK_MODEL_NAME,
            generationConfig = buildBlockConfig(ThinkingLevel.MINIMAL),
            systemInstruction = analystSystemInstruction
        )
    }

    private val defaultExecutor: AiTextExecutor by lazy {
        AiTextExecutor { task, useFallback, prompt ->
            val model: GenerativeModel = when (task) {
                AiTaskType.RECOMMENDATIONS -> if (useFallback) fallbackRecModel else primaryRecModel
                AiTaskType.NEXT_BLOCK -> if (useFallback) fallbackBlockModel else primaryBlockModel
            }
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString()
        }
    }

    private suspend fun executeWithFallback(task: AiTaskType, prompt: String): String {
        val activeExecutor = executor ?: defaultExecutor
        try {
            return withTimeout(primaryTimeoutMs) {
                activeExecutor.generateJson(task, useFallback = false, prompt = prompt)
            }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model ($PRIMARY_MODEL_NAME) timed out after ${primaryTimeoutMs}ms; falling back to $FALLBACK_MODEL_NAME")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) throw e
            Log.w(TAG, "Primary model ($PRIMARY_MODEL_NAME) hit transient error; falling back to $FALLBACK_MODEL_NAME")
        }
        return withTimeout(fallbackTimeoutMs) {
            activeExecutor.generateJson(task, useFallback = true, prompt = prompt)
        }
    }

    fun buildDataDisclosureSummary(
        completedCount: Int,
        readinessCount: Int,
        unavailableEquipmentCount: Int,
        hasLimitations: Boolean,
        measurementsCount: Int = 0
    ): String {
        return "Minimal data sent to Gemini via Firebase AI Logic (no name, email, or account identifiers): " +
            "your training goals, $completedCount completed workout summaries (sets/reps/recorded weights/RIR/pain notes), " +
            "weekly push/pull/lower volume totals, ${minOf(readinessCount, 3)} recent readiness check-in(s), " +
            "${minOf(measurementsCount, 3)} recent measurement/benchmark entry(ies), " +
            "$unavailableEquipmentCount unavailable equipment flag(s), and " +
            if (hasLimitations) "your recorded injury/exercise limitations." else "no recorded injury limitations."
    }

    suspend fun analyzeTrainingAndRecommend(
        profile: UserProfileEntity,
        sessions: List<SessionWithDetails>,
        volume: WeeklyVolumeAnalytics,
        readiness: List<ReadinessCheckInEntity>,
        equipment: List<EquipmentItemEntity>,
        evidenceSources: List<EvidenceSourceEntity>,
        measurements: List<BodyMeasurementEntity> = emptyList()
    ): Result<List<AiRecommendationEntity>> {
        return try {
            val prompt = buildContextPrompt(profile, sessions, volume, readiness, equipment, evidenceSources, measurements) +
                "\n\nInterpret these deterministic summaries and generate 2 to 3 concrete, data-backed coaching recommendations following the JSON schema."

            val jsonText = executeWithFallback(AiTaskType.RECOMMENDATIONS, prompt)
            parseAndValidateRecommendations(jsonText, evidenceSources)
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "AI analysis timed out after fallback attempt")
            Result.failure(Exception("AI coaching request timed out. Offline logging and deterministic analytics remain fully available."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "AI analysis failed: ${e::class.java.simpleName}")
            Result.failure(Exception(userFriendlyErrorMessage(e, "Unable to reach Gemini AI right now. Offline analytics remain available.")))
        }
    }

    suspend fun proposeNextTrainingBlock(
        profile: UserProfileEntity,
        currentBlock: TrainingBlockEntity?,
        sessions: List<SessionWithDetails>,
        volume: WeeklyVolumeAnalytics,
        readiness: List<ReadinessCheckInEntity>,
        equipment: List<EquipmentItemEntity>,
        evidenceSources: List<EvidenceSourceEntity>,
        measurements: List<BodyMeasurementEntity> = emptyList()
    ): Result<ProposedNextBlock> {
        return try {
            val prompt = buildContextPrompt(profile, sessions, volume, readiness, equipment, evidenceSources, measurements) +
                "\nCurrent Training Block: ${currentBlock?.name ?: "Block 1"}" +
                "\n\nPropose the NEXT 4-week training block tailored to this user's actual completed performance, recovery, goals, and available equipment. Do not change exercises randomly — explain why any set volume or progression adjustments are proposed."

            val jsonText = executeWithFallback(AiTaskType.NEXT_BLOCK, prompt)
            parseAndValidateBlockProposal(jsonText, evidenceSources)
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Next block proposal timed out after fallback attempt")
            Result.failure(Exception("Block analysis timed out. You can still build the next block deterministically offline."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Next block proposal failed: ${e::class.java.simpleName}")
            Result.failure(Exception(userFriendlyErrorMessage(e, "Failed to generate AI block proposal.")))
        }
    }

    internal fun userFriendlyErrorMessage(e: Exception, defaultMsg: String): String {
        val msg = e.message.orEmpty().lowercase()
        return when {
            "default firebaseapp is not initialized" in msg || "firebaseapp" in msg && "not initialized" in msg ->
                "Cloud AI is unavailable because Firebase is not configured for this build. Offline logging, progression, and analytics remain fully available."
            e is QuotaExceededException || "quota" in msg || "429" in msg || "rate limit" in msg ->
                "AI service quota is temporarily reached. Please try again later; offline logging and deterministic analytics remain available."
            e is RequestTimeoutException || "deadline exceeded" in msg ->
                "AI request timed out. Offline logging and deterministic analytics remain available."
            "403" in msg || "app check" in msg || "attestation" in msg ->
                "AI request was rejected by Firebase App Check attestation (HTTP 403). Offline logging and deterministic analytics remain available."
            "503" in msg || "unavailable" in msg || "overloaded" in msg ->
                "AI service is temporarily unavailable. Offline logging and deterministic analytics remain available."
            else -> e.localizedMessage?.take(180) ?: defaultMsg
        }
    }

    internal fun buildContextPrompt(
        profile: UserProfileEntity,
        sessions: List<SessionWithDetails>,
        volume: WeeklyVolumeAnalytics,
        readiness: List<ReadinessCheckInEntity>,
        equipment: List<EquipmentItemEntity>,
        evidenceSources: List<EvidenceSourceEntity>,
        measurements: List<BodyMeasurementEntity> = emptyList()
    ): String {
        val completed = sessions
            .filter { it.session.status == WorkoutStatus.COMPLETED.name }
            .sortedByDescending { it.session.scheduledDateEpochDay }
            .take(6)

        val sortedReadiness = readiness
            .sortedWith(compareByDescending<ReadinessCheckInEntity> { it.dateEpochDay }.thenByDescending { it.id })
            .take(3)

        val sortedMeasurements = measurements
            .sortedWith(compareByDescending<BodyMeasurementEntity> { it.dateEpochDay }.thenByDescending { it.id })
            .take(3)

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
                                val rir = s.rir?.let { " RIR $it" } ?: " RIR unrecorded"
                                "$w × $r$rir"
                            }
                            val pain = if (ex.sessionExercise.painSeverity > 0) " [PAIN ${ex.sessionExercise.painSeverity}/3: ${ex.sessionExercise.painOrDiscomfort}]" else ""
                            appendLine("  - ${ex.sessionExercise.exerciseNameSnapshot} (${ex.sessionExercise.equipmentUsed}): $setSummaries$pain")
                        }
                    }
                }
            }

            appendLine("\n=== WEEKLY VOLUME SUMMARY (DETERMINISTIC) ===")
            appendLine("Window: ${volume.weekLabel}")
            appendLine("Push/Pull: ${volume.pushPullRatioText}")
            appendLine("Lower patterns: ${volume.lowerPatternSets.entries.joinToString(", ") { "${it.key.displayName}=${it.value} sets" }}")

            appendLine("\n=== RECENT BODY & PERFORMANCE MEASUREMENTS (DATE-SORTED) ===")
            if (sortedMeasurements.isEmpty()) {
                appendLine("None logged yet.")
            } else {
                sortedMeasurements.forEach { m ->
                    val metrics = buildList {
                        m.weightKg?.let { add("Weight ${AnalyticsEngine.formatKg(it)}kg") }
                        m.waistCm?.let { add("Waist ${AnalyticsEngine.formatKg(it)}cm") }
                        m.run1600mSeconds?.let { add("1.6km ${AnalyticsEngine.formatDuration(it)}") }
                        m.run5kSeconds?.let { add("5km ${AnalyticsEngine.formatDuration(it)}") }
                        m.maxPushUps?.let { add("Push-ups $it") }
                        m.maxPullUps?.let { add("Pull-ups $it") }
                        m.maxSquats?.let { add("Squats $it") }
                        m.plankSeconds?.let { add("Plank ${it}s") }
                        if (m.cardioDistanceKm != null && m.cardioDurationMin != null) {
                            add("${m.cardioActivityType} ${m.cardioDistanceKm}km/${m.cardioDurationMin}min")
                        }
                    }
                    if (metrics.isNotEmpty()) {
                        appendLine("${LocalDate.ofEpochDay(m.dateEpochDay)}: ${metrics.joinToString(", ")}")
                    }
                }
            }

            appendLine("\n=== RECENT READINESS CHECK-INS (DATE-SORTED) ===")
            if (sortedReadiness.isEmpty()) {
                appendLine("None logged yet.")
            } else {
                sortedReadiness.forEach { r ->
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
