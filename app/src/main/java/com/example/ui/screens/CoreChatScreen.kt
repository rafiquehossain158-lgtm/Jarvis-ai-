package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.example.data.db.ChatMessageEntity
import com.example.data.prefs.JarvisSettings
import com.example.i18n.JarvisStrings
import com.example.ui.components.ArcReactorCore
import com.example.ui.components.ChatMessageCard
import com.example.ui.components.CoreVisualMode
import com.example.ui.components.HudPanel
import com.example.ui.components.MiniSpeakingWaveBadge
import com.example.ui.components.VoiceWaveformMicButton
import com.example.ui.theme.LocalJarvisHudColors
import com.example.viewmodel.AiUiState
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import com.example.data.prefs.AppLanguage
import com.example.ui.components.JarvisHeroBackground

private fun currentHour(): Int =
    java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)

/** Time-aware greeting shown on an empty home screen. */
private fun smartGreeting(lang: AppLanguage): String {
    val h = currentHour()
    return when (lang) {
        AppLanguage.BENGALI -> when {
            h in 5..11 -> "শুভ সকাল! আজ কী প্ল্যান করছো?"
            h in 12..16 -> "শুভ দুপুর! খেয়েছো তো?"
            h in 17..20 -> "শুভ সন্ধ্যা! দিনটা কেমন গেলো?"
            else -> "রাত হয়ে গেছে, এখনো জেগে আছো?"
        }
        AppLanguage.HINDI -> when {
            h in 5..11 -> "सुप्रभात! आज का क्या प्लान है?"
            h in 12..16 -> "नमस्ते! खाना खा लिया?"
            h in 17..20 -> "शुभ संध्या! दिन कैसा रहा?"
            else -> "रात हो गई है, अभी तक जाग रहे हो?"
        }
        else -> when {
            h in 5..11 -> "Good morning! What's the plan today?"
            h in 12..16 -> "Good afternoon! Have you eaten?"
            h in 17..20 -> "Good evening! How was your day?"
            else -> "It's late, still awake?"
        }
    }
}

/** Context-aware suggestion chips (time of day) placed before the default quick prompts. */
private fun smartPrompts(lang: AppLanguage, base: List<String>): List<String> {
    val h = currentHour()
    val extra = when (lang) {
        AppLanguage.BENGALI -> when {
            h in 5..11 -> listOf("আজকের দিনটা প্ল্যান করে দাও", "একটা মোটিভেশনের কথা বলো")
            h in 12..16 -> listOf("একটু রিলাক্স করার উপায় বলো", "আজকের খবর কী")
            h in 17..20 -> listOf("আমার দিন কেমন গেলো জিজ্ঞেস করো", "একটা সুন্দর গান চালাও")
            else -> listOf("ঘুমের আগে মিষ্টি কিছু বলো", "সকাল সাতটায় অ্যালার্ম দাও")
        }
        AppLanguage.HINDI -> when {
            h in 5..11 -> listOf("आज का दिन प्लान करो", "कुछ मोटिवेशन दो")
            h in 12..16 -> listOf("रिलैक्स करने का तरीका बताओ", "आज की ख़बर क्या है")
            h in 17..20 -> listOf("मुझसे मेरा दिन पूछो", "कोई अच्छा गाना चलाओ")
            else -> listOf("सोने से पहले कुछ मीठा बोलो", "सुबह सात बजे का अलार्म लगाओ")
        }
        else -> when {
            h in 5..11 -> listOf("Plan my day", "Give me some motivation")
            h in 12..16 -> listOf("How can I relax a bit?", "What's in the news?")
            h in 17..20 -> listOf("Ask me about my day", "Play a nice song")
            else -> listOf("Say something sweet before sleep", "Set an alarm for 7 AM")
        }
    }
    return (extra + base).distinct()
}

