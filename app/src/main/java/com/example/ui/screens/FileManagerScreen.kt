package com.example.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Summarize
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.prefs.AppLanguage
import com.example.device.DeviceFileItem
import com.example.ui.components.HudPanel
import com.example.ui.components.JarvisScreenHeader
import com.example.ui.components.JarvisSectionLabel
import java.util.Locale

private fun formatSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    else -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
}

/**
 * Scoped-storage-safe File Manager: Jarvis-saved files only
 * (Download/Jarvis, Pictures/Jarvis, Movies/Jarvis + app folder).
 * Open / Share / AI Summarize are all real actions.
 */
@Composable
fun FileManagerScreen(
    language: AppLanguage,
    files: List<DeviceFileItem>,
    latestAssistant: String,
    aiBusy: Boolean,
    onRefresh: () -> Unit,
    onOpenFile: (DeviceFileItem) -> Unit,
    onShareFile: (DeviceFileItem) -> Unit,
    onSummarizeFile: (DeviceFileItem) -> Unit,
    modifier: Modifier = Modifier
) {
    val bn = language == AppLanguage.BENGALI
    var query by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { onRefresh() }

    val filtered = remember(files, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) files else files.filter { it.name.lowercase().contains(q) }
    }

    Column(
        modifier = modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 10.dp).testTag("files_screen"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
            JarvisScreenHeader(
                title = if (bn) "ফাইল ম্যানেজার" else "File Manager",
                subtitle = if (bn) "ARU-এর সেভ করা ফাইল — খুলুন, শেয়ার করুন, AI সারাংশ নিন" else "ARU-saved files — open, share or AI-summarize",
                accent = com.example.ui.theme.LocalJarvisHudColors.current.accentSystems,
                icon = Icons.Filled.FolderOpen
            )
            Spacer(modifier = Modifier.padding(6.dp))
            HudPanel(modifier = Modifier.fillMaxWidth()) {
                JarvisSectionLabel(if (bn) "খুঁজুন" else "Search Files", com.example.ui.theme.LocalJarvisHudColors.current.accentSystems)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = query, onValueChange = { query = it },
                        placeholder = { Text(if (bn) "ফাইলের নাম লিখুন…" else "Type a file name…") },
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("files_search")
                    )
                    IconButton(onClick = onRefresh, modifier = Modifier.testTag("files_refresh")) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh")
                    }
                }
                Text(
                    text = if (bn)
                        "Android Scoped Storage অনুযায়ী শুধু ARU-এর নিজের সেভ করা ফাইল দেখানো হচ্ছে (Download/ARU, Pictures/ARU, Movies/ARU; পুরোনো Jarvis ফোল্ডারের ফাইলও দেখানো হয়)।"
                    else
                        "Following Android Scoped Storage, only ARU-saved files are shown (Download/ARU, Pictures/ARU, Movies/ARU; files in the old Jarvis folders are shown too).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }

            if (aiBusy && latestAssistant.isNotBlank()) {
                Spacer(modifier = Modifier.padding(6.dp))
                HudPanel(modifier = Modifier.fillMaxWidth()) {
                    JarvisSectionLabel(if (bn) "AI সারাংশ তৈরি হচ্ছে…" else "AI summary generating…", com.example.ui.theme.LocalJarvisHudColors.current.accentSystems)
                }
            }

            if (filtered.isEmpty()) {
                Spacer(modifier = Modifier.padding(8.dp))
                HudPanel(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = if (bn) "এখনো কোনো ফাইল নেই। AI Chat, Image Creator বা Coding Studio থেকে ফাইল সেভ করলে এখানে আসবে।" else "No files yet. Save something from AI Chat, Image Creator or Coding Studio and it will appear here.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(filtered, key = { it.uriString + it.name }) { file ->
                        HudPanel(modifier = Modifier.fillMaxWidth()) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Column(modifier = Modifier.weight(1f).clickable { onOpenFile(file) }) {
                                    Text(file.name, style = MaterialTheme.typography.titleSmall, maxLines = 2)
                                    Text(
                                        "${file.source} • ${formatSize(file.sizeBytes)} • ${file.mimeType}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = { onOpenFile(file) }) {
                                    Icon(Icons.Filled.OpenInNew, contentDescription = "Open")
                                }
                                IconButton(onClick = { onShareFile(file) }) {
                                    Icon(Icons.Filled.Share, contentDescription = "Share")
                                }
                                IconButton(onClick = { onSummarizeFile(file) }) {
                                    Icon(Icons.Filled.Summarize, contentDescription = "AI Summarize")
                                }
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.padding(8.dp))
            Text(
                text = if (bn) "AI Summarize চাপলে টেক্সট ফাইলের সারাংশ AI Chat-এ আসবে। PDF/ছবি/ভিডিও Open বাটনে সংশ্লিষ্ট অ্যাপে খুলবে।" else "AI Summarize sends text files to ARU AI (answer in AI Chat). PDFs/images/videos open in their viewer app.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
