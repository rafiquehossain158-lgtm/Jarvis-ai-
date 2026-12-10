package com.example.imageedit

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.prefs.AppLanguage
import com.example.data.prefs.GeminiApiKeyVault
import com.example.data.prefs.JarvisSettings
import com.example.ui.components.HudPanel
import com.example.ui.components.JarvisAccentChip
import com.example.ui.components.JarvisScreenHeader
import com.example.ui.components.JarvisSectionLabel
import com.example.ui.theme.LocalJarvisHudColors
import java.io.File

/** Decodes a down-sampled, EXIF-corrected preview bitmap for [uri] (null on failure). */
private fun decodePreview(context: android.content.Context, uri: Uri, maxDimension: Int = 1024): Bitmap? {
    return try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        var w = bounds.outWidth
        var h = bounds.outHeight
        while (w / 2 >= maxDimension || h / 2 >= maxDimension) {
            w /= 2; h /= 2; sample *= 2
        }
        if (bounds.outWidth <= 0) return null
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        var bmp = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, opts)
        } ?: return null
        // EXIF orientation so camera photos preview upright.
        try {
            val orientation = context.contentResolver.openInputStream(uri)?.use { input ->
                ExifInterface(input).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
            val matrix = Matrix()
            when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
                ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
                ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            }
            if (!matrix.isIdentity) {
                val rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, matrix, true)
                if (rotated !== bmp) bmp.recycle()
                bmp = rotated
            }
        } catch (_: Exception) { /* keep unrotated preview */ }
        bmp
    } catch (_: Exception) {
        null
    }
}

/**
 * Premium AI Image Editor screen (new module — does not touch Image Creator).
 * Flow: Gallery/Camera -> preview -> preset + বাংলা/English prompt (text or
 * voice) -> real provider edit -> Before/After compare -> Download / Save
 * to Gallery / Share. Without an API key it explains that instead of faking.
 */
