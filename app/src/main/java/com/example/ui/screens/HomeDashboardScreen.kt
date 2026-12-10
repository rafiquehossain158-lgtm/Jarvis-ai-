package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.data.prefs.AppLanguage
import com.example.i18n.JarvisStrings
import com.example.ui.components.ArcReactorCore
import com.example.ui.components.CoreVisualMode
import com.example.ui.components.JarvisGridButton
import com.example.ui.components.JarvisHeroBackground
import com.example.ui.components.JarvisScreenHeader
import com.example.ui.components.JarvisWideAction
import com.example.ui.theme.LocalJarvisHudColors

private fun greeting(lang: AppLanguage): String {
    val h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
    return when (lang) {
        AppLanguage.BENGALI -> when {
            h in 5..11 -> "শুভ সকাল"
            h in 12..16 -> "শুভ দুপুর"
            h in 17..20 -> "শুভ সন্ধ্যা"
            else -> "শুভ রাত্রি"
        }
        AppLanguage.HINDI -> when {
            h in 5..11 -> "सुप्रभात"
            h in 12..16 -> "नमस्ते"
            h in 17..20 -> "शुभ संध्या"
            else -> "शुभ रात्रि"
        }
        else -> when {
            h in 5..11 -> "Good morning"
            h in 12..16 -> "Good afternoon"
            h in 17..20 -> "Good evening"
            else -> "Good night"
        }
    }
}

/**
 * Next-Gen Home Dashboard. Every button opens a real screen (real destination,
 * real actions inside) — nothing here is decorative. Existing screens are kept.
 */
