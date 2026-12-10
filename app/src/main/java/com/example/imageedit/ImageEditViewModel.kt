package com.example.imageedit

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.imageedit.local.DeviceCapability
import com.example.imageedit.local.LocalBackgroundOps
import com.example.imageedit.local.LocalImageOps
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * UI state for the Image Editor — FREE edition. Independent from
 * JarvisViewModel so existing state machines are untouched.
 *
 * Hard rules enforced here:
 *  - [UiState.Success] only after REAL result bytes exist (local pixels
 *    computed on-device, or bytes returned by a free provider in this
 *    call) AND were saved to Pictures/Jarvis.
 *  - AI edits go through the free-provider chain only; quota errors move
 *    to the next free provider; there is NO paid fallback anywhere.
 *  - Local edits run fully offline on Dispatchers.Default.
 * Every failure lands in Error with the real bn/en message.
 */
class ImageEditViewModel(application: Application) : AndroidViewModel(application) {

    sealed interface UiState {
        data object Idle : UiState
        data object Working : UiState
        data class Success(
            val resultBytes: ByteArray,
            val savedUriString: String,
            val sourceUriString: String,
            val providerLabel: String,
            val usedPrompt: String,
            val isPng: Boolean = false,
            val isLocal: Boolean = false
        ) : UiState {
            val mimeType: String get() = if (isPng) "image/png" else "image/jpeg"
            override fun equals(other: Any?): Boolean =
                other is Success && savedUriString == other.savedUriString &&
                    resultBytes.contentEquals(other.resultBytes)
            override fun hashCode(): Int =
                31 * resultBytes.contentHashCode() + savedUriString.hashCode()
        }
        data class Error(val message: String, val needsApiKey: Boolean = false) : UiState
    }

    private val repository = ImageEditRepository(application.applicationContext)

    private val _state = MutableStateFlow<UiState>(UiState.Idle)
    val state: StateFlow<UiState> = _state.asStateFlow()

    private val _savedNotice = MutableStateFlow<String?>(null)
    val savedNotice: StateFlow<String?> = _savedNotice.asStateFlow()

    private val _capability = MutableStateFlow<DeviceCapability?>(null)
    val capability: StateFlow<DeviceCapability?> = _capability.asStateFlow()

    init {
        _capability.value = DeviceCapability.detect(application.applicationContext)
    }

    // ----------------------------------------------------------------------
    // AI (free providers only)
    // ----------------------------------------------------------------------
    fun edit(
        configs: List<ImageEditConfig>,
        preset: EditPreset,
        userPrompt: String,
        size: EditSize,
        sourceUri: Uri,
        localOnlyPrivacyMode: Boolean
    ) {
        if (_state.value is UiState.Working) return
        if (localOnlyPrivacyMode) {
            _state.value = UiState.Error(
                "Local-Only Privacy Shield চালু আছে, তাই ক্লাউড AI এডিট ব্লক করা হয়েছে। " +
                    "Settings থেকে বন্ধ করুন — অথবা Local Editor ব্যবহার করুন (সম্পূর্ণ অফলাইন ও ফ্রি)। " +
                    "Cloud AI editing is blocked while Local-Only Privacy is ON; Local editing still works offline."
            )
            return
        }
        if (ImageEditPromptBuilder.requiresUserPrompt(preset) && userPrompt.isBlank()) {
            _state.value = UiState.Error(
                when (preset) {
                    EditPreset.OBJECT_REMOVE -> "কোন অবজেক্টটি সরাতে/যোগ করতে চান, প্রম্পটে লিখুন। Describe which object to remove/add."
                    EditPreset.OBJECT_ADD -> "কী অবজেক্ট যোগ করতে চান, প্রম্পটে লিখুন। Describe what to add."
                    EditPreset.OUTFIT_CHANGE -> "কোন পোশাক চান, প্রম্পটে লিখুন (যেমন: লাল শাড়ি)। Describe the outfit."
                    EditPreset.STYLE -> "কোন স্টাইল চান, প্রম্পটে লিখুন (যেমন: Anime)। Describe the style you want."
                    else -> "কোন ব্যাকগ্রাউন্ড চান, প্রম্পটে লিখুন। Describe the new background."
                }
            )
            return
        }
        // Paid-family pre-flight: refuse before any provider code runs if a
        // caller hands us a known PAID model (gpt-image/dall-e/gemini-image…).
        // Non-paid but unverified entries (e.g. Pollinations) are handled by
        // the repository chain as blocked/unavailable statuses instead.
        configs.firstOrNull { FreeProviderGuard.isPaidFamilyModel(it.model) }?.let { bad ->
            _state.value = UiState.Error(FreeProviderGuard.blockedMessage(bad.provider, bad.model))
            return
        }

        _state.value = UiState.Working
        viewModelScope.launch {
            try {
                val outcome = repository.edit(configs, preset, userPrompt, size, sourceUri)
                _state.value = UiState.Success(
                    resultBytes = outcome.bytes,
                    savedUriString = outcome.savedUriString,
                    sourceUriString = sourceUri.toString(),
                    providerLabel = outcome.provider.label(bn = false),
                    usedPrompt = ImageEditPromptBuilder.build(preset, userPrompt),
                    isPng = outcome.isPng,
                    isLocal = false
                )
                _savedNotice.value = "Edited image saved to Pictures/Jarvis (Gallery)"
            } catch (e: CancellationException) {
                _state.value = UiState.Idle
            } catch (e: ImageEditRepository.EditException.NoApiKey) {
                _state.value = UiState.Error(e.message.orEmpty(), needsApiKey = true)
            } catch (e: ImageEditRepository.EditException) {
                _state.value = UiState.Error(e.message ?: "Free AI edit failed.")
            } catch (e: Exception) {
                _state.value = UiState.Error(e.message ?: "Free AI edit failed. Please try again.")
            }
        }
    }

