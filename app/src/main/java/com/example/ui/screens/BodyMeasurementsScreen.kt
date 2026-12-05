package com.example.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.local.BodyMeasurementEntity
import com.example.data.model.CardioActivityType
import com.example.domain.AnalyticsEngine
import com.example.ui.GymAppUiState
import com.example.ui.GymViewModel
import com.example.ui.components.SectionHeader
import com.example.ui.theme.MonoFontFamily
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Composable
fun BodyMeasurementsScreen(
    state: GymAppUiState,
    viewModel: GymViewModel
) {
    var showLogDialog by remember { mutableStateOf(false) }
    val f = state.fitnessAnalytics
    val p = state.profile
    val dateFmt = DateTimeFormatter.ofPattern("dd MMM yyyy")

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 14.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            SectionHeader(
                title = "Body & Fitness Benchmarks",
                subtitle = "Track body weight, waist circumference & personal capability targets",
                action = {
                    Button(
                        onClick = { showLogDialog = true },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("log_measurement_button")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Log Entry")
                    }
                }
            )
        }

        // Personal Fitness Benchmarks Tracker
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
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("Target Fitness Benchmarks", style = MaterialTheme.typography.titleMedium)

                    BenchmarkRow(
                        label = "1.6 km Run (Goal: < ${AnalyticsEngine.formatDuration(p.benchmarkRun1600mSec)})",
                        currentText = f.latestRun1600mSec?.let { AnalyticsEngine.formatDuration(it) } ?: "Not tested yet",
                        progress = f.latestRun1600mSec?.let { (p.benchmarkRun1600mSec.toFloat() / it.coerceAtLeast(1)).coerceIn(0f, 1f) } ?: 0f
                    )
                    BenchmarkRow(
                        label = "5 km Run (Goal: < ${AnalyticsEngine.formatDuration(p.benchmarkRun5kSec)})",
                        currentText = f.latestRun5kSec?.let { AnalyticsEngine.formatDuration(it) } ?: "Not tested yet",
                        progress = f.latestRun5kSec?.let { (p.benchmarkRun5kSec.toFloat() / it.coerceAtLeast(1)).coerceIn(0f, 1f) } ?: 0f
                    )
                    BenchmarkRow(
                        label = "Push-Ups (Goal: ${p.benchmarkPushUps}+ reps)",
                        currentText = f.latestPushUps?.let { "$it reps" } ?: "Not tested yet",
                        progress = ((f.latestPushUps ?: 0).toFloat() / p.benchmarkPushUps.coerceAtLeast(1)).coerceIn(0f, 1f)
                    )
                    BenchmarkRow(
                        label = "Pull-Ups (Goal: ${p.benchmarkPullUps}+ reps)",
                        currentText = f.latestPullUps?.let { "$it reps" } ?: "Not tested yet",
                        progress = ((f.latestPullUps ?: 0).toFloat() / p.benchmarkPullUps.coerceAtLeast(1)).coerceIn(0f, 1f)
                    )
                    BenchmarkRow(
                        label = "Bodyweight Squats (Goal: ${p.benchmarkBodyweightSquats}+ reps)",
                        currentText = f.latestSquats?.let { "$it reps" } ?: "Not tested yet",
                        progress = ((f.latestSquats ?: 0).toFloat() / p.benchmarkBodyweightSquats.coerceAtLeast(1)).coerceIn(0f, 1f)
                    )
                    BenchmarkRow(
                        label = "Front Plank (Goal: ${p.benchmarkPlankSec}s)",
                        currentText = f.latestPlankSec?.let { "${it}s" } ?: "Not tested yet",
                        progress = ((f.latestPlankSec ?: 0).toFloat() / p.benchmarkPlankSec.coerceAtLeast(1)).coerceIn(0f, 1f)
                    )
                }
            }
        }

        item {
            SectionHeader("Measurement History", "${state.measurements.size} logged record(s)")
        }

        items(state.measurements, key = { it.id }) { m ->
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.small)
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(LocalDate.ofEpochDay(m.dateEpochDay).format(dateFmt), style = MaterialTheme.typography.titleSmall)
                        val metrics = buildList {
                            m.weightKg?.let { add("Weight: ${AnalyticsEngine.formatKg(it)} kg") }
                            m.waistCm?.let { add("Waist: ${AnalyticsEngine.formatKg(it)} cm") }
                            m.maxPushUps?.let { add("Push-ups: $it") }
                            m.maxPullUps?.let { add("Pull-ups: $it") }
                            m.maxSquats?.let { add("Squats: $it") }
                            m.plankSeconds?.let { add("Plank: ${it}s") }
                            m.run1600mSeconds?.let { add("1.6k: ${AnalyticsEngine.formatDuration(it)}") }
                            m.run5kSeconds?.let { add("5k: ${AnalyticsEngine.formatDuration(it)}") }
                            if (m.cardioDistanceKm != null || m.cardioDurationMin != null) {
                                val typeLabel = CardioActivityType.fromNameOrNull(m.cardioActivityType)?.displayName ?: "Cardio"
                                add("$typeLabel: ${m.cardioDistanceKm?.let { "${AnalyticsEngine.formatKg(it)} km" } ?: ""} ${m.cardioDurationMin?.let { "${AnalyticsEngine.formatKg(it)} min" } ?: ""}".trim())
                            }
                        }
                        Text(metrics.joinToString(" • "), style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily))
                        if (m.notes.isNotBlank()) {
                            Text(m.notes, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    IconButton(onClick = { viewModel.deleteMeasurement(m.id) }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Default.DeleteOutline, contentDescription = "Delete entry")
                    }
                }
            }
        }
    }

    if (showLogDialog) {
        var weight by remember { mutableStateOf("") }
        var waist by remember { mutableStateOf("") }
        var pushUps by remember { mutableStateOf("") }
        var pullUps by remember { mutableStateOf("") }
        var squats by remember { mutableStateOf("") }
        var plankSec by remember { mutableStateOf("") }
        var run1600Min by remember { mutableStateOf("") }
        var run5kMin by remember { mutableStateOf("") }
        var cardioKm by remember { mutableStateOf("") }
        var cardioMin by remember { mutableStateOf("") }
        var cardioType by remember { mutableStateOf(CardioActivityType.OTHER) }
        var notes by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { showLogDialog = false },
            title = { Text("Log Body & Benchmark Entry") },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        Text("Enter any fields measured today (leave others blank):", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            NumericField("Weight (kg)", weight, { weight = it }, Modifier.weight(1f))
                            NumericField("Waist (cm)", waist, { waist = it }, Modifier.weight(1f))
                        }
                    }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            NumericField("Push-ups", pushUps, { pushUps = it }, Modifier.weight(1f))
                            NumericField("Pull-ups", pullUps, { pullUps = it }, Modifier.weight(1f))
                        }
                    }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            NumericField("BW Squats", squats, { squats = it }, Modifier.weight(1f))
                            NumericField("Plank (sec)", plankSec, { plankSec = it }, Modifier.weight(1f))
                        }
                    }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            NumericField("1.6km (min)", run1600Min, { run1600Min = it }, Modifier.weight(1f))
                            NumericField("5km (min)", run5kMin, { run5kMin = it }, Modifier.weight(1f))
                        }
                    }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            NumericField("Cardio (km)", cardioKm, { cardioKm = it }, Modifier.weight(1f))
                            NumericField("Cardio (min)", cardioMin, { cardioMin = it }, Modifier.weight(1f))
                        }
                    }
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "Cardio Activity Type (Running counts toward Avg Run Pace)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(CardioActivityType.entries) { type ->
                                    FilterChip(
                                        selected = cardioType == type,
                                        onClick = { cardioType = type },
                                        label = { Text(type.displayName) },
                                        modifier = Modifier.testTag("measurement_cardio_type_${type.name.lowercase()}")
                                    )
                                }
                            }
                        }
                    }
                    item {
                        OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Notes") }, modifier = Modifier.fillMaxWidth())
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val parsedKm = cardioKm.toDoubleOrNull()
                    val parsedMin = cardioMin.toDoubleOrNull()
                    viewModel.saveMeasurement(
                        BodyMeasurementEntity(
                            dateEpochDay = LocalDate.now().toEpochDay(),
                            weightKg = weight.toDoubleOrNull(),
                            waistCm = waist.toDoubleOrNull(),
                            maxPushUps = pushUps.toIntOrNull(),
                            maxPullUps = pullUps.toIntOrNull(),
                            maxSquats = squats.toIntOrNull(),
                            plankSeconds = plankSec.toIntOrNull(),
                            run1600mSeconds = run1600Min.toDoubleOrNull()?.let { (it * 60).toInt() },
                            run5kSeconds = run5kMin.toDoubleOrNull()?.let { (it * 60).toInt() },
                            cardioDistanceKm = parsedKm,
                            cardioDurationMin = parsedMin,
                            cardioActivityType = if (parsedKm != null || parsedMin != null) cardioType.name else null,
                            notes = notes.trim()
                        )
                    )
                    showLogDialog = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showLogDialog = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun BenchmarkRow(label: String, currentText: String, progress: Float) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            Text(currentText, style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily), color = MaterialTheme.colorScheme.primary)
        }
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier.fillMaxWidth().height(7.dp)
        )
    }
}

@Composable
private fun NumericField(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = { onChange(it.filter { c -> c.isDigit() || c == '.' }) },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = modifier
    )
}
