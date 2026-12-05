package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.AnalyticsEngine
import com.example.domain.TrendPoint
import com.example.ui.GymAppUiState
import com.example.ui.GymViewModel
import com.example.ui.components.EvidencePill
import com.example.ui.components.MetricStatCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.SegmentedPillTabs
import com.example.ui.components.SimpleTrendChart
import com.example.ui.theme.MonoFontFamily
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Composable
fun AnalyticsScreen(
    state: GymAppUiState,
    viewModel: GymViewModel
) {
    var tabIndex by remember { mutableIntStateOf(0) }
    val loggedExercises = remember(state.sessionsWithDetails, state.exercises) {
        val loggedIds = state.completedSessions
            .flatMap { it.exercises }
            .map { it.sessionExercise.exerciseId }
            .distinct()
        val matching = state.exercises.filter { it.id in loggedIds }
        if (matching.isNotEmpty()) matching else state.exercises
    }
    var selectedExerciseId by remember {
        mutableStateOf(loggedExercises.firstOrNull()?.id ?: "leg_press")
    }
    LaunchedEffect(loggedExercises) {
        if (loggedExercises.isNotEmpty() && loggedExercises.none { it.id == selectedExerciseId }) {
            selectedExerciseId = loggedExercises.first().id
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        SegmentedPillTabs(
            tabs = listOf("Exercises", "Volume", "Fitness"),
            selectedIndex = tabIndex,
            onSelect = { tabIndex = it }
        )

        when (tabIndex) {
            0 -> ExerciseAnalyticsTab(state, viewModel, loggedExercises, selectedExerciseId) { selectedExerciseId = it }
            1 -> VolumeAnalyticsTab(state, onSelectWeek = viewModel::selectVolumeWeek)
            2 -> FitnessAnalyticsTab(state)
        }
    }
}

@Composable
private fun ExerciseAnalyticsTab(
    state: GymAppUiState,
    viewModel: GymViewModel,
    exercises: List<com.example.data.local.ExerciseEntity>,
    selectedId: String,
    onSelect: (String) -> Unit
) {
    val currentEx = exercises.find { it.id == selectedId } ?: exercises.firstOrNull()
    var selectedEquipment by remember(selectedId) { mutableStateOf<String?>(null) }
    val analytics = remember(selectedId, selectedEquipment, state.sessionsWithDetails) {
        if (currentEx != null) {
            viewModel.getExerciseAnalytics(currentEx.id, currentEx.name, selectedEquipment)
        } else null
    }
    val requiresEquipmentSelection = analytics != null && analytics.equipmentGroups.size > 1 && selectedEquipment == null
    val primaryEq = selectedEquipment
        ?: analytics?.equipmentGroups?.firstOrNull()
        ?: currentEx?.equipmentCategory.orEmpty()
    val progression = remember(selectedId, primaryEq, requiresEquipmentSelection, state.sessionsWithDetails, state.readinessCheckIns) {
        if (requiresEquipmentSelection) {
            null
        } else {
            viewModel.getProgressionRecommendation(selectedId, primaryEq)
        }
    }
    val dateFmt = DateTimeFormatter.ofPattern("dd MMM yyyy")

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 14.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            SectionHeader("Exercise Performance", "Real logged sets only — missing weights are never fabricated")
            Spacer(Modifier.height(8.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(exercises, key = { it.id }) { ex ->
                    FilterChip(
                        selected = ex.id == selectedId,
                        onClick = { onSelect(ex.id) },
                        label = { Text(ex.name) }
                    )
                }
            }
            if (analytics != null && analytics.equipmentGroups.size > 1) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Multiple machines/setups detected — select one machine to compare loads safely:",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary
                )
                Spacer(Modifier.height(4.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(
                            selected = selectedEquipment == null,
                            onClick = { selectedEquipment = null },
                            label = { Text("All (Reps Only)") }
                        )
                    }
                    items(analytics.equipmentGroups, key = { it }) { eq ->
                        FilterChip(
                            selected = selectedEquipment == eq,
                            onClick = { selectedEquipment = eq },
                            label = { Text(eq) }
                        )
                    }
                }
            }
        }

        if (analytics != null) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        MetricStatCard(
                            label = "Total Sets / Reps",
                            value = "${analytics.totalSets} / ${analytics.totalReps}",
                            detail = "${analytics.totalSessionsCompleted} completed session(s)",
                            modifier = Modifier.weight(1f)
                        )
                        MetricStatCard(
                            label = "Recorded Volume",
                            value = analytics.totalVolumeKg?.let { "${AnalyticsEngine.formatKg(it)} kg" } ?: "Not recorded",
                            detail = "${analytics.setsWithRecordedWeight} weighted • ${analytics.setsWithoutRecordedWeight} unrecorded",
                            accentColor = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                        MetricStatCard(
                            label = "Best Set",
                            value = analytics.bestSetSummary,
                            detail = "Consistency: ${analytics.consistencyPercent.toInt()}%",
                            accentColor = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.weight(1f)
                        )
                        MetricStatCard(
                            label = "Est. 1RM (Epley)",
                            value = analytics.bestEstimated1RmKg?.let { "${AnalyticsEngine.formatKg(it)} kg" } ?: "N/A",
                            detail = "Estimate only (1–12 reps)",
                            accentColor = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Formula & Equipment-Comparability Transparency Box
            item {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Load Trend: ${analytics.loadTrendSummary}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                        Text("Rep Trend: ${analytics.repTrendSummary}", style = MaterialTheme.typography.bodySmall)
                        Text(analytics.estimated1RmFormulaNote, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            // Historical Performance Charts (Top Weight only when equipment is comparable; otherwise Total Reps)
            item {
                val hasComparableSingleEquipment = analytics.equipmentGroups.size <= 1 || analytics.selectedEquipment != null
                val weightPoints = if (hasComparableSingleEquipment) {
                    analytics.historyPoints.mapNotNull { pt ->
                        pt.topWeightKg?.let { TrendPoint(pt.epochDay, it) }
                    }
                } else {
                    emptyList()
                }
                if (weightPoints.isNotEmpty()) {
                    val eqLabel = analytics.selectedEquipment ?: analytics.equipmentGroups.firstOrNull().orEmpty()
                    SimpleTrendChart(
                        title = "${analytics.exerciseName} — Top Weight ($eqLabel)",
                        unit = "kg",
                        points = weightPoints
                    )
                } else {
                    SimpleTrendChart(
                        title = "${analytics.exerciseName} — Total Reps Trend",
                        unit = "reps",
                        points = analytics.historyPoints.map { TrendPoint(it.epochDay, it.totalReps.toDouble()) },
                        lineColor = MaterialTheme.colorScheme.secondary
                    )
                }
            }

            // Deterministic Double-Progression Evaluation
            item {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f), MaterialTheme.shapes.medium)
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (requiresEquipmentSelection || progression == null) {
                            Text("Double-Progression Engine", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "Select one specific machine/equipment chip above to evaluate load progression safely. Loads across different machines (${analytics.equipmentGroups.joinToString(", ")}) are never combined.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("Double-Progression Engine", style = MaterialTheme.typography.titleMedium)
                                EvidencePill(progression.evidenceBasis)
                            }
                            if (primaryEq.isNotBlank()) {
                                Text(
                                    text = "Equipment scope: $primaryEq",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(progression.signal.displayName, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                            Text("Observed: ${progression.observed}", style = MaterialTheme.typography.bodySmall)
                            Text("Data: ${progression.supportingData}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("Next Step: ${progression.recommendation}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                            Text("Why: ${progression.reasoning}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("Source: ${progression.citation}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                        }
                    }
                }
            }

            // Session-by-Session Comparison Table
            if (analytics.historyPoints.isNotEmpty()) {
                item {
                    SectionHeader("Session Comparison", "Same exercise across logged sessions")
                }
                items(analytics.historyPoints.reversed()) { pt ->
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.small)
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${LocalDate.ofEpochDay(pt.epochDay).format(dateFmt)} • ${pt.sessionTitle}", style = MaterialTheme.typography.titleSmall)
                                Text(pt.equipmentUsed, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = "${pt.topWeightKg?.let { "${AnalyticsEngine.formatKg(it)} kg" } ?: "Not recorded"} • ${pt.totalReps} reps",
                                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily)
                                )
                                pt.avgRir?.let {
                                    Text("Avg RIR ${String.format("%.1f", it)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VolumeAnalyticsTab(
    state: GymAppUiState,
    onSelectWeek: (Int) -> Unit
) {
    val vol = state.weeklyVolume
    val maxSets = (vol.muscleMetrics.maxOfOrNull { it.fractionalSets } ?: 1.0).coerceAtLeast(1.0)

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 14.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            SectionHeader("Weekly Volume & Balance", vol.weekLabel)
            if (state.availableVolumeWeeks.size > 1) {
                Spacer(Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(state.availableVolumeWeeks, key = { it }) { weekNum ->
                        FilterChip(
                            selected = state.selectedVolumeWeek == weekNum,
                            onClick = { onSelectWeek(weekNum) },
                            label = { Text("Week $weekNum") }
                        )
                    }
                }
            }
        }

        // Push vs Pull & Lower-Body Pattern Distribution
        item {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Push vs. Pull Balance", style = MaterialTheme.typography.titleMedium)
                    Text(vol.pushPullRatioText, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)

                    val totalPP = (vol.pushSets + vol.pullSets).coerceAtLeast(1)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(14.dp)
                            .clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        if (vol.pushSets > 0) {
                            Box(
                                modifier = Modifier
                                    .weight(vol.pushSets.toFloat() / totalPP)
                                    .fillMaxHeight()
                                    .background(MaterialTheme.colorScheme.tertiary)
                            )
                        }
                        if (vol.pullSets > 0) {
                            Box(
                                modifier = Modifier
                                    .weight(vol.pullSets.toFloat() / totalPP)
                                    .fillMaxHeight()
                                    .background(MaterialTheme.colorScheme.primary)
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Text("Push: ${vol.pushSets} sets", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                        Text("Pull: ${vol.pullSets} sets", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    Text("Lower-Body Pattern Distribution", style = MaterialTheme.typography.titleSmall)
                    if (vol.lowerPatternSets.isEmpty()) {
                        Text("No lower-body resistance sets logged in this window.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        vol.lowerPatternSets.forEach { (pattern, sets) ->
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(pattern.displayName, style = MaterialTheme.typography.bodySmall)
                                Text("$sets sets", style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily))
                            }
                        }
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    Text("Program Balance Notes", style = MaterialTheme.typography.titleSmall)
                    vol.balanceObservations.forEach { obs ->
                        Text("• $obs", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        // All 17 Muscle Groups Breakdown
        item {
            SectionHeader("Muscle-Group Map", "Direct primary sets shown separately from 0.5× indirect synergist sets")
        }

        items(vol.muscleMetrics, key = { it.muscle.name }) { m ->
            val directFraction = (m.directSets.toDouble() / maxSets).toFloat().coerceIn(0f, 1f)
            val indirectFraction = (m.fractionalIndirectSets / maxSets).toFloat().coerceIn(0f, (1f - directFraction).coerceAtLeast(0f))
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.small)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(m.muscle.displayName, style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "${m.directSets} direct • ${String.format("%.1f", m.fractionalSets)} total eq",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                            color = if (m.fractionalSets > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = if (m.indirectSets > 0) {
                            "+${m.indirectSets} indirect (${String.format("%.1f", m.fractionalIndirectSets)} eq @ 0.5×) • ${m.directFrequency}× direct / ${m.weeklyFrequency}× total wk"
                        } else {
                            "0 indirect • ${m.directFrequency}×/wk"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(50))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        if (directFraction > 0f) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(directFraction)
                                    .fillMaxHeight()
                                    .background(MaterialTheme.colorScheme.primary)
                            )
                        }
                        if (indirectFraction > 0f) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                            ) {
                                val remainingFrac = if (directFraction < 1f) (indirectFraction / (1f - directFraction)).coerceIn(0f, 1f) else 0f
                                if (remainingFrac > 0f) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(remainingFrac)
                                            .fillMaxHeight()
                                            .background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.7f))
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FitnessAnalyticsTab(state: GymAppUiState) {
    val f = state.fitnessAnalytics
    val p = state.profile

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 14.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            SectionHeader("Body & Endurance Trends", "Built strictly from logged measurements & cardio sessions")
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                MetricStatCard(
                    label = "Cardio Total",
                    value = "${f.totalCardioMinutes.toInt()} min",
                    detail = "${AnalyticsEngine.formatKg(f.totalCardioDistanceKm)} km logged",
                    modifier = Modifier.weight(1f)
                )
                MetricStatCard(
                    label = "Avg Run Pace",
                    value = f.averageRunPaceMinPerKm?.let { String.format("%.2f /km", it) } ?: "N/A",
                    detail = if (f.averageRunPaceMinPerKm == null) "Tag cardio as Running" else "Running logs only",
                    accentColor = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item { SimpleTrendChart("Body Weight Trend", "kg", f.weightPoints, MaterialTheme.colorScheme.primary) }
        item { SimpleTrendChart("Waist Circumference Trend", "cm", f.waistPoints, MaterialTheme.colorScheme.secondary) }
        item { SimpleTrendChart("Push-Up Progression (Goal: ${p.benchmarkPushUps}+)", "reps", f.pushUpPoints, MaterialTheme.colorScheme.tertiary) }
        item { SimpleTrendChart("Pull-Up Progression (Goal: ${p.benchmarkPullUps}+)", "reps", f.pullUpPoints, MaterialTheme.colorScheme.primary) }
        item { SimpleTrendChart("Bodyweight Squat Progression (Goal: ${p.benchmarkBodyweightSquats}+)", "reps", f.squatPoints, MaterialTheme.colorScheme.tertiary) }
        item { SimpleTrendChart("Plank Hold Progression (Goal: ${p.benchmarkPlankSec}s)", "sec", f.plankPoints, MaterialTheme.colorScheme.secondary) }
        item { SimpleTrendChart("1.6 km Run Time Trend (Goal: < ${AnalyticsEngine.formatDuration(p.benchmarkRun1600mSec)})", "min", f.run1600mPoints, MaterialTheme.colorScheme.primary) }
        item { SimpleTrendChart("5 km Run Time Trend (Goal: < ${AnalyticsEngine.formatDuration(p.benchmarkRun5kSec)})", "min", f.run5kPoints, MaterialTheme.colorScheme.secondary) }
    }
}
