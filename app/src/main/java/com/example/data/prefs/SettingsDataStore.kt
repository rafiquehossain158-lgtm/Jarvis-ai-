package com.example.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.Locale

private val Context.jarvisDataStore: DataStore<Preferences> by preferencesDataStore(name = "jarvis_settings")

enum class AppLanguage(
    val code: String,
    val displayName: String,
    val nativeLabel: String,
    val sttLocaleTag: String,
    val ttsLocale: Locale
) {
    ENGLISH(
        code = "en",
        displayName = "English",
        nativeLabel = "English",
        sttLocaleTag = "en-US",
        ttsLocale = Locale.US
    ),
    BENGALI(
        code = "bn",
        displayName = "Bengali",
        nativeLabel = "বাংলা",
        sttLocaleTag = "bn-BD",
        ttsLocale = Locale("bn", "BD")
    ),
    HINDI(
        code = "hi",
        displayName = "Hindi",
        nativeLabel = "हिन्दी",
        sttLocaleTag = "hi-IN",
        ttsLocale = Locale("hi", "IN")
    );

    companion object {
        fun fromCode(code: String?): AppLanguage =
            entries.firstOrNull { it.code == code } ?: ENGLISH
    }
}

enum class HudTheme(val id: String, val label: String) {
    ARC_CYAN("arc_cyan", "Arc Cyan"),
    STARK_COBALT("stark_cobalt", "Stark Cobalt"),
    STEALTH_EMERALD("stealth_emerald", "Matrix Emerald");

    companion object {
        fun fromId(id: String?): HudTheme =
            entries.firstOrNull { it.id == id } ?: ARC_CYAN
    }
}

