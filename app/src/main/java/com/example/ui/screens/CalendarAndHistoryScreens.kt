package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EditCalendar
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.data.model.CardioActivityType
import com.example.data.model.WorkoutStatus
import com.example.domain.AnalyticsEngine
import com.example.domain.SessionWithDetails
import com.example.ui.GymAppUiState
import com.example.ui.GymViewModel
import com.example.ui.components.SectionHeader
import com.example.ui.theme.MonoFontFamily
import java.time.Clock
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

internal fun currentCalendarMonth(clock: Clock = Clock.systemDefaultZone()): YearMonth = YearMonth.now(clock)

internal fun currentCalendarDate(clock: Clock = Clock.systemDefaultZone()): LocalDate = LocalDate.now(clock)

@Composable
fun WorkoutCalendarScreen(
    state: GymAppUiState,
    viewModel: GymViewModel,
    onOpenSession: (Long) -> Unit,
    clock: Clock = Clock.systemDefaultZone()
) {
    var displayedMonth by remember { mutableStateOf(currentCalendarMonth(clock)) }
    var selectedDate by remember { mutableStateOf(currentCalendarDate(clock)) }
    var rescheduleTarget by remember { mutableStateOf<SessionWithDetails?>(null) }

    val sessionsByDate = remember(state.sessionsWithDetails) {
        state.sessionsWithDetails.groupBy { LocalDate.ofEpochDay(it.session.scheduledDateEpochDay) }
    }
    val selectedDaySessions = sessionsByDate[selectedDate].orEmpty()

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 14.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            SectionHeader("Workout Calendar", "Tap any day to inspect, open, or reschedule sessions")
        }

        // Month Header + Grid
        item {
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
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { displayedMonth = displayedMonth.minusMonths(1) }, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous month")
                        }
                        Text(
                            text = displayedMonth.format(DateTimeFormatter.ofPattern("MMMM yyyy")),
                            style = MaterialTheme.typography.titleLarge
                        )
                        IconButton(onClick = { displayedMonth = displayedMonth.plusMonths(1) }, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next month")
                        }
                    }

                    Row(modifier = Modifier.fillMaxWidth()) {
                        listOf("M", "T", "W", "T", "F", "S", "S").forEach { d ->
                            Text(
                                text = d,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    val firstOfMonth = displayedMonth.atDay(1)
                    val leadingEmpty = firstOfMonth.dayOfWeek.value - 1 // Monday = 0
                    val daysInMonth = displayedMonth.lengthOfMonth()
                    val totalCells = leadingEmpty + daysInMonth
                    val rows = (totalCells + 6) / 7

                    for (r in 0 until rows) {
                        Row(modifier = Modifier.fillMaxWidth()) {
                            for (c in 0..6) {
                                val cellIdx = r * 7 + c
                                val dayNum = cellIdx - leadingEmpty + 1
                                if (dayNum !in 1..daysInMonth) {
                                    Spacer(modifier = Modifier.weight(1f).height(48.dp))
                                } else {
                                    val cellDate = displayedMonth.atDay(dayNum)
                                    val daySessions = sessionsByDate[cellDate].orEmpty()
                                    val isSelected = cellDate == selectedDate
                                    val dotColor = when {
                                        daySessions.any { it.session.status == WorkoutStatus.COMPLETED.name } -> MaterialTheme.colorScheme.primary
                                        daySessions.any { it.session.status == WorkoutStatus.IN_PROGRESS.name } -> MaterialTheme.colorScheme.tertiary
                                        daySessions.isNotEmpty() -> MaterialTheme.colorScheme.secondary
                                        else -> null
                                    }

                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .clip(MaterialTheme.shapes.small)
                                            .background(if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface)
                                            .clickable { selectedDate = cellDate },
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center
                                    ) {
                                        Text(
                                            text = "$dayNum",
                                            style = MaterialTheme.typography.bodyMedium.copy(
                                                fontFamily = MonoFontFamily,
                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                            ),
                                            color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                                        )
                                        if (dotColor != null) {
                                            Box(
                                                modifier = Modifier
                                                    .padding(top = 3.dp)
                                                    .size(7.dp)
                                                    .clip(CircleShape)
                                                    .background(dotColor)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(top = 4.dp)) {
                        LegendDot("Completed", MaterialTheme.colorScheme.primary)
                        LegendDot("In Progress", MaterialTheme.colorScheme.tertiary)
                        LegendDot("Planned", MaterialTheme.colorScheme.secondary)
                    }
                }
            }
        }

        item {
            Text(
                text = "Selected: ${selectedDate.format(DateTimeFormatter.ofPattern("EEEE, dd MMM yyyy"))}",
                style = MaterialTheme.typography.titleMedium
            )
        }

        if (selectedDaySessions.isEmpty()) {
            item {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Recovery / Rest Day", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "No strength session scheduled for this date. Optional light walking or mobility supports recovery between Full Body sessions.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(selectedDaySessions, key = { it.session.id }) { swd ->
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
                            .padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Session ${swd.session.sessionNumber} — ${swd.session.title}", style = MaterialTheme.typography.titleSmall)
                            Text("Week ${swd.session.weekNumber} • ${swd.session.status} • ${swd.exercises.size} exercises", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Row {
                            IconButton(onClick = { rescheduleTarget = swd }, modifier = Modifier.size(48.dp)) {
                                Icon(Icons.Default.EditCalendar, contentDescription = "Reschedule")
                            }
                            Button(onClick = { onOpenSession(swd.session.id) }, modifier = Modifier.heightIn(min = 48.dp)) {
                                Text("Open")
                            }
                        }
                    }
                }
            }
        }
    }

    rescheduleTarget?.let { target ->
        val cur = LocalDate.ofEpochDay(target.session.scheduledDateEpochDay)
        var offset by remember { mutableIntStateOf(1) }
        AlertDialog(
            onDismissRequest = { rescheduleTarget = null },
            title = { Text("Reschedule ${target.session.title}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Move from $cur to ${cur.plusDays(offset.toLong())}")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { offset -= 1 }) { Text("-1d") }
                        OutlinedButton(onClick = { offset += 1 }) { Text("+1d") }
                        OutlinedButton(onClick = { offset += 2 }) { Text("+2d") }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.rescheduleSession(target.session.id, cur.plusDays(offset.toLong()))
                    rescheduleTarget = null
                }) { Text("Confirm") }
            },
            dismissButton = { TextButton(onClick = { rescheduleTarget = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun LegendDot(label: String, color: androidx.compose.ui.graphics.Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun WorkoutHistoryScreen(
    state: GymAppUiState,
    onEditSession: (Long) -> Unit
) {
    val completed = state.completedSessions
    val dateFmt = DateTimeFormatter.ofPattern("dd MMMM yyyy")

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 14.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            SectionHeader(
                title = "Workout History",
                subtitle = "${completed.size} completed session(s) • Missing historical weights shown honestly as 'Not recorded'"
            )
        }

        if (completed.isEmpty()) {
            item {
                Text(
                    "Not enough data yet. Complete a workout to build your training log.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(completed, key = { it.session.id }) { swd ->
                val summary = remember(swd, state.sessionsWithDetails) {
                    AnalyticsEngine.computeWorkoutSummary(swd, state.sessionsWithDetails)
                }
                val dateStr = LocalDate.ofEpochDay(swd.session.scheduledDateEpochDay).format(dateFmt)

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
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Session ${swd.session.sessionNumber} — ${swd.session.title}", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "$dateStr • ${summary.durationMinutes ?: "—"} min • ${summary.setsCompleted} sets • ${summary.completionRatePercent}% complete",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            OutlinedButton(
                                onClick = { onEditSession(swd.session.id) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Edit")
                            }
                        }

                        Text(
                            text = "Volume: ${summary.recordedVolumeKg?.let { "${AnalyticsEngine.formatKg(it)} kg" } ?: "Not recorded"} • Avg RIR: ${summary.avgRir?.let { String.format("%.1f", it) } ?: "Not logged"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(summary.comparisonWithPrevious, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

                        HorizontalDivider()

                        swd.exercises.forEach { ex ->
                            if (ex.sessionExercise.isSkipped) {
                                Text(
                                    "• ${ex.sessionExercise.exerciseNameSnapshot}: Skipped (${ex.sessionExercise.skipReason})",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                val setStr = ex.sets.filter { !it.isWarmup }.joinToString(" | ") { s ->
                                    if (s.durationSeconds != null && s.reps == null) {
                                        val act = CardioActivityType.fromNameOrNull(s.cardioActivityType)?.displayName
                                        val dist = s.distanceKm?.let { " • ${AnalyticsEngine.formatKg(it)} km" } ?: ""
                                        val prefix = if (act != null) "$act: " else ""
                                        "$prefix${AnalyticsEngine.formatDuration(s.durationSeconds)}$dist"
                                    } else {
                                        val w = s.weightKg?.let { "${AnalyticsEngine.formatKg(it)} kg" } ?: "Not recorded"
                                        val r = "${s.reps ?: 0} reps"
                                        val perSide = if (ex.libraryExercise?.isPerSide == true) "/side" else ""
                                        val rir = s.rir?.let { " @RIR $it" } ?: ""
                                        "$w × $r$perSide$rir"
                                    }
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(ex.sessionExercise.exerciseNameSnapshot, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        setStr,
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        if (swd.session.notes.isNotBlank()) {
                            Text("Notes: ${swd.session.notes}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                        }
                    }
                }
            }
        }
    }
}
