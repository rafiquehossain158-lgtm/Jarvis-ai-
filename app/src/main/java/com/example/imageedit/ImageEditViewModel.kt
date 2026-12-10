package com.example.imageedit

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * UI state for the AI Image Editor. Independent from JarvisViewModel so the
 * existing chat/image/video state machines are untouched.
 *
 * Hard rule enforced here: [state] only enters Success after the provider
 * returned real image bytes AND they were saved to Pictures/Jarvis.
 * Every failure path lands in Error with the real message.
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
            val usedPrompt: String
        ) : UiState {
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

    fun edit(
        config: ImageEditConfig,
        preset: EditPreset,
        userPrompt: String,
        size: EditSize,
        sourceUri: Uri,
        localOnlyPrivacyMode: Boolean
    ) {
        if (_state.value is UiState.Working) return
        if (localOnlyPrivacyMode) {
            _state.value = UiState.Error(
                "Local-Only Privacy Shield চালু আছে, তাই ক্লাউড এডিট ব্লক করা হয়েছে। " +
                    "Settings থেকে বন্ধ করে আবার চেষ্টা করুন। Cloud editing is blocked while Local-Only Privacy is ON."
            )
            return
        }
        if (!config.hasKey()) {
            _state.value = UiState.Error(
                "API_REQUIRED: কোনো API Key দেওয়া হয়নি। নিচের Provider Configuration-এ " +
                    "আপনার Key দিন — Key ছাড়া কোনো ছবি এডিট করা হয় না।",
                needsApiKey = true
            )
            return
        }
        if (ImageEditPromptBuilder.requiresUserPrompt(preset) && userPrompt.isBlank()) {
            _state.value = UiState.Error(
                if (preset.id == "object_remove")
                    "কোন অবজেক্টটি সরাতে চান, প্রম্পটে লিখুন। Describe which object to remove."
                else if (preset.id == "style")
                    "কোন স্টাইল চান, প্রম্পটে লিখুন (যেমন: Anime)। Describe the style you want."
                else
                    "কোন ব্যাকগ্রাউন্ড চান, প্রম্পটে লিখুন। Describe the new background."
            )
            return
        }

        _state.value = UiState.Working
        viewModelScope.launch {
            try {
                val outcome = repository.edit(
                    config = config,
                    preset = preset,
                    userPrompt = userPrompt,
                    size = size,
                    sourceUri = sourceUri
                )
                _state.value = UiState.Success(
                    resultBytes = outcome.bytes,
                    savedUriString = outcome.savedUriString,
                    sourceUriString = sourceUri.toString(),
                    providerLabel = outcome.provider.label(bn = false),
                    usedPrompt = ImageEditPromptBuilder.build(preset, userPrompt)
                )
                _savedNotice.value = "Edited image saved to Pictures/Jarvis (Gallery)"
            } catch (e: CancellationException) {
                _state.value = UiState.Idle
            } catch (e: ImageEditRepository.EditException.NoApiKey) {
                _state.value = UiState.Error(e.message.orEmpty(), needsApiKey = true)
            } catch (e: ImageEditRepository.EditException) {
                _state.value = UiState.Error(e.message ?: "Image edit failed.")
            } catch (e: Exception) {
                _state.value = UiState.Error(e.message ?: "Image edit failed. Please try again.")
            }
        }
    }

    /** Saves another gallery copy of the current result (Download/Save button). */
    fun saveResultCopy(state: UiState.Success) {
        viewModelScope.launch {
            try {
                repository.saveToGallery(state.resultBytes)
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