@Composable
fun HomeDashboardScreen(
    strings: JarvisStrings,
    language: AppLanguage,
    isListening: Boolean,
    isSpeaking: Boolean,
    rmsLevel: Float,
    onNavigate: (String) -> Unit,
    onMicClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val hud = LocalJarvisHudColors.current
    val bn = language == AppLanguage.BENGALI
    val coreMode = when {
        isListening -> CoreVisualMode.LISTENING
        isSpeaking -> CoreVisualMode.SPEAKING
        else -> CoreVisualMode.IDLE
    }

    Box(modifier = modifier.fillMaxSize()) {
        JarvisHeroBackground(mode = coreMode, rmsLevel = rmsLevel, modifier = Modifier.fillMaxSize())
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth()) {
                JarvisScreenHeader(
                    title = strings.appTitle,
                    subtitle = if (bn) "সুপার অ্যাসিস্ট্যান্ট ড্যাশবোর্ড — সব স্কিল এক জায়গায়" else "Super Assistant Dashboard — all skills in one place",
                    accent = hud.accentCore,
                    icon = Icons.Filled.Home
                )
                Spacer(modifier = Modifier.height(10.dp))

                // Animated JARVIS Core (existing component, real status)
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    ArcReactorCore(
                        mode = coreMode,
                        rmsLevel = rmsLevel,
                        statusLabel = when {
                            isListening -> strings.coreListening
                            isSpeaking -> strings.coreSpeaking
                            else -> strings.coreOnline
                        },
                        highIntensity = true,
                        coreSize = 112.dp
                    )
                }
                Text(
                    text = greeting(language) + if (bn) " — বলুন, কী করব?" else " — what can I do for you?",
                    style = MaterialTheme.typography.bodyMedium,
                    color = hud.glowPrimary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 12.dp)
                )

                // Row 1: Voice + AI Chat
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    JarvisGridButton(
                        title = if (bn) "ভয়েস অ্যাসিস্ট্যান্ট" else "Voice Assistant",
                        subtitle = if (bn) "সরাসরি কথা বলুন" else "Just speak, hands-free",
                        accent = hud.accentCore,
                        icon = Icons.Filled.Mic,
                        onClick = { onNavigate("voice") },
                        modifier = Modifier.weight(1f),
                        testTag = "dash_voice"
                    )
                    JarvisGridButton(
                        title = if (bn) "AI চ্যাট" else "AI Chat",
                        subtitle = if (bn) "সব প্রশ্নের উত্তর" else "Ask anything",
                        accent = hud.accentAgent,
                        icon = Icons.Filled.AutoAwesome,
                        onClick = { onNavigate("core") },
                        modifier = Modifier.weight(1f),
                        testTag = "dash_chat"
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))

                // Row 2: Image + Video
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    JarvisGridButton(
                        title = if (bn) "ছবি তৈরি" else "Image Creator",
                        subtitle = if (bn) "Text থেকে Image" else "Text-to-Image",
                        accent = hud.accentAgent,
                        icon = Icons.Filled.Image,
                        onClick = { onNavigate("image") },
                        modifier = Modifier.weight(1f),
                        testTag = "dash_image"
                    )
                    JarvisGridButton(
                        title = if (bn) "ভিডিও তৈরি" else "Video Creator",
                        subtitle = if (bn) "Text থেকে Video" else "Text-to-Video",
                        accent = hud.accentConfig,
                        icon = Icons.Filled.Movie,
                        onClick = { onNavigate("video") },
                        modifier = Modifier.weight(1f),
                        testTag = "dash_video"
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))

                // AI Image Editor (new module — existing Image Creator above is untouched)
                JarvisWideAction(
                    title = if (bn) "AI ছবি এডিটর" else "AI Image Editor",
                    subtitle = if (bn) "Gallery/Camera ছবি এডিট · Before/After" else "Edit Gallery/Camera photos · Before/After",
                    accent = hud.accentAgent,
                    icon = Icons.Filled.AutoFixHigh,
                    onClick = { onNavigate("image_edit") },
                    testTag = "dash_image_edit"
                )
                Spacer(modifier = Modifier.height(10.dp))

                // Row 3: Skills + Automation
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    JarvisGridButton(
                        title = if (bn) "AI Skills" else "AI Skills",
                        subtitle = if (bn) "১৫টি+ স্কিল সেন্টার" else "Skills Center",
                        accent = hud.accentTasks,
                        icon = Icons.Filled.AutoFixHigh,
                        onClick = { onNavigate("skills") },
                        modifier = Modifier.weight(1f),
                        testTag = "dash_skills"
                    )
                    JarvisGridButton(
                        title = if (bn) "অটোমেশন" else "Automation",
                        subtitle = if (bn) "ফোন নিয়ন্ত্রণ" else "Phone control",
                        accent = hud.accentSystems,
                        icon = Icons.Filled.Tune,
                        onClick = { onNavigate("systems") },
                        modifier = Modifier.weight(1f),
                        testTag = "dash_automation"
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))

                // Row 4: Coding + Files
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    JarvisGridButton(
                        title = if (bn) "কোডিং স্টুডিও" else "Coding Studio",
                        subtitle = if (bn) "Code লিখুন ও ব্যাখ্যা" else "Generate & explain code",
                        accent = hud.accentSecurity,
                        icon = Icons.Filled.Code,
                        onClick = { onNavigate("coding") },
                        modifier = Modifier.weight(1f),
                        testTag = "dash_coding"
                    )
                    JarvisGridButton(
                        title = if (bn) "ফাইল ম্যানেজার" else "File Manager",
                        subtitle = if (bn) "PDF ও ডকুমেন্ট" else "Files & documents",
                        accent = hud.accentSystems,
                        icon = Icons.Filled.FolderOpen,
                        onClick = { onNavigate("files") },
                        modifier = Modifier.weight(1f),
                        testTag = "dash_files"
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))

                // Agent (existing powerful feature — kept)
                JarvisGridButton(
                    title = if (bn) "AI এজেন্ট" else "AI Agent",
                    subtitle = if (bn) "ব্রাউজারে ধাপে ধাপে কাজ করবে" else "Browses & acts step-by-step",
                    accent = hud.accentAgent,
                    icon = Icons.Filled.SmartToy,
                    onClick = { onNavigate("agent") },
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "dash_agent"
                )
                Spacer(modifier = Modifier.height(10.dp))

                // PROTECT — deliberately separate, wide and distinct
                JarvisWideAction(
                    title = if (bn) "PROTECT — সুরক্ষা ড্যাশবোর্ড" else "PROTECT — Security Dashboard",
                    subtitle = if (bn) "পারমিশন মনিটর • প্রাইভেসি • স্ক্যান" else "Permission Monitor • Privacy • Scan",
                    accent = hud.accentSecurity,
                    icon = Icons.Filled.Shield,
                    onClick = { onNavigate("security") },
                    testTag = "dash_protect"
                )
                Spacer(modifier = Modifier.height(10.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    JarvisGridButton(
                        title = if (bn) "সেটিংস" else "Settings",
                        subtitle = if (bn) "ভাষা • ভয়েস • API" else "Language • Voice • API",
                        accent = hud.accentConfig,
                        icon = Icons.Filled.Settings,
                        onClick = { onNavigate("config") },
                        modifier = Modifier.weight(1f),
                        testTag = "dash_settings"
                    )
                    JarvisGridButton(
                        title = if (bn) "দ্রুত কথা বলুন" else "Tap to Talk",
                        subtitle = if (isListening) strings.coreListening else strings.micTapToSpeak,
                        accent = hud.accentCore,
                        icon = Icons.Filled.Mic,
                        onClick = onMicClick,
                        modifier = Modifier.weight(1f),
                        testTag = "dash_mic"
                    )
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}
