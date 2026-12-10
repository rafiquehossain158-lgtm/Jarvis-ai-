package com.example.viewmodel

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.ai.AiStreamEvent
import com.example.ai.CommandParser
import com.example.ai.FirebaseJarvisAiRepository
import com.example.ai.JarvisAction
import com.example.ai.JarvisAiRepository
import com.example.ai.JarvisAutomation
import com.example.ai.JarvisMemory
import com.example.agent.AgentDeviceBridge
import com.example.agent.AgentRunner
import com.example.agent.AgentStatus
import com.example.agent.AgentText
import com.example.agent.ConfirmRequest
import com.example.agent.GeminiAgentBrain
import com.example.agent.Toolbox
import com.example.agent.VoiceCommandRouter
import com.example.agent.VoiceIntent
import com.example.browser.BrowserController
import com.example.security.DeviceSecurityAuditor
import com.example.security.SecurityReport
import com.example.security.SecurityReportFormatter
import com.example.security.Severity
import com.example.security.UrlRiskAnalyzer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.example.data.JarvisRepository
import com.example.data.db.AlarmEntity
import com.example.data.db.ChatMessageEntity
import com.example.data.db.JarvisDatabase
import com.example.data.db.NoteEntity
import com.example.data.db.ReminderEntity
import com.example.data.prefs.AppLanguage
import com.example.data.prefs.HudTheme
import com.example.data.prefs.JarvisSettings
import com.example.data.prefs.SettingsRepository
import com.example.device.AppLauncherManager
import com.example.device.DeviceTelemetry
import com.example.device.DeviceTelemetryManager
import com.example.device.InstalledAppInfo
import com.example.device.LaunchResult
import com.example.device.DeviceFileItem
import com.example.device.DeviceFiles
import com.example.device.PhoneAutomation
import com.example.device.ReminderScheduler
import com.example.device.VoiceEngine
import com.example.device.WakeWordService
import com.example.ai.OpenAiImageProvider
import com.example.ai.PollinationsImageProvider
import com.example.ai.RunwayVideoProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private const val TAG = "JarvisViewModel"

sealed interface AiUiState {
    data object Idle : AiUiState
    data object Thinking : AiUiState
    data class Streaming(val text: String) : AiUiState
    data class Error(val message: String) : AiUiState
}

data class PermissionStatus(
    val microphoneGranted: Boolean = false,
    val notificationsGranted: Boolean = true
)

