package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.RecommendationStatus
import com.example.data.model.WorkoutStatus
import com.example.domain.AnalyticsEngine
import com.example.ui.AiTaskState
import com.example.ui.GymAppUiState
import com.example.ui.GymViewModel
import com.example.ui.components.*
import com.example.ui.theme.MonoFontFamily
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Composable
fun DashboardScreen(
    state: GymAppUiState,
    viewModel: GymViewModel,
    onStartWorkout: (Long) -> Unit,
    onNavigate: (String) -> Unit
) {
    val today = LocalDate.now()
    val dateFmt = DateTimeFormatter.ofPattern("EEE, dd MMM")
    val nextPlanned = state.todayOrNextPlannedSession
    val completedThisMonth = state.completedSessions.count {
        val d = LocalDate.ofEpochDay(it.session.scheduledDateEpochDay)
        d.month == today.month && d.year == today.year
    }
    val adherence = state.activeBlockAdherence
    val completedInBlock = adherence.completedSessions
    val totalBlockSessions = state.activeBlockTotalSessions.coerceAtLeast(1)
    val currentWeek = nextPlanned?.session?.weekNumber
        ?: state.completedSessions.firstOrNull()?.session?.weekNumber ?: 1

    var showPrivacyDialog by remember { mutableStateOf(false) }
    var pendingQaQuestion by remember { mutableStateOf<String?>(null) }
    var generalQuestionInput by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 12.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        // Clean Block Progress Strip
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = state.activeBlock?.name ?: "Block 1 — Foundation",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = if (adherence.dueSessions > 0) {
                            "$completedInBlock / $totalBlockSessions done • ${adherence.adherencePercent.toInt()}% adherence"
                        } else {
                            "$completedInBlock / $totalBlockSessions done"
                        },
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily),
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                LinearProgressIndicator(
                    progress = { (completedInBlock.toFloat() / totalBlockSessions).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(50)),
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )
            }
        }

        // Hero Card: Today's / Next Planned Workout
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.large)
                    .background(Color(0xFF0F141F))
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.large)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_dashboard_hero_1796240831394),
                    contentDescription = "Performance backdrop",
                    modifier = Modifier.matchParentSize(),
                    contentScale = ContentScale.Crop,
                    alpha = 0.35f
                )
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(
                            Brush.linearGradient(
                                colors = listOf(
                                    Color(0xF00D1321),
                                    Color(0xCC13203A),
                                    Color(0x990D1321)
                                )
                            )
                        )
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(22.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Color(0xFF4F8BFF).copy(alpha = 0.22f))
                                .padding(horizontal = 12.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = "Week $currentWeek • Up Next",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color(0xFF93C5FD)
                            )
                        }
                        if (nextPlanned != null) {
                            Text(
                                text = LocalDate.ofEpochDay(nextPlanned.session.scheduledDateEpochDay).format(dateFmt),
                                style = MaterialTheme.typography.labelMedium,
                                color = Color(0xFFCBD5E1)
                            )
                        }
                    }

                    if (nextPlanned != null) {
                        val isInProgress = nextPlanned.session.status == WorkoutStatus.IN_PROGRESS.name
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = nextPlanned.session.title,
                                style = MaterialTheme.typography.displayMedium,
                                color = Color.White
                            )
                            Text(
                                text = "Session ${nextPlanned.session.sessionNumber}  •  ${nextPlanned.exercises.size} exercises  •  ${state.profile.sessionDurationMin}–${state.profile.sessionDurationMax} min",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color(0xFFCBD5E1)
                            )
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Button(
                                onClick = { onStartWorkout(nextPlanned.session.id) },
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFF3B82F6),
                                    contentColor = Color.White
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 52.dp)
                                    .testTag("start_next_workout_button")
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (isInProgress) "Resume Session" else "Start Workout",
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                            OutlinedButton(
                                onClick = { onNavigate("plan") },
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                                border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.28f)),
                                modifier = Modifier
                                    .heightIn(min = 52.dp)
                                    .testTag("view_plan_button")
                            ) {
                                Text("Plan")
                            }
                        }
                    } else {
                        Text("Ready to Train", style = MaterialTheme.typography.headlineMedium, color = Color.White)
                        Button(onClick = { onNavigate("plan") }, shape = RoundedCornerShape(14.dp)) {
                            Text("View Training Plan")
                        }
                    }
                }
            }
        }

        // Core Real Metrics (Clean 2x2 Grid with Icon Badges)
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    MetricStatCard(
                        label = "This Month",
                        value = "$completedThisMonth",
                        detail = "Sessions logged",
                        accentColor = MaterialTheme.colorScheme.primary,
                        icon = Icons.Default.EventAvailable,
                        modifier = Modifier.weight(1f)
                    )
                    MetricStatCard(
                        label = "Body Weight",
                        value = state.fitnessAnalytics.latestWeightKg?.let { "${AnalyticsEngine.formatKg(it)} kg" } ?: "—",
                        detail = if (state.fitnessAnalytics.weightPoints.size < 2) "Baseline set" else "${state.fitnessAnalytics.weightPoints.size} check-ins",
                        accentColor = MaterialTheme.colorScheme.secondary,
                        icon = Icons.Default.MonitorWeight,
                        modifier = Modifier
                            .weight(1f)
                            .clickable { onNavigate("measurements") }
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    MetricStatCard(
                        label = "Cardio",
                        value = "${state.fitnessAnalytics.totalCardioMinutes.toInt()} min",
                        detail = if (state.fitnessAnalytics.totalCardioDistanceKm > 0) {
                            "${AnalyticsEngine.formatKg(state.fitnessAnalytics.totalCardioDistanceKm)} km logged"
                        } else "Aerobic base",
                        accentColor = MaterialTheme.colorScheme.tertiary,
                        icon = Icons.AutoMirrored.Filled.DirectionsRun,
                        modifier = Modifier
                            .weight(1f)
                            .clickable { onNavigate("analytics") }
                    )
                    val latestReadiness = state.readinessCheckIns.firstOrNull()
                    MetricStatCard(
                        label = "Readiness",
                        value = latestReadiness?.let { "${it.energyLevel}/10" } ?: "—",
                        detail = latestReadiness?.let { "Sleep ${it.sleepHours}h" } ?: "Log pre-workout",
                        accentColor = MaterialTheme.colorScheme.secondary,
                        icon = Icons.Default.FavoriteBorder,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Clean Quick Shortcuts
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                QuickTile("Calendar", Icons.Default.CalendarMonth, Modifier.weight(1f).testTag("quick_calendar")) { onNavigate("calendar") }
                QuickTile("History", Icons.Default.History, Modifier.weight(1f).testTag("quick_history")) { onNavigate("history") }
                QuickTile("Goals", Icons.Default.Flag, Modifier.weight(1f).testTag("quick_measurements")) { onNavigate("measurements") }
                QuickTile("Backup", Icons.Default.Shield, Modifier.weight(1f).testTag("quick_settings")) { onNavigate("settings") }
            }
        }

        // Weekly Balance Snapshot
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surface
            ) {
                Column(
                    modifier = Modifier
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Weekly Balance", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Details",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onNavigate("analytics") }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }

                    val push = state.weeklyVolume.pushSets
                    val pull = state.weeklyVolume.pullSets
                    val totalPP = (push + pull).coerceAtLeast(1)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                            .clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        if (push > 0) {
                            Box(
                                modifier = Modifier
                                    .weight(push.toFloat() / totalPP)
                                    .fillMaxHeight()
                                    .background(MaterialTheme.colorScheme.tertiary)
                            )
                        }
                        if (pull > 0) {
                            Box(
                                modifier = Modifier
                                    .weight(pull.toFloat() / totalPP)
                                    .fillMaxHeight()
                                    .background(MaterialTheme.colorScheme.secondary)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Push: $push sets", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
                        Text("Pull: $pull sets", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary)
                    }

                    state.weeklyVolume.balanceObservations.firstOrNull()?.let { obs ->
                        Text(
                            text = obs,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Athletic Benchmarks Snapshot (6 Personal Targets)
        item {
            val fa = state.fitnessAnalytics
            val items = listOf(
                Triple("1.6 km", fa.latestRun1600mSec?.let { AnalyticsEngine.formatDuration(it) } ?: "—", "< 7:00"),
                Triple("5 km", fa.latestRun5kSec?.let { AnalyticsEngine.formatDuration(it) } ?: "—", "< 27:00"),
                Triple("Push-Ups", fa.latestPushUps?.toString() ?: "—", "25+"),
                Triple("Pull-Ups", fa.latestPullUps?.toString() ?: "—", "6+"),
                Triple("Squats", fa.latestSquats?.toString() ?: "—", "40+"),
                Triple("Plank", fa.latestPlankSec?.let { "${it}s" } ?: "—", "60s")
            )
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surface
            ) {
                Column(
                    modifier = Modifier
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Athletic Benchmarks", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Log",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onNavigate("measurements") }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                .testTag("dashboard_log_benchmarks")
                        )
                    }
                    items.chunked(3).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            rowItems.forEach { (label, current, target) ->
                                BenchmarkMiniPill(
                                    label = label,
                                    current = current,
                                    target = target,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }
        }

        // General Fitness Education (Gemini Free-Tier Privacy Mode)
        item {
            val aiAvailable = state.isAiConfigured && state.cloudAiEnabled
            SectionHeader(
                title = "General Fitness Guide",
                subtitle = when {
                    !state.cloudAiEnabled -> "Cloud AI disabled — local personalized progression active"
                    !state.isAiConfigured -> "Cloud AI unavailable — Firebase configuration required"
                    else -> "Gemini Free-Tier Privacy Mode • No personal logs sent"
                },
                action = {
                    FilledTonalButton(
                        onClick = {
                            pendingQaQuestion = null
                            showPrivacyDialog = true
                        },
                        enabled = aiAvailable && state.aiAnalysisState !is AiTaskState.Loading,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("run_ai_analyst_button")
                    ) {
                        if (state.aiAnalysisState is AiTaskState.Loading) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text("Loading")
                        } else {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                when {
                                    !state.cloudAiEnabled -> "Disabled"
                                    !state.isAiConfigured -> "Unavailable"
                                    else -> "General Guide"
                                }
                            )
                        }
                    }
                }
            )
        }

        // Privacy Status & General Fitness Q&A Card
        item {
            val aiAvailable = state.isAiConfigured && state.cloudAiEnabled
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = if (state.cloudAiEnabled) {
                            "Personalized load, bodyweight, timed, recovery, and injury-aware progression runs offline on your device. Gemini is restricted to general fitness education (technique, training principles, conditioning, and non-personal recovery concepts)."
                        } else {
                            "Cloud AI is turned off in Settings. All personalized progression, workout logging, analytics, substitutions, and offline block proposals remain fully active locally."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (aiAvailable) {
                        val quickTopics = listOf(
                            "Double progression & RIR" to "Explain how double progression with 1 to 3 reps in reserve (RIR) works in full-body resistance training.",
                            "Exercise technique cues" to "Explain general bracing, controlled tempo, and full range-of-motion principles for compound resistance exercises.",
                            "Recovery principles" to "Explain general non-personal recovery principles between full-body training sessions, including sleep and deload concepts.",
                            "Cardio conditioning" to "Explain general aerobic conditioning integration alongside 3-day full-body resistance training."
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            quickTopics.take(2).forEach { (label, promptText) ->
                                SuggestionChip(
                                    onClick = {
                                        generalQuestionInput = promptText
                                        pendingQaQuestion = promptText
                                        if (state.aiConsentAccepted) {
                                            viewModel.askGeneralFitnessQuestion(promptText)
                                        } else {
                                            showPrivacyDialog = true
                                        }
                                    },
                                    label = { Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            quickTopics.drop(2).forEach { (label, promptText) ->
                                SuggestionChip(
                                    onClick = {
                                        generalQuestionInput = promptText
                                        pendingQaQuestion = promptText
                                        if (state.aiConsentAccepted) {
                                            viewModel.askGeneralFitnessQuestion(promptText)
                                        } else {
                                            showPrivacyDialog = true
                                        }
                                    },
                                    label = { Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        OutlinedTextField(
                            value = generalQuestionInput,
                            onValueChange = { generalQuestionInput = it },
                            label = { Text("Ask a general fitness question") },
                            supportingText = {
                                Text("General topics only — do not enter personal health, weight, or injury details.")
                            },
                            maxLines = 3,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("general_fitness_question_input")
                        )

                        Button(
                            onClick = {
                                val q = generalQuestionInput.trim()
                                pendingQaQuestion = q
                                if (state.aiConsentAccepted) {
                                    viewModel.askGeneralFitnessQuestion(q)
                                } else {
                                    showPrivacyDialog = true
                                }
                            },
                            enabled = generalQuestionInput.trim().length >= 3 && state.generalQaState !is AiTaskState.Loading,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("ask_general_fitness_button")
                        ) {
                            if (state.generalQaState is AiTaskState.Loading) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                                Text("Answering...")
                            } else {
                                Icon(Icons.Default.School, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Ask General Question (Privacy Mode)")
                            }
                        }
                    }

                    if (state.generalQaState is AiTaskState.Error) {
                        SafetyAlertBanner(state.generalQaState.message)
                    }

                    state.generalQaAnswer?.let { ans ->
                        HorizontalDivider()
                        EvidencePill(ans.evidenceBasis)
                        Text(ans.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        Text(ans.answer, style = MaterialTheme.typography.bodySmall)
                        ans.keyTakeaways.forEach { bullet ->
                            Text(
                                text = "• $bullet",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = "Source: ${ans.citation}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = ans.educationalDisclaimer,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        if (state.aiAnalysisState is AiTaskState.Error) {
            item {
                SafetyAlertBanner(state.aiAnalysisState.message)
            }
        } else if (!state.isAiConfigured && state.cloudAiEnabled) {
            item {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Cloud AI education is unavailable because Firebase is not configured in this build. Deterministic progression, analytics, and offline block proposals continue to work locally.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }

        val activeRecs = state.recommendations.take(3)
        if (activeRecs.isEmpty()) {
            item {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Tap General Guide to fetch general evidence-based training principles (no personal logs sent), or log workouts for local on-device progression.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(activeRecs, key = { it.id }) { rec ->
                RecommendationCard(
                    rec = rec,
                    onApprove = { viewModel.updateRecommendationStatus(rec, RecommendationStatus.APPROVED) },
                    onModify = { note -> viewModel.updateRecommendationStatus(rec, RecommendationStatus.MODIFIED, note) },
                    onReject = { viewModel.updateRecommendationStatus(rec, RecommendationStatus.REJECTED) }
                )
            }
        }

        // Concise Evidence Principle Card
        item {
            val topSource = state.evidenceSources.firstOrNull()
            if (topSource != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surface
                ) {
                    Column(
                        modifier = Modifier
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        EvidencePill("Evidence Principle")
                        Text(
                            text = topSource.practicalApplication,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "${topSource.authorsOrOrg} (${topSource.year})",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    if (showPrivacyDialog) {
        val qaText = pendingQaQuestion
        AiConsentAndDisclosureDialog(
            title = if (qaText != null) "Send General Question to Gemini?" else "Fetch General Fitness Guide?",
            disclosureText = viewModel.getAiPrivacyDisclosure(),
            confirmLabel = if (qaText != null) "Ask Now" else "Continue",
            confirmTestTag = "confirm_ai_analysis",
            consentAlreadyAccepted = state.aiConsentAccepted,
            onConfirm = {
                showPrivacyDialog = false
                if (qaText != null) {
                    viewModel.askGeneralFitnessQuestion(qaText, consentConfirmedNow = true)
                    pendingQaQuestion = null
                } else {
                    viewModel.runAiCoachingAnalysis(consentConfirmedNow = true)
                }
            },
            onDisableCloudAi = {
                showPrivacyDialog = false
                pendingQaQuestion = null
                viewModel.setCloudAiEnabled(false)
            },
            onDismiss = {
                showPrivacyDialog = false
                pendingQaQuestion = null
            }
        )
    }
}

@Composable
private fun QuickTile(
    label: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier
            .heightIn(min = 72.dp)
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
                .padding(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = label, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.height(6.dp))
            Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
    }
}

@Composable
private fun BenchmarkMiniPill(
    label: String,
    current: String,
    target: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            .padding(horizontal = 10.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
        Text(
            text = current,
            style = MaterialTheme.typography.titleMedium.copy(fontFamily = MonoFontFamily),
            color = if (current == "—") MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            maxLines = 1
        )
        Text(
            text = "Goal $target",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1
        )
    }
}