@Composable
fun CoreChatScreen(
    strings: JarvisStrings,
    settings: JarvisSettings,
    messages: List<ChatMessageEntity>,
    aiUiState: AiUiState,
    isListening: Boolean,
    isSpeaking: Boolean,
    rmsLevel: Float,
    partialTranscript: String,
    voiceError: String?,
    onSendMessage: (String) -> Unit,
    onMicClick: () -> Unit,
    onStopSpeaking: () -> Unit,
    onSpeakMessage: (String) -> Unit,
    onClearChat: () -> Unit,
    onDismissVoiceError: () -> Unit,
    onDismissAiError: () -> Unit,
    onCopiedNotice: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var inputText by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()
    val clipboard = LocalClipboardManager.current
    val hudColors = LocalJarvisHudColors.current
    val glow = hudColors.glowPrimary
    val textShadow = Shadow(color = Color.Black, offset = Offset(0f, 2f), blurRadius = 8f)
    val chips = smartPrompts(settings.language, strings.quickPrompts)

    val coreMode = when {
        isListening -> CoreVisualMode.LISTENING
        aiUiState is AiUiState.Thinking || aiUiState is AiUiState.Streaming -> CoreVisualMode.THINKING
        isSpeaking -> CoreVisualMode.SPEAKING
        else -> CoreVisualMode.IDLE
    }

    val coreStatusLabel = when (coreMode) {
        CoreVisualMode.LISTENING -> strings.coreListening
        CoreVisualMode.THINKING -> strings.coreThinking
        CoreVisualMode.SPEAKING -> strings.coreSpeaking
        CoreVisualMode.IDLE -> if (settings.localOnlyPrivacyMode) strings.coreOfflinePrivacy else strings.coreOnline
    }

    LaunchedEffect(messages.size, aiUiState) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        // Full theme portrait, always visible behind everything.
        JarvisHeroBackground(
            mode = coreMode,
            rmsLevel = rmsLevel,
            modifier = Modifier.fillMaxSize()
        )

        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 760.dp)
                    .fillMaxSize()
                    .padding(horizontal = 14.dp)
            ) {
                // Small top row: privacy chip on the left, clear chat on the right
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    if (settings.localOnlyPrivacyMode) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Shield,
                                contentDescription = null,
                                tint = hudColors.statusWarning,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = strings.privacyActiveBanner,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, shadow = textShadow),
                                color = hudColors.statusWarning,
                                maxLines = 1
                            )
                        }
                    } else {
                        Spacer(modifier = Modifier.width(1.dp))
                    }
                    if (messages.isNotEmpty()) {
                        IconButton(
                            onClick = onClearChat,
                            modifier = Modifier
                                .size(36.dp)
                                .testTag("clear_chat_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteSweep,
                                contentDescription = strings.clearChat,
                                tint = Color(0xFFEAF6F4).copy(alpha = 0.85f),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    } else {
                        Spacer(modifier = Modifier.size(36.dp))
                    }
                }

                // Compact voice error line (tap OK to dismiss)
                AnimatedVisibility(visible = !voiceError.isNullOrBlank()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = null,
                            tint = hudColors.statusCritical,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = voiceError.orEmpty(),
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, shadow = textShadow),
                            color = hudColors.statusCritical,
                            maxLines = 2,
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 6.dp)
                        )
                        TextButton(onClick = onDismissVoiceError) {
                            Text("OK", color = hudColors.statusCritical)
                        }
                    }
                }

                // Open space: the portrait shows through here
                Spacer(modifier = Modifier.weight(1f))

                // Status pill (tap to talk) + stop button while speaking
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    ArcReactorCore(
                        mode = coreMode,
                        rmsLevel = rmsLevel,
                        statusLabel = coreStatusLabel,
                        highIntensity = settings.highIntensityAnimations,
                        coreSize = 112.dp,
                        modifier = Modifier.clickable(onClick = onMicClick)
                    )
                }

                AnimatedVisibility(visible = isSpeaking) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        MiniSpeakingWaveBadge(
                            label = "${strings.coreSpeaking} • ${strings.stopSpeaking}",
                            onStop = onStopSpeaking
                        )
                    }
                }

                AnimatedVisibility(visible = isListening) {
                    Text(
                        text = partialTranscript.ifBlank { strings.micListeningPrompt },
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, shadow = textShadow),
                        color = glow,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                    )
                }

                // Chat: plain text lines, no boxes, small height so the theme stays visible
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 200.dp)
                        .testTag("chat_message_list"),
                    contentPadding = PaddingValues(vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (messages.isEmpty()) {
                        item {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = smartGreeting(settings.language),
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontSize = 15.sp,
                                        shadow = textShadow
                                    ),
                                    color = glow,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = strings.welcomeMessage,
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontSize = 11.sp,
                                        lineHeight = 16.sp,
                                        shadow = textShadow
                                    ),
                                    color = Color(0xFFB8C7C4),
                                    textAlign = TextAlign.Center,
                                    maxLines = 3
                                )
                            }
                        }
                    }

                    items(messages, key = { it.id }) { msg ->
                        ChatMessageCard(
                            message = msg,
                            strings = strings,
                            onSpeak = onSpeakMessage,
                            onCopy = { text ->
                                clipboard.setText(AnnotatedString(text))
                                onCopiedNotice("Copied to clipboard")
                            }
                        )
                    }

                    if (aiUiState is AiUiState.Thinking) {
                        item {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(12.dp),
                                    strokeWidth = 1.5.dp,
                                    color = glow
                                )
                                Text(
                                    text = "${strings.coreThinking}...",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, shadow = textShadow),
                                    color = glow
                                )
                            }
                        }
                    }

                    if (aiUiState is AiUiState.Streaming && aiUiState.text.isNotBlank()) {
                        item {
                            Text(
                                text = com.example.device.VoiceTags.strip(aiUiState.text),
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontSize = 13.sp,
                                    lineHeight = 19.sp,
                                    shadow = textShadow
                                ),
                                color = Color(0xFFEAF6F4),
                                modifier = Modifier.fillMaxWidth(0.92f)
                            )
                        }
                    }

                    if (aiUiState is AiUiState.Error) {
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = aiUiState.message,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, shadow = textShadow),
                                    color = hudColors.statusCritical,
                                    maxLines = 3,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = onDismissAiError) {
                                    Text("OK", color = hudColors.statusCritical)
                                }
                            }
                        }
                    }
                }

                // Smart suggestion chips (light, thin outline)
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    contentPadding = PaddingValues(vertical = 4.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(chips) { prompt ->
                        Text(
                            text = prompt,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                            color = Color(0xFFEAF6F4),
                            maxLines = 1,
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(0x660A0F22))
                                .border(1.dp, glow.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                                .clickable { onSendMessage(prompt) }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }

                // Input dock + mic
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = inputText,
                        onValueChange = { inputText = it },
                        placeholder = {
                            Text(
                                text = strings.inputHint,
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                                color = hudColors.textMuted,
                                maxLines = 1
                            )
                        },
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                        singleLine = false,
                        maxLines = 3,
                        shape = RoundedCornerShape(24.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = glow,
                            unfocusedBorderColor = glow.copy(alpha = 0.35f),
                            focusedContainerColor = Color(0x990A0F22),
                            unfocusedContainerColor = Color(0x800A0F22),
                            cursorColor = glow
                        ),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(
                            onSend = {
                                if (inputText.isNotBlank()) {
                                    onSendMessage(inputText)
                                    inputText = ""
                                }
                            }
                        ),
                        trailingIcon = {
                            IconButton(
                                onClick = {
                                    if (inputText.isNotBlank()) {
                                        onSendMessage(inputText)
                                        inputText = ""
                                    }
                                },
                                enabled = inputText.isNotBlank(),
                                modifier = Modifier.testTag("send_message_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Send,
                                    contentDescription = strings.sendLabel,
                                    tint = if (inputText.isNotBlank()) glow else hudColors.textMuted
                                )
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("chat_input_field")
                    )

                    VoiceWaveformMicButton(
                        isListening = isListening,
                        rmsLevel = rmsLevel,
                        onClick = onMicClick
                    )
                }
            }
        }
    }
}
