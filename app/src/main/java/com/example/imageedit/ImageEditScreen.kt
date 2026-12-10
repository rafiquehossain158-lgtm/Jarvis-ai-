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
import com.example.data.prefs.JarvisSettings
import com.example.imageedit.local.LocalImageOps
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
/** One labelled local-edit slider row (value shown as integer). */
@Composable
private fun LocalSliderRow(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    testTag: String? = null
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.width(110.dp)
        )
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            modifier = Modifier.weight(1f).then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
        )
        Text(
            text = value.toInt().toString(),
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.width(36.dp)
        )
    }
}

@Composable
fun ImageEditScreen(
    settings: JarvisSettings,
    language: AppLanguage,
    // Kept for call-site compatibility; the FREE editor no longer uses any
    // OpenAI config (paid providers are blocked app-wide). Ignored by design.
    @Suppress("UNUSED_PARAMETER") onSaveOpenAiConfig: (apiKey: String, baseUrl: String, model: String) -> Unit = { _, _, _ -> },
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

    // --- FREE provider config (Cloudflare free account; Pollinations blocked: no verified zero-cost edit model) ---
    var cfToken by remember { mutableStateOf(ImageEditConfigStore.loadCloudflareToken(context)) }
    var cfAccount by remember { mutableStateOf(ImageEditConfigStore.loadCloudflareAccount(context)) }
    var cfModel by remember { mutableStateOf(ImageEditConfigStore.loadCloudflareModel(context)) }
    val capability by editViewModel.capability.collectAsStateWithLifecycle()
    var cfUsedToday by remember { mutableStateOf(ImageEditConfigStore.cloudflareUsedToday(context)) }

    fun freeChain(): List<ImageEditConfig> = listOf(
        ImageEditConfig(
            provider = EditProvider.CLOUDFLARE,
            apiKey = cfToken.trim(),
            accountId = cfAccount.trim(),
            model = cfModel.trim().ifBlank { FreeProviderGuard.CLOUDFLARE_FREE_MODEL }
        ),
        ImageEditConfig(
            provider = EditProvider.POLLINATIONS,
            apiKey = "",
            accountId = "",
            model = "pollinations-gen"
        )
    )

    // --- Local editor state (100% on-device, offline) ---
    var localBrightness by remember { mutableFloatStateOf(0f) }
    var localContrast by remember { mutableFloatStateOf(0f) }
    var localSaturation by remember { mutableFloatStateOf(0f) }
    var localSharpness by remember { mutableFloatStateOf(0f) }
    var localBlur by remember { mutableFloatStateOf(0f) }
    var localFilter by remember { mutableStateOf(LocalImageOps.LocalFilter.NONE) }
    var localCrop by remember { mutableStateOf(LocalImageOps.CropOption.ORIGINAL) }
    var localRotation by remember { mutableStateOf(0) }
    var localFlipH by remember { mutableStateOf(false) }
    var localFlipV by remember { mutableStateOf(false) }
    var localAutoEnhance by remember { mutableStateOf(false) }
    var localBgMode by remember { mutableStateOf(LocalImageOps.BackgroundMode.NONE) }
    val workingNow = state is ImageEditViewModel.UiState.Working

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
    val pngDownloadLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("image/png")
    ) { uri ->
        if (uri != null && successState != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { it.write(successState.resultBytes) }
                onNotice(if (bn) "PNG ডাউনলোড হয়েছে ✓" else "PNG downloaded ✓")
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
        if (state is ImageEditViewModel.UiState.Success) {
            compareFraction = 0.5f
            cfUsedToday = ImageEditConfigStore.cloudflareUsedToday(context)
        }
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

            // ---------- 1b. Local Editor (free, offline, on-device) ----------
            HudPanel(modifier = Modifier.fillMaxWidth()) {
                JarvisSectionLabel(
                    if (bn) "Local Editor — সম্পূর্ণ ফ্রি · অফলাইন" else "Local Editor — 100% Free · Offline",
                    accent
                )
                capability?.let { cap ->
                    Text(
                        text = cap.summary(bn),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().testTag("edit_capability")
                    )
                }
                Text(
                    text = if (bn)
                        "ℹ️ ব্যাকগ্রাউন্ড টুল (ML Kit) প্রথমবার ব্যবহারে Play Services থেকে ছোট মডেল (~200KB) ডাউনলোড হতে পারে — ইন্টারনেট লাগতে পারে। ডাউনলোডের পর সম্পূর্ণ অফলাইন চলে।"
                    else
                        "ℹ️ Background tools (ML Kit) may download a small (~200KB) model via Play Services on first use — internet may be needed once. Afterwards it runs fully offline.",
                    style = MaterialTheme.typography.bodySmall,
                    color = hud.statusWarning,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                )
                Spacer(modifier = Modifier.height(8.dp))
                JarvisSectionLabel(if (bn) "ক্রপ" else "Crop", accent)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.testTag("local_crop")) {
                    items(LocalImageOps.CropOption.entries.toList()) { option ->
                        JarvisAccentChip(option.label, localCrop == option, accent, { localCrop = option })
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    JarvisAccentChip(
                        if (bn) "অটো-এনহ্যান্স" else "Auto-Enhance", localAutoEnhance, accent,
                        { localAutoEnhance = !localAutoEnhance }, Modifier.weight(1f)
                    )
                    JarvisAccentChip(
                        "⟳ ${localRotation}°", localRotation != 0, accent,
                        { localRotation = (localRotation + 90) % 360 }, Modifier.weight(1f)
                    )
                    JarvisAccentChip(
                        if (bn) "Flip ↔" else "Flip ↔", localFlipH, accent,
                        { localFlipH = !localFlipH }, Modifier.weight(1f)
                    )
                    JarvisAccentChip(
                        if (bn) "Flip ↕" else "Flip ↕", localFlipV, accent,
                        { localFlipV = !localFlipV }, Modifier.weight(1f)
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                LocalSliderRow(if (bn) "ব্রাইটনেস" else "Brightness", localBrightness, -100f..100f, { localBrightness = it }, "local_brightness")
                LocalSliderRow(if (bn) "কনট্রাস্ট" else "Contrast", localContrast, -100f..100f, { localContrast = it }, "local_contrast")
                LocalSliderRow(if (bn) "কালার/স্যাচুরেশন" else "Saturation", localSaturation, -100f..100f, { localSaturation = it }, "local_saturation")
                LocalSliderRow(if (bn) "শার্পনেস" else "Sharpness", localSharpness, 0f..100f, { localSharpness = it }, "local_sharpness")
                LocalSliderRow(if (bn) "ব্লার ইফেক্ট" else "Blur Effect", localBlur, 0f..25f, { localBlur = it }, "local_blur")
                Spacer(modifier = Modifier.height(6.dp))
                JarvisSectionLabel(if (bn) "ফিল্টার" else "Filter", accent)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.testTag("local_filter")) {
                    items(LocalImageOps.LocalFilter.entries.toList()) { f ->
                        JarvisAccentChip(f.label(bn), localFilter == f, accent, { localFilter = f })
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                JarvisSectionLabel(if (bn) "ব্যাকগ্রাউন্ড (ML Kit, অন-ডিভাইস)" else "Background (ML Kit, on-device)", accent)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.testTag("local_background")) {
                    items(LocalImageOps.BackgroundMode.entries.toList()) { mode ->
                        JarvisAccentChip(mode.label(bn), localBgMode == mode, accent, { localBgMode = mode })
                    }
                }
                if (localBgMode != LocalImageOps.BackgroundMode.NONE) {
                    Text(
                        text = if (bn)
                            "ব্যক্তি/পশু/প্রধান অবজেক্ট শনাক্ত করে মাস্ক তৈরি হবে। Remove বেছে নিলে আউটপুট স্বচ্ছ PNG হবে।"
                        else
                            "The main subject (person/pet/object) is detected on-device. \"Remove\" outputs a transparent PNG.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = {
                        val uriStr = sourceUriString
                        if (uriStr.isNullOrBlank()) {
                            onNotice(if (bn) "আগে একটি ছবি বেছে নিন (Gallery/Camera)।" else "Pick a photo first (Gallery/Camera).")
                            return@Button
                        }
                        editViewModel.editLocal(
                            sourceUri = Uri.parse(uriStr),
                            plan = LocalImageOps.LocalEditPlan(
                                crop = localCrop,
                                maxDimension = capability?.maxLocalDimension ?: 1024,
                                rotationDegrees = localRotation,
                                flipHorizontal = localFlipH,
                                flipVertical = localFlipV,
                                brightness = localBrightness,
                                contrast = localContrast,
                                saturation = localSaturation,
                                sharpness = localSharpness,
                                filter = localFilter,
                                effectBlurRadius = localBlur.toInt(),
                                autoEnhance = localAutoEnhance,
                                backgroundMode = localBgMode
                            ),
                            localOnlyPrivacyMode = settings.localOnlyPrivacyMode
                        )
                    },
                    enabled = !workingNow,
                    modifier = Modifier.fillMaxWidth().testTag("edit_local_apply")
                ) {
                    if (workingNow) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text(" " + (if (bn) "প্রসেস হচ্ছে…" else "Processing…"))
                    } else {
                        Text(if (bn) "Local এডিট প্রয়োগ করুন (ফ্রি · অফলাইন)" else "Apply Local Edit (Free · Offline)")
                    }
                }
                TextButton(onClick = {
                    localBrightness = 0f; localContrast = 0f; localSaturation = 0f
                    localSharpness = 0f; localBlur = 0f
                    localFilter = LocalImageOps.LocalFilter.NONE
                    localCrop = LocalImageOps.CropOption.ORIGINAL
                    localRotation = 0; localFlipH = false; localFlipV = false
                    localAutoEnhance = false; localBgMode = LocalImageOps.BackgroundMode.NONE
                }) {
                    Text(if (bn) "Local রিসেট করুন" else "Reset Local")
                }
            }

            // ---------- 2. Preset + size ----------
            HudPanel(modifier = Modifier.fillMaxWidth()) {
                JarvisSectionLabel(if (bn) "2 · এডিটের ধরন (AI, ফ্রি)" else "2 · Edit Type (AI, Free)", accent)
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
                    EditPreset.OUTFIT_CHANGE -> listOf(
                        if (bn) "লাল জামদানি শাড়ি পরান" else "Put on a red Jamdani saree",
                        if (bn) "নীল ব্লেজার ও সাদা শার্ট" else "Navy blazer and white shirt",
                        if (bn) "হলুদ পাঞ্জাবি" else "Yellow panjabi"
                    )
                    EditPreset.OBJECT_ADD -> listOf(
                        if (bn) "মাথার উপর লাল ছাতা যোগ করুন" else "Add a red umbrella above the head",
                        if (bn) "পাশে একটি ছোট কুকুর বসান" else "Add a small dog sitting beside",
                        if (bn) "হাতে কফির কাপ দিন" else "Put a coffee cup in hand"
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
                        val chain = freeChain()
                        ImageEditConfigStore.save(context, chain.first(), size, preset)
                        editViewModel.edit(
                            configs = chain,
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
                                    "👇 নিচের Free Provider সেকশনে Cloudflare ফ্রি Token/Account দিয়ে Save করুন, অথবা উপরের Local Editor (সম্পূর্ণ ফ্রি, অফলাইন) ব্যবহার করুন।"
                                else
                                    "👇 Add your free Cloudflare token/account in the Free Provider section below and Save, or use the Local Editor above (fully free, offline).",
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
                                if (successState.isPng) {
                                    pngDownloadLauncher.launch("jarvis_edit_${System.currentTimeMillis()}.png")
                                } else {
                                    downloadLauncher.launch("jarvis_edit_${System.currentTimeMillis()}.jpg")
                                }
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
                                        type = successState.mimeType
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

            // ---------- 6. Free provider configuration ----------
            HudPanel(modifier = Modifier.fillMaxWidth()) {
                JarvisSectionLabel(
                    if (bn) "Free AI Provider (সীমিত ফ্রি কোটা)" else "Free AI Provider (limited free quota)",
                    accent
                )
                Text(
                    text = if (bn)
                        "⛔ Paid API সম্পূর্ণ ব্লক — এই অ্যাপে কোনো Billing/Upgrade কোড নেই। কোটা শেষ হলে request বন্ধ হবে, টাকা কাটবে না।"
                    else
                        "⛔ Paid APIs are fully blocked — this app has no billing/upgrade code. When quota ends, requests stop; nothing is charged.",
                    style = MaterialTheme.typography.bodySmall,
                    color = hud.statusCritical,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                JarvisSectionLabel("Cloudflare Workers AI — " + (if (bn) "ফ্রি" else "Free"), accent)
                Text(
                    text = if (bn)
                        "আজকের ব্যবহার (অ্যাপের নিরাপত্তা ক্যাপ): $cfUsedToday/${ImageEditConfigStore.CLOUDFLARE_DAILY_CAP} বার · বাকি ${ImageEditConfigStore.CLOUDFLARE_DAILY_CAP - cfUsedToday} · মডেল: $cfModel\n" +
                        "ফ্রি Cloudflare অ্যাকাউন্ট বানিয়ে Account ID ও API Token দিন (Billing চালু করবেন না)। Token শুধু এই ডিভাইসের private storage-এ থাকে।"
                    else
                        "Used today (app-side safety cap): $cfUsedToday/${ImageEditConfigStore.CLOUDFLARE_DAILY_CAP} · Model: $cfModel\n" +
                        "Create a FREE Cloudflare account for the Account ID + API token (do NOT enable billing). The token stays in this device's private storage only.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = cfAccount, onValueChange = { cfAccount = it; configSavedMsg = "" },
                    label = { Text("Cloudflare Account ID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("edit_cf_account")
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = cfToken, onValueChange = { cfToken = it; configSavedMsg = "" },
                    label = { Text(if (bn) "Cloudflare API Token (ফ্রি)" else "Cloudflare API Token (Free)") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth().testTag("edit_cf_token")
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = cfModel, onValueChange = { cfModel = it },
                    label = { Text("Model (Free allowlist only)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("edit_cf_model")
                )
                Spacer(modifier = Modifier.height(10.dp))
                JarvisSectionLabel("Pollinations", accent)
                Text(
                    text = if (bn) FreeImageEditProviders.PollinationsFreeProvider.statusBn
                    else FreeImageEditProviders.PollinationsFreeProvider.statusEn,
                    style = MaterialTheme.typography.bodySmall,
                    color = hud.statusWarning,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = if (bn)
                        "OpenAI / Gemini Image: Paid — FREE policy-তে ব্লক (Gemini image free quota = 0)।"
                    else
                        "OpenAI / Gemini Image: Paid — blocked by FREE policy (Gemini image free quota = 0).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        val cfg = freeChain().first()
                        ImageEditConfigStore.save(context, cfg, size, preset)
                        cfUsedToday = ImageEditConfigStore.cloudflareUsedToday(context)
                        configSavedMsg = if (bn) "✓ Free Provider সেভ হয়েছে।" else "✓ Free provider saved."
                        onNotice(configSavedMsg)
                    },
                    modifier = Modifier.fillMaxWidth().testTag("edit_save_config")
                ) {
                    Text(if (bn) "Free Provider সেভ করুন" else "Save Free Provider")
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
                            "⚠️ Local-Only Privacy Shield চালু আছে — ক্লাউড AI এডিট ব্লক থাকবে (Local এডিট চলবে)। Settings থেকে বন্ধ করুন।"
                        else
                            "⚠️ Local-Only Privacy Shield is ON — cloud AI editing is blocked (Local editing still works). Turn it off in Settings.",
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
