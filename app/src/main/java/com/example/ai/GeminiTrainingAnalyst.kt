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
    NEXT_BLOCK,
    GENERAL_QA
}

/**
 * Abstraction over Firebase AI Logic model streaming so primary/fallback routing,
 * quota/timeout/error handling, privacy filtering, and response validation can be tested deterministically.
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
    val coachingNotes: String,
    val isGenericTemplate: Boolean = false
)

data class GeneralFitnessAnswer(
    val topic: String,
    val title: String,
    val answer: String,
    val keyTakeaways: List<String>,
    val evidenceBasis: String,
    val citation: String,
    val educationalDisclaimer: String
)

class GeminiTrainingAnalyst(
    private val executor: AiTextExecutor? = null,
    private val primaryTimeoutMs: Long = DEFAULT_PRIMARY_TIMEOUT_MS,
    private val fallbackTimeoutMs: Long = DEFAULT_FALLBACK_TIMEOUT_MS
) {
    companion object {
        const val PRIMARY_MODEL_NAME = "gemini-4-hydrogen"
        const val FALLBACK_MODEL_NAME = "gemini-3.5-flash-lite"
        const val FREE_TIER_PRIVACY_MODE_DEFAULT = true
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
         * Verifies an AI-supplied citation against the verified evidence library.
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
                    .split(Regex("[^A-Za-z0-9]+"))
                    .map { it.lowercase() }
                    .filter { it.length >= 4 && it !in setOf("et", "al", "and", "the", "sports", "medicine", "journal") }
                val citedYears = YEAR_REGEX.findAll(cleaned).map { it.groupValues[1].toIntOrNull() }.filterNotNull().toSet()
                val yearMatches = src.year in citedYears
                val authorMatches = authorTokens.any { it in lowerCitation }
                yearMatches && authorMatches
            }

            return if (matchedSource != null) {
                val verifiedLabel = "${matchedSource.authorsOrOrg} (${matchedSource.year}) — ${matchedSource.title}"
                val finalCitation = if (cleaned.length <= 160) cleaned else verifiedLabel
                normalizedBasis to finalCitation
            } else {
                "Practical Heuristic" to UNVERIFIED_CITATION_FALLBACK
            }
        }

        /**
         * Validates a proposed training block before it can be shown or persisted to Room.
         */
        fun validateBlockProposal(proposal: ProposedNextBlock): Result<ProposedNextBlock> {
            val errors = mutableListOf<String>()
            if (proposal.blockName.trim().length < 3) errors += "Block name is missing or too short."
            if (proposal.description.trim().length < 10) errors += "Block description is missing."
            if (proposal.rationale.trim().length < 10) errors += "Block rationale is missing."
            if (proposal.recommendedSetsPrimary !in MIN_PRIMARY_SETS..MAX_PRIMARY_SETS) {
                errors += "Primary sets (${proposal.recommendedSetsPrimary}) must be between $MIN_PRIMARY_SETS and $MAX_PRIMARY_SETS."
            }
            if (proposal.recommendedSetsAccessory !in MIN_ACCESSORY_SETS..MAX_ACCESSORY_SETS) {
                errors += "Accessory sets (${proposal.recommendedSetsAccessory}) must be between $MIN_ACCESSORY_SETS and $MAX_ACCESSORY_SETS."
            }
            if (proposal.cardioStartMinutes !in MIN_CARDIO_MINUTES..MAX_CARDIO_MINUTES) {
                errors += "Cardio start duration (${proposal.cardioStartMinutes} min) must be between $MIN_CARDIO_MINUTES and $MAX_CARDIO_MINUTES."
            }
            return if (errors.isEmpty()) {
                Result.success(proposal)
            } else {
                Result.failure(IllegalArgumentException(errors.joinToString(" ")))
            }
        }

        fun parseAndValidateRecommendations(
            rawJson: String,
            evidenceSources: List<EvidenceSourceEntity>,
            freeTierPrivacyMode: Boolean = FREE_TIER_PRIVACY_MODE_DEFAULT,
            nowMillis: Long = System.currentTimeMillis()
        ): Result<List<AiRecommendationEntity>> {
            if (rawJson.isBlank()) {
                return Result.failure(IllegalArgumentException("Gemini returned an empty response."))
            }
            return try {
                val root = JSONObject(rawJson)
                val arr = root.optJSONArray("recommendations")
                    ?: return Result.failure(IllegalArgumentException("Gemini response missing 'recommendations' array."))
                if (arr.length() == 0) {
                    return Result.failure(IllegalArgumentException("Gemini returned zero recommendations."))
                }

                val parsed = mutableListOf<AiRecommendationEntity>()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val rawCat = o.optString("category", "PROGRESSION").trim().uppercase()
                    val category = if (rawCat in ALLOWED_CATEGORIES) rawCat else "PROGRESSION"
                    val title = o.optString("title", "").trim()
                    val recommendation = o.optString("recommendation", "").trim()
                    val reasoning = o.optString("reasoning", "").trim()
                    if (title.isBlank() || recommendation.isBlank()) continue

                    val (verifiedBasis, verifiedCitation) = verifyCitation(
                        rawCitation = o.optString("citation", ""),
                        rawEvidenceBasis = o.optString("evidenceBasis", "Practical Heuristic"),
                        evidenceSources = evidenceSources
                    )

                    val observedText = if (freeTierPrivacyMode) {
                        o.optString("observed", "").trim().ifBlank {
                            "General educational guide (Free-Tier Privacy Mode — no personal workout logs transmitted)."
                        }
                    } else {
                        o.optString("observed", "Based on recent logged training history.").trim()
                    }
                    val supportingDataText = if (freeTierPrivacyMode) {
                        "General sports-science principles only (personal logs, weights, measurements, and readiness remain strictly on-device)."
                    } else {
                        o.optString("supportingData", "See deterministic workout & volume analytics.").trim()
                    }

                    parsed += AiRecommendationEntity(
                        createdAtMillis = nowMillis,
                        category = category,
                        title = title,
                        observed = observedText,
                        supportingData = supportingDataText,
                        recommendation = recommendation,
                        reasoning = reasoning.ifBlank { "General evidence-based training guidance." },
                        evidenceBasis = verifiedBasis,
                        citation = verifiedCitation
                    )
                }

                if (parsed.isEmpty()) {
                    Result.failure(IllegalArgumentException("Gemini response contained no valid recommendation items."))
                } else {
                    Result.success(parsed)
                }
            } catch (e: JSONException) {
                Result.failure(IllegalArgumentException("Received malformed JSON from Gemini.", e))
            }
        }

        fun parseAndValidateBlockProposal(
            rawJson: String,
            evidenceSources: List<EvidenceSourceEntity>,
            freeTierPrivacyMode: Boolean = FREE_TIER_PRIVACY_MODE_DEFAULT
        ): Result<ProposedNextBlock> {
            if (rawJson.isBlank()) {
                return Result.failure(IllegalArgumentException("Gemini returned an empty block proposal."))
            }
            return try {
                val o = JSONObject(rawJson)
                val blockName = o.optString("blockName", "").trim()
                val description = o.optString("description", "").trim()
                val rationale = o.optString("rationale", "").trim()
                val primarySets = if (o.has("recommendedSetsPrimary")) o.optInt("recommendedSetsPrimary", -1) else -1
                val accessorySets = if (o.has("recommendedSetsAccessory")) o.optInt("recommendedSetsAccessory", -1) else -1
                val cardioStart = if (o.has("cardioStartMinutes")) o.optInt("cardioStartMinutes", -1) else -1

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
                        coachingNotes = o.optString("coachingNotes", "").trim(),
                        isGenericTemplate = freeTierPrivacyMode
                    )
                )
            } catch (e: JSONException) {
                Result.failure(IllegalArgumentException("Received malformed block proposal JSON from Gemini.", e))
            }
        }

        fun parseAndValidateGeneralAnswer(
            rawJson: String,
            topic: String,
            evidenceSources: List<EvidenceSourceEntity>
        ): Result<GeneralFitnessAnswer> {
            if (rawJson.isBlank()) {
                return Result.failure(IllegalArgumentException("Gemini returned an empty educational answer."))
            }
            return try {
                val o = JSONObject(rawJson)
                val title = o.optString("title", "").trim()
                val answer = o.optString("answer", "").trim()
                if (title.isBlank() || answer.isBlank()) {
                    return Result.failure(IllegalArgumentException("Gemini returned an incomplete educational answer."))
                }
                val takeawaysArr = o.optJSONArray("keyTakeaways")
                val takeaways = buildList {
                    if (takeawaysArr != null) {
                        for (i in 0 until takeawaysArr.length()) {
                            val item = takeawaysArr.optString(i, "").trim()
                            if (item.isNotBlank()) add(item)
                        }
                    }
                }
                val (verifiedBasis, verifiedCitation) = verifyCitation(
                    rawCitation = o.optString("citation", ""),
                    rawEvidenceBasis = o.optString("evidenceBasis", "Practical Heuristic"),
                    evidenceSources = evidenceSources
                )
                Result.success(
                    GeneralFitnessAnswer(
                        topic = topic.trim(),
                        title = title,
                        answer = answer,
                        keyTakeaways = takeaways,
                        evidenceBasis = verifiedBasis,
                        citation = verifiedCitation,
                        educationalDisclaimer = "General fitness education only — not personalized to your private logs and not medical advice."
                    )
                )
            } catch (e: JSONException) {
                Result.failure(IllegalArgumentException("Received malformed JSON from Gemini.", e))
            }
        }
    }

    private val analystSystemInstruction = content {
        text(
            """
            You are an evidence-based sports-science educator.
            STRICT RULES:
            1. FREE-TIER PRIVACY MODE: When no personal workout history, weights, reps, RIR, body measurements, readiness scores, injuries, or medical details are supplied, provide ONLY general, non-personal educational fitness guidance (exercise technique, training principles, general recovery education, conditioning concepts, generic workout structures).
            2. NEVER claim or imply that generic educational guidance is personalized from a user's workout history, logs, or health records. Never invent workouts, weights, reps, dates, 1RM values, or personal statistics.
            3. Only cite sources that appear verbatim in the APPROVED EVIDENCE LIBRARY section provided in the prompt. Never fabricate papers, authors, years, DOIs, or PMIDs.
            4. If guidance is based on general coaching practice rather than a source in the APPROVED EVIDENCE LIBRARY, set evidenceBasis to "Practical Heuristic" and leave citation empty.
            5. NEVER provide medical advice, clinical diagnosis, injury treatment, or rehabilitation protocols. Never advise training through pain.
            6. Keep responses clear, concise, practical, and grounded strictly in established sports-science principles.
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
                            description = "General educational topic category"
                        ),
                        "title" to Schema.string(description = "Short, clear topic title"),
                        "observed" to Schema.string(description = "1. General training principle or context (never fabricate personal workout data)"),
                        "supportingData" to Schema.string(description = "2. General sports-science framing (no personal logs)"),
                        "recommendation" to Schema.string(description = "3. Practical educational guidance"),
                        "reasoning" to Schema.string(description = "4. Clear sports-science rationale"),
                        "evidenceBasis" to Schema.enumeration(
                            values = listOf("Scientific Research", "Practical Heuristic"),
                            description = "5. Whether based on a verified source in the provided library or a practical coaching heuristic"
                        ),
                        "citation" to Schema.string(description = "Exact source citation from the provided evidence library only, or empty string for Practical Heuristic")
                    )
                ),
                description = "2 to 3 focused, evidence-based general fitness educational guides"
            )
        )
    )

    private val nextBlockSchema = Schema.obj(
        properties = mapOf(
            "blockName" to Schema.string(description = "Name for a generic educational 4-week training block template"),
            "description" to Schema.string(description = "Summary of generic block structure and educational focus"),
            "rationale" to Schema.string(description = "General sports-science rationale for balanced full-body progression"),
            "evidenceBasis" to Schema.enumeration(
                values = listOf("Scientific Research", "Practical Heuristic")
            ),
            "citation" to Schema.string(description = "Exact source citation from the provided library only, or empty string for Practical Heuristic"),
            "recommendedSetsPrimary" to Schema.integer(description = "Target sets for primary compound lifts (2 to 4)"),
            "recommendedSetsAccessory" to Schema.integer(description = "Target sets for accessory/core movements (1 to 3)"),
            "cardioStartMinutes" to Schema.integer(description = "Starting cardio conditioning minutes per session (10 to 30)"),
            "coachingNotes" to Schema.string(description = "General progression and conditioning principles for 4 weeks")
        )
    )

    private val generalQaSchema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string(description = "Clear heading summarizing the educational answer"),
            "answer" to Schema.string(description = "Concise, evidence-based general fitness explanation (no medical advice)"),
            "keyTakeaways" to Schema.array(
                items = Schema.string(),
                description = "3 to 4 practical bullet takeaways"
            ),
            "evidenceBasis" to Schema.enumeration(
                values = listOf("Scientific Research", "Practical Heuristic")
            ),
            "citation" to Schema.string(description = "Exact source citation from the provided library only, or empty string for Practical Heuristic")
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

    private fun buildGeneralQaConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = generalQaSchema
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

    private val primaryGeneralQaModel by lazy {
        aiBackend.generativeModel(
            modelName = PRIMARY_MODEL_NAME,
            generationConfig = buildGeneralQaConfig(ThinkingLevel.LOW),
            systemInstruction = analystSystemInstruction
        )
    }

    private val fallbackGeneralQaModel by lazy {
        aiBackend.generativeModel(
            modelName = FALLBACK_MODEL_NAME,
            generationConfig = buildGeneralQaConfig(ThinkingLevel.MINIMAL),
            systemInstruction = analystSystemInstruction
        )
    }

    private val defaultExecutor: AiTextExecutor by lazy {
        AiTextExecutor { task, useFallback, prompt ->
            val model: GenerativeModel = when (task) {
                AiTaskType.RECOMMENDATIONS -> if (useFallback) fallbackRecModel else primaryRecModel
                AiTaskType.NEXT_BLOCK -> if (useFallback) fallbackBlockModel else primaryBlockModel
                AiTaskType.GENERAL_QA -> if (useFallback) fallbackGeneralQaModel else primaryGeneralQaModel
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

    /**
     * Free-tier privacy disclosure explaining exactly what general information is transmitted,
     * Google unpaid Gemini API data/human-review terms, what personal data remains strictly local,
     * and that offline personalized progression operates independently.
     */
    fun buildFreeTierDataDisclosureSummary(): String {
        return buildString {
            appendLine("• What IS sent to Gemini (Free-Tier Privacy Mode): Only your general fitness topic or question and public published research titles/URLs from the Evidence Library.")
            appendLine("• What stays strictly ON-DEVICE in Room: Personal workout history and dated sessions, weights/reps/RIR, body weight and waist measurements, sleep/soreness/stress/readiness logs, injury notes/pain triggers/medical restrictions, exact personal benchmarks, and all personal identifiers.")
            appendLine("• Free-tier Google terms notice: Under Google's unpaid Gemini API terms, submitted prompts and responses may be used to improve Google products and may be reviewed by human reviewers. Do not type sensitive personal or medical details into general questions.")
            appendLine("• Offline personalized engine: All personalized load, bodyweight, timed, recovery, substitution, and injury-aware adjustments run locally on your device independently of Gemini.")
            append("• General education only: Gemini responses are generic fitness education, not personalized workout analysis and never medical advice.")
        }
    }

    fun buildDataDisclosureSummary(
        completedCount: Int,
        readinessCount: Int,
        unavailableEquipmentCount: Int,
        hasLimitations: Boolean,
        measurementsCount: Int = 0,
        freeTierPrivacyMode: Boolean = FREE_TIER_PRIVACY_MODE_DEFAULT
    ): String {
        if (freeTierPrivacyMode) {
            return buildFreeTierDataDisclosureSummary()
        }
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
        measurements: List<BodyMeasurementEntity> = emptyList(),
        freeTierPrivacyMode: Boolean = FREE_TIER_PRIVACY_MODE_DEFAULT
    ): Result<List<AiRecommendationEntity>> {
        return try {
            val prompt = if (freeTierPrivacyMode) {
                buildFreeTierGeneralPrompt(
                    taskInstruction = "Provide 2 to 3 concise, general evidence-based fitness education cards covering: (1) resistance double-progression concepts using RIR, (2) non-personal recovery & fatigue management principles, and (3) general aerobic conditioning integration for full-body training. Do NOT pretend these are personalized to any individual workout log.",
                    userQuestion = null,
                    evidenceSources = evidenceSources
                )
            } else {
                buildContextPrompt(profile, sessions, volume, readiness, equipment, evidenceSources, measurements) +
                    "\n\nInterpret these deterministic summaries and generate 2 to 3 concrete, data-backed coaching recommendations following the JSON schema."
            }

            val jsonText = executeWithFallback(AiTaskType.RECOMMENDATIONS, prompt)
            parseAndValidateRecommendations(jsonText, evidenceSources, freeTierPrivacyMode = freeTierPrivacyMode)
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "AI analysis timed out after fallback attempt")
            Result.failure(Exception("AI request timed out. Offline logging and personalized deterministic progression remain fully available."))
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
        measurements: List<BodyMeasurementEntity> = emptyList(),
        freeTierPrivacyMode: Boolean = FREE_TIER_PRIVACY_MODE_DEFAULT
    ): Result<ProposedNextBlock> {
        return try {
            val prompt = if (freeTierPrivacyMode) {
                buildFreeTierGeneralPrompt(
                    taskInstruction = "Provide a GENERIC educational 4-week full-body resistance and conditioning training block template (3 sessions/week) grounded in sports-science volume and progression principles. Explicitly state in description and rationale that this is a generic educational template (not tailored to personal logs) and that users apply personalized adjustments locally.",
                    userQuestion = null,
                    evidenceSources = evidenceSources
                )
            } else {
                buildContextPrompt(profile, sessions, volume, readiness, equipment, evidenceSources, measurements) +
                    "\nCurrent Training Block: ${currentBlock?.name ?: "Block 1"}" +
                    "\n\nPropose the NEXT 4-week training block tailored to this user's actual completed performance, recovery, goals, and available equipment. Do not change exercises randomly — explain why any set volume or progression adjustments are proposed."
            }

            val jsonText = executeWithFallback(AiTaskType.NEXT_BLOCK, prompt)
            parseAndValidateBlockProposal(jsonText, evidenceSources, freeTierPrivacyMode = freeTierPrivacyMode)
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Next block proposal timed out after fallback attempt")
            Result.failure(Exception("AI request timed out. Use the Offline Personalized Engine to build your next block locally."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Next block proposal failed: ${e::class.java.simpleName}")
            Result.failure(Exception(userFriendlyErrorMessage(e, "Failed to generate generic AI block template.")))
        }
    }

    /**
     * Answers general fitness education questions (exercise technique, training principles,
     * non-personal recovery education, conditioning guidance, progression concepts) in strict
     * FREE_TIER_PRIVACY_MODE — zero personal Room records are ever read or transmitted.
     */
    suspend fun askGeneralFitnessQuestion(
        question: String,
        evidenceSources: List<EvidenceSourceEntity>
    ): Result<GeneralFitnessAnswer> {
        val cleaned = question.trim()
        if (cleaned.length < 3) {
            return Result.failure(IllegalArgumentException("Please enter a general fitness topic or question."))
        }
        return try {
            val prompt = buildFreeTierGeneralPrompt(
                taskInstruction = "Answer the following general fitness education question clearly and concisely following the JSON schema. Provide general technique, training principles, conditioning, or non-personal recovery education only. Do not provide medical advice, injury diagnosis, or pretend to know personal workout logs.",
                userQuestion = cleaned,
                evidenceSources = evidenceSources
            )
            val jsonText = executeWithFallback(AiTaskType.GENERAL_QA, prompt)
            parseAndValidateGeneralAnswer(jsonText, cleaned, evidenceSources)
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "General fitness Q&A timed out after fallback attempt")
            Result.failure(Exception("AI request timed out. Offline personalized progression and exercise library remain available."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "General fitness Q&A failed: ${e::class.java.simpleName}")
            Result.failure(Exception(userFriendlyErrorMessage(e, "Unable to answer right now. Offline exercise library and analytics remain available.")))
        }
    }

    internal fun userFriendlyErrorMessage(e: Exception, defaultMsg: String): String {
        val msg = e.message.orEmpty().lowercase()
        return when {
            "default firebaseapp is not initialized" in msg || "firebaseapp" in msg && "not initialized" in msg ->
                "Cloud AI is unavailable because Firebase is not configured for this build. Offline logging, progression, and analytics remain fully available."
            e is QuotaExceededException || "quota" in msg || "429" in msg || "rate limit" in msg || "resource_exhausted" in msg ->
                "Free-tier AI quota is temporarily reached (HTTP 429). Please wait and try again later — offline logging and personalized deterministic progression remain fully available."
            e is RequestTimeoutException || "deadline exceeded" in msg ->
                "AI request timed out. Offline logging and personalized deterministic progression remain available."
            "403" in msg || "app check" in msg || "attestation" in msg ->
                "AI request was rejected by Firebase App Check attestation (HTTP 403). Offline logging and personalized deterministic progression remain available."
            "503" in msg || "unavailable" in msg || "overloaded" in msg || "capacity" in msg ->
                "Free-tier AI service is temporarily at capacity (HTTP 503). Please try again later — offline logging and personalized deterministic progression remain available."
            else -> e.localizedMessage?.take(180) ?: defaultMsg
        }
    }

    /**
     * Strict FREE_TIER_PRIVACY_MODE prompt builder.
     * Transmits ONLY general educational topic context and public Approved Evidence Library metadata.
     * Never accepts or includes personal workouts, weights, reps, RIR, body measurements,
     * readiness/sleep/soreness/stress, injuries/medical restrictions, benchmarks, or identifiers.
     */
    internal fun buildFreeTierGeneralPrompt(
        taskInstruction: String,
        userQuestion: String?,
        evidenceSources: List<EvidenceSourceEntity>
    ): String {
        return buildString {
            appendLine("=== MODE: FREE-TIER PRIVACY MODE (GENERAL FITNESS EDUCATION ONLY) ===")
            appendLine("No personal workout history, loads, reps, RIR, body measurements, readiness metrics, injury notes, benchmarks, or personal identifiers are provided.")
            appendLine("Provide general evidence-based sports-science education only. Never provide medical advice or imply personalization from private logs.")

            if (!userQuestion.isNullOrBlank()) {
                appendLine("\n=== GENERAL FITNESS TOPIC / QUESTION ===")
                appendLine(userQuestion.trim())
            }

            appendLine("\n=== APPROVED EVIDENCE LIBRARY (PUBLIC PUBLICATIONS) ===")
            evidenceSources
                .filter { it.isDefault }
                .ifEmpty { evidenceSources }
                .forEach { src ->
                    appendLine("- ${src.title} (${src.authorsOrOrg}, ${src.year}) [${src.url}]")
                }

            appendLine("\n=== TASK ===")
            appendLine(taskInstruction)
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
