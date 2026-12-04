package com.example.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.local.ExerciseEntity
import com.example.data.model.MovementPattern
import com.example.domain.AnalyticsEngine
import com.example.ui.GymAppUiState
import com.example.ui.GymViewModel
import com.example.ui.components.ExerciseInstructionSheet
import com.example.ui.components.SectionHeader

@Composable
fun ExerciseLibraryScreen(
    state: GymAppUiState,
    viewModel: GymViewModel
) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedPattern by remember { mutableStateOf<String?>(null) }
    var selectedExercise by remember { mutableStateOf<ExerciseEntity?>(null) }
    var substituteFor by remember { mutableStateOf<ExerciseEntity?>(null) }

    val availableEquipmentIds = remember(state.equipment) {
        state.equipment.filter { it.isAvailable }.map { it.id }.toSet()
    }

    val filtered = remember(state.exercises, searchQuery, selectedPattern) {
        state.exercises.filter { ex ->
            val matchesQuery = searchQuery.isBlank() ||
                ex.name.contains(searchQuery, ignoreCase = true) ||
                ex.primaryMusclesCsv.contains(searchQuery, ignoreCase = true) ||
                ex.equipmentCategory.contains(searchQuery, ignoreCase = true)
            val matchesPattern = selectedPattern == null || ex.movementPattern == selectedPattern
            matchesQuery && matchesPattern
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 14.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionHeader(
                title = "Exercise Library",
                subtitle = "${state.exercises.size} movement-mapped guides with setup, execution, cues & safety"
            )
        }

        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search exercise, muscle, or equipment") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().testTag("exercise_search_input")
            )
        }

        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(
                        selected = selectedPattern == null,
                        onClick = { selectedPattern = null },
                        label = { Text("All") }
                    )
                }
                items(MovementPattern.entries) { pattern ->
                    FilterChip(
                        selected = selectedPattern == pattern.name,
                        onClick = { selectedPattern = if (selectedPattern == pattern.name) null else pattern.name },
                        label = { Text(pattern.displayName) }
                    )
                }
            }
        }

        items(filtered, key = { it.id }) { ex ->
            val patternLabel = runCatching { MovementPattern.valueOf(ex.movementPattern).displayName }.getOrDefault(ex.movementPattern)
            val primaries = AnalyticsEngine.parseMuscles(ex.primaryMusclesCsv).joinToString(", ") { it.displayName }
            val eqAvailable = availableEquipmentIds.isEmpty() || ex.equipmentRequired in availableEquipmentIds

            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { selectedExercise = ex }
                    .testTag("library_exercise_${ex.id}")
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
                        Text(ex.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Text(
                                text = ex.equipmentCategory,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                    Text(patternLabel, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    Text(primaries, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

                    if (!eqAvailable) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(16.dp))
                            Text(
                                "Equipment marked unavailable in your gym inventory",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.tertiary
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { selectedExercise = ex }) { Text("Form Guide") }
                        TextButton(onClick = { substituteFor = ex }) {
                            Icon(Icons.Default.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Equivalents")
                        }
                    }
                }
            }
        }
    }

    selectedExercise?.let { ex ->
        ExerciseInstructionSheet(exercise = ex, onDismiss = { selectedExercise = null })
    }

    substituteFor?.let { ex ->
        val alts = remember(ex, state.equipment, state.profile) {
            viewModel.getSubstitutionSuggestions(ex)
        }
        AlertDialog(
            onDismissRequest = { substituteFor = null },
            title = { Text("Equivalents for ${ex.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (alts.isEmpty()) {
                        Text("No alternative exercises matched.")
                    } else {
                        alts.take(5).forEach { s ->
                            Surface(
                                shape = MaterialTheme.shapes.small,
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        substituteFor = null
                                        selectedExercise = s.exercise
                                    }
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text(s.exercise.name, style = MaterialTheme.typography.titleSmall)
                                    Text(s.matchReason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { substituteFor = null }) { Text("Close") } }
        )
    }
}