class JarvisViewModel(
    private val appContext: Context,
    private val repository: JarvisRepository,
    private val settingsRepository: SettingsRepository,
    private val aiRepository: JarvisAiRepository,
    private val telemetryManager: DeviceTelemetryManager,
    private val appLauncher: AppLauncherManager,
    private val reminderScheduler: ReminderScheduler,
    private val voiceEngine: VoiceEngine
) : ViewModel() {

    val settings: StateFlow<JarvisSettings> = settingsRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), JarvisSettings())

    private val _ephemeralMessages = MutableStateFlow<List<ChatMessageEntity>>(emptyList())

    val chatMessages: StateFlow<List<ChatMessageEntity>> = combine(
        repository.chatMessages,
        _ephemeralMessages,
        settings
    ) { dbMessages, ephemeral, currentSettings ->
        if (currentSettings.saveChatHistory) dbMessages else ephemeral
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val notes: StateFlow<List<NoteEntity>> = repository.notes
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val reminders: StateFlow<List<ReminderEntity>> = repository.reminders
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val alarms: StateFlow<List<AlarmEntity>> = repository.alarms
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val telemetry: StateFlow<DeviceTelemetry> = telemetryManager.observeTelemetry()
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5000),
            telemetryManager.captureCurrentTelemetry()
        )

    private val _installedApps = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    val installedApps: StateFlow<List<InstalledAppInfo>> = _installedApps.asStateFlow()

    private val _aiUiState = MutableStateFlow<AiUiState>(AiUiState.Idle)
    val aiUiState: StateFlow<AiUiState> = _aiUiState.asStateFlow()

    val isListening: StateFlow<Boolean> = voiceEngine.isListening
    val isSpeaking: StateFlow<Boolean> = voiceEngine.isSpeaking
    val rmsLevel: StateFlow<Float> = voiceEngine.rmsLevel
    val partialTranscript: StateFlow<String> = voiceEngine.partialTranscript
    val voiceError: StateFlow<String?> = voiceEngine.voiceError

    private val _permissionStatus = MutableStateFlow(PermissionStatus())
    val permissionStatus: StateFlow<PermissionStatus> = _permissionStatus.asStateFlow()

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val events: SharedFlow<String> = _events.asSharedFlow()

    private var activeGenerationJob: Job? = null
    private val jarvisMemory = JarvisMemory(appContext)
    private var lastPromptText = ""
    private var lastPromptAtMs = 0L

    // ---- Voice Assistant / Media / Automation / Files state (Next-Gen, additive) ----
    private val _voiceHistory = MutableStateFlow<List<String>>(emptyList())
    val voiceHistory: StateFlow<List<String>> = _voiceHistory.asStateFlow()

    private val _imageBusy = MutableStateFlow(false)
    val imageBusy: StateFlow<Boolean> = _imageBusy.asStateFlow()
    private val _generatedImageUri = MutableStateFlow<String?>(null)
    val generatedImageUri: StateFlow<String?> = _generatedImageUri.asStateFlow()
    private val _imageError = MutableStateFlow<String?>(null)
    val imageError: StateFlow<String?> = _imageError.asStateFlow()
    private val _imageHistory = MutableStateFlow<List<String>>(emptyList())
    val imageHistory: StateFlow<List<String>> = _imageHistory.asStateFlow()

    private val _videoBusy = MutableStateFlow(false)
    val videoBusy: StateFlow<Boolean> = _videoBusy.asStateFlow()
    private val _videoProgress = MutableStateFlow(0)
    val videoProgress: StateFlow<Int> = _videoProgress.asStateFlow()
    private val _generatedVideoUri = MutableStateFlow<String?>(null)
    val generatedVideoUri: StateFlow<String?> = _generatedVideoUri.asStateFlow()
    private val _videoError = MutableStateFlow<String?>(null)
    val videoError: StateFlow<String?> = _videoError.asStateFlow()

    private val _torchOn = MutableStateFlow(false)
    val torchOn: StateFlow<Boolean> = _torchOn.asStateFlow()
    private val _volumePercent = MutableStateFlow(PhoneAutomation.mediaVolumePercent(appContext))
    val volumePercent: StateFlow<Int> = _volumePercent.asStateFlow()
    private val _brightnessPercent = MutableStateFlow(PhoneAutomation.brightnessPercent(appContext))
    val brightnessPercent: StateFlow<Int> = _brightnessPercent.asStateFlow()

    private val _deviceFiles = MutableStateFlow<List<DeviceFileItem>>(emptyList())
    val deviceFiles: StateFlow<List<DeviceFileItem>> = _deviceFiles.asStateFlow()

    // ---------------------------------------------------------------------------------------
    // AI Agent, in-app browser and Security Assistant
    // ---------------------------------------------------------------------------------------
    val browserController = BrowserController(appContext)
    val browserState = browserController.state
    private val securityAuditor = DeviceSecurityAuditor(appContext)

    private val _securityReport = MutableStateFlow<SecurityReport?>(null)
    val securityReport: StateFlow<SecurityReport?> = _securityReport.asStateFlow()
    private val _securityScanning = MutableStateFlow(false)
    val securityScanning: StateFlow<Boolean> = _securityScanning.asStateFlow()

    private val agentBridge = object : AgentDeviceBridge {
        override suspend fun openApp(name: String): String =
            when (val r = appLauncher.launchAppByQuery(name)) {
                is LaunchResult.Launched -> "Opened ${r.targetName}."
                is LaunchResult.NotFound -> "No installed app matches \"$name\"."
                is LaunchResult.Failed -> r.reason
            }

        override suspend fun saveNote(title: String, content: String): String {
            val finalTitle = title.ifBlank { content.take(32) }
            if (finalTitle.isBlank()) return "Nothing to save."
            repository.addNote(finalTitle, content.ifBlank { finalTitle })
            return "Note saved: \"$finalTitle\"."
        }

        override suspend fun scheduleReminder(title: String, minutes: Int): String {
            val clean = title.ifBlank { "Jarvis Reminder" }
            val triggerAt = System.currentTimeMillis() + minutes.coerceAtLeast(1) * 60_000L
            val id = repository.addReminder(clean, triggerAt)
            reminderScheduler.scheduleReminder(id, clean, triggerAt)
            return "Reminder set for $minutes minutes from now: \"$clean\"."
        }

        override fun deviceSummary(): String =
            if (settings.value.shareTelemetryWithAi) {
                telemetryManager.captureCurrentTelemetry().toPromptSummary()
            } else {
                "Device details are not shared with the AI (privacy setting is off)."
            }
    }

    private val agentRunner = AgentRunner(
        scope = viewModelScope,
        brain = GeminiAgentBrain(appContext),
        toolbox = Toolbox(
            browser = browserController,
            auditor = securityAuditor,
            bridge = agentBridge,
            language = { settings.value.language },
            shareDeviceDetails = { settings.value.shareTelemetryWithAi },
            onSecurityReport = { _securityReport.value = it }
        ),
        browser = browserController,
        nowText = { SimpleDateFormat("EEEE, d MMMM yyyy, hh:mm a", Locale.ENGLISH).format(Date()) }
    )
    val agentLog = agentRunner.log
    val agentStatus = agentRunner.status
    val pendingConfirm = agentRunner.pendingConfirm

    private var agentStartedByVoice = false
    private var voiceOriginPending = false
    private var confirmJob: Job? = null
    // True while the foreground continuous session owns the recogniser. Guards against
    // duplicate sessions from mic-button / wake / agent-confirm one-shots.
    @Volatile private var continuousActive = false

    init {
        refreshPermissions()
        refreshInstalledApps()
        viewModelScope.launch {
            settings.collect { s ->
                voiceEngine.updateSettings(s.language, s.speechRate, s.voicePitch)
                voiceEngine.updateElevenLabs(s.elevenLabsApiKey, s.elevenLabsVoiceId)
                syncContinuousListening(s)
            }
        }
        viewModelScope.launch {
            agentRunner.pendingConfirm.collect { req ->
                if (req != null) onConfirmationRequested(req)
            }
        }
    }

    /**
     * Single source of truth for Continuous Listening.
     * ON  -> foreground VoiceEngine continuous session + background WakeWordService.
     * OFF -> both stopped; next speech needs the mic button / wake word again.
     * Safe to call on every settings emission: it is a no-op when already in the
     * desired state, so no duplicate session is ever created.
     * On a language change the session is restarted in the new language (VoiceEngine
     * replaces its recogniser), instead of silently keeping the old language.
     */
    @Volatile private var continuousLanguageStarted: AppLanguage? = null

    private fun syncContinuousListening(s: JarvisSettings) {
        refreshPermissions()
        val micGranted = _permissionStatus.value.microphoneGranted
        if (s.continuousListening && micGranted) {
            if (!continuousActive || continuousLanguageStarted != s.language) {
                continuousActive = true
                continuousLanguageStarted = s.language
                voiceEngine.startContinuousListening(s.language) { transcript ->
                    sendVoiceMessage(transcript)
                }
            }
            // Keep the background service running so commands work with the app closed too —
            // but never while the app UI is visible (foreground session owns the mic then,
            // which also avoids two recognisers fighting).
            if (WakeWordService.appInForeground) {
                WakeWordService.stop(appContext)
            } else {
                runCatching { WakeWordService.start(appContext) }
            }
        } else {
            if (continuousActive) {
                continuousActive = false
                continuousLanguageStarted = null
                voiceEngine.stopContinuousListening()
            }
            WakeWordService.stop(appContext)
        }
    }

    /** Called by MainActivity when the app comes to the foreground again. */
    fun onAppForeground() {
        WakeWordService.appInForeground = true
        val s = settings.value
        // Foreground owns the mic: wake service backs off, continuous session (if any) resumes.
        WakeWordService.stop(appContext)
        if (s.continuousListening) {
            refreshPermissions()
            if (_permissionStatus.value.microphoneGranted &&
                (!continuousActive || continuousLanguageStarted != s.language)
            ) {
                continuousActive = true
                continuousLanguageStarted = s.language
                voiceEngine.startContinuousListening(s.language) { transcript ->
                    sendVoiceMessage(transcript)
                }
            }
        }
        // Wake-word mode in foreground: nothing to start here; mic button / wake intent handles it.
    }

    /** Called by MainActivity when the app goes to the background. */
    fun onAppBackground() {
        WakeWordService.appInForeground = false
        val s = settings.value
        if (s.continuousListening) {
            refreshPermissions()
            if (_permissionStatus.value.microphoneGranted) {
                // Hand the mic to the foreground service for background listening.
                runCatching { WakeWordService.start(appContext) }
            }
        }
    }

    fun refreshPermissions() {
        val micGranted = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        val notifGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        _permissionStatus.value = PermissionStatus(
            microphoneGranted = micGranted,
            notificationsGranted = notifGranted
        )
    }

    fun refreshInstalledApps() {
        viewModelScope.launch {
            val apps = withContext(Dispatchers.IO) {
                appLauncher.loadLaunchableApps()
            }
            _installedApps.value = apps
        }
    }

    fun sendMessage(rawPrompt: String) {
        val fromVoice = voiceOriginPending
        voiceOriginPending = false
        val prompt = rawPrompt.trim()
        if (prompt.isEmpty()) return

        // Ignore an accidental double send of the very same text.
        val nowMs = System.currentTimeMillis()
        if (prompt == lastPromptText && nowMs - lastPromptAtMs < 2500L) return
        lastPromptText = prompt
        lastPromptAtMs = nowMs

        voiceEngine.stopSpeaking()
        activeGenerationJob?.cancel()
        activeGenerationJob = viewModelScope.launch {
            val currentSettings = settings.first()
            val lang = currentSettings.language

            // Chat history as it was BEFORE this question (so the AI never re-answers old ones).
            val priorMessages = chatMessages.value

            appendChatMessage(
                ChatMessageEntity(
                    role = "user",
                    content = prompt,
                    languageCode = lang.code
                ),
                persist = currentSettings.saveChatHistory
            )

            // Agent / browser / security commands and spoken yes-no confirmations.
            if (handleFeatureCommand(prompt, currentSettings, lang, fromVoice)) {
                _aiUiState.value = AiUiState.Idle
                return@launch
            }

            // Instant local device command path when matched or in Local-Only Privacy Mode
            val directAction = CommandParser.detectDirectLocalAction(prompt)
            if (directAction != null) {
                val execution = executeAction(directAction, lang)
                val reply = execution.replyMessage
                appendChatMessage(
                    ChatMessageEntity(
                        role = "jarvis",
                        content = reply,
                        languageCode = lang.code,
                        actionBadge = execution.badge
                    ),
                    persist = currentSettings.saveChatHistory
                )
                _aiUiState.value = AiUiState.Idle
                if (currentSettings.autoSpeakResponses) {
                    voiceEngine.speak(reply)
                }
                return@launch
            }

            val localAutomation = JarvisAutomation.detectLocal(prompt)
            if (localAutomation != null) {
                val execution = executeAction(localAutomation, lang)
                val reply = execution.replyMessage
                appendChatMessage(
                    ChatMessageEntity(
                        role = "jarvis",
                        content = reply,
                        languageCode = lang.code,
                        actionBadge = execution.badge
                    ),
                    persist = currentSettings.saveChatHistory
                )
                _aiUiState.value = AiUiState.Idle
                if (currentSettings.autoSpeakResponses) {
                    voiceEngine.speak(reply)
                }
                return@launch
            }

            if (currentSettings.localOnlyPrivacyMode) {
                val offlineReply = when (lang) {
                    AppLanguage.BENGALI -> "লোকাল প্রাইভেসি শিল্ড সক্রিয় আছে। অফলাইনে আমি নোট, রিমাইন্ডার, অ্যালার্ম, ব্যাটারি তথ্য, ক্যামেরা, সেটিংস, ম্যাপস বা যেকোনো অ্যাপ খুলতে পারি।"
                    AppLanguage.HINDI -> "लोकल प्राइवेसी शील्ड सक्रिय है। ऑफलाइन मोड में मैं नोट्स, रिमाइंडर, अलार्म, बैटरी स्थिति, कैमरा, सेटिंग्स, मैप्स और ऐप्स खोल सकता हूँ।"
                    AppLanguage.ENGLISH -> "Local-Only Privacy Shield is active. Offline commands ready: take a note, set a reminder or alarm, check battery/device status, or open Camera, Settings, Maps, or installed apps."
                }
                appendChatMessage(
                    ChatMessageEntity(
                        role = "jarvis",
                        content = offlineReply,
                        languageCode = lang.code,
                        actionBadge = "LOCAL SHIELD"
                    ),
                    persist = currentSettings.saveChatHistory
                )
                _aiUiState.value = AiUiState.Idle
                if (currentSettings.autoSpeakResponses) {
                    voiceEngine.speak(offlineReply)
                }
                return@launch
            }

            // Cloud Gemini AI path via Firebase AI Logic
            _aiUiState.value = AiUiState.Thinking
            try {
                val historySnapshot = JarvisAutomation.buildHistory(
                    prior = priorMessages,
                    language = lang,
                    memory = jarvisMemory.list()
                )
                val telemetrySnapshot = if (currentSettings.shareTelemetryWithAi) telemetry.value else null
                val appNames = _installedApps.value.map { it.label }

                var completedText = ""
                var parsedAction: JarvisAction? = null

                aiRepository.streamReply(
                    userPrompt = prompt,
                    history = historySnapshot,
                    language = lang,
                    telemetry = telemetrySnapshot,
                    installedAppNames = appNames
                ).collect { event ->
                    when (event) {
                        is AiStreamEvent.Chunk -> {
                            _aiUiState.value = AiUiState.Streaming(event.accumulatedText)
                        }
                        is AiStreamEvent.Completed -> {
                            completedText = event.finalOutput.cleanText
                            parsedAction = event.finalOutput.action
                        }
                    }
                }

                var actionBadge: String? = null
                if (parsedAction != null) {
                    val exec = executeAction(parsedAction!!, lang, completedText)
                    actionBadge = exec.badge
                    if (completedText.isBlank()) {
                        completedText = exec.replyMessage
                    } else if (exec.appendToReply && exec.replyMessage.isNotBlank()) {
                        completedText = completedText + "\n\n" + exec.replyMessage
                    }
                }

                if (completedText.isBlank()) {
                    throw IllegalStateException("Empty response from Gemini.")
                }

                val spokenText = JarvisAutomation.speakable(completedText)
                appendChatMessage(
                    ChatMessageEntity(
                        role = "jarvis",
                        content = JarvisAutomation.displayText(completedText),
                        languageCode = lang.code,
                        actionBadge = actionBadge
                    ),
                    persist = currentSettings.saveChatHistory
                )
                _aiUiState.value = AiUiState.Idle
                if (currentSettings.autoSpeakResponses && spokenText.isNotBlank()) {
                    voiceEngine.speak(spokenText)
                }
            } catch (e: CancellationException) {
                _aiUiState.value = AiUiState.Idle
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI generation failed", e)
                val errMsg = e.localizedMessage ?: "AI link error. Please verify network connectivity."
                _aiUiState.value = AiUiState.Error(errMsg)
                appendChatMessage(
                    ChatMessageEntity(
                        role = "jarvis",
                        content = errMsg,
                        languageCode = lang.code,
                        isError = true
                    ),
                    persist = currentSettings.saveChatHistory
                )
            }
        }
    }

    fun dismissAiError() {
        if (_aiUiState.value is AiUiState.Error) {
            _aiUiState.value = AiUiState.Idle
        }
    }

    fun toggleVoiceListening() {
        // In continuous mode the mic is always on: tapping stops continuous listening
        // for this app session. The persisted setting stays ON (setContinuousListening
        // in Settings controls it permanently); syncContinuousListening restarts it
        // only on the next settings/lifecycle sync.
        if (continuousActive) {
            continuousActive = false
            continuousLanguageStarted = null
            voiceEngine.stopContinuousListening()
            WakeWordService.stop(appContext)
            return
        }
        if (isListening.value) {
            voiceEngine.stopListening()
        } else {
            refreshPermissions()
            if (!_permissionStatus.value.microphoneGranted) {
                _events.tryEmit("Microphone permission is required for voice commands.")
                return
            }
            if (settings.value.continuousListening) {
                continuousActive = true
                continuousLanguageStarted = settings.value.language
                voiceEngine.startContinuousListening(settings.value.language) { transcript ->
                    sendVoiceMessage(transcript)
                }
            } else {
                voiceEngine.startListening(settings.value.language) { transcript ->
                    sendVoiceMessage(transcript)
                }
            }
        }
    }
    fun startWakeListening() {
        refreshPermissions()
        if (!_permissionStatus.value.microphoneGranted) return
        // Continuous session already owns the mic — a wake intent must not spawn a second one.
        if (continuousActive || voiceEngine.isContinuousEnabled()) return
        if (isListening.value) return
        voiceEngine.startListening(settings.value.language) { transcript ->
            sendVoiceMessage(transcript)
        }
    }

    /**
     * Entry point for commands recognised in the background by WakeWordService
     * (Continuous Mode). Delivered exactly like a mic utterance: strip an optional
     * wake prefix, then run the normal sendMessage path (PhoneSkills, agent router,
     * Gemini) with voice-origin speaking enabled.
     */
    fun onContinuousCommand(rawCommand: String) {
        val clean = com.example.agent.WakeWordText.stripWakePrefix(rawCommand)
            .ifBlank { rawCommand.trim() }
        if (clean.isEmpty()) return
        if (!com.example.agent.WakeWordText.isAcceptableCommand(clean)) return
        sendVoiceMessage(clean)
    }
    fun speakText(text: String) {
        voiceEngine.speak(text)
    }

    fun stopSpeaking() {
        voiceEngine.stopSpeaking()
    }

    fun clearVoiceError() {
        voiceEngine.clearError()
    }

    fun clearChatHistory() {
        viewModelScope.launch {
            _ephemeralMessages.value = emptyList()
            repository.clearChatHistory()
            _events.tryEmit("Chat feed cleared.")
        }
    }

    // Notes, Reminders, Alarms CRUD
    fun createNote(title: String, content: String) {
        if (title.isBlank() && content.isBlank()) return
        viewModelScope.launch {
            val finalTitle = title.ifBlank { content.take(32) }
            repository.addNote(finalTitle, content.ifBlank { finalTitle })
            _events.tryEmit("Note saved.")
        }
    }

    fun togglePinNote(note: NoteEntity) {
        viewModelScope.launch { repository.togglePinNote(note) }
    }

    fun deleteNote(id: Long) {
        viewModelScope.launch { repository.deleteNote(id) }
    }

    fun createReminder(title: String, delayMinutes: Int) {
        if (title.isBlank()) return
        viewModelScope.launch {
            val triggerAt = System.currentTimeMillis() + delayMinutes.coerceAtLeast(1) * 60_000L
            val id = repository.addReminder(title, triggerAt)
            reminderScheduler.scheduleReminder(id, title, triggerAt)
            _events.tryEmit("Reminder scheduled in $delayMinutes min.")
        }
    }

    fun toggleReminder(reminder: ReminderEntity) {
        viewModelScope.launch {
            repository.toggleReminderComplete(reminder)
            if (!reminder.isCompleted) {
                reminderScheduler.cancelReminder(reminder.id)
            }
        }
    }

    fun deleteReminder(id: Long) {
        viewModelScope.launch {
            reminderScheduler.cancelReminder(id)
            repository.deleteReminder(id)
        }
    }

    fun createAlarm(hour: Int, minute: Int, label: String, syncSystemClock: Boolean) {
        viewModelScope.launch {
            val cleanLabel = label.ifBlank { "Jarvis Alarm" }
            repository.addAlarm(hour, minute, cleanLabel)
            if (syncSystemClock) {
                val launched = reminderScheduler.launchSystemAlarmIntent(hour, minute, cleanLabel)
                if (!launched) {
                    _events.tryEmit("Alarm saved locally (system clock app unavailable).")
                    return@launch
                }
            }
            _events.tryEmit("Alarm configured for ${CommandParser.formatAlarmTime(hour, minute)}.")
        }
    }

    fun toggleAlarm(alarm: AlarmEntity) {
        viewModelScope.launch { repository.toggleAlarm(alarm) }
    }

    fun deleteAlarm(id: Long) {
        viewModelScope.launch { repository.deleteAlarm(id) }
    }

    // App & Hardware Intent Launchers
    fun launchInstalledApp(app: InstalledAppInfo) {
        handleLaunchResult(appLauncher.launchAppByPackage(app.packageName, app.label))
    }

    fun openCamera() = handleLaunchResult(appLauncher.openCamera())
    fun openSettings() = handleLaunchResult(appLauncher.openSettings())
    fun openWifiSettings() = handleLaunchResult(appLauncher.openWifiSettings())
    fun openAppPermissionsSettings() = handleLaunchResult(appLauncher.openAppPermissionsSettings())
    fun openMaps(query: String = "") = handleLaunchResult(appLauncher.openMaps(query))

    private fun handleLaunchResult(result: LaunchResult) {
        when (result) {
            is LaunchResult.Launched -> _events.tryEmit("Launching ${result.targetName}...")
            is LaunchResult.NotFound -> _events.tryEmit("App not found: ${result.query}")
            is LaunchResult.Failed -> _events.tryEmit(result.reason)
        }
    }

    // Settings updates
    fun setLanguage(language: AppLanguage) {
        viewModelScope.launch { settingsRepository.setLanguage(language) }
    }

    fun setHudTheme(theme: HudTheme) {
        viewModelScope.launch { settingsRepository.setHudTheme(theme) }
    }

    fun setAutoSpeak(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setAutoSpeak(enabled) }
    }

    fun setSpeechRate(rate: Float) {
        viewModelScope.launch { settingsRepository.setSpeechRate(rate) }
    }

    fun setVoicePitch(pitch: Float) {
        viewModelScope.launch { settingsRepository.setVoicePitch(pitch) }
    }

    fun setElevenLabsApiKey(key: String) {
        viewModelScope.launch { settingsRepository.setElevenLabsApiKey(key) }
    }

    fun setElevenLabsVoiceId(id: String) {
        viewModelScope.launch { settingsRepository.setElevenLabsVoiceId(id) }
    }

    fun setSaveChatHistory(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setSaveChatHistory(enabled) }
    }

    fun setLocalOnlyPrivacyMode(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setLocalOnlyPrivacyMode(enabled) }
    }

    fun setShareTelemetryWithAi(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setShareTelemetryWithAi(enabled) }
    }

    fun setHighIntensityAnimations(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setHighIntensityAnimations(enabled) }
    }

    fun setContinuousListening(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setContinuousListening(enabled)
            // Apply immediately (do not wait for the settings flow round-trip).
            val s = settings.value.copy(continuousListening = enabled)
            syncContinuousListening(s)
            _events.tryEmit(
                if (enabled) "Continuous Listening on — just speak, no Hey Jarvis needed."
                else "Continuous Listening off — use the mic button or Hey Jarvis."
            )
        }
    }

    fun purgeAllLocalData() {
        viewModelScope.launch {
            _ephemeralMessages.value = emptyList()
            repository.purgeAllData()
            _events.tryEmit("All local records purged.")
        }
    }

    fun testVoice() {
        val sample = when (settings.value.language) {
            AppLanguage.ENGLISH -> "J.A.R.V.I.S. acoustic systems calibrated and standing by."
            AppLanguage.BENGALI -> "জার্ভিস ভয়েস সিস্টেম সক্রিয় এবং প্রস্তুত।"
            AppLanguage.HINDI -> "जार्विस वॉयस सिस्टम तैयार है।"
        }
        voiceEngine.speak(sample)
    }

    // ---------------------------------------------------------------------------------------
    // Agent / browser / security API used by the UI and the voice router
    // ---------------------------------------------------------------------------------------

    private fun sendVoiceMessage(transcript: String) {
        voiceOriginPending = true
        val clean = transcript.trim()
        if (clean.isNotBlank()) {
            _voiceHistory.value = (listOf(clean) + _voiceHistory.value).take(30)
        }
        sendMessage(transcript)
    }

    // ---------------------------------------------------------------------------------------
    // Next-Gen: Image / Video providers, Phone Automation, Files, Coding export
    // ---------------------------------------------------------------------------------------

    fun setImageConfig(provider: String, apiKey: String, baseUrl: String, model: String) {
        viewModelScope.launch { settingsRepository.setImageConfig(provider, apiKey, baseUrl, model) }
    }

    fun setVideoConfig(provider: String, apiKey: String, baseUrl: String, model: String) {
        viewModelScope.launch { settingsRepository.setVideoConfig(provider, apiKey, baseUrl, model) }
    }

    fun clearImageError() { _imageError.value = null }
    fun clearGeneratedImage() { _generatedImageUri.value = null }
    fun clearVideoError() { _videoError.value = null }

    private fun imageDims(ratio: String): Pair<Int, Int> = when (ratio) {
        "16:9" -> 1280 to 720
        "9:16" -> 720 to 1280
        "4:3" -> 1152 to 864
        else -> 1024 to 1024
    }

    fun generateImage(
        prompt: String,
        style: String,
        ratio: String,
        imageToImage: Boolean = false,
        sourceImageUri: String? = null
    ) {
        if (prompt.isBlank() && !imageToImage) {
            _imageError.value = "Please describe the image first."
            return
        }
        if (_imageBusy.value) return
        val s = settings.value
        if (s.localOnlyPrivacyMode) {
            _imageError.value = "Local-Only Privacy Shield is ON, so cloud image generation is blocked. Turn it off in Settings to use Image Creator."
            return
        }
        // FREE-ONLY POLICY (2026-12-10): the OpenAI image provider is a PAID
        // API and is blocked app-wide in Image Creator too — no request is
        // ever sent to it, so no charge can occur. The stored key/config is
        // left untouched (data preserved); only the provider call is refused.
        // Pollinations Classic text-to-image (verified zero-cost) remains available.
        if (s.imageProvider == "openai") {
            _imageError.value = "PAID_BLOCKED: OpenAI Image API একটি Paid API — FREE policy অনুযায়ী এই অ্যাপে ব্লক করা হয়েছে। কোনো request পাঠানো হয়নি, কোনো টাকা কাটেনি। Pollinations (Free) ব্যবহার করুন অথবা AI Image Editor-এর Local/Cloudflare Free এডিট ব্যবহার করুন।"
            return
        }
        _imageBusy.value = true
        _imageError.value = null
        viewModelScope.launch {
            try {
                val styledPrompt = (prompt.trim() + " " + styleSuffix(style)).trim()
                val (w, h) = imageDims(ratio)
                val bytes: ByteArray = withContext(Dispatchers.IO) {
                    if (imageToImage) {
                        val src = sourceImageUri
                        if (src.isNullOrBlank()) throw IllegalStateException("Pick a source image first for Image-to-Image.")
                        if (s.imageProvider != "openai") {
                            throw IllegalStateException("API_REQUIRED: Image-to-Image needs the OpenAI-compatible provider with an API key. Pollinations only supports text-to-image.")
                        }
                        val imgBytes = appContext.contentResolver.openInputStream(
                            android.net.Uri.parse(src)
                        )?.use { it.readBytes() } ?: throw IllegalStateException("Could not read the source image.")
                        OpenAiImageProvider(s.imageBaseUrl, s.imageApiKey, s.imageModel)
                            .edit(styledPrompt, imgBytes, "source.jpg")
                    } else if (s.imageProvider == "openai") {
                        OpenAiImageProvider(s.imageBaseUrl, s.imageApiKey, s.imageModel)
                            .generate(styledPrompt, w, h)
                    } else {
                        PollinationsImageProvider.generate(styledPrompt, w, h)
                    }
                }
                val fileName = "jarvis_" + System.currentTimeMillis() + ".jpg"
                val uri = withContext(Dispatchers.IO) { DeviceFiles.saveImageBytes(appContext, bytes, fileName) }
                _generatedImageUri.value = uri
                refreshImageHistory()
                _events.tryEmit("Image saved to Pictures/Jarvis.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Image generation failed", e)
                _imageError.value = (e.message ?: "Image generation failed.").take(350)
            } finally {
                _imageBusy.value = false
            }
        }
    }

    private fun styleSuffix(style: String): String = when (style.lowercase()) {
        "anime" -> ", anime style, vibrant, detailed"
        "digital art" -> ", digital painting, highly detailed"
        "cinematic" -> ", cinematic lighting, photorealistic, dramatic"
        "3d" -> ", 3d render, octane style, studio lighting"
        "sketch" -> ", pencil sketch, monochrome, hand drawn"
        "photo" -> ", photorealistic photograph, natural light, ultra detailed"
        else -> ""
    }

    fun refreshImageHistory() {
        viewModelScope.launch {
            _imageHistory.value = withContext(Dispatchers.IO) { DeviceFiles.listImageHistory(appContext) }
        }
    }

    fun generateVideo(prompt: String, ratio: String, durationSec: Int, imageUrl: String?) {
        if (_videoBusy.value) return
        val s = settings.value
        if (s.localOnlyPrivacyMode) {
            _videoError.value = "Local-Only Privacy Shield is ON, so cloud video generation is blocked. Turn it off in Settings to use Video Creator."
            return
        }
        // FREE-ONLY POLICY: Runway is a PAID API — blocked before any request.
        // Video Creator UI/settings/key data are preserved; only the call is refused.
        _videoError.value = com.example.ai.PaidApiGuard.RUNWAY_BLOCKED_MESSAGE
        return
        @Suppress("UNREACHABLE_CODE")
        if (s.videoApiKey.isBlank()) {
            _videoError.value = "API_REQUIRED: Add your Video Provider API key in Provider Configuration below, then try again. No video is created without a provider."
            return
        }
        if (prompt.isBlank() && imageUrl.isNullOrBlank()) {
            _videoError.value = "Please describe the video first."
            return
        }
        _videoBusy.value = true
        _videoProgress.value = 0
        _videoError.value = null
        viewModelScope.launch {
            try {
                val provider = RunwayVideoProvider(s.videoBaseUrl, s.videoApiKey, s.videoModel)
                val bytes = withContext(Dispatchers.IO) {
                    provider.generateTextToVideo(
                        prompt = prompt.trim(),
                        ratio = if (ratio == "16:9") "1280:720" else if (ratio == "9:16") "720:1280" else "1280:720",
                        durationSec = durationSec,
                        imageUrl = imageUrl,
                        onProgress = { _videoProgress.value = it }
                    )
                }
                val fileName = "jarvis_video_" + System.currentTimeMillis() + ".mp4"
                val uri = withContext(Dispatchers.IO) { DeviceFiles.saveVideoBytes(appContext, bytes, fileName) }
                _generatedVideoUri.value = uri
                _events.tryEmit("Video saved to Movies/Jarvis.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Video generation failed", e)
                _videoError.value = (e.message ?: "Video generation failed.").take(350)
            } finally {
                _videoBusy.value = false
            }
        }
    }

    fun toggleTorch() {
        val next = !_torchOn.value
        if (PhoneAutomation.setTorch(appContext, next)) {
            _torchOn.value = next
            _events.tryEmit(if (next) "Flashlight on." else "Flashlight off.")
        } else {
            _events.tryEmit("Flashlight is not available on this device.")
        }
    }

    fun setVolumePercent(percent: Int) {
        PhoneAutomation.setMediaVolumePercent(appContext, percent)
        _volumePercent.value = PhoneAutomation.mediaVolumePercent(appContext)
    }

    fun setBrightnessPercent(percent: Int) {
        if (PhoneAutomation.setBrightnessPercent(appContext, percent)) {
            _brightnessPercent.value = PhoneAutomation.brightnessPercent(appContext)
        } else {
            PhoneAutomation.openBrightnessPermissionSettings(appContext)
            _events.tryEmit("Allow 'Modify system settings' for Jarvis, then move the brightness slider again.")
        }
    }

    fun refreshDeviceFiles() {
        viewModelScope.launch {
            _deviceFiles.value = withContext(Dispatchers.IO) { DeviceFiles.listJarvisFiles(appContext) }
        }
    }

    fun openDeviceFile(item: DeviceFileItem) = DeviceFiles.openFile(appContext, item)
    fun shareDeviceFile(item: DeviceFileItem) = DeviceFiles.shareFile(appContext, item)

    /** Reads a text file and asks Jarvis AI (existing chat pipeline) to summarize it. */
    fun summarizeDeviceFile(item: DeviceFileItem) {
        viewModelScope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching { DeviceFiles.readTextPreview(appContext, item.uriString) }.getOrDefault("")
            }
            if (text.isBlank()) {
                _events.tryEmit("Could not read text from ${item.name}. PDFs/images open in their viewer instead.")
                return@launch
            }
            sendVoiceMessage(
                "Summarize this document clearly in simple language (key points, then a 2-line conclusion). File: ${item.name}\n\n$text"
            )
        }
    }

    /** Exports coding-studio output as a real file (Download/Jarvis) via existing SAVE_FILE automation. */
    fun exportCodeAsFile(fileName: String, code: String) {
        if (code.isBlank()) {
            _events.tryEmit("Nothing to export yet — generate some code first.")
            return
        }
        viewModelScope.launch {
            val result = JarvisAutomation.execute(
                appContext, jarvisMemory,
                JarvisAction.Automation("SAVE_FILE", listOf(fileName)),
                code, settings.value.language
            )
            _events.tryEmit(result.reply)
        }
    }

    private suspend fun postJarvis(
        text: String,
        badge: String?,
        spoken: String = text,
        forceSpeak: Boolean = false
    ) {
        val s = settings.value
        appendChatMessage(
            ChatMessageEntity(
                role = "jarvis",
                content = text,
                languageCode = s.language.code,
                actionBadge = badge
            ),
            persist = s.saveChatHistory
        )
        if (s.autoSpeakResponses || forceSpeak) {
            val sp = JarvisAutomation.speakable(spoken)
            if (sp.isNotBlank()) voiceEngine.speak(sp)
        }
    }

    /** Returns true when the text was one of the new commands (or a yes/no for a pending confirmation). */
    private suspend fun handleFeatureCommand(
        prompt: String,
        s: JarvisSettings,
        lang: AppLanguage,
        fromVoice: Boolean
    ): Boolean {
        val t = AgentText.get(lang)

        if (agentRunner.pendingConfirm.value != null) {
            val answer = VoiceCommandRouter.parseConfirmation(prompt)
            if (answer != null) {
                agentRunner.answerConfirmation(answer)
                return true
            }
        }

        val intent = VoiceCommandRouter.route(prompt) ?: return false
        when (intent) {
            is VoiceIntent.StartAgent -> when {
                s.localOnlyPrivacyMode -> postJarvis(t.localOnlyBlocked, "AGENT • OFFLINE", forceSpeak = fromVoice)
                agentRunner.isRunning -> postJarvis(t.agentAlreadyRunning, "AGENT", forceSpeak = fromVoice)
                else -> {
                    postJarvis(t.agentStarted, "AGENT", forceSpeak = fromVoice)
                    startAgent(intent.goal, byVoice = fromVoice)
                }
            }
            VoiceIntent.StopAgent -> {
                if (agentRunner.isRunning) {
                    agentRunner.stop()
                    postJarvis(t.agentStoppedReply, "AGENT", forceSpeak = fromVoice)
                } else {
                    postJarvis(t.agentNoneRunning, "AGENT", forceSpeak = fromVoice)
                }
            }
            VoiceIntent.SecurityScan -> {
                postJarvis(t.scanStartedReply, "SECURITY", forceSpeak = false)
                runSecurityScan(postToChat = true, speak = fromVoice)
            }
            is VoiceIntent.CheckUrl -> {
                val risk = UrlRiskAnalyzer.analyze(intent.url)
                postJarvis(
                    risk.normalizedUrl.take(80) + "\n" + SecurityReportFormatter.urlVerdict(risk, lang),
                    "LINK • ${risk.level.name}",
                    forceSpeak = fromVoice
                )
            }
            is VoiceIntent.Browse -> {
                val url = VoiceCommandRouter.browseTargetToUrl(intent.target)
                val risk = UrlRiskAnalyzer.analyze(url)
                when {
                    risk.blocked -> postJarvis(t.urlBlockedReply, "BROWSER", forceSpeak = fromVoice)
                    risk.isHighRisk -> postJarvis(
                        SecurityReportFormatter.urlVerdict(risk, lang) + "\n" + risk.normalizedUrl.take(80),
                        "LINK • HIGH",
                        forceSpeak = fromVoice
                    )
                    else -> {
                        val note = if (risk.level.weight >= Severity.MEDIUM.weight) {
                            "\n" + SecurityReportFormatter.urlVerdict(risk, lang)
                        } else {
                            ""
                        }
                        postJarvis(t.browserOpeningReply + note, "BROWSER", spoken = t.browserOpeningReply, forceSpeak = fromVoice)
                        viewModelScope.launch { browserController.open(risk.normalizedUrl) }
                    }
                }
            }
            VoiceIntent.CloseBrowser -> {
                browserController.hide()
                postJarvis(t.browserClosedReply, "BROWSER", forceSpeak = fromVoice)
            }
        }
        return true
    }

    fun startAgent(goal: String, byVoice: Boolean = false) {
        val lang = settings.value.language
        val t = AgentText.get(lang)
        if (settings.value.localOnlyPrivacyMode) {
            _events.tryEmit(t.localOnlyBlocked)
            return
        }
        if (agentRunner.isRunning) {
            _events.tryEmit(t.agentAlreadyRunning)
            return
        }
        agentStartedByVoice = byVoice
        voiceEngine.stopSpeaking()
        agentRunner.start(goal, lang) { status -> onAgentFinished(status, byVoice) }
    }

    private fun onAgentFinished(status: AgentStatus, forceSpeak: Boolean) {
        viewModelScope.launch {
            when (status) {
                is AgentStatus.Finished -> postJarvis(status.answer, "AGENT • DONE", forceSpeak = forceSpeak)
                is AgentStatus.Failed -> postJarvis(status.message, "AGENT • STOPPED", forceSpeak = forceSpeak)
                else -> Unit
            }
        }
    }

    fun stopAgent() {
        agentRunner.stop()
    }

    fun clearAgentLog() {
        agentRunner.clearLog()
    }

    fun answerAgentConfirmation(approved: Boolean) {
        confirmJob?.cancel()
        voiceEngine.stopListening()
        agentRunner.answerConfirmation(approved)
    }

    /** Mic button on the Agent screen: whatever is said becomes the goal (unless it is another command). */
    fun listenForAgentGoal() {
        refreshPermissions()
        if (!_permissionStatus.value.microphoneGranted) {
            _events.tryEmit(AgentText.get(settings.value.language).needsMic)
            return
        }
        if (continuousActive || voiceEngine.isContinuousEnabled()) {
            // Continuous session owns the mic; speaking the goal directly works.
            // Tapping again stops everything so the user can type instead.
            continuousActive = false
            continuousLanguageStarted = null
            voiceEngine.stopContinuousListening()
            WakeWordService.stop(appContext)
            return
        }
        if (isListening.value) {
            voiceEngine.stopListening()
            return
        }
        voiceEngine.startListening(settings.value.language) { transcript ->
            when (val intent = VoiceCommandRouter.route(transcript)) {
                null -> startAgent(transcript, byVoice = true)
                is VoiceIntent.StartAgent -> startAgent(intent.goal, byVoice = true)
                else -> sendVoiceMessage(transcript)
            }
        }
    }

    fun runSecurityScan(postToChat: Boolean = false, speak: Boolean = false) {
        if (_securityScanning.value) return
        viewModelScope.launch {
            _securityScanning.value = true
            val lang = settings.value.language
            try {
                val report = withContext(Dispatchers.Default) { securityAuditor.audit() }
                _securityReport.value = report
                if (postToChat) {
                    postJarvis(
                        text = SecurityReportFormatter.chatText(report, lang),
                        badge = "SECURITY • ${report.score}/100",
                        spoken = SecurityReportFormatter.speakable(report, lang),
                        forceSpeak = speak
                    )
                } else if (speak) {
                    voiceEngine.speak(SecurityReportFormatter.speakable(report, lang))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Security scan failed", e)
                _events.tryEmit("Security scan failed: ${e.localizedMessage ?: "unknown error"}")
            } finally {
                _securityScanning.value = false
            }
        }
    }

    fun speakSecuritySummary() {
        val report = _securityReport.value ?: return
        voiceEngine.speak(SecurityReportFormatter.speakable(report, settings.value.language))
    }

    fun showBrowser() = browserController.show()

    fun hideBrowser() = browserController.hide()

    fun clearBrowserData() {
        viewModelScope.launch {
            browserController.clearBrowsingData()
            _events.tryEmit("Browser data cleared.")
        }
    }

    private fun onConfirmationRequested(req: ConfirmRequest) {
        val t = AgentText.get(settings.value.language)
        val spoken = req.title + ". " + req.detail.lineSequence().first() + ". " + t.confirmVoiceHint
        confirmJob?.cancel()
        confirmJob = viewModelScope.launch {
            val speak = settings.value.autoSpeakResponses || agentStartedByVoice
            if (!speak) return@launch
            voiceEngine.speak(JarvisAutomation.speakable(spoken))
            if (!agentStartedByVoice) return@launch
            awaitSpeechEnd()
            listenForConfirmation(req.id, 0)
        }
    }

    private suspend fun awaitSpeechEnd() {
        withTimeoutOrNull(3_000L) { isSpeaking.first { it } }
        withTimeoutOrNull(25_000L) { isSpeaking.first { !it } }
    }

    private fun listenForConfirmation(id: Long, attempt: Int) {
        refreshPermissions()
        if (!_permissionStatus.value.microphoneGranted) return
        if (agentRunner.pendingConfirm.value?.id != id) return
        voiceEngine.startListening(settings.value.language) { transcript ->
            if (agentRunner.pendingConfirm.value?.id != id) return@startListening
            when (VoiceCommandRouter.parseConfirmation(transcript)) {
                true -> agentRunner.answerConfirmation(true)
                false -> agentRunner.answerConfirmation(false)
                null -> {
                    val t = AgentText.get(settings.value.language)
                    _events.tryEmit(t.sayYesOrNo)
                    if (attempt < 2) {
                        confirmJob = viewModelScope.launch {
                            voiceEngine.speak(t.sayYesOrNo)
                            awaitSpeechEnd()
                            listenForConfirmation(id, attempt + 1)
                        }
                    }
                }
            }
        }
    }

    private suspend fun appendChatMessage(message: ChatMessageEntity, persist: Boolean) {
        if (persist) {
            repository.addChatMessage(message)
        } else {
            _ephemeralMessages.value = _ephemeralMessages.value + message.copy(id = System.nanoTime())
        }
    }

    private data class ActionExecution(
        val badge: String,
        val replyMessage: String,
        val appendToReply: Boolean = false
    )

    private suspend fun executeAction(
        action: JarvisAction,
        language: AppLanguage,
        bodyText: String = ""
    ): ActionExecution {
        return when (action) {
            is JarvisAction.Automation -> {
                val r = JarvisAutomation.execute(appContext, jarvisMemory, action, bodyText, language)
                ActionExecution(r.badge, r.reply, r.appendToReply)
            }
            is JarvisAction.CreateNote -> {
                repository.addNote(action.title, action.content)
                ActionExecution(
                    badge = "NOTE SAVED",
                    replyMessage = when (language) {
                        AppLanguage.BENGALI -> "নোট সংরক্ষণ করা হয়েছে: ${action.title}"
                        AppLanguage.HINDI -> "नोट सहेजा गया: ${action.title}"
                        AppLanguage.ENGLISH -> "Note recorded: \"${action.title}\"."
                    }
                )
            }
            is JarvisAction.CreateReminder -> {
                val triggerAt = System.currentTimeMillis() + action.delayMinutes.coerceAtLeast(1) * 60_000L
                val id = repository.addReminder(action.title, triggerAt)
                reminderScheduler.scheduleReminder(id, action.title, triggerAt)
                ActionExecution(
                    badge = "REMINDER • ${action.delayMinutes}m",
                    replyMessage = when (language) {
                        AppLanguage.BENGALI -> "${action.delayMinutes} মিনিট পরের জন্য রিমাইন্ডার সেট করা হয়েছে: ${action.title}"
                        AppLanguage.HINDI -> "${action.delayMinutes} मिनट बाद के लिए रिमाइंडर सेट किया गया: ${action.title}"
                        AppLanguage.ENGLISH -> "Reminder set for ${action.delayMinutes} minutes from now: \"${action.title}\"."
                    }
                )
            }
            is JarvisAction.SetAlarm -> {
                repository.addAlarm(action.hour, action.minute, action.label)
                reminderScheduler.launchSystemAlarmIntent(action.hour, action.minute, action.label)
                val timeStr = CommandParser.formatAlarmTime(action.hour, action.minute)
                ActionExecution(
                    badge = "ALARM • $timeStr",
                    replyMessage = when (language) {
                        AppLanguage.BENGALI -> "$timeStr-এ অ্যালার্ম সেট করা হয়েছে।"
                        AppLanguage.HINDI -> "$timeStr के लिए अलार्म सेट कर दिया गया है।"
                        AppLanguage.ENGLISH -> "Alarm configured for $timeStr."
                    }
                )
            }
            JarvisAction.OpenCamera -> {
                val res = appLauncher.openCamera()
                ActionExecution(
                    badge = "CAMERA",
                    replyMessage = when (res) {
                        is LaunchResult.Launched -> when (language) {
                            AppLanguage.BENGALI -> "ক্যামেরা খোলা হচ্ছে।"
                            AppLanguage.HINDI -> "कैमरा खोल रहा हूँ।"
                            AppLanguage.ENGLISH -> "Opening device camera."
                        }
                        else -> "Unable to launch camera on this device."
                    }
                )
            }
            JarvisAction.OpenSettings -> {
                appLauncher.openSettings()
                ActionExecution(
                    badge = "SETTINGS",
                    replyMessage = when (language) {
                        AppLanguage.BENGALI -> "ডিভাইস সেটিংস খোলা হচ্ছে।"
                        AppLanguage.HINDI -> "डिवाइस सेटिंग्स खोल रहा हूँ।"
                        AppLanguage.ENGLISH -> "Opening Android system settings."
                    }
                )
            }
            is JarvisAction.OpenMaps -> {
                appLauncher.openMaps(action.query)
                val target = if (action.query.isNotBlank()) " (${action.query})" else ""
                ActionExecution(
                    badge = "MAPS$target",
                    replyMessage = when (language) {
                        AppLanguage.BENGALI -> "গুগল ম্যাপস খোলা হচ্ছে$target।"
                        AppLanguage.HINDI -> "गूगल मैप्स खोल रहा हूँ$target।"
                        AppLanguage.ENGLISH -> "Launching Google Maps$target."
                    }
                )
            }
            is JarvisAction.LaunchApp -> {
                val res = appLauncher.launchAppByQuery(action.appName)
                when (res) {
                    is LaunchResult.Launched -> ActionExecution(
                        badge = "APP • ${res.targetName.uppercase()}",
                        replyMessage = when (language) {
                            AppLanguage.BENGALI -> "${res.targetName} চালু করা হচ্ছে।"
                            AppLanguage.HINDI -> "${res.targetName} खोल रहा हूँ।"
                            AppLanguage.ENGLISH -> "Launching ${res.targetName}."
                        }
                    )
                    is LaunchResult.NotFound -> ActionExecution(
                        badge = "APP NOT FOUND",
                        replyMessage = when (language) {
                            AppLanguage.BENGALI -> "ডিভাইসে '${action.appName}' অ্যাপটি খুঁজে পাওয়া যায়নি।"
                            AppLanguage.HINDI -> "डिवाइस पर '${action.appName}' ऐप नहीं मिला।"
                            AppLanguage.ENGLISH -> "I could not locate an installed app matching \"${action.appName}\"."
                        }
                    )
                    is LaunchResult.Failed -> ActionExecution("LAUNCH FAILED", res.reason)
                }
            }
                        is JarvisAction.PlayMedia -> {
                val res = com.example.ai.MediaLauncher(appContext).play(action.query)
                when (res) {
                    is LaunchResult.Launched -> ActionExecution(
                        badge = "PLAY • ${res.targetName.uppercase()}",
                        replyMessage = when (language) {
                            AppLanguage.BENGALI -> "${res.targetName}-এ \"${action.query}\" চালু করছি।"
                            AppLanguage.HINDI -> "${res.targetName} पर \"${action.query}\" चला रहा हूँ।"
                            AppLanguage.ENGLISH -> "Playing \"${action.query}\" on ${res.targetName}."
                        }
                    )
                    is LaunchResult.NotFound -> ActionExecution("PLAY FAILED", "\"${action.query}\" চালানো যায়নি।")
                    is LaunchResult.Failed -> ActionExecution("PLAY FAILED", res.reason)
                }
                        }
            JarvisAction.BatteryStatus -> {
                val t = telemetryManager.captureCurrentTelemetry()
                ActionExecution(
                    badge = "BATTERY • ${t.batteryPercent}%",
                    replyMessage = when (language) {
                        AppLanguage.BENGALI -> "ব্যাটারি চার্জ ${t.batteryPercent}% (${if (t.isCharging) "চার্জ হচ্ছে" else "ব্যবহৃত হচ্ছে"}), তাপমাত্রা ${String.format("%.1f", t.batteryTempCelsius)}°C।"
                        AppLanguage.HINDI -> "बैटरी स्तर ${t.batteryPercent}% है (${if (t.isCharging) "चार्जिंग" else "डिस्चार्जिंग"}), तापमान ${String.format("%.1f", t.batteryTempCelsius)}°C।"
                        AppLanguage.ENGLISH -> "Power cell is at ${t.batteryPercent}% (${if (t.isCharging) "Charging" else "Discharging"}), ${String.format("%.1f", t.batteryTempCelsius)}°C, health: ${t.batteryHealthLabel}."
                    }
                )
            }
            JarvisAction.DeviceStatus -> {
                val t = telemetryManager.captureCurrentTelemetry()
                ActionExecution(
                    badge = "TELEMETRY",
                    replyMessage = when (language) {
                        AppLanguage.BENGALI -> "ডিভাইস: ${t.deviceModel}, ${t.androidVersion}, ব্যাটারি ${t.batteryPercent}%, র‍্যাম ${t.ramUsedMb}/${t.ramTotalMb} MB, নেটওয়ার্ক ${t.networkStatus}।"
                        AppLanguage.HINDI -> "डिवाइस: ${t.deviceModel}, ${t.androidVersion}, बैटरी ${t.batteryPercent}%, रैम ${t.ramUsedMb}/${t.ramTotalMb} MB, नेटवर्क ${t.networkStatus}।"
                        AppLanguage.ENGLISH -> "System Diagnostics — ${t.deviceModel} running ${t.androidVersion}. Battery: ${t.batteryPercent}%. RAM: ${t.ramUsedMb}/${t.ramTotalMb} MB. Storage free: ${String.format("%.1f", t.storageFreeGb)} GB. Uplink: ${t.networkStatus}."
                    }
                )
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        voiceEngine.release()
        browserController.destroy()
    }
}

class JarvisViewModelFactory(private val context: Context) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        val appContext = context.applicationContext
        val db = JarvisDatabase.getInstance(appContext)
        val repository = JarvisRepository(
            chatMessageDao = db.chatMessageDao(),
            noteDao = db.noteDao(),
            reminderDao = db.reminderDao(),
            alarmDao = db.alarmDao()
        )
        return JarvisViewModel(
            appContext = appContext,
            repository = repository,
            settingsRepository = SettingsRepository(appContext),
            aiRepository = FirebaseJarvisAiRepository(),
            telemetryManager = DeviceTelemetryManager(appContext),
            appLauncher = AppLauncherManager(appContext),
            reminderScheduler = ReminderScheduler(appContext),
            voiceEngine = VoiceEngine(appContext)
        ) as T
    }
}