@Composable
fun ImageEditScreen(
    settings: JarvisSettings,
    language: AppLanguage,
    onSaveOpenAiConfig: (apiKey: String, baseUrl: String, model: String) -> Unit,
    onNotice: (String) -> Unit,
    modifier: Modifier = Modifier,
    editViewModel: ImageEditViewModel = viewModel()
) {
    val hud = LocalJarvisHudColors.current
    val accent = hud.accentAgent
    val bn = language == AppLanguage.BENGALI
    val context = LocalContext.current
    val state by editViewModel.state.collectAsStateWithLifecycle()
    val savedNotice by editViewModel.savedNotice.collectAsStateWithLifecycle()

    var sourceUriString by remember { mutableStateOf<String?>(null) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
    var preset by remember { mutableStateOf(ImageEditConfigStore.loadPreset(context)) }
    var size by remember { mutableStateOf(ImageEditConfigStore.loadSize(context)) }
    var prompt by remember { mutableStateOf("") }
    var compareFraction by remember { mutableFloatStateOf(0.5f) }
    var compareMode by remember { mutableStateOf("compare") } // before | after | compare
    var voiceError by remember { mutableStateOf<String?>(null) }
    var configSavedMsg by remember { mutableStateOf("") }

    // --- Provider config (OpenAI reuses Image Creator's stored config) ---
    var provider by remember { mutableStateOf(ImageEditConfigStore.loadProvider(context)) }
    var openAiKey by remember(settings.imageApiKey) { mutableStateOf(settings.imageApiKey) }
    var openAiBaseUrl by remember(settings.imageBaseUrl) { mutableStateOf(settings.imageBaseUrl) }
    var openAiModel by remember(settings.imageModel) {
        mutableStateOf(settings.imageModel.ifBlank { ImageEditConfigStore.DEFAULT_OPENAI_MODEL })
    }
    var geminiKey by remember {
        mutableStateOf(
            ImageEditConfigStore.loadGeminiKey(context).ifBlank {
                GeminiApiKeyVault.getKeys(context).split(",").firstOrNull { it.isNotBlank() }.orEmpty()
            }
        )
    }
    var geminiModel by remember { mutableStateOf(ImageEditConfigStore.loadGeminiModel(context)) }

    fun currentConfig(): ImageEditConfig = when (provider) {
        EditProvider.OPENAI -> ImageEditConfig(
            provider = provider,
            apiKey = openAiKey.trim(),
            baseUrl = openAiBaseUrl.trim().ifBlank { "https://api.openai.com/v1" },
            model = openAiModel.trim().ifBlank { ImageEditConfigStore.DEFAULT_OPENAI_MODEL }
        )
        EditProvider.GEMINI -> ImageEditConfig(
            provider = provider,
            apiKey = geminiKey.trim(),
            baseUrl = "",
            model = geminiModel.trim().ifBlank { ImageEditConfigStore.DEFAULT_GEMINI_MODEL }
        )
    }

    // --- Launchers ---
    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            sourceUriString = uri.toString()
            compareFraction = 0.5f
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        if (success) {
            pendingCameraUri?.let { sourceUriString = it.toString() }
            compareFraction = 0.5f
        }
        pendingCameraUri = null
    }

    fun launchCamera() {
        runCatching {
            val dir = File(context.cacheDir, "camera").apply { mkdirs() }
            val file = File(dir, "jarvis_camera_${System.currentTimeMillis()}.jpg")
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            pendingCameraUri = uri
            cameraLauncher.launch(uri)
        }.onFailure {
            voiceError = if (bn) "ক্যামেরা খোলা যায়নি: ${it.message}" else "Could not open camera: ${it.message}"
        }
    }

    // Voice prompt: Android SpeechRecognizer with the app language (bn-BD / en-US / hi-IN).
    val speechLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            val text = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull().orEmpty()
            if (text.isNotBlank()) {
                prompt = if (prompt.isBlank()) text else prompt.trim() + " " + text
                voiceError = null
            } else {
                voiceError = if (bn) "কিছু শোনা যায়নি, আবার চেষ্টা করুন।" else "Didn't catch that. Please try again."
            }
        } else if (result.resultCode == android.app.Activity.RESULT_CANCELED) {
            voiceError = if (bn) "ভয়েস বাতিল করা হয়েছে।" else "Voice input cancelled."
        }
    }

    fun launchVoicePrompt() {
        voiceError = null
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            voiceError = if (bn)
                "এই ডিভাইসে ভয়েস রিকগনিশন নেই। প্রম্পটটি টাইপ করে লিখুন।"
            else
                "Speech recognition is not available on this device. Please type the prompt."
            return
        }
        runCatching {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, settings.language.sttLocaleTag)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, settings.language.sttLocaleTag)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                putExtra(
                    RecognizerIntent.EXTRA_PROMPT,
                    if (bn) "ছবিতে কী এডিট চান বলুন…" else "Describe the edit…"
                )
            }
            speechLauncher.launch(intent)
        }.onFailure {
            voiceError = if (bn) "ভয়েস চালু করা যায়নি।" else "Could not start voice input."
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) launchVoicePrompt()
        else voiceError = if (bn)
            "মাইক্রোফোন পারমিশন প্রয়োজন ভয়েস প্রম্পটের জন্য। টাইপ করেও প্রম্পট দিতে পারেন।"
        else "Microphone permission is needed for a voice prompt. You can also type instead."
    }

    fun onVoiceTap() {
        val granted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) launchVoicePrompt() else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    // Download (user chooses location) for the latest result bytes.
    val successState = state as? ImageEditViewModel.UiState.Success
    val downloadLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("image/jpeg")
    ) { uri ->
        if (uri != null && successState != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { it.write(successState.resultBytes) }
                onNotice(if (bn) "ছবি ডাউনলোড হয়েছে ✓" else "Image downloaded ✓")
            }.onFailure {
                onNotice(if (bn) "ডাউনলোড ব্যর্থ: ${it.message}" else "Download failed: ${it.message}")
            }
        }
    }

    LaunchedEffect(savedNotice) {
        savedNotice?.let {
            onNotice(it)
            editViewModel.consumeSavedNotice()
        }
    }
    LaunchedEffect(state) {
        if (state is ImageEditViewModel.UiState.Success) compareFraction = 0.5f
    }

    val sourceBitmap = remember(sourceUriString) {
        sourceUriString?.let { runCatching { decodePreview(context, Uri.parse(it)) }.getOrNull() }
    }
    val resultBitmap = remember(successState?.savedUriString) {
        successState?.let {
            runCatching { BitmapFactory.decodeByteArray(it.resultBytes, 0, it.resultBytes.size) }.getOrNull()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .testTag("image_edit_screen"),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            JarvisScreenHeader(
                title = if (bn) "AI ছবি এডিটর" else "AI Image Editor",
                subtitle = if (bn)
                    "Gallery/Camera থেকে ছবি এডিট করুন — ব্যাকগ্রাউন্ড, অবজেক্ট রিমুভ, এনহ্যান্স, স্টাইল"
                else "Edit any photo with AI — background, object removal, enhance, styles",
                accent = accent,
                icon = Icons.Filled.AutoFixHigh
            )

            // ---------- 1. Source image ----------
            HudPanel(modifier = Modifier.fillMaxWidth()) {
                JarvisSectionLabel(if (bn) "1 · ছবি নির্বাচন" else "1 · Pick a Photo", accent)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { galleryLauncher.launch("image/*") },
                        modifier = Modifier.weight(1f).testTag("edit_pick_gallery")
                    ) {
                        Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(" " + (if (bn) "Gallery" else "Gallery"))
                    }
                    OutlinedButton(
                        onClick = { launchCamera() },
                        modifier = Modifier.weight(1f).testTag("edit_pick_camera")
                    ) {
                        Icon(Icons.Filled.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(" " + (if (bn) "ক্যামেরা" else "Camera"))
                    }
                }
                if (sourceBitmap == null) {
                    Text(
                        text = if (bn)
                            "এখনো কোনো ছবি বেছে নেওয়া হয়নি। Gallery থেকে একটি ছবি নিন অথবা ক্যামেরা দিয়ে ছবি তুলুন।"
                        else
                            "No photo selected yet. Pick one from Gallery or take a photo with the camera.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                } else {
                    Spacer(modifier = Modifier.height(8.dp))
                    Image(
                        bitmap = sourceBitmap.asImageBitmap(),
                        contentDescription = if (bn) "মূল ছবি" else "Original photo",
                        modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp)
                            .clip(RoundedCornerShape(16.dp)).testTag("edit_source_preview"),
                        contentScale = ContentScale.Fit
                    )
                }
            }

            // ---------- 2. Preset + size ----------
            HudPanel(modifier = Modifier.fillMaxWidth()) {
                JarvisSectionLabel(if (bn) "2 · এডিটের ধরন" else "2 · Edit Type", accent)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.testTag("edit_presets")) {
                    items(EditPreset.entries.toList()) { p ->
                        JarvisAccentChip(p.label(bn), preset == p, accent, { preset = p })
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = preset.hint(bn),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(10.dp))
                JarvisSectionLabel(if (bn) "আউটপুট সাইজ" else "Output Size", accent)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(EditSize.entries.toList()) { s ->
                        JarvisAccentChip(s.label, size == s, accent, { size = s })
                    }
                }
                // Quick prompt examples for presets that need a target description.
                val examples = when (preset) {
                    EditPreset.BACKGROUND_REPLACE -> listOf(
                        if (bn) "সুন্দর সৈকত ও সূর্যাস্তের ব্যাকগ্রাউন্ড" else "Beautiful beach sunset background",
                        if (bn) "ঢাকার আকাশছোঁয়া ভবনের সামনে" else "In front of Dhaka skyline",
                        if (bn) "সবুজ গ্রামের মাঠ" else "Green village field"
                    )
                    EditPreset.OBJECT_REMOVE -> listOf(
                        if (bn) "পেছনের মানুষটি সরিয়ে দিন" else "Remove the person in the background",
                        if (bn) "ছবির তারছেঁড়া অংশটি সরান" else "Remove the wires in the sky",
                        if (bn) "নিচের ময়লার স্তূপটি সরান" else "Remove the trash pile at the bottom"
                    )
                    EditPreset.STYLE -> listOf(
                        "Anime style, vibrant colors",
                        "Oil painting, classical art",
                        "Cyberpunk neon style",
                        if (bn) "কার্টুন স্টাইলে বদলে দিন" else "Cartoon style"
                    )
                    else -> emptyList()
                }
                if (examples.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    JarvisSectionLabel(if (bn) "উদাহরণ (ট্যাপ করুন)" else "Examples (tap)", accent)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(examples) { ex ->
                            JarvisAccentChip(ex, prompt == ex, accent, { prompt = ex })
                        }
                    }
                }
            }

            // ---------- 3. Prompt (text / voice, বাংলা + English) ----------
            HudPanel(modifier = Modifier.fillMaxWidth()) {
                JarvisSectionLabel(
                    if (bn) "3 · প্রম্পট লিখুন অথবা বলুন" else "3 · Type or Speak a Prompt",
                    accent
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    OutlinedTextField(
                        value = prompt,
                        onValueChange = { prompt = it },
                        placeholder = {
                            Text(
                                if (bn)
                                    "বাংলায় অথবা English-এ লিখুন… যেমন: ব্যাকগ্রাউন্ড সাদা করে দিন"
                                else
                                    "Write in English or বাংলা… e.g. make the background white"
                            )
                        },
                        modifier = Modifier.weight(1f).heightIn(min = 72.dp).testTag("edit_prompt"),
                        maxLines = 4
                    )
                    IconButton(
                        onClick = { onVoiceTap() },
                        modifier = Modifier.size(52.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(accent.copy(alpha = 0.18f))
                            .border(1.dp, accent.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
                            .testTag("edit_voice_prompt")
                    ) {
                        Icon(Icons.Filled.Mic, contentDescription = if (bn) "ভয়েস প্রম্পট" else "Voice prompt", tint = accent)
                    }
                }
                voiceError?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = hud.statusWarning,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
                Text(
                    text = if (bn)
                        "🎙 ভয়েস বাটনে ট্যাপ করে ${settings.language.nativeLabel} ভাষায় প্রম্পট বলুন — লেখা হয়ে প্রম্পট বক্সে যুক্ত হবে।"
                    else
                        "🎙 Tap the mic and speak in ${settings.language.displayName} — it types into the prompt box.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }

            // ---------- 4. Edit button + state ----------
            val working = state is ImageEditViewModel.UiState.Working
            HudPanel(modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = {
                        val uriStr = sourceUriString
                        if (uriStr.isNullOrBlank()) {
                            // Surface through the VM error channel pattern: local notice.
                            onNotice(if (bn) "আগে একটি ছবি বেছে নিন (Gallery/Camera)।" else "Pick a photo first (Gallery/Camera).")
                            return@Button
                        }
                        val cfg = currentConfig()
                        ImageEditConfigStore.save(context, cfg, size, preset)
                        editViewModel.edit(
                            config = cfg,
                            preset = preset,
                            userPrompt = prompt,
                            size = size,
                            sourceUri = Uri.parse(uriStr),
                            localOnlyPrivacyMode = settings.localOnlyPrivacyMode
                        )
                    },
                    enabled = !working,
                    modifier = Modifier.fillMaxWidth().testTag("edit_apply")
                ) {
                    if (working) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text(" " + (if (bn) "এডিট হচ্ছে… কিছু সময় লাগতে পারে" else "Editing… this can take a moment"))
                    } else {
                        Icon(Icons.Filled.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(" " + (if (bn) "AI দিয়ে এডিট করুন" else "Edit with AI"))
                    }
                }

                when (val s = state) {
                    is ImageEditViewModel.UiState.Working -> Text(
                        text = if (bn)
                            "প্রোভাইডারের কাছে ছবি পাঠানো হচ্ছে… রেজাল্ট এলে তবেই ছবিটি দেখানো হবে।"
                        else
                            "Sending your photo to the provider… the result is shown only when it really returns.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                    is ImageEditViewModel.UiState.Error -> {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = s.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = hud.statusCritical,
                            modifier = Modifier.fillMaxWidth().testTag("edit_error")
                        )
                        if (s.needsApiKey) {
                            Text(
                                text = if (bn)
                                    "👇 নিচের Provider Configuration-এ আপনার আসল API Key দিয়ে Save করুন, তারপর আবার Edit চাপুন।"
                                else
                                    "👇 Add your real API key in Provider Configuration below, tap Save, then Edit again.",
                                style = MaterialTheme.typography.bodySmall,
                                color = hud.statusWarning,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                        TextButton(onClick = { editViewModel.clearError() }) {
                            Text(if (bn) "বন্ধ করুন" else "Dismiss")
                        }
                    }
                    else -> Unit
                }
            }

            // ---------- 5. Before / After + Download / Save / Share ----------
            if (successState != null && resultBitmap != null && sourceBitmap != null) {
                HudPanel(modifier = Modifier.fillMaxWidth()) {
                    JarvisSectionLabel(
                        if (bn) "4 · Before / After" else "4 · Before / After",
                        accent
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        JarvisAccentChip(if (bn) "আসল (Before)" else "Before", compareMode == "before", accent, { compareMode = "before" }, Modifier.weight(1f))
                        JarvisAccentChip(if (bn) "এডিট করা (After)" else "After", compareMode == "after", accent, { compareMode = "after" }, Modifier.weight(1f))
                        JarvisAccentChip(if (bn) "তুলনা (স্লাইডার)" else "Compare", compareMode == "compare", accent, { compareMode = "compare" }, Modifier.weight(1f))
                    }
                    Spacer(modifier = Modifier.height(10.dp))

                    BoxWithConstraints(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 260.dp, max = 420.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .testTag("edit_before_after")
                    ) {
                        val boxWidth = maxWidth
                        val pointerMod = if (compareMode == "compare") {
                            Modifier.pointerInput(Unit) {
                                detectDragGestures { change, _ ->
                                    change.consume()
                                    compareFraction = (change.position.x / this.size.width.toFloat())
                                        .coerceIn(0.04f, 0.96f)
                                }
                            }
                        } else Modifier
                        Box(modifier = Modifier.fillMaxSize().then(pointerMod)) {
                            when (compareMode) {
                                "before" -> Image(
                                    bitmap = sourceBitmap.asImageBitmap(),
                                    contentDescription = "Before",
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Fit
                                )
                                "after" -> Image(
                                    bitmap = resultBitmap.asImageBitmap(),
                                    contentDescription = "After",
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Fit
                                )
                                else -> {
                                    // Base = original (Before)
                                    Image(
                                        bitmap = sourceBitmap.asImageBitmap(),
                                        contentDescription = "Before",
                                        modifier = Modifier.fillMaxSize(),
                                        contentScale = ContentScale.Fit
                                    )
                                    // Overlay = edited (After), drawn full-size but
                                    // clipped to the left fraction so both images align exactly.
                                    Image(
                                        bitmap = resultBitmap.asImageBitmap(),
                                        contentDescription = "After",
                                        modifier = Modifier.fillMaxSize()
                                            .drawWithContent {
                                                clipRect(right = this.size.width * compareFraction) {
                                                    this@drawWithContent.drawContent()
                                                }
                                            },
                                        contentScale = ContentScale.Fit
                                    )
                                    // Divider handle at the compare boundary
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.CenterStart)
                                            .offset(x = boxWidth * compareFraction - 1.5.dp)
                                            .width(3.dp)
                                            .fillMaxHeight()
                                            .background(accent)
                                    )
                                }
                            }
                        }
                    }
                    if (compareMode == "compare") {
                        Spacer(modifier = Modifier.height(6.dp))
                        Slider(
                            value = compareFraction,
                            onValueChange = { compareFraction = it },
                            valueRange = 0.04f..0.96f,
                            modifier = Modifier.fillMaxWidth().testTag("edit_compare_slider")
                        )
                        Text(
                            text = if (bn) "স্লাইডার টেনে Before/After তুলনা করুন" else "Drag the slider to compare Before / After",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Text(
                        text = if (bn)
                            "এডিট করা ছবি Pictures/Jarvis-এ সেভ হয়েছে — Gallery অ্যাপে দেখতে পারবেন। Provider: ${successState.providerLabel}"
                        else
                            "Edited image saved to Pictures/Jarvis — open it in Gallery. Provider: ${successState.providerLabel}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp)
                    )

                    Spacer(modifier = Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                downloadLauncher.launch("jarvis_edit_${System.currentTimeMillis()}.jpg")
                            },
                            modifier = Modifier.weight(1f).testTag("edit_download")
                        ) {
                            Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(" " + (if (bn) "ডাউনলোড" else "Download"))
                        }
                        OutlinedButton(
                            onClick = { editViewModel.saveResultCopy(successState) },
                            modifier = Modifier.weight(1f).testTag("edit_save_gallery")
                        ) {
                            Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(" " + (if (bn) "Gallery-তে সেভ" else "Save to Gallery"))
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    val uri = Uri.parse(successState.savedUriString)
                                    val intent = Intent(Intent.ACTION_SEND).apply {
                                        type = "image/jpeg"
                                        putExtra(Intent.EXTRA_STREAM, uri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(
                                        Intent.createChooser(intent, if (bn) "ছবি শেয়ার" else "Share image")
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                }.onFailure {
                                    onNotice(if (bn) "শেয়ার করা যায়নি।" else "Could not share.")
                                }
                            },
                            modifier = Modifier.weight(1f).testTag("edit_share")
                        ) {
                            Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(" " + (if (bn) "শেয়ার" else "Share"))
                        }
                        OutlinedButton(
                            onClick = {
                                editViewModel.clearResult()
                                compareMode = "compare"
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text(" " + (if (bn) "নতুন এডিট" else "New Edit"))
                        }
                    }
                }
            }

            // ---------- 6. Provider configuration ----------
            HudPanel(modifier = Modifier.fillMaxWidth()) {
                JarvisSectionLabel(
                    if (bn) "Provider কনফিগারেশন (API Key)" else "Provider Configuration (API Key)",
                    accent
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    JarvisAccentChip(
                        EditProvider.OPENAI.label(bn), provider == EditProvider.OPENAI, accent,
                        { provider = EditProvider.OPENAI }, Modifier.weight(1f)
                    )
                    JarvisAccentChip(
                        EditProvider.GEMINI.label(bn), provider == EditProvider.GEMINI, accent,
                        { provider = EditProvider.GEMINI }, Modifier.weight(1f)
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                if (provider == EditProvider.OPENAI) {
                    OutlinedTextField(
                        value = openAiKey, onValueChange = { openAiKey = it; configSavedMsg = "" },
                        label = { Text(if (bn) "API Key (শুধু এই ডিভাইসে সংরক্ষিত)" else "API Key (saved only on this device)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth().testTag("edit_openai_key")
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = openAiBaseUrl, onValueChange = { openAiBaseUrl = it },
                        label = { Text("Base URL") }, singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = openAiModel, onValueChange = { openAiModel = it },
                        label = { Text(if (bn) "Model (যেমন gpt-image-1)" else "Model (e.g. gpt-image-1)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = if (bn)
                            "এই Key Image Creator-এর সাথেও শেয়ার হয় — একবার দিলেই দুই জায়গাতেই কাজ করবে।"
                        else
                            "This key is shared with Image Creator — set it once, use it in both.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                } else {
                    OutlinedTextField(
                        value = geminiKey, onValueChange = { geminiKey = it; configSavedMsg = "" },
                        label = { Text(if (bn) "Gemini API Key (এই ডিভাইসেই থাকে)" else "Gemini API Key (stored only on this device)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth().testTag("edit_gemini_key")
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = geminiModel, onValueChange = { geminiModel = it },
                        label = { Text("Model (gemini-2.5-flash-image)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = if (bn)
                            "Key খালি থাকলে Settings/Gemini Vault-এর প্রথম Key ব্যবহার করা হবে।"
                        else
                            "If empty, the first key from your Gemini Vault in Settings is used.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        val cfg = currentConfig()
                        if (provider == EditProvider.OPENAI) {
                            onSaveOpenAiConfig(cfg.apiKey, cfg.baseUrl, cfg.model)
                        }
                        ImageEditConfigStore.save(context, cfg, size, preset)
                        configSavedMsg = if (bn) "✓ Provider সেভ হয়েছে।" else "✓ Provider saved."
                        onNotice(configSavedMsg)
                    },
                    modifier = Modifier.fillMaxWidth().testTag("edit_save_config")
                ) {
                    Text(if (bn) "Provider সেভ করুন" else "Save Provider")
                }
                if (configSavedMsg.isNotBlank()) {
                    Text(
                        text = configSavedMsg,
                        style = MaterialTheme.typography.bodySmall,
                        color = hud.statusWarning,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
                if (settings.localOnlyPrivacyMode) {
                    Text(
                        text = if (bn)
                            "⚠️ Local-Only Privacy Shield চালু আছে — ক্লাউড এডিট ব্লক থাকবে। Settings থেকে বন্ধ করুন।"
                        else
                            "⚠️ Local-Only Privacy Shield is ON — cloud editing is blocked. Turn it off in Settings.",
                        style = MaterialTheme.typography.bodySmall,
                        color = hud.statusWarning,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}
