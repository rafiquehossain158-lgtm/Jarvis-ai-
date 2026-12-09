package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.example.agent.AgentLogEntry
import com.example.agent.AgentStatus
import com.example.agent.AgentStrings
import com.example.agent.LogKind
import com.example.ui.components.HudPanel
import com.example.ui.theme.LocalJarvisHudColors

/**
 * Control panel for the AI agent. The goal can be typed or spoken; every step the agent takes
 * shows up in the log, and the browser it drives can be opened at any time.
 */
@Composable
fun AgentScreen(
    strings: AgentStrings,
    log: List<AgentLogEntry>,
    status: AgentStatus,
    isListening: Boolean,
    localOnlyPrivacy: Boolean,
    onRun: (String) -> Unit,
    onStop: () -> Unit,
    onListen: () -> Unit,
    onShowBrowser: () -> Unit,
    onClearLog: () -> Unit
) {
    val hud = LocalJarvisHudColors.current
    var goal by rememberSaveable { mutableStateOf("") }
    val running = status is AgentStatus.Running
    val listState = rememberLazyListState()

    LaunchedEffect(log.size) {
        if (log.isNotEmpty()) listState.animateScrollToItem(log.lastIndex)
    }

    val statusText = when (status) {
        AgentStatus.Idle -> strings.statusIdle
        is AgentStatus.Running -> String.format(strings.statusRunning, status.step)
        is AgentStatus.Finished -> strings.statusDone
        is AgentStatus.Failed -> strings.statusFailed
        AgentStatus.Stopped -> strings.statusStopped
    }
    val statusColor = when (status) {
        is AgentStatus.Running -> hud.glowPrimary
        is AgentStatus.Finished -> hud.statusNominal
        is AgentStatus.Failed -> hud.statusCritical
        else -> hud.textMuted
    }

    val submit = {
        val text = goal.trim()
        if (text.isNotEmpty() && !running && !localOnlyPrivacy) {
            onRun(text)
            goal = ""
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .testTag("agent_screen"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        HudPanel(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        strings.agentTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = hud.glowPrimary
                    )
                    Text(
                        strings.agentSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = hud.textMuted
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = statusColor,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .border(1.dp, statusColor.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                        .testTag("agent_status")
                )
            }

            Spacer(Modifier.height(10.dp))

            OutlinedTextField(
                value = goal,
                onValueChange = { goal = it },
                enabled = !running && !localOnlyPrivacy,
                placeholder = { Text(strings.goalHint) },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("agent_goal_input"),
                maxLines = 3,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { submit() })
            )

            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (running) {
                    Button(
                        onClick = onStop,
                        colors = ButtonDefaults.buttonColors(containerColor = hud.statusCritical),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("agent_stop")
                    ) {
                        Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(strings.stop)
                    }
                } else {
                    Button(
                        onClick = { submit() },
                        enabled = goal.isNotBlank() && !localOnlyPrivacy,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("agent_run")
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(strings.run)
                    }
                }
                IconButton(
                    onClick = onListen,
                    enabled = !running && !localOnlyPrivacy,
                    modifier = Modifier.testTag("agent_mic")
                ) {
                    Icon(
                        imageVector = if (isListening) Icons.Filled.MicOff else Icons.Filled.Mic,
                        contentDescription = strings.listen,
                        tint = if (isListening) hud.statusCritical else hud.glowPrimary
                    )
                }
                IconButton(onClick = onShowBrowser, modifier = Modifier.testTag("agent_show_browser")) {
                    Icon(Icons.Filled.Public, contentDescription = strings.showBrowser, tint = hud.glowPrimary)
                }
                IconButton(onClick = onClearLog, enabled = !running && log.isNotEmpty()) {
                    Icon(Icons.Filled.DeleteSweep, contentDescription = strings.clearLog)
                }
            }

            if (localOnlyPrivacy) {
                Spacer(Modifier.height(6.dp))
                Text(
                    strings.localOnlyBlocked,
                    style = MaterialTheme.typography.bodySmall,
                    color = hud.statusWarning
                )
            }
        }

        if (log.isEmpty()) {
            HudPanel(modifier = Modifier.fillMaxWidth()) {
                Text(
                    strings.examplesTitle,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = hud.glowPrimary
                )
                Spacer(Modifier.height(6.dp))
                strings.examples.forEach { example ->
                    Text(
                        text = example,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(enabled = !running && !localOnlyPrivacy) { goal = example }
                            .padding(vertical = 8.dp, horizontal = 4.dp)
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    strings.agentSafetyNote,
                    style = MaterialTheme.typography.labelSmall,
                    color = hud.textMuted
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = true)
                    .testTag("agent_log"),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(log, key = { it.id }) { entry -> LogRow(entry) }
            }
        }
    }
}

@Composable
private fun LogRow(entry: AgentLogEntry) {
    val hud = LocalJarvisHudColors.current
    val (tag, color) = when (entry.kind) {
        LogKind.GOAL -> "GOAL" to hud.glowPrimary
        LogKind.THOUGHT -> "THINK" to hud.textMuted
        LogKind.ACTION -> "ACT" to MaterialTheme.colorScheme.onSurface
        LogKind.RESULT -> "SEE" to hud.textMuted
        LogKind.WARNING -> "WARN" to hud.statusWarning
        LogKind.FINAL -> "DONE" to hud.statusNominal
        LogKind.ERROR -> "ERR" to hud.statusCritical
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(modifier = Modifier.width(44.dp)) {
            Text(
                tag,
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                color = color
            )
        }
        Text(
            text = entry.text,
            style = MaterialTheme.typography.bodySmall,
            color = if (entry.kind == LogKind.FINAL || entry.kind == LogKind.GOAL) {
                MaterialTheme.colorScheme.onSurface
            } else {
                color
            },
            modifier = Modifier.weight(1f)
        )
    }
}
