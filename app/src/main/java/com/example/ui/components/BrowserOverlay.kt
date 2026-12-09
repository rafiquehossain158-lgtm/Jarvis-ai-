package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.agent.AgentStrings
import com.example.browser.BrowserController
import com.example.browser.BrowserState
import com.example.ui.theme.LocalJarvisHudColors

/**
 * Full-screen in-app browser. The same WebView is driven by the AI agent, so the user can
 * always watch what Jarvis is doing, stop it, or close the page.
 */
@Composable
fun BrowserOverlay(
    controller: BrowserController,
    state: BrowserState,
    strings: AgentStrings,
    agentRunning: Boolean,
    onBackPage: () -> Unit,
    onClose: () -> Unit,
    onStopAgent: () -> Unit,
    onClearData: () -> Unit
) {
    val hud = LocalJarvisHudColors.current

    BackHandler(enabled = true) {
        if (state.canGoBack && !agentRunning) onBackPage() else onClose()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .testTag("browser_overlay")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            IconButton(onClick = onBackPage, enabled = state.canGoBack && !agentRunning) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = strings.back)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = state.title.ifBlank { strings.browserTitle },
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = state.url,
                    style = MaterialTheme.typography.labelSmall,
                    color = hud.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (state.agentControlled) {
                Text(
                    text = strings.agentControlling,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(hud.glowPrimary)
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
            if (agentRunning) {
                IconButton(onClick = onStopAgent, modifier = Modifier.testTag("browser_stop_agent")) {
                    Icon(Icons.Filled.Stop, contentDescription = strings.stop, tint = hud.statusCritical)
                }
            }
            IconButton(onClick = onClearData) {
                Icon(Icons.Filled.DeleteSweep, contentDescription = strings.clearData)
            }
            IconButton(onClick = onClose, modifier = Modifier.testTag("browser_close")) {
                Icon(Icons.Filled.Close, contentDescription = strings.close)
            }
        }

        if (state.loading) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = hud.glowPrimary)
        }

        AndroidView(
            factory = { controller.obtainWebView() },
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .border(1.dp, hud.glowPrimary.copy(alpha = if (state.agentControlled) 0.7f else 0.2f))
        )
    }
}
