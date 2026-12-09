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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.prefs.AppLanguage
import com.example.data.prefs.JarvisSettings
import com.example.i18n.JarvisStrings
import com.example.ui.components.HudPanel
import com.example.ui.components.JarvisAccentChip
import com.example.ui.components.JarvisScreenHeader
import com.example.ui.components.JarvisSectionLabel
import com.example.ui.theme.LocalJarvisHudColors
import java.util.Locale

/**
 * Voice Assistant control room. Every switch/slider here drives the real
 * VoiceEngine / WakeWordService through the ViewModel — nothing is decorative.
 */
@Composable
fun VoiceAssistantScreen(
    strings: JarvisStrings,
    settings: JarvisSettings,
    isListening: Boolean,
    isSpeaking: Boolean,
    partialTranscript: String,
    voiceHistory: List<String>,
    micGranted: Boolean,
    onToggleMic: () -> Unit,
    onSetContinuousListening: (Boolean) -> Unit,
    onSetAutoSpeak: (Boolean) -> Unit,
    onSetSpeechRate: (Float) -> Unit,
    onSetVoicePitch: (Float) -> Unit,
    onSelectLanguage: (AppLanguage) -> Unit,
    onTestVoice: () -> Unit,
    onRequestMicPermission: () -> Unit,
    modifier: Modifier = Modifier
) {
    val hud = LocalJarvisHudColors.current
    val accent = hud.accentCore
    val bn = settings.language == AppLanguage.BENGALI

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .testTag("voice_screen"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            JarvisScreenHeader(
                title = if (bn) "ভয়েস অ্যাসিস্ট্যান্ট" else "AI Voice Assistant",
                subtitle = if (bn) "সরাসরি কথা বললেই উত্তর — Continuous Listening" else "Just speak — Continuous Listening answers without a wake word",
                accent = accent,
                icon = Icons.Filled.Mic
            )

            // Big mic orb — real start/stop
            HudPanel(modifier = Modifier.fillMaxWidth()) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    Box(
                        modifier = Modifier
                            .size(96.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.radialGradient(
                                    if (isListening) listOf(hud.glowPrimary, hud.glowSecondary)
                                    else listOf(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.surface)
                                )
                            )
                            .border(2.dp, accent, CircleShape)
                            .clickable(onClick = onToggleMic)
                            .testTag("voice_mic_orb"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isListening) Icons.Filled.Stop else Icons.Filled.Mic,
                            contentDescription = if (isListening) "Stop" else "Speak",
                            tint = if (isListening) Color(0xFF02060E) else accent,
                            modifier = Modifier.size(40.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = when {
                            isSpeaking -> strings.coreSpeaking
                            isListening -> strings.coreListening
                            else -> if (bn) "মাইক বন্ধ আছে — ট্যাপ করে কথা শুরু করুন" else "Mic is off — tap to start talking"
                        },
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = accent
                    )
                    if (partialTranscript.isNotBlank()) {
                        Text(
                            text = partialTranscript,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                    if (!micGranted) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Button(onClick = onRequestMicPermission, modifier = Modifier.testTag("voice_grant_mic")) {
                            Text(if (bn) "মাইক্রোফোন অনুমতি দিন" else "Grant Microphone Permission")
                        }
                    }
                }
            }

            // Listening modes — these switches really drive VoiceEngine + WakeWordService
            HudPanel(modifier = Modifier.fillMaxWidth()) {
                JarvisSectionLabel(if (bn) "শোনার মোড" else "Listening Modes", accent)
                SwitchRowVoice(
                    label = strings.continuousListeningTitle,
                    subtitle = strings.continuousListeningDesc,
                    checked = settings.continuousListening,
                    onCheckedChange = { enabled ->
                        if (enabled && !micGranted) onRequestMicPermission()
                        onSetContinuousListening(enabled)
                    }
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = if (bn)
                        "Continuous বন্ধ থাকলে ব্যাকগ্রাউন্ডে শুধু “Hey Jarvis” বললেই জাগবে (Wake Word মোড)। Continuous চালু থাকলে সরাসরি যেকোনো কথা বললেই উত্তর আসবে, আর ব্যাকগ্রাউন্ডে Foreground Service-এর দৃশ্যমান মাইক্রোফোন নোটিফিকেশন থাকবে।"
                    else
                        "With Continuous OFF, the background service wakes only on \"Hey Jarvis\" (Wake-Word mode). With Continuous ON, any direct speech is answered, and a visible microphone notification stays in the background.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(10.dp))
                SwitchRowVoice(
                    label = strings.autoSpeakLabel,
                    checked = settings.autoSpeakResponses,
                    onCheckedChange = onSetAutoSpeak
                )
            }

            // Language + voice presets
            HudPanel(modifier = Modifier.fillMaxWidth()) {
                JarvisSectionLabel(if (bn) "ভাষা ও কণ্ঠ" else "Language & Voice", accent)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    AppLanguage.entries.forEach { lang ->
                        JarvisAccentChip(
                            label = lang.nativeLabel,
                            selected = settings.language == lang,
                            accent = accent,
                            onClick = { onSelectLanguage(lang) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "${strings.speechRateLabel}: ${String.format(Locale.US, "%.2fx", settings.speechRate)}",
                    style = MaterialTheme.typography.labelMedium
                )
                Slider(value = settings.speechRate, onValueChange = onSetSpeechRate, valueRange = 0.6f..1.6f)
                Text(
                    text = "${strings.voicePitchLabel}: ${String.format(Locale.US, "%.2fx", settings.voicePitch)}",
                    style = MaterialTheme.typography.labelMedium
                )
                Slider(value = settings.voicePitch, onValueChange = onSetVoicePitch, valueRange = 0.7f..1.4f)
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (bn) "কণ্ঠ প্রিসেট (System TTS Pitch)" else "Voice Presets (System TTS pitch)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    JarvisAccentChip(
                        label = if (bn) "মহিলা কণ্ঠ" else "Female Voice",
                        selected = settings.voicePitch > 1.0f,
                        accent = accent,
                        onClick = { onSetVoicePitch(1.15f) },
                        modifier = Modifier.weight(1f)
                    )
                    JarvisAccentChip(
                        label = if (bn) "পুরুষ কণ্ঠ" else "Male Voice",
                        selected = settings.voicePitch < 1.0f,
                        accent = accent,
                        onClick = { onSetVoicePitch(0.85f) },
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Button(onClick = onTestVoice, modifier = Modifier.fillMaxWidth().testTag("voice_test")) {
                    Icon(Icons.Filled.VolumeUp, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(" " + strings.testVoiceLabel)
                }
            }

            // Voice command history (real, from actual voice utterances this session)
            HudPanel(modifier = Modifier.fillMaxWidth()) {
                JarvisSectionLabel(if (bn) "ভয়েস কমান্ড হিস্ট্রি" else "Voice Command History", accent)
                if (voiceHistory.isEmpty()) {
                    Text(
                        text = if (bn) "এখনো কোনো ভয়েস কমান্ড নেই — মাইক চালু করে কথা বলুন।" else "No voice commands yet — tap the mic and speak.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    voiceHistory.take(20).forEachIndexed { i, line ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "${i + 1}.",
                                style = MaterialTheme.typography.labelMedium,
                                color = accent
                            )
                            Text(text = line, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun SwitchRowVoice(
    label: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable { onCheckedChange(!checked) }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(label, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