data class JarvisSettings(
    val language: AppLanguage = AppLanguage.ENGLISH,
    val hudTheme: HudTheme = HudTheme.ARC_CYAN,
    val autoSpeakResponses: Boolean = true,
    val speechRate: Float = 1.0f,
    val voicePitch: Float = 1.0f,
    val saveChatHistory: Boolean = true,
    val localOnlyPrivacyMode: Boolean = false,
    val shareTelemetryWithAi: Boolean = true,
    val highIntensityAnimations: Boolean = true,
    /** When true, Jarvis listens continuously and answers direct speech (no "Hey Jarvis" needed). */
    val continuousListening: Boolean = true,
    val elevenLabsApiKey: String = "",
    val elevenLabsVoiceId: String = "",
    // Image generation provider (apiKey kept only in local DataStore, never in code/repo)
    val imageProvider: String = "pollinations",
    val imageApiKey: String = "",
    val imageBaseUrl: String = "https://api.openai.com/v1",
    val imageModel: String = "gpt-image-1",
    // Video generation provider (apiKey kept only in local DataStore)
    val videoProvider: String = "runway",
    val videoApiKey: String = "",
    val videoBaseUrl: String = "https://api.runwayml.com",
    val videoModel: String = "gen4_turbo"
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val LANGUAGE = stringPreferencesKey("language_code")
        val HUD_THEME = stringPreferencesKey("hud_theme")
        val AUTO_SPEAK = booleanPreferencesKey("auto_speak")
        val SPEECH_RATE = floatPreferencesKey("speech_rate")
        val VOICE_PITCH = floatPreferencesKey("voice_pitch")
        val SAVE_CHAT_HISTORY = booleanPreferencesKey("save_chat_history")
        val LOCAL_ONLY_MODE = booleanPreferencesKey("local_only_privacy_mode")
        val SHARE_TELEMETRY = booleanPreferencesKey("share_telemetry_with_ai")
        val HIGH_INTENSITY_ANIMATIONS = booleanPreferencesKey("high_intensity_animations")
        val CONTINUOUS_LISTENING = booleanPreferencesKey("continuous_listening")
        val ELEVEN_API_KEY = stringPreferencesKey("eleven_labs_api_key")
        val ELEVEN_VOICE_ID = stringPreferencesKey("eleven_labs_voice_id")
        val IMAGE_PROVIDER = stringPreferencesKey("image_provider")
        val IMAGE_API_KEY = stringPreferencesKey("image_api_key")
        val IMAGE_BASE_URL = stringPreferencesKey("image_base_url")
        val IMAGE_MODEL = stringPreferencesKey("image_model")
        val VIDEO_PROVIDER = stringPreferencesKey("video_provider")
        val VIDEO_API_KEY = stringPreferencesKey("video_api_key")
        val VIDEO_BASE_URL = stringPreferencesKey("video_base_url")
        val VIDEO_MODEL = stringPreferencesKey("video_model")
    }

    val settingsFlow: Flow<JarvisSettings> = context.jarvisDataStore.data.map { prefs ->
        JarvisSettings(
            language = AppLanguage.fromCode(prefs[Keys.LANGUAGE]),
            hudTheme = HudTheme.fromId(prefs[Keys.HUD_THEME]),
            autoSpeakResponses = prefs[Keys.AUTO_SPEAK] ?: true,
            speechRate = prefs[Keys.SPEECH_RATE] ?: 1.0f,
            voicePitch = prefs[Keys.VOICE_PITCH] ?: 1.0f,
            saveChatHistory = prefs[Keys.SAVE_CHAT_HISTORY] ?: true,
            localOnlyPrivacyMode = prefs[Keys.LOCAL_ONLY_MODE] ?: false,
            shareTelemetryWithAi = prefs[Keys.SHARE_TELEMETRY] ?: true,
            highIntensityAnimations = prefs[Keys.HIGH_INTENSITY_ANIMATIONS] ?: true,
            continuousListening = prefs[Keys.CONTINUOUS_LISTENING] ?: true,
            elevenLabsApiKey = prefs[Keys.ELEVEN_API_KEY] ?: "",
            elevenLabsVoiceId = prefs[Keys.ELEVEN_VOICE_ID] ?: "",
            imageProvider = prefs[Keys.IMAGE_PROVIDER] ?: "pollinations",
            imageApiKey = prefs[Keys.IMAGE_API_KEY] ?: "",
            imageBaseUrl = prefs[Keys.IMAGE_BASE_URL] ?: "https://api.openai.com/v1",
            imageModel = prefs[Keys.IMAGE_MODEL] ?: "gpt-image-1",
            videoProvider = prefs[Keys.VIDEO_PROVIDER] ?: "runway",
            videoApiKey = prefs[Keys.VIDEO_API_KEY] ?: "",
            videoBaseUrl = prefs[Keys.VIDEO_BASE_URL] ?: "https://api.runwayml.com",
            videoModel = prefs[Keys.VIDEO_MODEL] ?: "gen4_turbo"
        )
    }

    suspend fun setLanguage(language: AppLanguage) {
        context.jarvisDataStore.edit { it[Keys.LANGUAGE] = language.code }
    }

    suspend fun setHudTheme(theme: HudTheme) {
        context.jarvisDataStore.edit { it[Keys.HUD_THEME] = theme.id }
    }

    suspend fun setAutoSpeak(enabled: Boolean) {
        context.jarvisDataStore.edit { it[Keys.AUTO_SPEAK] = enabled }
    }

    suspend fun setSpeechRate(rate: Float) {
        context.jarvisDataStore.edit { it[Keys.SPEECH_RATE] = rate.coerceIn(0.6f, 1.6f) }
    }

    suspend fun setVoicePitch(pitch: Float) {
        context.jarvisDataStore.edit { it[Keys.VOICE_PITCH] = pitch.coerceIn(0.7f, 1.4f) }
    }

    suspend fun setSaveChatHistory(enabled: Boolean) {
        context.jarvisDataStore.edit { it[Keys.SAVE_CHAT_HISTORY] = enabled }
    }

    suspend fun setLocalOnlyPrivacyMode(enabled: Boolean) {
        context.jarvisDataStore.edit { it[Keys.LOCAL_ONLY_MODE] = enabled }
    }

    suspend fun setShareTelemetryWithAi(enabled: Boolean) {
        context.jarvisDataStore.edit { it[Keys.SHARE_TELEMETRY] = enabled }
    }

    suspend fun setHighIntensityAnimations(enabled: Boolean) {
        context.jarvisDataStore.edit { it[Keys.HIGH_INTENSITY_ANIMATIONS] = enabled }
    }

    suspend fun setContinuousListening(enabled: Boolean) {
        context.jarvisDataStore.edit { it[Keys.CONTINUOUS_LISTENING] = enabled }
    }

    suspend fun setElevenLabsApiKey(key: String) {
        context.jarvisDataStore.edit { it[Keys.ELEVEN_API_KEY] = key.trim() }
    }

    suspend fun setElevenLabsVoiceId(id: String) {
        context.jarvisDataStore.edit { it[Keys.ELEVEN_VOICE_ID] = id.trim() }
    }

    suspend fun setImageConfig(provider: String, apiKey: String, baseUrl: String, model: String) {
        context.jarvisDataStore.edit {
            it[Keys.IMAGE_PROVIDER] = provider.trim()
            it[Keys.IMAGE_API_KEY] = apiKey.trim()
            it[Keys.IMAGE_BASE_URL] = baseUrl.trim().trimEnd('/')
            it[Keys.IMAGE_MODEL] = model.trim()
        }
    }

    suspend fun setVideoConfig(provider: String, apiKey: String, baseUrl: String, model: String) {
        context.jarvisDataStore.edit {
            it[Keys.VIDEO_PROVIDER] = provider.trim()
            it[Keys.VIDEO_API_KEY] = apiKey.trim()
            it[Keys.VIDEO_BASE_URL] = baseUrl.trim().trimEnd('/')
            it[Keys.VIDEO_MODEL] = model.trim()
        }
    }
}
