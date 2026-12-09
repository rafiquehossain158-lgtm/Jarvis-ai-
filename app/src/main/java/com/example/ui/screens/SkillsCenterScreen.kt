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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.db.ChatMessageEntity
import com.example.data.prefs.AppLanguage
import com.example.skills.JarvisSkills
import com.example.skills.SkillDefinition
import com.example.skills.SkillKind
import com.example.ui.components.HudPanel
import com.example.ui.components.JarvisAccentChip
import com.example.ui.components.JarvisGridButton
import com.example.ui.components.JarvisScreenHeader
import com.example.ui.components.JarvisSectionLabel
import com.example.ui.theme.LocalJarvisHudColors
import com.example.viewmodel.AiUiState
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Mail
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Create
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Summarize
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FactCheck
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.graphics.vector.ImageVector

private fun skillIcon(id: String): ImageVector = when (id) {
    "web_research" -> Icons.Filled.Search
    "ai_writer" -> Icons.Filled.Create
    "story_writer" -> Icons.Filled.MenuBook
    "email_writer" -> Icons.Filled.Mail
    "translator" -> Icons.Filled.Translate
    "pdf_reader" -> Icons.Filled.Description
    "doc_summarizer" -> Icons.Filled.Summarize
    "study" -> Icons.Filled.Lightbulb
    "math" -> Icons.Filled.Calculate
    "coding", "app_dev" -> Icons.Filled.Code
    "image_gen" -> Icons.Filled.Image
    "video_gen" -> Icons.Filled.Movie
    "voice" -> Icons.Filled.Mic
    else -> Icons.Filled.FactCheck
}

/** Modular Skills Center — driven entirely by SkillRegistry (add a skill = add one entry). */
@Composable
fun SkillsCenterScreen(
    language: AppLanguage,
    onOpenSkill: (SkillDefinition) -> Unit,
    modifier: Modifier = Modifier
) {
    val hud = LocalJarvisHudColors.current
    val accent = hud.accentTasks
    val bn = language == AppLanguage.BENGALI

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .testTag("skills_screen"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            JarvisScreenHeader(
                title = if (bn) "AI Skills Center" else "AI Skills Center",
                subtitle = if (bn) "প্রতিটি স্কিলের নিজস্ব ইন্টারফেস — ট্যাপ করে চালু করুন" else "Each skill has its own interface — tap to open",
                accent = accent,
                icon = Icons.Filled.AutoFixHigh
            )
            JarvisSkills.chunked(2).forEach { rowSkills ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    rowSkills.forEach { skill ->
                        JarvisGridButton(
                            title = if (bn) skill.titleBn else skill.titleEn,
                            subtitle = if (bn) skill.subtitleBn else skill.subtitleEn,
                            accent = accent,
                            icon = skillIcon(skill.id),
                            onClick = { onOpenSkill(skill) },
                            modifier = Modifier.weight(1f),
                            testTag = "skill_${skill.id}"
                        )
                    }
                    if (rowSkills.size == 1) Spacer(modifier = Modifier.weight(1f))
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

/** Dedicated interface for one PROMPT skill: own input, run via Jarvis AI, output + history. */
@Composable
fun SkillDetailScreen(
    skill: SkillDefinition,
    language: AppLanguage,
    messages: List<ChatMessageEntity>,
    aiUiState: AiUiState,
    onSendPrompt: (String) -> Unit,
    onOpenRoute: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val hud = LocalJarvisHudColors.current
    val accent = hud.accentTasks
    val bn = language == AppLanguage.BENGALI
    var input by remember(skill.id) { mutableStateOf("") }
    var history by remember(skill.id) { mutableStateOf<List<String>>(emptyList()) }

    val latestAnswer = messages.lastOrNull { it.role == "jarvis" && !it.isError }?.content.orEmpty()
    val busy = aiUiState is AiUiState.Thinking || aiUiState is AiUiState.Streaming

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .testTag("skill_detail_${skill.id}"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            JarvisScreenHeader(
                title = if (bn) skill.titleBn else skill.titleEn,
                subtitle = if (bn) skill.subtitleBn else skill.subtitleEn,
                accent = accent,
                icon = skillIcon(skill.id)
            )

            if (skill.kind != SkillKind.PROMPT) {
                HudPanel(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = if (bn) "এই স্কিলটির নিজস্ব পূর্ণ স্ক্রিন আছে — সেখানে গিয়ে ব্যবহার করুন।" else "This skill has its own full screen — open it to use it properly.",
                        style = androidx.compose.material3.MaterialTheme.typography.bodyMedium
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(onClick = {
                        val route = when (skill.kind) {
                            SkillKind.IMAGE -> "image"
                            SkillKind.VIDEO -> "video"
                            SkillKind.VOICE -> "voice"
                            SkillKind.FILES -> "files"
                            SkillKind.CODING -> "coding"
                            SkillKind.PROMPT -> "core"
                        }
                        onOpenRoute(route)
                    }, modifier = Modifier.fillMaxWidth()) {
                        Text(if (bn) "স্কিল স্ক্রিন খুলুন" else "Open Skill Screen")
                    }
                }
            } else {
                HudPanel(modifier = Modifier.fillMaxWidth()) {
                    JarvisSectionLabel(if (bn) "আপনার ইনপুট" else "Your Input", accent)
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        placeholder = { Text(if (bn) skill.hintBn else skill.hintEn) },
                        modifier = Modifier.fillMaxWidth().testTag("skill_input"),
                        minLines = 2,
                        maxLines = 5
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Button(
                        onClick = {
                            val text = input.trim()
                            if (text.isBlank()) return@Button
                            history = history + text
                            val composed = skill.promptTemplate?.replace("%s", text) ?: text
                            onSendPrompt(composed)
                        },
                        enabled = input.isNotBlank() && !busy,
                        modifier = Modifier.fillMaxWidth().testTag("skill_run")
                    ) {
                        if (busy) CircularProgressIndicator(modifier = Modifier.size(18.dp))
                        Text(" " + (if (bn) "চালান" else "Run Skill"))
                    }
                }

                HudPanel(modifier = Modifier.fillMaxWidth()) {
                    JarvisSectionLabel(if (bn) "আউটপুট" else "Output", accent)
                    if (busy) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp))
                            Text(if (bn) "Jarvis ভাবছে…" else "Jarvis is thinking…")
                        }
                    } else if (latestAnswer.isNotBlank()) {
                        Text(latestAnswer, style = androidx.compose.material3.MaterialTheme.typography.bodyLarge)
                    } else {
                        Text(
                            text = if (bn) "ইনপুট দিয়ে Run Skill চাপুন — উত্তর এখানে আসবে (চ্যাটেও থাকবে)।" else "Enter input and tap Run Skill — the answer will appear here (and in AI Chat).",
                            style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                            color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (history.isNotEmpty()) {
                    HudPanel(modifier = Modifier.fillMaxWidth()) {
                        JarvisSectionLabel(if (bn) "এই স্কিলের হিস্ট্রি" else "Skill History", accent)
                        history.takeLast(10).forEachIndexed { i, line ->
                            Text("${i + 1}. $line", style = androidx.compose.material3.MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 2.dp))
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}