    // ----------------------------------------------------------------------
    // Local editing (offline, free, on-device)
    // ----------------------------------------------------------------------
    fun editLocal(sourceUri: Uri, plan: LocalImageOps.LocalEditPlan, localOnlyPrivacyMode: Boolean) {
        if (_state.value is UiState.Working) return
        // Local editing is allowed even in Local-Only Privacy mode: nothing leaves the device.
        if (plan.isIdentity) {
            _state.value = UiState.Error(
                "কোনো Local পরিবর্তন সিলেক্ট করা হয়নি। স্লাইডার/ফিল্টার/ক্রপ বদলে তারপর Apply করুন। " +
                    "No local change selected — adjust something, then apply."
            )
            return
        }
        _state.value = UiState.Working
        val appContext = getApplication<Application>().applicationContext
        viewModelScope.launch {
            try {
                val capabilityNow = _capability.value ?: DeviceCapability.detect(appContext)
                val effectivePlan = plan.copy(
                    maxDimension = minOf(
                        if (plan.maxDimension > 0) plan.maxDimension else capabilityNow.maxLocalDimension,
                        capabilityNow.maxLocalDimension
                    )
                )
                val result: Pair<ByteArray, Boolean> = withContext(Dispatchers.Default) {
                    val decoded = LocalImageOps.decodeToBitmap(appContext, sourceUri, effectivePlan.maxDimension)
                    var bmp: Bitmap = LocalImageOps.applyPlan(decoded, effectivePlan)
                    if (effectivePlan.needsSegmentation) {
                        bmp = LocalBackgroundOps.applyBackgroundMode(appContext, bmp, effectivePlan.backgroundMode)
                    }
                    val png = effectivePlan.backgroundMode == LocalImageOps.BackgroundMode.REMOVE
                    val bytes = if (png) LocalBackgroundOps.encodePng(bmp) else LocalBackgroundOps.encodeJpeg(bmp)
                    bmp.recycle()
                    bytes to png
                }
                val (bytes, isPng) = result
                val savedUri = withContext(Dispatchers.Default) {
                    LocalBackgroundOps.saveToGallery(appContext, bytes, isPng)
                }
                _state.value = UiState.Success(
                    resultBytes = bytes,
                    savedUriString = savedUri,
                    sourceUriString = sourceUri.toString(),
                    providerLabel = "Local (On-device, Free)",
                    usedPrompt = localPlanSummary(effectivePlan),
                    isPng = isPng,
                    isLocal = true
                )
                _savedNotice.value = if (isPng)
                    "Local PNG (স্বচ্ছ ব্যাকগ্রাউন্ড) saved to Pictures/Jarvis"
                else "Local সম্পাদনা Pictures/Jarvis-এ সেভ হয়েছে"
            } catch (e: CancellationException) {
                _state.value = UiState.Idle
            } catch (e: LocalBackgroundOps.SegmentationException) {
                _state.value = UiState.Error(e.message ?: "Subject detection failed.")
            } catch (e: LocalImageOps.LocalEditException) {
                _state.value = UiState.Error(e.message ?: "Local edit failed.")
            } catch (e: Exception) {
                _state.value = UiState.Error(e.message ?: "Local edit failed. Please try again.")
            }
        }
    }

    private fun localPlanSummary(plan: LocalImageOps.LocalEditPlan): String {
        val parts = mutableListOf<String>()
        if (plan.crop != LocalImageOps.CropOption.ORIGINAL) parts += "Crop ${plan.crop.label}"
        if (plan.rotationDegrees != 0) parts += "Rotate ${plan.rotationDegrees}°"
        if (plan.flipHorizontal) parts += "Flip H"
        if (plan.flipVertical) parts += "Flip V"
        if (plan.autoEnhance) parts += "Auto-Enhance"
        if (plan.brightness != 0f) parts += "Brightness ${plan.brightness.toInt()}"
        if (plan.contrast != 0f) parts += "Contrast ${plan.contrast.toInt()}"
        if (plan.saturation != 0f) parts += "Saturation ${plan.saturation.toInt()}"
        if (plan.sharpness != 0f) parts += "Sharpness ${plan.sharpness.toInt()}"
        if (plan.filter != LocalImageOps.LocalFilter.NONE) parts += plan.filter.labelEn
        if (plan.effectBlurRadius > 0) parts += "Blur ${plan.effectBlurRadius}"
        if (plan.backgroundMode != LocalImageOps.BackgroundMode.NONE) parts += plan.backgroundMode.labelEn
        return parts.joinToString(" · ").ifBlank { "Local edit" }
    }

    /** Saves another gallery copy of the current result (Download/Save button). */
    fun saveResultCopy(state: UiState.Success) {
        viewModelScope.launch {
            try {
                val appContext = getApplication<Application>().applicationContext
                if (state.isPng) {
                    // PNG copy keeps transparency; jpeg copy for AI results.
                    withContext(Dispatchers.IO) { LocalBackgroundOps.saveToGallery(appContext, state.resultBytes, true) }
                } else {
                    repository.saveToGallery(state.resultBytes)
                }
                _savedNotice.value = "Saved to Gallery (Pictures/Jarvis)"
            } catch (e: Exception) {
                _state.value = UiState.Error(e.message ?: "Gallery-তে সেভ করা যায়নি।")
            }
        }
    }

    fun clearError() {
        if (_state.value is UiState.Error) _state.value = UiState.Idle
    }

    fun clearResult() {
        _state.value = UiState.Idle
    }

    fun consumeSavedNotice() {
        _savedNotice.value = null
    }
}
