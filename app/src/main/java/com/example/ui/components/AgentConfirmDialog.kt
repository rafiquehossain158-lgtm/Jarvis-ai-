package com.example.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.example.agent.AgentStrings
import com.example.agent.ConfirmRequest
import com.example.agent.Risk
import com.example.ui.theme.LocalJarvisHudColors

/**
 * Asks the user before a risky agent step. Tapping outside does nothing; back or "Deny" refuses.
 * For high-risk steps "Deny" is the prominent button so the safe choice is the easy one.
 */
@Composable
fun AgentConfirmDialog(
    request: ConfirmRequest,
    strings: AgentStrings,
    onApprove: () -> Unit,
    onDeny: () -> Unit
) {
    val hud = LocalJarvisHudColors.current
    val tint = if (request.risk == Risk.HIGH) hud.statusCritical else hud.statusWarning
    val high = request.risk == Risk.HIGH

    AlertDialog(
        onDismissRequest = onDeny,
        properties = DialogProperties(dismissOnClickOutside = false),
        icon = { Icon(Icons.Filled.Warning, contentDescription = null, tint = tint) },
        title = { Text(strings.confirmHeader) },
        text = {
            Column {
                Text(request.title, fontWeight = FontWeight.Bold, color = tint)
                Spacer(Modifier.height(6.dp))
                Text(request.detail, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(10.dp))
                Text(
                    strings.confirmVoiceHint,
                    style = MaterialTheme.typography.labelSmall,
                    color = hud.textMuted
                )
            }
        },
        confirmButton = {
            if (high) {
                OutlinedButton(onClick = onApprove, modifier = Modifier.testTag("confirm_allow")) {
                    Text(strings.approve)
                }
            } else {
                Button(onClick = onApprove, modifier = Modifier.testTag("confirm_allow")) {
                    Text(strings.approve)
                }
            }
        },
        dismissButton = {
            if (high) {
                Button(onClick = onDeny, modifier = Modifier.testTag("confirm_deny")) {
                    Text(strings.deny)
                }
            } else {
                OutlinedButton(onClick = onDeny, modifier = Modifier.testTag("confirm_deny")) {
                    Text(strings.deny)
                }
            }
        }
    )
}
