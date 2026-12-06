package com.example.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * Explicit consent and free-tier privacy disclosure dialog shown before remote Gemini requests.
 * Clearly discloses Google's unpaid Gemini API terms (product improvement + human review),
 * confirms personal workout/health/injury/measurement data remains strictly on-device,
 * and allows the user to disable all cloud AI requests while keeping offline features active.
 */
@Composable
fun AiConsentAndDisclosureDialog(
    title: String,
    disclosureText: String,
    confirmLabel: String,
    confirmTestTag: String,
    consentAlreadyAccepted: Boolean,
    onConfirm: () -> Unit,
    onDisableCloudAi: () -> Unit,
    onDismiss: () -> Unit
) {
    var acknowledged by remember(consentAlreadyAccepted) { mutableStateOf(consentAlreadyAccepted) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.PrivacyTip, contentDescription = null) },
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "FREE-TIER PRIVACY MODE ACTIVE • NO PERSONAL LOGS SENT",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }

                Text(
                    text = disclosureText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )

                if (!consentAlreadyAccepted) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = acknowledged,
                            onCheckedChange = { acknowledged = it },
                            modifier = Modifier.testTag("ai_consent_checkbox")
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "I understand free-tier Gemini requests are for general fitness education only, may be reviewed by Google to improve services, and will not include my personal workout or health logs.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                TextButton(
                    onClick = onDisableCloudAi,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 44.dp)
                        .testTag("disable_cloud_ai_from_dialog")
                ) {
                    Text(
                        text = "Disable Cloud AI (Keep Offline Features Only)",
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                enabled = acknowledged,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag(confirmTestTag)
            ) {
                Text(if (consentAlreadyAccepted) confirmLabel else "Consent & $confirmLabel")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Cancel")
            }
        }
    )
}
