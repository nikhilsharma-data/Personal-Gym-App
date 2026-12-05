package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.data.local.*
import com.example.data.model.CardioActivityType
import com.example.data.model.WorkoutStatus
import com.example.domain.*
import com.example.ui.GymAppUiState
import com.example.ui.GymViewModel
import com.example.ui.components.EvidencePill
import com.example.ui.components.ExerciseInstructionSheet
import com.example.ui.components.SafetyAlertBanner
import com.example.ui.theme.MonoFontFamily
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Composable
fun WorkoutLoggerScreen(
    state: GymAppUiState,
    viewModel: GymViewModel
) {
    val activeSession = state.activeSession
    var showReadinessDialog by remember { mutableStateOf(false) }
    var showWarmup by remember { mutableStateOf(false) }
    var showCooldown by remember { mutableStateOf(false) }
    var instructionExercise by remember { mutableStateOf<ExerciseEntity?>(null) }
    var replaceTarget by remember { mutableStateOf<ExerciseWithSets?>(null) }
    var skipTarget by remember { mutableStateOf<SessionExerciseEntity?>(null) }
    var showAddExerciseDialog by remember { mutableStateOf(false) }
    var showFinishDialog by remember { mutableStateOf(false) }
    var showSessionPicker by remember { mutableStateOf(false) }

    if (activeSession == null) {
        Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("No workout selected", style = MaterialTheme.typography.headlineSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { viewModel.createQuickSession("A") }, shape = RoundedCornerShape(14.dp)) { Text("Start Full Body A") }
                    OutlinedButton(onClick = { viewModel.createQuickSession("B") }, shape = RoundedCornerShape(14.dp)) { Text("Full Body B") }
                }
            }
        }
        return
    }

    val prepGuide = remember(activeSession.session.id, activeSession.exercises.size) {
        WarmupCooldownGenerator.generateForSession(activeSession)
    }
    val targetedMuscles = remember(activeSession.exercises) {
        activeSession.exercises
            .filter { !it.sessionExercise.isSkipped }
            .flatMap { AnalyticsEngine.parseMuscles(it.libraryExercise?.primaryMusclesCsv.orEmpty()) }
            .distinct()
    }
    val hasPainAlert = activeSession.exercises.any { it.sessionExercise.painSeverity >= 2 }
    val dateFmt = DateTimeFormatter.ofPattern("EEE, dd MMM")

    Column(modifier = Modifier.fillMaxSize()) {
        // Sleek Sticky Rest Timer Banner
        AnimatedVisibility(visible = state.restTimer.remainingSeconds > 0 || state.restTimer.isRunning) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    val progress = if (state.restTimer.totalSeconds > 0) {
                        (state.restTimer.remainingSeconds.toFloat() / state.restTimer.totalSeconds).coerceIn(0f, 1f)
                    } else 0f
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth().height(3.dp),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Rest • ${state.restTimer.exerciseName}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = AnalyticsEngine.formatDuration(state.restTimer.remainingSeconds),
                                style = MaterialTheme.typography.headlineMedium.copy(
                                    fontFamily = MonoFontFamily,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            FilledTonalButton(
                                onClick = { viewModel.adjustRestTimer(-15) },
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp),
                                modifier = Modifier.heightIn(min = 44.dp)
                            ) { Text("-15s") }
                            FilledTonalButton(
                                onClick = { viewModel.adjustRestTimer(15) },
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp),
                                modifier = Modifier.heightIn(min = 44.dp)
                            ) { Text("+15s") }
                            IconButton(
                                onClick = { viewModel.stopRestTimer() },
                                modifier = Modifier.size(44.dp)
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "Stop rest timer")
                            }
                        }
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 12.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Session Header Card
            item {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth()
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
                            verticalAlignment = Alignment.Top
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = activeSession.session.title,
                                    style = MaterialTheme.typography.headlineMedium
                                )
                                Text(
                                    text = "Week ${activeSession.session.weekNumber}  •  Session #${activeSession.session.sessionNumber}  •  ${LocalDate.ofEpochDay(activeSession.session.scheduledDateEpochDay).format(dateFmt)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            FilledTonalButton(
                                onClick = { showSessionPicker = true },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.heightIn(min = 44.dp).testTag("switch_session_button")
                            ) {
                                Text("Switch")
                            }
                        }

                        // Subtle autosave pill + muscle tags
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.secondary)
                            )
                            Text(
                                text = "Autosaving offline to device",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }

                        if (targetedMuscles.isNotEmpty()) {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(targetedMuscles) { m ->
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(MaterialTheme.colorScheme.surfaceVariant)
                                            .padding(horizontal = 10.dp, vertical = 5.dp)
                                    ) {
                                        Text(
                                            text = m.displayName,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = { showReadinessDialog = true },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("readiness_check_button")
                            ) {
                                Icon(Icons.Default.MonitorHeart, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Readiness")
                            }
                            OutlinedButton(
                                onClick = { viewModel.startRestTimer(90, "Rest Interval") },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("start_timer_button")
                            ) {
                                Icon(Icons.Default.Timer, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("90s Timer")
                            }
                        }
                    }
                }
            }

            if (hasPainAlert) {
                item {
                    SafetyAlertBanner(
                        message = "You logged moderate or sharp discomfort. Stop or modify the exercise right away — never push through sharp pain, dizziness, unusual weakness, or chest pain. Consult a healthcare professional if symptoms persist."
                    )
                }
            }

            // Dynamic Warm-Up Accordion
            item {
                PrepAccordionCard(
                    title = "Dynamic Warm-Up",
                    subtitle = "${prepGuide.warmupSteps.size} steps • ~8 min",
                    icon = Icons.Default.Whatshot,
                    expanded = showWarmup,
                    onToggle = { showWarmup = !showWarmup },
                    steps = prepGuide.warmupSteps,
                    footerNote = null
                )
            }

            // Exercise Logging Cards
            items(activeSession.exercises, key = { it.sessionExercise.id }) { item ->
                val progression = remember(
                    item.sessionExercise.exerciseId,
                    item.sessionExercise.equipmentUsed,
                    state.sessionsWithDetails,
                    state.readinessCheckIns
                ) {
                    viewModel.getProgressionRecommendation(item.sessionExercise.exerciseId, item.sessionExercise.equipmentUsed)
                }
                ExerciseLogCard(
                    item = item,
                    progression = progression,
                    onOpenInstructions = { item.libraryExercise?.let { instructionExercise = it } },
                    onAddSet = { viewModel.addSet(item.sessionExercise.id) },
                    onCopyPrevSet = { viewModel.copyPreviousSet(item.sessionExercise.id) },
                    onCopyPrevWorkout = {
                        viewModel.copyPreviousWorkoutExercise(
                            item.sessionExercise.id,
                            activeSession.session.id,
                            item.sessionExercise.exerciseId
                        )
                    },
                    onUpdateSet = { updatedSet, triggerTimer ->
                        viewModel.updateSet(
                            set = updatedSet,
                            startTimerOnComplete = triggerTimer,
                            restSeconds = item.sessionExercise.defaultRestSeconds,
                            exerciseName = item.sessionExercise.exerciseNameSnapshot
                        )
                    },
                    onRemoveSet = { setId -> viewModel.removeSet(setId, item.sessionExercise.id) },
                    onUpdateExercise = { viewModel.updateSessionExercise(it) },
                    onReplace = { replaceTarget = item },
                    onSkip = { skipTarget = item.sessionExercise }
                )
            }

            item {
                OutlinedButton(
                    onClick = { showAddExerciseDialog = true },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp)
                        .testTag("add_exercise_to_workout")
                ) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Add Exercise")
                }
            }

            // Cool-Down Accordion
            item {
                PrepAccordionCard(
                    title = "Cool-Down & Recovery",
                    subtitle = "${prepGuide.cooldownSteps.size} steps • optional",
                    icon = Icons.Default.SelfImprovement,
                    expanded = showCooldown,
                    onToggle = { showCooldown = !showCooldown },
                    steps = prepGuide.cooldownSteps,
                    footerNote = prepGuide.cooldownEvidenceNote
                )
            }

            // Finish Workout Button
            item {
                Button(
                    onClick = { showFinishDialog = true },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .testTag("complete_workout_button")
                ) {
                    Icon(Icons.Default.CheckCircle, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (activeSession.session.status == WorkoutStatus.COMPLETED.name) {
                            "Save Historical Edits"
                        } else {
                            "Finish & Save Workout"
                        },
                        style = MaterialTheme.typography.titleMedium
                    )
                }
            }
        }
    }

    instructionExercise?.let { ex ->
        ExerciseInstructionSheet(exercise = ex, onDismiss = { instructionExercise = null })
    }

    replaceTarget?.let { target ->
        val currentLib = target.libraryExercise
        val suggestions = remember(currentLib, state.equipment, state.profile) {
            if (currentLib != null) viewModel.getSubstitutionSuggestions(currentLib)
            else emptyList()
        }
        AlertDialog(
            onDismissRequest = { replaceTarget = null },
            title = { Text("Swap ${target.sessionExercise.exerciseNameSnapshot}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Strictly matched by movement pattern, available equipment & exercise restrictions:",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (suggestions.isEmpty()) {
                        Text(
                            text = "No compatible same-pattern alternatives available under your current restrictions.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    } else {
                        suggestions.take(6).forEach { s ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        viewModel.replaceExercise(target.sessionExercise, s.exercise)
                                        replaceTarget = null
                                    }
                            ) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(s.exercise.name, style = MaterialTheme.typography.titleSmall)
                                    Text(s.matchReason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { replaceTarget = null }) { Text("Close") } }
        )
    }

    skipTarget?.let { target ->
        var reason by remember { mutableStateOf(target.skipReason) }
        AlertDialog(
            onDismissRequest = { skipTarget = null },
            title = { Text("Skip ${target.exerciseNameSnapshot}") },
            text = {
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it },
                    label = { Text("Reason (e.g., machine occupied, mild fatigue)") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.updateSessionExercise(target.copy(isSkipped = true, skipReason = reason.ifBlank { "Skipped" }))
                    skipTarget = null
                }) { Text("Skip Exercise") }
            },
            dismissButton = { TextButton(onClick = { skipTarget = null }) { Text("Cancel") } }
        )
    }

    if (showReadinessDialog) {
        ReadinessCheckDialog(
            sessionId = activeSession.session.id,
            onSave = { checkIn, reduceVolume, reschedule ->
                viewModel.saveReadiness(checkIn)
                if (reduceVolume) viewModel.applyReducedVolume(activeSession.session.id)
                if (reschedule) {
                    viewModel.rescheduleSession(
                        activeSession.session.id,
                        LocalDate.ofEpochDay(activeSession.session.scheduledDateEpochDay).plusDays(1)
                    )
                }
                showReadinessDialog = false
            },
            onDismiss = { showReadinessDialog = false }
        )
    }

    if (showAddExerciseDialog) {
        AlertDialog(
            onDismissRequest = { showAddExerciseDialog = false },
            title = { Text("Add Exercise") },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(state.exercises, key = { it.id }) { ex ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    viewModel.addExerciseToSession(activeSession.session.id, ex)
                                    showAddExerciseDialog = false
                                }
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(ex.name, style = MaterialTheme.typography.titleSmall)
                                Text(ex.equipmentCategory, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showAddExerciseDialog = false }) { Text("Close") } }
        )
    }

    if (showSessionPicker) {
        AlertDialog(
            onDismissRequest = { showSessionPicker = false },
            title = { Text("Choose Workout Session") },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(state.sessionsWithDetails, key = { it.session.id }) { swd ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (swd.session.id == activeSession.session.id) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    viewModel.openSessionForEditing(swd.session.id)
                                    showSessionPicker = false
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text("S${swd.session.sessionNumber} • ${swd.session.title}", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "${LocalDate.ofEpochDay(swd.session.scheduledDateEpochDay)} • ${swd.session.status}",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                                Text("Wk ${swd.session.weekNumber}", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSessionPicker = false }) { Text("Close") } }
        )
    }

    if (showFinishDialog) {
        var durationStr by remember { mutableStateOf((activeSession.session.durationMinutes ?: 55).toString()) }
        var sessionNotes by remember { mutableStateOf(activeSession.session.notes) }
        AlertDialog(
            onDismissRequest = { showFinishDialog = false },
            title = { Text("Finish ${activeSession.session.title}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = durationStr,
                        onValueChange = { durationStr = it.filter { c -> c.isDigit() } },
                        label = { Text("Duration (minutes)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = sessionNotes,
                        onValueChange = { sessionNotes = it },
                        label = { Text("Session notes") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.completeActiveSession(
                            sessionId = activeSession.session.id,
                            durationOverrideMin = durationStr.toIntOrNull(),
                            notes = sessionNotes
                        )
                        showFinishDialog = false
                    },
                    modifier = Modifier.testTag("confirm_complete_workout")
                ) { Text("Save Workout") }
            },
            dismissButton = { TextButton(onClick = { showFinishDialog = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun ExerciseLogCard(
    item: ExerciseWithSets,
    progression: ProgressionRecommendation,
    onOpenInstructions: () -> Unit,
    onAddSet: () -> Unit,
    onCopyPrevSet: () -> Unit,
    onCopyPrevWorkout: () -> Unit,
    onUpdateSet: (WorkoutSetEntity, Boolean) -> Unit,
    onRemoveSet: (Long) -> Unit,
    onUpdateExercise: (SessionExerciseEntity) -> Unit,
    onReplace: () -> Unit,
    onSkip: () -> Unit
) {
    val se = item.sessionExercise
    val isTimeBased = item.libraryExercise?.isTimeBased == true
    val useMinutesForDuration = ExerciseDurationUnits.usesMinutesForDuration(item.libraryExercise)
    var showMeta by remember { mutableStateOf(false) }
    var showProgression by remember { mutableStateOf(false) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp
    ) {
        Column(
            modifier = Modifier
                .border(
                    width = 1.dp,
                    color = if (se.isCompleted) MaterialTheme.colorScheme.secondary.copy(alpha = 0.6f) else MaterialTheme.colorScheme.outlineVariant,
                    shape = MaterialTheme.shapes.medium
                )
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Crisp Header Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = se.exerciseNameSnapshot,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (se.isCompleted) {
                            Icon(Icons.Default.CheckCircle, contentDescription = "Done", tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(18.dp))
                        }
                    }
                    Text(
                        text = "${se.equipmentUsed}  •  ${se.targetSets} × ${se.targetRepMin}–${se.targetRepMax}${ExerciseDurationUnits.targetRangeSuffix(item.libraryExercise)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!se.replacedFromExerciseName.isNullOrBlank()) {
                        Text(
                            text = "Swapped from ${se.replacedFromExerciseName}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                IconButton(
                    onClick = onOpenInstructions,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f))
                        .testTag("form_guide_${se.id}")
                ) {
                    Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = "Form instructions", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                }
            }

            if (se.isSkipped) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Skipped: ${se.skipReason}", style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { onUpdateExercise(se.copy(isSkipped = false, skipReason = "")) }) {
                            Text("Restore")
                        }
                    }
                }
                return@Column
            }

            // Sleek Progression Tip Pill
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                    .clickable { showProgression = !showProgression }
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = progression.signal.displayName,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Icon(
                        if (showProgression) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = "Toggle progression note",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
                AnimatedVisibility(visible = showProgression) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(progression.recommendation, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                        Text(progression.observed, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        EvidencePill(progression.evidenceBasis)
                    }
                }
            }

            if (useMinutesForDuration && item.sets.isNotEmpty()) {
                val selectedActivity = CardioActivityType.fromNameOrNull(item.sets.first().cardioActivityType)
                    ?: CardioActivityType.OTHER
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Activity Type (only Running counts toward Avg Run Pace)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(CardioActivityType.entries) { type ->
                            FilterChip(
                                selected = selectedActivity == type,
                                onClick = {
                                    item.sets.forEach { set ->
                                        onUpdateSet(set.copy(cardioActivityType = type.name), false)
                                    }
                                },
                                label = { Text(type.displayName) },
                                modifier = Modifier.testTag("cardio_type_${se.id}_${type.name.lowercase()}")
                            )
                        }
                    }
                }
            }

            // Clean Tabular Column Headers (Hevy/Strong style — zero clutter!)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("SET", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.width(30.dp))
                if (!isTimeBased) {
                    Text("KG", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.weight(1.2f))
                    Text("REPS", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                    Text("RIR", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.weight(0.85f))
                } else if (useMinutesForDuration) {
                    Text("MIN", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.weight(1.5f))
                    Text("KM", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.weight(1.2f))
                } else {
                    Text("SEC", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.weight(1.5f))
                    Text("KG", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.weight(1.2f))
                }
                Spacer(Modifier.width(78.dp))
            }

            // Clean Pill Set Rows
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item.sets.forEach { set ->
                    TabularSetRow(
                        set = set,
                        isTimeBased = isTimeBased,
                        useMinutesForDuration = useMinutesForDuration,
                        onChange = { updated, startTimer -> onUpdateSet(updated, startTimer) },
                        onRemove = { onRemoveSet(set.id) }
                    )
                }
            }

            // Clean Action Buttons Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = onAddSet,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 44.dp).testTag("add_set_${se.id}")
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Set")
                }
                OutlinedButton(
                    onClick = onCopyPrevSet,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 44.dp)
                ) {
                    Text("Copy", maxLines = 1)
                }
                OutlinedButton(
                    onClick = onCopyPrevWorkout,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 44.dp)
                ) {
                    Text("Prev", maxLines = 1)
                }
            }

            // Secondary Exercise Controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = se.isCompleted,
                    onClick = { onUpdateExercise(se.copy(isCompleted = !se.isCompleted)) },
                    label = { Text(if (se.isCompleted) "Completed" else "Mark Done") },
                    leadingIcon = {
                        Icon(
                            if (se.isCompleted) Icons.Default.Check else Icons.Default.RadioButtonUnchecked,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                )
                Row {
                    TextButton(onClick = onReplace) { Text("Swap") }
                    TextButton(onClick = onSkip) { Text("Skip") }
                    TextButton(onClick = { showMeta = !showMeta }) { Text("Notes") }
                }
            }

            // Collapsible Notes, Machine & Pain Check
            AnimatedVisibility(visible = showMeta) {
                var notesText by remember(se.id) { mutableStateOf(se.notes) }
                var painText by remember(se.id) { mutableStateOf(se.painOrDiscomfort) }
                var equipText by remember(se.id) { mutableStateOf(se.equipmentUsed) }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = equipText,
                        onValueChange = {
                            equipText = it
                            onUpdateExercise(se.copy(equipmentUsed = it))
                        },
                        label = { Text("Machine / Equipment") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text("Pain or Discomfort", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(0 to "None", 1 to "Mild", 2 to "Mod.", 3 to "Sharp").forEach { (lvl, lbl) ->
                            FilterChip(
                                selected = se.painSeverity == lvl,
                                onClick = { onUpdateExercise(se.copy(painSeverity = lvl)) },
                                label = { Text(lbl) }
                            )
                        }
                    }

                    if (se.painSeverity > 0) {
                        OutlinedTextField(
                            value = painText,
                            onValueChange = {
                                painText = it
                                onUpdateExercise(se.copy(painOrDiscomfort = it))
                            },
                            label = { Text("Describe location / sensation") },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    OutlinedTextField(
                        value = notesText,
                        onValueChange = {
                            notesText = it
                            onUpdateExercise(se.copy(notes = it))
                        },
                        label = { Text("Exercise notes (seat setting, cues)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
private fun TabularSetRow(
    set: WorkoutSetEntity,
    isTimeBased: Boolean,
    useMinutesForDuration: Boolean,
    onChange: (WorkoutSetEntity, Boolean) -> Unit,
    onRemove: () -> Unit
) {
    var weightText by remember(set.id, set.weightKg) {
        mutableStateOf(set.weightKg?.let { AnalyticsEngine.formatKg(it) } ?: "")
    }
    var repsText by remember(set.id, set.reps, set.durationSeconds, isTimeBased, useMinutesForDuration) {
        mutableStateOf(
            if (isTimeBased) {
                ExerciseDurationUnits.displayDurationInput(set.durationSeconds, useMinutesForDuration)
            } else {
                set.reps?.toString() ?: ""
            }
        )
    }
    var rirText by remember(set.id, set.rir) {
        mutableStateOf(set.rir?.toString() ?: "")
    }

    val rowBg = if (set.isCompleted) {
        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f)
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(rowBg)
            .padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "${set.setNumber}",
            style = MaterialTheme.typography.titleSmall.copy(fontFamily = MonoFontFamily),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(26.dp)
        )

        if (!isTimeBased) {
            CompactNumberPill(
                value = weightText,
                placeholder = "—",
                keyboardType = KeyboardType.Decimal,
                onValueChange = { input ->
                    val cleaned = input.filter { it.isDigit() || it == '.' }
                    weightText = cleaned
                    onChange(set.copy(weightKg = cleaned.toDoubleOrNull()), false)
                },
                modifier = Modifier.weight(1.2f)
            )
            CompactNumberPill(
                value = repsText,
                placeholder = "0",
                keyboardType = KeyboardType.Number,
                onValueChange = { input ->
                    val cleaned = input.filter { it.isDigit() }
                    repsText = cleaned
                    onChange(set.copy(reps = cleaned.toIntOrNull()), false)
                },
                modifier = Modifier.weight(1f)
            )
            CompactNumberPill(
                value = rirText,
                placeholder = "—",
                keyboardType = KeyboardType.Number,
                onValueChange = { input ->
                    val cleaned = input.filter { it.isDigit() }
                    rirText = cleaned
                    onChange(set.copy(rir = cleaned.toIntOrNull()?.coerceIn(0, 10)), false)
                },
                modifier = Modifier.weight(0.85f)
            )
        } else {
            CompactNumberPill(
                value = repsText,
                placeholder = if (useMinutesForDuration) "min" else "sec",
                keyboardType = KeyboardType.Number,
                onValueChange = { input ->
                    val cleaned = input.filter { it.isDigit() }
                    repsText = cleaned
                    val sec = ExerciseDurationUnits.parseDurationInputToSeconds(cleaned, useMinutesForDuration)
                    onChange(set.copy(durationSeconds = sec), false)
                },
                modifier = Modifier.weight(1.5f)
            )
            if (useMinutesForDuration) {
                var distText by remember(set.id, set.distanceKm) {
                    mutableStateOf(set.distanceKm?.let { AnalyticsEngine.formatKg(it) } ?: "")
                }
                CompactNumberPill(
                    value = distText,
                    placeholder = "—",
                    keyboardType = KeyboardType.Decimal,
                    onValueChange = { input ->
                        val cleaned = input.filter { it.isDigit() || it == '.' }
                        distText = cleaned
                        onChange(set.copy(distanceKm = cleaned.toDoubleOrNull()), false)
                    },
                    modifier = Modifier.weight(1.2f)
                )
            } else {
                CompactNumberPill(
                    value = weightText,
                    placeholder = "—",
                    keyboardType = KeyboardType.Decimal,
                    onValueChange = { input ->
                        val cleaned = input.filter { it.isDigit() || it == '.' }
                        weightText = cleaned
                        onChange(set.copy(weightKg = cleaned.toDoubleOrNull()), false)
                    },
                    modifier = Modifier.weight(1.2f)
                )
            }
        }

        // Large 44dp circular check toggle
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(
                    if (set.isCompleted) MaterialTheme.colorScheme.secondary
                    else MaterialTheme.colorScheme.surface
                )
                .border(
                    width = 1.dp,
                    color = if (set.isCompleted) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outline,
                    shape = RoundedCornerShape(10.dp)
                )
                .clickable { onChange(set.copy(isCompleted = !set.isCompleted), !set.isCompleted) },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = if (set.isCompleted) "Set completed" else "Mark set complete",
                tint = if (set.isCompleted) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }

        IconButton(
            onClick = onRemove,
            modifier = Modifier.size(34.dp)
        ) {
            Icon(
                Icons.Default.Close,
                contentDescription = "Remove set",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
private fun CompactNumberPill(
    value: String,
    placeholder: String,
    keyboardType: KeyboardType,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .height(42.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp))
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        if (value.isEmpty()) {
            Text(
                text = placeholder,
                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = MonoFontFamily),
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                textAlign = TextAlign.Center
            )
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
            textStyle = MaterialTheme.typography.titleSmall.copy(
                fontFamily = MonoFontFamily,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            ),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun PrepAccordionCard(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    expanded: Boolean,
    onToggle: () -> Unit,
    steps: List<WarmupCooldownStep>,
    footerNote: String?
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
                .clickable(onClick = onToggle)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.tertiary.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(18.dp))
                    }
                    Column {
                        Text(title, style = MaterialTheme.typography.titleMedium)
                        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = "Toggle")
            }

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    steps.forEach { st ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(st.title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                                Text(st.durationOrReps, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            }
                            Text(st.instructions, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                            Text("Prepares: ${st.preparesFor}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (!footerNote.isNullOrBlank()) {
                        Text(footerNote, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun ReadinessCheckDialog(
    sessionId: Long,
    onSave: (ReadinessCheckInEntity, Boolean, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var energy by remember { mutableFloatStateOf(7f) }
    var sleepHours by remember { mutableStateOf("7.5") }
    var sleepQuality by remember { mutableFloatStateOf(7f) }
    var soreness by remember { mutableFloatStateOf(3f) }
    var stress by remember { mutableFloatStateOf(4f) }
    var motivation by remember { mutableFloatStateOf(7f) }
    var pain by remember { mutableStateOf("") }
    var redFlag by remember { mutableStateOf(false) }

    val lowReadiness = energy <= 4f || (sleepHours.toDoubleOrNull() ?: 7.0) < 6.0 || soreness >= 8f || stress >= 8f

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pre-Workout Readiness") },
        text = {
            LazyColumn(modifier = Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    Text(
                        "Quick context check — never auto-cancels your session or acts as medical advice.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                item { SliderField("Energy", energy, 1f..10f) { energy = it } }
                item {
                    OutlinedTextField(
                        value = sleepHours,
                        onValueChange = { sleepHours = it.filter { c -> c.isDigit() || c == '.' } },
                        label = { Text("Sleep (hours)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                item { SliderField("Sleep Quality", sleepQuality, 1f..10f) { sleepQuality = it } }
                item { SliderField("Soreness", soreness, 1f..10f) { soreness = it } }
                item { SliderField("Stress", stress, 1f..10f) { stress = it } }
                item { SliderField("Motivation", motivation, 1f..10f) { motivation = it } }
                item {
                    OutlinedTextField(
                        value = pain,
                        onValueChange = { pain = it },
                        label = { Text("Pain or discomfort (optional)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = redFlag, onCheckedChange = { redFlag = it })
                        Text("Sharp pain, dizziness, chest pain, or unusual weakness", style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (redFlag) {
                    item {
                        SafetyAlertBanner("Stop strenuous training and seek medical evaluation for chest pain, dizziness, unusual weakness, or sharp worsening pain.")
                    }
                } else if (lowReadiness) {
                    item {
                        Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.tertiaryContainer) {
                            Text(
                                text = "Readiness is lower today. Consider trimming 1 set per exercise or training lighter.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (lowReadiness && !redFlag) {
                    OutlinedButton(onClick = {
                        onSave(
                            ReadinessCheckInEntity(
                                sessionId = sessionId,
                                dateEpochDay = LocalDate.now().toEpochDay(),
                                energyLevel = energy.toInt(),
                                sleepHours = sleepHours.toDoubleOrNull() ?: 7.0,
                                sleepQuality = sleepQuality.toInt(),
                                muscleSoreness = soreness.toInt(),
                                stressLevel = stress.toInt(),
                                painOrDiscomfort = pain,
                                hasRedFlagSymptoms = redFlag,
                                motivationLevel = motivation.toInt()
                            ),
                            true,
                            false
                        )
                    }) { Text("Lighter Session") }
                }
                Button(onClick = {
                    onSave(
                        ReadinessCheckInEntity(
                            sessionId = sessionId,
                            dateEpochDay = LocalDate.now().toEpochDay(),
                            energyLevel = energy.toInt(),
                            sleepHours = sleepHours.toDoubleOrNull() ?: 7.0,
                            sleepQuality = sleepQuality.toInt(),
                            muscleSoreness = soreness.toInt(),
                            stressLevel = stress.toInt(),
                            painOrDiscomfort = pain,
                            hasRedFlagSymptoms = redFlag,
                            motivationLevel = motivation.toInt()
                        ),
                        false,
                        redFlag
                    )
                }) { Text(if (redFlag) "Reschedule" else "Save") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun SliderField(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text("${value.toInt()}/10", style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily), color = MaterialTheme.colorScheme.primary)
        }
        Slider(value = value, onValueChange = onChange, valueRange = range, steps = 8)
    }
}
