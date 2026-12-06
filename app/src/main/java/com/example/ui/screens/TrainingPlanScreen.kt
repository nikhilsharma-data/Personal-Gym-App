package com.example.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.EvidenceSourceEntity
import com.example.data.model.EvidenceLevel
import com.example.data.model.WorkoutStatus
import com.example.domain.SessionWithDetails
import com.example.ui.AiTaskState
import com.example.ui.GymAppUiState
import com.example.ui.GymViewModel
import com.example.ui.components.AiConsentAndDisclosureDialog
import com.example.ui.components.EvidencePill
import com.example.ui.components.SectionHeader
import com.example.ui.components.SegmentedPillTabs
import java.time.LocalDate
import java.time.format.DateTimeFormatter

@Composable
fun TrainingPlanScreen(
    state: GymAppUiState,
    viewModel: GymViewModel,
    onOpenSession: (Long) -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Training Block, 1 = Evidence Library
    var rescheduleTarget by remember { mutableStateOf<SessionWithDetails?>(null) }
    var showAddEvidenceDialog by remember { mutableStateOf(false) }
    var showAiBlockPrivacyDialog by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        SegmentedPillTabs(
            tabs = listOf("4-Week Block", "Science (${state.evidenceSources.size})"),
            selectedIndex = selectedTab,
            onSelect = { selectedTab = it }
        )

        if (selectedTab == 0) {
            val activeBlock = state.activeBlock
            val blockSessions = state.sessionsWithDetails.filter { it.session.blockId == activeBlock?.id }
            val byWeek = blockSessions.groupBy { it.session.weekNumber }.toSortedMap()
            val dateFmt = DateTimeFormatter.ofPattern("EEE, dd MMM")

            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                contentPadding = PaddingValues(top = 14.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Active Block Summary
                if (activeBlock != null) {
                    item {
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f), MaterialTheme.shapes.medium)
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(activeBlock.name, style = MaterialTheme.typography.titleLarge)
                                Text(activeBlock.description, style = MaterialTheme.typography.bodySmall)
                                Text(
                                    text = "Rationale: ${activeBlock.rationale}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "Evidence: ${activeBlock.evidenceCitation}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                }

                // Weekly Schedule (12 Sessions, Full Body A/B/C)
                byWeek.forEach { (weekNum, sessions) ->
                    item {
                        Text(
                            text = "Week $weekNum • Recovery days scheduled between sessions",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    items(sessions, key = { it.session.id }) { swd ->
                        val s = swd.session
                        val sched = LocalDate.ofEpochDay(s.scheduledDateEpochDay)
                        val isCompleted = s.status == WorkoutStatus.COMPLETED.name
                        val statusColor = when (s.status) {
                            WorkoutStatus.COMPLETED.name -> MaterialTheme.colorScheme.secondary
                            WorkoutStatus.IN_PROGRESS.name -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.primary
                        }
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text("S${s.sessionNumber} • ${s.title}", style = MaterialTheme.typography.titleSmall)
                                        Surface(
                                            shape = androidx.compose.foundation.shape.RoundedCornerShape(50),
                                            color = statusColor.copy(alpha = 0.14f)
                                        ) {
                                            Text(
                                                text = s.status.lowercase().replace("_", " ").replaceFirstChar { it.uppercase() },
                                                style = MaterialTheme.typography.labelSmall,
                                                color = statusColor,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                    Text(
                                        "${sched.format(dateFmt)}  •  ${swd.exercises.size} exercises",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                    IconButton(
                                        onClick = { rescheduleTarget = swd },
                                        modifier = Modifier.size(48.dp).testTag("reschedule_${s.id}")
                                    ) {
                                        Icon(Icons.Default.EditCalendar, contentDescription = "Reschedule session")
                                    }
                                    FilledTonalButton(
                                        onClick = { onOpenSession(s.id) },
                                        shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                                        modifier = Modifier.heightIn(min = 44.dp)
                                    ) {
                                        Text(if (isCompleted) "Edit" else "Open")
                                    }
                                }
                            }
                        }
                    }
                }

                // Generate Next Training Block Section (User must Approve/Modify/Reject)
                item {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .border(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f), MaterialTheme.shapes.medium)
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            SectionHeader(
                                title = "Next 4-Week Training Block",
                                subtitle = "Use Offline Personalized Engine to build from your real local logs, RIR, equipment & restrictions. Optional AI Generic Template never transmits personal data."
                            )

                            val aiAvailable = state.isAiConfigured && state.cloudAiEnabled
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                Button(
                                    onClick = { viewModel.requestNextBlockProposal(useOfflineDeterministic = true) },
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("propose_next_block_offline")
                                ) {
                                    Text("Offline Personalized")
                                }
                                OutlinedButton(
                                    onClick = { showAiBlockPrivacyDialog = true },
                                    enabled = aiAvailable && state.nextBlockState !is AiTaskState.Loading,
                                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("propose_next_block_ai")
                                ) {
                                    if (state.nextBlockState is AiTaskState.Loading) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                    } else {
                                        Text(
                                            when {
                                                !state.cloudAiEnabled -> "AI Disabled"
                                                !state.isAiConfigured -> "AI Unavailable"
                                                else -> "AI Generic Template"
                                            }
                                        )
                                    }
                                }
                            }

                            if (!state.cloudAiEnabled && state.nextBlockState !is AiTaskState.Error) {
                                Text(
                                    text = "Cloud AI is disabled in Settings. Offline Personalized Engine uses your local Room logs and restrictions directly.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else if (!state.isAiConfigured && state.nextBlockState !is AiTaskState.Error) {
                                Text(
                                    text = "Cloud AI templates require Firebase configuration. Use Offline Personalized Engine anytime — all deterministic rules work locally.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            if (state.nextBlockState is AiTaskState.Error) {
                                Text(
                                    text = state.nextBlockState.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }

                            state.proposedNextBlock?.let { prop ->
                                HorizontalDivider()
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    EvidencePill(prop.evidenceBasis)
                                    EvidencePill(if (prop.isGenericTemplate) "Generic AI Template" else "Local Personalized")
                                }
                                Text(prop.blockName, style = MaterialTheme.typography.titleMedium)
                                Text(prop.description, style = MaterialTheme.typography.bodySmall)
                                Text("Rationale: ${prop.rationale}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(
                                    "Plan: ${prop.recommendedSetsPrimary} sets primary compounds • ${prop.recommendedSetsAccessory} sets accessories • ${prop.cardioStartMinutes} min starting cardio",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text("Citation: ${prop.citation}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    Button(
                                        onClick = { viewModel.approveNextBlockProposal(prop) },
                                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("approve_next_block")
                                    ) { Text("Approve & Activate") }
                                    TextButton(
                                        onClick = { viewModel.rejectNextBlockProposal() },
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) { Text("Reject", color = MaterialTheme.colorScheme.error) }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // Scientific Evidence Library Tab
            val uriHandler = LocalUriHandler.current
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                contentPadding = PaddingValues(top = 14.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    SectionHeader(
                        title = "Evidence Reference Library",
                        subtitle = "Systematic reviews, meta-analyses & recognized guidelines powering your plan",
                        action = {
                            FilledTonalButton(
                                onClick = { showAddEvidenceDialog = true },
                                modifier = Modifier.heightIn(min = 48.dp).testTag("add_evidence_source")
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Add Source")
                            }
                        }
                    )
                }

                items(state.evidenceSources, key = { it.id }) { src ->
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
                            val lvlName = runCatching { EvidenceLevel.valueOf(src.evidenceLevel).displayName }
                                .getOrDefault(src.evidenceLevel)
                            EvidencePill(lvlName)
                            Text(src.title, style = MaterialTheme.typography.titleMedium)
                            Text("${src.authorsOrOrg} (${src.year}) • ${src.studyType}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary)
                            Text("Key Findings: ${src.keyFindings}", style = MaterialTheme.typography.bodySmall)
                            Text("Practical Application: ${src.practicalApplication}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                            Text("Limitations: ${src.limitations}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

                            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                if (src.url.isNotBlank()) {
                                    TextButton(onClick = { runCatching { uriHandler.openUri(src.url) } }) {
                                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Open Publication")
                                    }
                                }
                                if (!src.isDefault) {
                                    IconButton(onClick = { viewModel.deleteEvidenceSource(src.id) }) {
                                        Icon(Icons.Default.DeleteOutline, contentDescription = "Remove source")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Reschedule Dialog
    rescheduleTarget?.let { target ->
        val current = LocalDate.ofEpochDay(target.session.scheduledDateEpochDay)
        var offsetDays by remember { mutableIntStateOf(1) }
        AlertDialog(
            onDismissRequest = { rescheduleTarget = null },
            title = { Text("Reschedule ${target.session.title}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Current date: $current\nNew date: ${current.plusDays(offsetDays.toLong())}")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { offsetDays -= 1 }) { Text("-1 Day") }
                        OutlinedButton(onClick = { offsetDays += 1 }) { Text("+1 Day") }
                        OutlinedButton(onClick = { offsetDays += 2 }) { Text("+2 Days") }
                    }
                    Text(
                        "Rescheduling updates only this session's date and preserves all workout history.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.rescheduleSession(target.session.id, current.plusDays(offsetDays.toLong()))
                    rescheduleTarget = null
                }) { Text("Save New Date") }
            },
            dismissButton = { TextButton(onClick = { rescheduleTarget = null }) { Text("Cancel") } }
        )
    }

    // Add New Scientific Source Dialog
    if (showAddEvidenceDialog) {
        var title by remember { mutableStateOf("") }
        var authors by remember { mutableStateOf("") }
        var year by remember { mutableStateOf("2026") }
        var url by remember { mutableStateOf("") }
        var findings by remember { mutableStateOf("") }
        var appNote by remember { mutableStateOf("") }
        var selectedLevel by remember { mutableStateOf(EvidenceLevel.SYSTEMATIC_REVIEW_META_ANALYSIS) }

        AlertDialog(
            onDismissRequest = { showAddEvidenceDialog = false },
            title = { Text("Add Evidence Source") },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 380.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Study / Guideline Title") }, modifier = Modifier.fillMaxWidth()) }
                    item { OutlinedTextField(value = authors, onValueChange = { authors = it }, label = { Text("Authors or Organization") }, modifier = Modifier.fillMaxWidth()) }
                    item { OutlinedTextField(value = year, onValueChange = { year = it.filter { c -> c.isDigit() } }, label = { Text("Year") }, modifier = Modifier.fillMaxWidth()) }
                    item { OutlinedTextField(value = url, onValueChange = { url = it }, label = { Text("PubMed / Official URL") }, modifier = Modifier.fillMaxWidth()) }
                    item { OutlinedTextField(value = findings, onValueChange = { findings = it }, label = { Text("Key Findings") }, minLines = 2, modifier = Modifier.fillMaxWidth()) }
                    item { OutlinedTextField(value = appNote, onValueChange = { appNote = it }, label = { Text("Practical Training Application") }, minLines = 2, modifier = Modifier.fillMaxWidth()) }
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Evidence Level", style = MaterialTheme.typography.labelMedium)
                            EvidenceLevel.entries.forEach { lvl ->
                                FilterChip(
                                    selected = selectedLevel == lvl,
                                    onClick = { selectedLevel = lvl },
                                    label = { Text(lvl.displayName) },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = title.isNotBlank() && findings.isNotBlank(),
                    onClick = {
                        viewModel.addEvidenceSource(
                            EvidenceSourceEntity(
                                title = title.trim(),
                                authorsOrOrg = authors.trim().ifBlank { "User-added reference" },
                                year = year.toIntOrNull() ?: 2026,
                                studyType = selectedLevel.displayName,
                                evidenceLevel = selectedLevel.name,
                                url = url.trim(),
                                keyFindings = findings.trim(),
                                practicalApplication = appNote.trim().ifBlank { findings.trim() },
                                limitations = "User-entered source; verify study design and sample population.",
                                isDefault = false
                            )
                        )
                        showAddEvidenceDialog = false
                    }
                ) { Text("Add to Library") }
            },
            dismissButton = { TextButton(onClick = { showAddEvidenceDialog = false }) { Text("Cancel") } }
        )
    }

    if (showAiBlockPrivacyDialog) {
        AiConsentAndDisclosureDialog(
            title = "Generate Generic Block Template?",
            disclosureText = viewModel.getAiPrivacyDisclosure() +
                "\n\n• Note: Your training plan will NOT change automatically. You review, approve, or reject any template, and your local equipment and injury restrictions are applied on-device if approved.",
            confirmLabel = "Generate Template",
            confirmTestTag = "confirm_ai_next_block",
            consentAlreadyAccepted = state.aiConsentAccepted,
            onConfirm = {
                showAiBlockPrivacyDialog = false
                viewModel.requestNextBlockProposal(
                    useOfflineDeterministic = false,
                    consentConfirmedNow = true
                )
            },
            onDisableCloudAi = {
                showAiBlockPrivacyDialog = false
                viewModel.setCloudAiEnabled(false)
            },
            onDismiss = { showAiBlockPrivacyDialog = false }
        )
    }
}
