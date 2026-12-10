package com.example.imageedit

import android.content.Context

/**
 * Private storage for the Image Editing module's own settings
 * (Gemini key/model + last-used provider/size). MODE_PRIVATE only —
 * keys stay on this device, are never put in code or in the APK.
 *
 * OpenAI-compatible settings reuse the existing Image Creator config in
 * SettingsDataStore (imageApiKey/imageBaseUrl/imageModel) so the user
 * configures their key once, in one place.
 */
object ImageEditConfigStore {

    private const val PREFS = "jarvis_image_edit"

    private const val KEY_PROVIDER = "edit_provider"
    private const val KEY_GEMINI_KEY = "edit_gemini_api_key"
    private const val KEY_GEMINI_MODEL = "edit_gemini_model"
    private const val KEY_SIZE = "edit_size_label"
    private const val KEY_PRESET = "edit_preset_id"

    const val DEFAULT_GEMINI_MODEL = "gemini-2.5-flash-image"
    const val DEFAULT_OPENAI_MODEL = "gpt-image-1"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun loadProvider(context: Context): EditProvider =
        EditProvider.fromId(prefs(context).getString(KEY_PROVIDER, EditProvider.OPENAI.id))

    fun loadGeminiKey(context: Context): String =
        prefs(context).getString(KEY_GEMINI_KEY, "").orEmpty()

    fun loadGeminiModel(context: Context): String =
        prefs(context).getString(KEY_GEMINI_MODEL, DEFAULT_GEMINI_MODEL).orEmpty()
            .ifBlank { DEFAULT_GEMINI_MODEL }

    fun loadSize(context: Context): EditSize =
        EditSize.fromLabel(prefs(context).getString(KEY_SIZE, null))

    fun loadPreset(context: Context): EditPreset =
        EditPreset.fromId(prefs(context).getString(KEY_PRESET, null))

    fun save(context: Context, config: ImageEditConfig, size: EditSize, preset: EditPreset) {
        prefs(context).edit().apply {
            putString(KEY_PROVIDER, config.provider.id)
            if (config.provider == EditProvider.GEMINI) {
                putString(KEY_GEMINI_KEY, config.apiKey.trim())
                putString(KEY_GEMINI_MODEL, config.model.trim().ifBlank { DEFAULT_GEMINI_MODEL })
            }
            putString(KEY_SIZE, size.label)
            putString(KEY_PRESET, preset.id)
            apply()
        }
    }
}
