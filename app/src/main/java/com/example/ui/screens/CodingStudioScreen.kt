package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Save
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.example.data.db.ChatMessageEntity
import com.example.data.prefs.AppLanguage
import com.example.ui.components.HudPanel
import com.example.ui.components.JarvisAccentChip
import com.example.ui.components.JarvisScreenHeader
import com.example.ui.components.JarvisSectionLabel
import com.example.ui.theme.LocalJarvisHudColors
import com.example.viewmodel.AiUiState

private fun extFor(lang: String): String = when (lang.lowercase()) {
    "kotlin" -> "kt"
    "python" -> "py"
    "javascript" -> "js"
    "typescript" -> "ts"
    "java" -> "java"
    "c++" -> "cpp"
    "c#" -> "cs"
    "html" -> "html"
    else -> "txt"
}

/** AI Coding Studio: editor + generate/explain/debug via Jarvis AI, copy & real file export. */
@Composable
fun CodingStudioScreen(
    language: AppLanguage,
    messages: List<ChatMessageEntity>,
    aiUiState: AiUiState,
    onSendPrompt: (String) -> Unit,
    onExportCode: (String, String) -> Unit,
    onCopiedNotice: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val hud = LocalJarvisHudColors.current
    val accent = hud.accentSecurity
    val bn = language == AppLanguage.BENGALI
    val clipboard = LocalClipboardManager.current

    var codeLang by remember { mutableStateOf("Kotlin") }
    var mode by remember { mutableStateOf(if (bn) "তৈরি করুন" else "Generate") }
    var editor by remember { mutableStateOf("") }
    var history by remember { mutableStateOf<List<String>>(emptyList()) }

    val latestAnswer = messages.lastOrNull { it.role == "jarvis" && !it.isError }?.content.orEmpty()
    val busy = aiUiState is AiUiState.Thinking || aiUiState is AiUiState.Streaming

    fun composedPrompt(input: String): String {
        val instruction = when (mode) {
            "Explain", "বুঝিয়ে দিন" -> "Explain this $codeLang code clearly, line by line, in simple language:\n\n$input"
            "Debug", "ভুল ঠিক করুন" -> "Find the bugs/errors in this $codeLang code, explain them and give the corrected full code:\n\n$input"
            else -> "Write complete, runnable $codeLang code for this task. Give the full code in one code block, then a short explanation:\n\n$input"
        }
        return instruction
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .testTag("coding_screen"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            JarvisScreenHeader(
                title = if (bn) "AI Coding Studio" else "AI Coding Studio",
                subtitle = if (bn) "কোড লিখুন, ব্যাখ্যা ও ডিবাগ করান" else "Generate, explain and debug code with Jarvis AI",
                accent = accent,
                icon = Icons.Filled.Code
            )

            HudPanel(modifier = Modifier.fillMaxWidth()) {
                JarvisSectionLabel(if (bn) "ভাষা" else "Language", accent)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf("Kotlin", "Python", "JavaScript", "Java", "C++", "HTML")) { l ->
                        JarvisAccentChip(l, codeLang == l, accent, { codeLang = l })
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                JarvisSectionLabel(if (bn) "মোড" else "Mode", accent)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val modes = if (bn) listOf("তৈরি করুন", "বুঝিয়ে দিন", "ভুল ঠিক করুন") else listOf("Generate", "Explain", "Debug")
                    modes.forEach { m ->
                        JarvisAccentChip(m, mode == m, accent, { mode = m }, Modifier.weight(1f))
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                JarvisSectionLabel(if (bn) "এডিটর / টাস্ক" else "Editor / Task", accent)
                OutlinedTextField(
                    value = editor, onValueChange = { editor = it },
                    placeholder = { Text(if (bn) "টাস্ক লিখুন অথবা কোড পেস্ট করুন…" else "Describe the task or paste code…") },
                    modifier = Modifier.fillMaxWidth().height(160.dp).testTag("coding_editor"),
                    maxLines = 12
                )
                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = {
                        val text = editor.trim()
                        if (text.isBlank()) return@Button
                        history = history + "[$codeLang/$mode] " + text.take(80)
                        onSendPrompt(composedPrompt(text))
                    },
                    enabled = editor.isNotBlank() && !busy,
                    modifier = Modifier.fillMaxWidth().testTag("coding_run")
                ) {
                    if (busy) CircularProgressIndicator(modifier = Modifier.size(18.dp))
                    Text(" " + (if (bn) "Jarvis-কে বলুন" else "Ask Jarvis"))
                }
            }

            HudPanel(modifier = Modifier.fillMaxWidth()) {
                JarvisSectionLabel(if (bn) "আউটপুট" else "Output", accent)
                if (busy) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp))
                        Text(if (bn) "কোড তৈরি হচ্ছে…" else "Generating code…")
                    }
                } else if (latestAnswer.isNotBlank()) {
                    Text(latestAnswer, style = MaterialTheme.typography.bodyMedium)
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(latestAnswer))
                                onCopiedNotice("Copied to clipboard")
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Filled.ContentCopy, contentDescription = null)
                            Text(" " + (if (bn) "কপি" else "Copy"))
                        }
                        Button(
                            onClick = { onExportCode("jarvis_code_${System.currentTimeMillis()}.${extFor(codeLang)}", latestAnswer) },
                            modifier = Modifier.weight(1f).testTag("coding_export")
                        ) {
                            Icon(Icons.Filled.Save, contentDescription = null)
                            Text(" " + (if (bn) "ফাইল সেভ" else "Save File"))
                        }
                    }
                    Text(
                        text = if (bn) "Save File → Download/Jarvis ফোল্ডারে আসল ফাইল তৈরি করে।" else "Save File creates a real file in Download/Jarvis.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                } else {
                    Text(
                        if (bn) "টাস্ক লিখে Ask Jarvis চাপুন — কোড উত্তরসহ এখানে আসবে।" else "Write a task and tap Ask Jarvis — code with explanation appears here.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (history.isNotEmpty()) {
                HudPanel(modifier = Modifier.fillMaxWidth()) {
                    JarvisSectionLabel(if (bn) "কোডিং হিস্ট্রি" else "Coding History", accent)
                    history.takeLast(10).forEachIndexed { i, line ->
                        Text("${i + 1}. $line", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 2.dp))
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}
