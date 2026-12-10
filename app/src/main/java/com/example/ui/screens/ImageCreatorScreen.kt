package com.example.ui.screens

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.data.prefs.AppLanguage
import com.example.data.prefs.JarvisSettings
import com.example.ui.components.HudPanel
import com.example.ui.components.JarvisAccentChip
import com.example.ui.components.JarvisScreenHeader
import com.example.ui.components.JarvisSectionLabel
import com.example.ui.theme.LocalJarvisHudColors

@Composable
private fun rememberBitmapFromUri(uriString: String?) =
    remember(uriString) {
        if (uriString.isNullOrBlank()) null else runCatching {
            // content:// URIs need a context; file:// can be decoded by path.
            val bmp = if (uriString.startsWith("content://")) null else
                BitmapFactory.decodeFile(Uri.parse(uriString).path)
            bmp
        }.getOrNull()
    }

/**
 * Real Image Creator. Text-to-Image works out of the box via Pollinations (no key).
 * OpenAI-compatible provider (with user's own key) adds text-to-image + image editing.
 * Nothing here is fake/demo: a result only appears after a real provider response,
 * saved into Pictures/Jarvis.
 */
@Composable
fun ImageCreatorScreen(
    settings: JarvisSettings,
    language: AppLanguage,
    busy: Boolean,
    resultUri: String?,
    error: String?,
    historyUris: List<String>,
    onGenerate: (prompt: String, style: String, ratio: String, imageToImage: Boolean, sourceUri: String?) -> Unit,
    onSaveConfig: (provider: String, apiKey: String, baseUrl: String, model: String) -> Unit,
    onClearError: () -> Unit,
    onDismissResult: () -> Unit,
    modifier: Modifier = Modifier,
    /** Additive: opens the dedicated AI Image Editor module. Null-safe/defaulted so existing callers are unaffected. */
    onOpenEditor: (() -> Unit)? = null
) {
    val hud = LocalJarvisHudColors.current
    val accent = hud.accentAgent
    val bn = language == AppLanguage.BENGALI
    val context = LocalContext.current

    var prompt by remember { mutableStateOf("") }
    var style by remember { mutableStateOf("Photo") }
    var ratio by remember { mutableStateOf("1:1") }
    var modeImageToImage by remember { mutableStateOf(false) }
    var sourceUri by remember { mutableStateOf<String?>(null) }

    var provider by remember(settings.imageProvider) { mutableStateOf(settings.imageProvider) }
    var apiKey by remember(settings.imageApiKey) { mutableStateOf(settings.imageApiKey) }
    var baseUrl by remember(settings.imageBaseUrl) { mutableStateOf(settings.imageBaseUrl) }
    var model by remember(settings.imageModel) { mutableStateOf(settings.imageModel) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) sourceUri = uri.toString()
    }

    val resultBitmap = rememberBitmapFromUri(resultUri)
    val sourceBitmap = rememberBitmapFromUri(sourceUri)
    // content:// result/source (MediaStore) needs context decoding:
    val resultBitmapFromStream = remember(resultUri) {
        if (resultUri.isNullOrBlank() || resultBitmap != null) resultBitmap else runCatching {
            context.contentResolver.openInputStream(Uri.parse(resultUri))?.use { BitmapFactory.decodeStream(it) }
        }.getOrNull()
    }
    val sourceBitmapFromStream = remember(sourceUri) {
        if (sourceUri.isNullOrBlank() || sourceBitmap != null) sourceBitmap else runCatching {
            context.contentResolver.openInputStream(Uri.parse(sourceUri))?.use { BitmapFactory.decodeStream(it) }
        }.getOrNull()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .testTag("image_screen"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            JarvisScreenHeader(
                title = if (bn) "ছবি তৈরি করুন" else "Image Creator",
                subtitle = if (bn) "Text থেকে আসল ছবি — Pollinations (Key ছাড়া) অথবা আপনার API Provider" else "Real text-to-image — Pollinations (no key) or your API provider",
                accent = accent,
                icon = Icons.Filled.Image
            )

            HudPanel(modifier = Modifier.fillMaxWidth()) {
                JarvisSectionLabel(if (bn) "মোড" else "Mode", accent)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    JarvisAccentChip(if (bn) "Text → Image" else "Text-to-Image", !modeImageToImage, accent, { modeImageToImage = false }, Modifier.weight(1f))
                    JarvisAccentChip(if (bn) "Image → Image" else "Image-to-Image", modeImageToImage, accent, { modeImageToImage = true }, Modifier.weight(1f))
                }
                if (onOpenEditor != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = onOpenEditor,
                        modifier = Modifier.fillMaxWidth().testTag("image_open_editor")
                    ) {
                        Text(if (bn) "🪄 সম্পূর্ণ AI Image Editor খুলুন (Gallery/Camera + Before/After)" else "🪄 Open Full AI Image Editor (Gallery/Camera + Before/After)")
                    }
                }
                if (modeImageToImage) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = if (bn) "Image-to-Image-এর জন্য OpenAI-compatible Provider ও API Key দরকার (নিচে কনফিগার করুন)।" else "Image-to-Image needs the OpenAI-compatible provider with an API key (configure below).",
                        style = MaterialTheme.typography.bodySmall,
                        color = hud.statusWarning
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedButton(onClick = { picker.launch("image/*") }, modifier = Modifier.fillMaxWidth().testTag("image_pick_source")) {
                        Text(if (sourceUri == null) (if (bn) "সোর্স ছবি বেছে নিন" else "Pick Source Image") else (if (bn) "ছবি বদলান" else "Change Source Image"))
                    }
                    sourceBitmapFromStream?.let { bmp ->
                        Image(bitmap = bmp.asImageBitmap(), contentDescription = "Source", modifier = Modifier.fillMaxWidth().height(160.dp).clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Crop)
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                JarvisSectionLabel(if (bn) "প্রম্পট" else "Prompt", accent)
                OutlinedTextField(
                    value = prompt,
                    onValueChange = { prompt = it },
                    placeholder = { Text(if (bn) "কী ছবি চান বর্ণনা করুন…" else "Describe the image you want…") },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp).testTag("image_prompt"),
                    maxLines = 4
                )
                Spacer(modifier = Modifier.height(6.dp))
                OutlinedButton(
                    onClick = {
                        prompt = (prompt.trim() + ", ultra detailed, high quality, sharp focus, beautiful lighting").trim(',', ' ')
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (bn) "Prompt Enhance করুন" else "Enhance Prompt")
                }
                Spacer(modifier = Modifier.height(10.dp))
                JarvisSectionLabel(if (bn) "স্টাইল" else "Style", accent)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf("Photo", "Anime", "Digital Art", "Cinematic", "3D", "Sketch")) { s ->
                        JarvisAccentChip(s, style == s, accent, { style = s })
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                JarvisSectionLabel(if (bn) "অনুপাত (Aspect Ratio)" else "Aspect Ratio", accent)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("1:1", "16:9", "9:16", "4:3").forEach { r ->
                        JarvisAccentChip(r, ratio == r, accent, { ratio = r }, Modifier.weight(1f))
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))

                error?.let { msg ->
                    Text(msg, style = MaterialTheme.typography.bodyMedium, color = hud.statusCritical, modifier = Modifier.fillMaxWidth())
                    TextButton(onClick = onClearError) { Text("OK") }
                    Spacer(modifier = Modifier.height(6.dp))
                }

                Button(
                    onClick = { onGenerate(prompt, style, ratio, modeImageToImage, sourceUri) },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth().testTag("image_generate")
                ) {
                    if (busy) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text(" " + (if (bn) "তৈরি হচ্ছে…" else "Generating…"))
                    } else {
                        Text(if (bn) "ছবি তৈরি করুন" else "Generate Image")
                    }
                }
                Text(
                    text = if (bn) "ছবি তৈরি হলে Pictures/Jarvis ফোল্ডারে সেভ হবে।" else "Generated images are saved to Pictures/Jarvis.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }

            resultBitmapFromStream?.let { bmp ->
                HudPanel(modifier = Modifier.fillMaxWidth()) {
                    JarvisSectionLabel(if (bn) "ফলাফল" else "Result", accent)
                    Image(bitmap = bmp.asImageBitmap(), contentDescription = "Generated image", modifier = Modifier.fillMaxWidth().height(300.dp).clip(RoundedCornerShape(16.dp)), contentScale = ContentScale.Crop)
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                resultUri?.let { uriStr ->
                                    val uri = Uri.parse(uriStr)
                                    val intent = Intent(Intent.ACTION_SEND).apply {
                                        type = "image/jpeg"
                                        putExtra(Intent.EXTRA_STREAM, uri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    runCatching {
                                        context.startActivity(Intent.createChooser(intent, "Share image").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(" " + (if (bn) "শেয়ার" else "Share"))
                        }
                        OutlinedButton(onClick = onDismissResult, modifier = Modifier.weight(1f)) {
                            Text(if (bn) "বন্ধ করুন" else "Dismiss")
                        }
                    }
                }
            }

            if (historyUris.isNotEmpty()) {
                HudPanel(modifier = Modifier.fillMaxWidth()) {
                    JarvisSectionLabel(if (bn) "ছবির হিস্ট্রি (Pictures/Jarvis)" else "Image History (Pictures/Jarvis)", accent)
                    Text(
                        text = if (bn) "সর্বশেষ ${historyUris.size}টি ছবি — গ্যালারিতে দেখতে পাবেন।" else "Latest ${historyUris.size} images — open them in your Gallery app.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            HudPanel(modifier = Modifier.fillMaxWidth()) {
                JarvisSectionLabel(if (bn) "Provider কনফিগারেশন" else "Provider Configuration", accent)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    JarvisAccentChip("Pollinations (No Key)", provider == "pollinations", accent, { provider = "pollinations" }, Modifier.weight(1f))
                    JarvisAccentChip("OpenAI (Paid • Blocked)", provider == "openai", accent, { provider = "openai" }, Modifier.weight(1f))
                }
                if (provider == "openai") {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = if (bn) "⛔ Paid API — FREE policy-তে ব্লক করা। Key সেভ থাকলেও কোনো request পাঠানো হবে না।" else "⛔ Paid API — blocked by FREE policy. No request will ever be sent, even with a saved key.",
                        style = MaterialTheme.typography.bodySmall,
                        color = hud.statusCritical,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = apiKey, onValueChange = { apiKey = it },
                        label = { Text("API Key (saved only on this device)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth().testTag("image_api_key")
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(value = baseUrl, onValueChange = { baseUrl = it }, label = { Text("Base URL") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(value = model, onValueChange = { model = it }, label = { Text("Model") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { onSaveConfig(provider, apiKey, baseUrl, model) },
                    modifier = Modifier.fillMaxWidth().testTag("image_save_config")
                ) {
                    Text(if (bn) "Provider সেভ করুন" else "Save Provider")
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
fun ShareHelperScreenPlaceholder() { Box(Modifier.size(1.dp)) }
