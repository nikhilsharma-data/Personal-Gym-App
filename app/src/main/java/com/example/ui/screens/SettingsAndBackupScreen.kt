package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.model.EquipmentCategory
import com.example.ui.GymAppUiState
import com.example.ui.GymViewModel
import com.example.ui.components.AiConsentAndDisclosureDialog
import com.example.ui.components.SafetyAlertBanner
import com.example.ui.components.SectionHeader
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.launch

@Composable
fun SettingsAndBackupScreen(
    state: GymAppUiState,
    viewModel: GymViewModel
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val p = state.profile

    var age by remember(p) { mutableStateOf(p.age.toString()) }
    var height by remember(p) { mutableStateOf(p.heightCm.toInt().toString()) }
    var weight by remember(p) { mutableStateOf(p.currentWeightKg.toString()) }
    var daysPerWeek by remember(p) { mutableStateOf(p.trainingDaysPerWeek.toString()) }
    var primaryGoal by remember(p) { mutableStateOf(p.primaryGoal) }
    var secondaryGoals by remember(p) { mutableStateOf(p.secondaryGoals) }
    var background by remember(p) { mutableStateOf(p.trainingBackground) }

    var injuries by remember(p) { mutableStateOf(p.currentInjuries) }
    var painTriggers by remember(p) { mutableStateOf(p.painTriggers) }
    var avoidExercises by remember(p) { mutableStateOf(p.exercisesToAvoid) }
    var medicalRestrictions by remember(p) { mutableStateOf(p.medicalRestrictions) }
    var professionalAdvice by remember(p) { mutableStateOf(p.professionalAdvice) }

    var showAddEquipDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showAiDisclosureReview by remember { mutableStateOf(false) }

    // Zero-permission Android Storage Access Framework launchers for JSON & CSV
    val exportJsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    val json = viewModel.buildJsonBackupString()
                    context.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray()) }
                        ?: error("Unable to open destination file.")
                }.onSuccess {
                    viewModel.notifyMessage("Full JSON backup saved successfully.")
                }.onFailure { err ->
                    viewModel.notifyMessage("JSON export failed: ${err.message}")
                }
            }
        }
    }

    val importJsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                }.onSuccess { text ->
                    if (!text.isNullOrBlank()) viewModel.restoreJsonBackup(text)
                    else viewModel.notifyMessage("Selected backup file was empty.")
                }.onFailure { err ->
                    viewModel.notifyMessage("Unable to read backup file: ${err.message}")
                }
            }
        }
    }

    val exportCsvLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    val csv = viewModel.buildCsvHistoryString()
                    context.contentResolver.openOutputStream(uri)?.use { it.write(csv.toByteArray()) }
                        ?: error("Unable to open destination file.")
                }.onSuccess {
                    viewModel.notifyMessage("Workout history CSV exported successfully.")
                }.onFailure { err ->
                    viewModel.notifyMessage("CSV export failed: ${err.message}")
                }
            }
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 14.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Appearance (Dark / Light / System)
        item {
            SectionHeader("Appearance", "High-contrast sports-science theme")
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                ThemeMode.entries.forEach { mode ->
                    FilterChip(
                        selected = state.themeMode == mode,
                        onClick = { viewModel.setThemeMode(mode) },
                        label = { Text(mode.name.lowercase().replaceFirstChar { it.uppercase() }) },
                        modifier = Modifier.weight(1f).testTag("theme_${mode.name.lowercase()}")
                    )
                }
            }
        }

        // Personal Profile Editor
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
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SectionHeader("Personal Fitness Profile", "Single-user private profile — fully editable")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = age,
                            onValueChange = { age = it.filter { c -> c.isDigit() } },
                            label = { Text("Age") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = height,
                            onValueChange = { height = it.filter { c -> c.isDigit() } },
                            label = { Text("Height cm") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = weight,
                            onValueChange = { weight = it.filter { c -> c.isDigit() || c == '.' } },
                            label = { Text("Weight kg") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    OutlinedTextField(
                        value = daysPerWeek,
                        onValueChange = { daysPerWeek = it.filter { c -> c.isDigit() } },
                        label = { Text("Gym sessions per week") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = primaryGoal,
                        onValueChange = { primaryGoal = it },
                        label = { Text("Primary Training Goal") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = secondaryGoals,
                        onValueChange = { secondaryGoals = it },
                        label = { Text("Secondary Goals (one per line)") },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = background,
                        onValueChange = { background = it },
                        label = { Text("Training Background") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // Safety & Medical Limitations Section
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
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SectionHeader(
                        "Safety & Medical Limitations",
                        "Respected automatically during substitutions and coaching analysis"
                    )
                    SafetyAlertBanner(
                        "Gym Companion is a personal fitness tool, not a doctor or physiotherapist. It never diagnoses injuries, never advises training through pain, and does not prescribe medical rehabilitation protocols."
                    )
                    OutlinedTextField(value = injuries, onValueChange = { injuries = it }, label = { Text("Current Injuries") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = painTriggers, onValueChange = { painTriggers = it }, label = { Text("Pain Triggers") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = avoidExercises, onValueChange = { avoidExercises = it }, label = { Text("Exercises to Avoid (comma-separated)") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = medicalRestrictions, onValueChange = { medicalRestrictions = it }, label = { Text("Medical Restrictions") }, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = professionalAdvice, onValueChange = { professionalAdvice = it }, label = { Text("Professional / Physio Advice Received") }, minLines = 2, modifier = Modifier.fillMaxWidth())

                    Button(
                        onClick = {
                            viewModel.saveProfile(
                                p.copy(
                                    age = age.toIntOrNull() ?: p.age,
                                    heightCm = height.toDoubleOrNull() ?: p.heightCm,
                                    currentWeightKg = weight.toDoubleOrNull() ?: p.currentWeightKg,
                                    trainingDaysPerWeek = (daysPerWeek.toIntOrNull() ?: p.trainingDaysPerWeek).coerceIn(1, 7),
                                    primaryGoal = primaryGoal.trim(),
                                    secondaryGoals = secondaryGoals.trim(),
                                    trainingBackground = background.trim(),
                                    currentInjuries = injuries.trim(),
                                    painTriggers = painTriggers.trim(),
                                    exercisesToAvoid = avoidExercises.trim(),
                                    medicalRestrictions = medicalRestrictions.trim(),
                                    professionalAdvice = professionalAdvice.trim()
                                )
                            )
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("save_profile_button")
                    ) {
                        Icon(Icons.Default.Save, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Save Profile & Limitations")
                    }
                }
            }
        }

        // Personal Gym Equipment Inventory
        item {
            SectionHeader(
                title = "Gym Equipment Inventory",
                subtitle = "Toggle unavailable machines to automatically surface movement-pattern alternatives",
                action = {
                    FilledTonalButton(
                        onClick = { showAddEquipDialog = true },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Add")
                    }
                }
            )
        }

        items(state.equipment, key = { it.id }) { eq ->
            Surface(
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.small)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(eq.name, style = MaterialTheme.typography.titleSmall)
                        Text(eq.category, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(
                        checked = eq.isAvailable,
                        onCheckedChange = { viewModel.toggleEquipment(eq) }
                    )
                }
            }
        }

        // Cloud AI & Free-Tier Privacy Controls
        item {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f), MaterialTheme.shapes.medium)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SectionHeader(
                        "Cloud AI & Free-Tier Privacy",
                        "Zero personal workout, health, or measurement data sent to Gemini"
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Enable Cloud AI (Gemini Free Tier)", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = if (state.cloudAiEnabled) {
                                    "Enabled for general fitness education only (Free-Tier Privacy Mode enforced)"
                                } else {
                                    "Disabled — 100% offline mode; no remote Gemini requests will be sent"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = state.cloudAiEnabled,
                            onCheckedChange = { viewModel.setCloudAiEnabled(it) },
                            modifier = Modifier.testTag("cloud_ai_enabled_switch")
                        )
                    }

                    Text(
                        text = "Free-Tier Privacy Mode (Active): Personal workout history, weights, reps, RIR, body measurements, readiness/sleep/soreness logs, injuries, medical restrictions, and exact benchmarks stay strictly in local Room storage. All personalized progression and substitutions run offline on-device.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = { showAiDisclosureReview = true },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("review_ai_disclosure_button")
                        ) {
                            Text("Review Disclosure")
                        }
                        if (state.aiConsentAccepted) {
                            OutlinedButton(
                                onClick = { viewModel.revokeAiConsent() },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("revoke_ai_consent_button")
                            ) {
                                Text("Revoke Consent")
                            }
                        }
                    }
                }
            }
        }

        // Local-First Data Backup, CSV Export & Privacy Controls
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
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SectionHeader("Data Backup, Export & Privacy", "Private single-user local SQLite storage")
                    Text(
                        text = "All workout logs, history, measurements, readiness check-ins, injuries, and plans are stored offline on this device. No public profile, social feed, or multi-user account exists. In Free-Tier Privacy Mode, personal fitness and health records are never transmitted to Gemini.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Button(
                        onClick = { exportJsonLauncher.launch("gym_companion_backup.json") },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("export_json_button")
                    ) {
                        Icon(Icons.Default.Download, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Export Full JSON Backup")
                    }

                    OutlinedButton(
                        onClick = { importJsonLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("import_json_button")
                    ) {
                        Icon(Icons.Default.Upload, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Import & Restore JSON Backup")
                    }

                    OutlinedButton(
                        onClick = { exportCsvLauncher.launch("gym_companion_workout_history.csv") },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("export_csv_button")
                    ) {
                        Icon(Icons.Default.TableChart, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Export Workout History (CSV)")
                    }

                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                    OutlinedButton(
                        onClick = { showDeleteConfirm = true },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("delete_all_data_button")
                    ) {
                        Icon(Icons.Default.DeleteForever, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Delete All Personal Data")
                    }
                }
            }
        }
    }

    if (showAddEquipDialog) {
        var eqName by remember { mutableStateOf("") }
        var eqCat by remember { mutableStateOf(EquipmentCategory.MACHINES) }
        AlertDialog(
            onDismissRequest = { showAddEquipDialog = false },
            title = { Text("Add Gym Equipment") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(value = eqName, onValueChange = { eqName = it }, label = { Text("Machine or Equipment Name") }, modifier = Modifier.fillMaxWidth())
                    Text("Category", style = MaterialTheme.typography.labelMedium)
                    EquipmentCategory.entries.chunked(3).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            row.forEach { cat ->
                                FilterChip(
                                    selected = eqCat == cat,
                                    onClick = { eqCat = cat },
                                    label = { Text(cat.displayName, style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(enabled = eqName.isNotBlank(), onClick = {
                    viewModel.addEquipment(eqName, eqCat.name, "")
                    showAddEquipDialog = false
                }) { Text("Add") }
            },
            dismissButton = { TextButton(onClick = { showAddEquipDialog = false }) { Text("Cancel") } }
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete All Personal Data?") },
            text = {
                Text("This permanently removes your local workouts, sets, readiness logs, and measurements from this device. Export a JSON backup first if you want a copy.")
            },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                        onClick = {
                            viewModel.deleteAllData(reseedInitialTemplate = false)
                            showDeleteConfirm = false
                        }
                    ) { Text("Delete Everything") }
                    OutlinedButton(onClick = {
                        viewModel.deleteAllData(reseedInitialTemplate = true)
                        showDeleteConfirm = false
                    }) { Text("Reset to Initial Seed") }
                }
            },
            dismissButton = { TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") } }
        )
    }

    if (showAiDisclosureReview) {
        AiConsentAndDisclosureDialog(
            title = "Free-Tier AI Privacy Disclosure",
            disclosureText = viewModel.getAiPrivacyDisclosure(),
            confirmLabel = "Done",
            confirmTestTag = "confirm_settings_ai_disclosure",
            consentAlreadyAccepted = state.aiConsentAccepted,
            onConfirm = {
                if (!state.aiConsentAccepted) {
                    viewModel.acceptAiConsent()
                }
                showAiDisclosureReview = false
            },
            onDisableCloudAi = {
                showAiDisclosureReview = false
                viewModel.setCloudAiEnabled(false)
            },
            onDismiss = { showAiDisclosureReview = false }
        )
    }
}
