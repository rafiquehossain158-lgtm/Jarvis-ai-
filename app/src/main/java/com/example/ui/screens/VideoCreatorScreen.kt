package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.widget.VideoView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.prefs.AppLanguage
import com.example.data.prefs.JarvisSettings
import com.example.ui.components.HudPanel
import com.example.ui.components.JarvisAccentChip
import com.example.ui.components.JarvisScreenHeader
import com.example.ui.components.JarvisSectionLabel
import com.example.ui.theme.LocalJarvisHudColors

/**
 * Real Video Creator architecture (Runway provider).
 * Without an API key it clearly asks for configuration — it never shows a fake/demo video.
 * With a key it makes a real API call, polls progress, downloads the MP4 to Movies/Jarvis
 * and previews it here.
 */
@Composable
fun VideoCreatorScreen(
    settings: JarvisSettings,
    language: AppLanguage,
    busy: Boolean,
    progress: Int,
    resultUri: String?,
    error: String?,
    onGenerate: (prompt: String, ratio: String, durationSec: Int, imageUrl: String?) -> Unit,
    onSaveConfig: (provider: String, apiKey: String, baseUrl: String, model: String) -> Unit,
    onClearError: () -> Unit,
    modifier: Modifier = Modifier
) {
    val hud = LocalJarvisHudColors.current
    val accent = hud.accentConfig
    val bn = language == AppLanguage.BENGALI
    val context = LocalContext.current

    var prompt by remember { mutableStateOf("") }
    var style by remember { mutableStateOf("Cinematic") }
    var ratio by remember { mutableStateOf("16:9") }
    var duration by remember { mutableStateOf(5) }
    var imageUrl by remember { mutableStateOf("") }

    var provider by remember(settings.videoProvider) { mutableStateOf(settings.videoProvider) }
    var apiKey by remember(settings.videoApiKey) { mutableStateOf(settings.videoApiKey) }
    var baseUrl by remember(settings.videoBaseUrl) { mutableStateOf(settings.videoBaseUrl) }
    var model by remember(settings.videoModel) { mutableStateOf(settings.videoModel) }

    val hasKey = settings.videoApiKey.isNotBlank()

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .testTag("video_screen"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            JarvisScreenHeader(
                title = if (bn) "ভিডিও তৈরি করুন" else "Video Creator",
                subtitle = if (bn) "Text/Image থেকে আসল ভিডিও — Provider API Key দরকার" else "Real text-to-video — provider API key required",
                accent = accent,
                icon = Icons.Filled.Movie
            )

            HudPanel(modifier = Modifier.fillMaxWidth(), accentColor = hud.statusCritical) {
                JarvisSectionLabel(if (bn) "⛔ Paid API Disabled" else "⛔ Paid API Disabled", hud.statusCritical)
                Text(
                    text = if (bn)
                        "Runway একটি Paid API — FREE policy-তে সম্পূর্ণ ব্লক করা। Key থাকলেও কোনো request পাঠানো হয় না, কোনো টাকা কাটে না। এই মুহূর্তে ফ্রি ক্লাউড ভিডিও বিকল্প নেই।"
                    else
                        "Runway is a PAID API — fully blocked under FREE policy. No request is sent even with a saved key; nothing is charged. No free cloud video alternative exists right now.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            if (!hasKey) {
                HudPanel(modifier = Modifier.fillMaxWidth(), accentColor = hud.statusWarning) {
                    JarvisSectionLabel("API REQUIRED", hud.statusWarning)
                    Text(
                        text = if (bn)
                            "ভিডিও তৈরির জন্য একটি Video Provider (যেমন Runway) API Key লাগবে। নিচে Provider Configuration-এ Key বসিয়ে Save করুন — Key ছাড়া কোনো ভিডিও তৈরি হবে না, এবং কোনো Fake Result দেখানো হবে না।"
                        else
                            "Video generation needs a provider API key (e.g. Runway). Add it in Provider Configuration below and tap Save. Without a key nothing is generated — and no fake result is shown.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            HudPanel(modifier = Modifier.fillMaxWidth()) {
                JarvisSectionLabel(if (bn) "ভিডিও প্রম্পট" else "Video Prompt", accent)
                OutlinedTextField(
                    value = prompt, onValueChange = { prompt = it },
                    placeholder = { Text(if (bn) "কী ভিডিও চান বর্ণনা করুন…" else "Describe the video you want…") },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp).testTag("video_prompt"),
                    maxLines = 4
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = imageUrl, onValueChange = { imageUrl = it },
                    placeholder = { Text(if (bn) "Image URL (ঐচ্ছিক, Image-to-Video-এর জন্য)" else "Image URL (optional, for Image-to-Video)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(10.dp))
                JarvisSectionLabel(if (bn) "স্টাইল" else "Style", accent)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Cinematic", "Anime", "Realistic", "3D").forEach { s ->
                        JarvisAccentChip(s, style == s, accent, { style = s }, Modifier.weight(1f))
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                JarvisSectionLabel(if (bn) "অনুপাত" else "Aspect Ratio", accent)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("16:9", "9:16", "1:1").forEach { r ->
                        JarvisAccentChip(r, ratio == r, accent, { ratio = r }, Modifier.weight(1f))
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                JarvisSectionLabel(if (bn) "সময়কাল (সেকেন্ড)" else "Duration (seconds)", accent)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(5, 10).forEach { d ->
                        JarvisAccentChip("${d}s", duration == d, accent, { duration = d }, Modifier.weight(1f))
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))

                error?.let { msg ->
                    Text(msg, style = MaterialTheme.typography.bodyMedium, color = hud.statusCritical, modifier = Modifier.fillMaxWidth())
                    TextButton(onClick = onClearError) { Text("OK") }
                    Spacer(modifier = Modifier.height(6.dp))
                }

                if (busy) {
                    LinearProgressIndicator(progress = { (progress.coerceIn(0, 100)) / 100f }, modifier = Modifier.fillMaxWidth().height(8.dp))
                    Text(
                        text = (if (bn) "তৈরি হচ্ছে… " else "Generating… ") + "$progress%",
                        style = MaterialTheme.typography.labelMedium,
                        color = accent,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }

                Button(
                    onClick = {
                        val styled = if (style.isBlank()) prompt else prompt.trim() + ", " + style.lowercase() + " style"
                        onGenerate(styled, ratio, duration, imageUrl.ifBlank { null })
                    },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth().testTag("video_generate")
                ) {
                    Text(if (busy) (if (bn) "তৈরি হচ্ছে…" else "Generating…") else if (bn) "ভিডিও তৈরি করুন" else "Generate Video")
                }
                Text(
                    text = if (bn) "ভিডিও তৈরি হলে Movies/Jarvis ফোল্ডারে সেভ হবে।" else "Generated videos are saved to Movies/Jarvis.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }

            resultUri?.let { uriStr ->
                HudPanel(modifier = Modifier.fillMaxWidth()) {
                    JarvisSectionLabel(if (bn) "ভিডিও প্রিভিউ" else "Video Preview", accent)
                    AndroidView(
                        factory = { ctx ->
                            VideoView(ctx).apply {
                                setVideoURI(Uri.parse(uriStr))
                                setOnPreparedListener { it.isLooping = true; it.start() }
                                setOnErrorListener { _, _, _ -> true }
                            }
                        },
                        modifier = Modifier.fillMaxWidth().height(240.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = {
                            val uri = Uri.parse(uriStr)
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "video/mp4"
                                putExtra(Intent.EXTRA_STREAM, uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            runCatching {
                                context.startActivity(Intent.createChooser(intent, "Share video").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Filled.Share, contentDescription = null)
                        Text(" " + (if (bn) "শেয়ার / সেভ অবস্থান দেখুন" else "Share"))
                    }
                }
            }

            HudPanel(modifier = Modifier.fillMaxWidth()) {
                JarvisSectionLabel(if (bn) "Provider কনফিগারেশন" else "Provider Configuration", accent)
                OutlinedTextField(
                    value = apiKey, onValueChange = { apiKey = it },
                    label = { Text("API Key (saved only on this device)") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth().testTag("video_api_key")
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(value = baseUrl, onValueChange = { baseUrl = it }, label = { Text("Base URL") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(value = model, onValueChange = { model = it }, label = { Text("Model") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { onSaveConfig(provider, apiKey, baseUrl, model) },
                    modifier = Modifier.fillMaxWidth().testTag("video_save_config")
                ) {
                    Text(if (bn) "Provider সেভ করুন" else "Save Provider")
                }
                Text(
                    text = if (bn) "বর্তমান Provider: Runway-স্টাইল API (POST /v1/tasks + polling)।" else "Current provider: Runway-style API (POST /v1/tasks + polling).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}
