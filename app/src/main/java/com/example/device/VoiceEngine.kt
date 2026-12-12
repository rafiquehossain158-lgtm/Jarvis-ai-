package com.example.device

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.example.ai.PaidApiGuard
import com.example.data.prefs.AppLanguage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

private const val TAG = "JarvisVoiceEngine"
// Free-plan friendly ElevenLabs premade female voices (work via API without a paid plan)
private const val DEFAULT_ELEVEN_VOICE_ID = "EXAVITQu4vr4xnSDxMaL" // Sarah
private const val BACKUP_ELEVEN_VOICE_ID = "21m00Tcm4TlvDq8ikWAM" // Rachel
private val EXTRA_FALLBACK_VOICE_IDS = listOf(
    "XrExE9yKIg1WjnnlVkGX", // Matilda
    "Xb7hH8MSUJpSbSDYk0k2", // Alice
    "cgSgspJ2msm6clMCkdW9"  // Jessica
)
private const val ELEVEN_MODEL_ID = "eleven_v3"
private val EMOTION_TAG_REGEX = Regex("\\[([^\\]\\[]{1,30})\\]")

class VoiceEngine(private val context: Context) {

    private var speechRecognizer: SpeechRecognizer? = null
    private var textToSpeech: TextToSpeech? = null
    private var isTtsReady = false

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _rmsLevel = MutableStateFlow(0f)
    val rmsLevel: StateFlow<Float> = _rmsLevel.asStateFlow()

    private val _partialTranscript = MutableStateFlow("")
    val partialTranscript: StateFlow<String> = _partialTranscript.asStateFlow()

    private val _voiceError = MutableStateFlow<String?>(null)
    val voiceError: StateFlow<String?> = _voiceError.asStateFlow()

    private var currentLanguage: AppLanguage = AppLanguage.ENGLISH
    private var speechRate: Float = 1.0f
    private var voicePitch: Float = 1.0f

    // ---- Continuous Listening (no "Hey Jarvis" needed) ----
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var continuousEnabled = false
    @Volatile private var continuousLanguage: AppLanguage = AppLanguage.ENGLISH
    private var continuousCallback: ((String) -> Unit)? = null
    private var continuousRestartRunnable: Runnable? = null
    @Volatile private var inContinuousRestart = false

    private var elevenApiKey: String = ""
    @Volatile private var elevenLabsBlockedNoticed: Boolean = false
    private var elevenVoiceId: String = ""
    private var audioTrack: AudioTrack? = null
    @Volatile private var elevenAudioStarted = false
    private var elevenJob: Job? = null
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    init {
        initTextToSpeech()
    }

    private fun initTextToSpeech() {
        try {
            textToSpeech = TextToSpeech(context.applicationContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    isTtsReady = true
                    applyTtsConfig()
                    textToSpeech?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            _isSpeaking.value = true
                        }

                        override fun onDone(utteranceId: String?) {
                            _isSpeaking.value = false
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            _isSpeaking.value = false
                        }

                        override fun onError(utteranceId: String?, errorCode: Int) {
                            _isSpeaking.value = false
                        }
                    })
                } else {
                    Log.w(TAG, "TextToSpeech initialization returned status=$status")
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize TextToSpeech", e)
        }
    }

    fun updateSettings(language: AppLanguage, rate: Float, pitch: Float) {
        currentLanguage = language
        speechRate = rate
        voicePitch = pitch
        applyTtsConfig()
    }

    private fun applyTtsConfig() {
        val tts = textToSpeech ?: return
        if (!isTtsReady) return
        val res = tts.setLanguage(currentLanguage.ttsLocale)
        if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
            // Fallback to English if device lacks specific voice pack
            tts.setLanguage(AppLanguage.ENGLISH.ttsLocale)
        }
        tts.setSpeechRate(speechRate)
        tts.setPitch(voicePitch)
    }

    fun updateElevenLabs(apiKey: String, voiceId: String) {
        elevenApiKey = apiKey.trim()
        elevenVoiceId = voiceId.trim()
    }

    fun speak(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        if (elevenApiKey.isNotEmpty()) {
            speakWithElevenLabs(clean)
        } else {
            speakWithAndroidTts(VoiceTags.strip(clean))
        }
    }

    private fun speakWithAndroidTts(clean: String) {
        val tts = textToSpeech ?: return
        if (!isTtsReady) {
            _voiceError.value = "Text-to-Speech engine is initializing."
            return
        }
        applyTtsConfig()
        val utteranceId = UUID.randomUUID().toString()
        tts.speak(clean, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
    }

    private fun speakWithElevenLabs(clean: String) {
        // FREE-ONLY POLICY: ElevenLabs is a paid API — NEVER call it.
        // The saved key/settings data is preserved untouched; speech falls
        // back to the free on-device Android TTS instead (one-time notice).
        if (!elevenLabsBlockedNoticed) {
            elevenLabsBlockedNoticed = true
            _voiceError.value = PaidApiGuard.ELEVENLABS_BLOCKED_MESSAGE
            Log.w(TAG, "ElevenLabs blocked by FREE policy; using device TTS.")
        }
        speakWithAndroidTts(VoiceTags.strip(clean))
        return
        @Suppress("UNREACHABLE_CODE") stopSpeaking()
        _isSpeaking.value = true
        elevenAudioStarted = false
        val parts = splitIntoParts(prepareForSpeech(clean))
        val candidates = (
            listOfNotNull(elevenVoiceId.takeIf { it.isNotEmpty() }) +
                listOf(DEFAULT_ELEVEN_VOICE_ID, BACKUP_ELEVEN_VOICE_ID) +
                EXTRA_FALLBACK_VOICE_IDS
            ).distinct()
        elevenJob = ioScope.launch {
            var lastError: Exception? = null
            for (voiceId in candidates) {
                try {
                    playElevenParts(parts, voiceId) { isActive }
                    _isSpeaking.value = false
                    return@launch
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "ElevenLabs speech failed for voice $voiceId", e)
                    if (!isActive) return@launch
                    if (elevenAudioStarted) {
                        _isSpeaking.value = false
                        return@launch
                    }
                    lastError = e
                }
            }
            withContext(Dispatchers.Main) {
                _isSpeaking.value = false
                _voiceError.value = "ElevenLabs: " + (lastError?.message ?: "unknown error").take(220)
                speakWithAndroidTts(VoiceTags.strip(clean))
            }
        }
    }

    private fun prepareForSpeech(text: String): String {
        var t = text
        if (t.any { it in '\u0980'..'\u09FF' }) {
            t = t.replace("J.A.R.V.I.S.", "আরু", ignoreCase = true)
                .replace("JARVIS", "আরু", ignoreCase = true)
                // Word-boundary only: the short name "aru" must not be replaced inside other words.
                t = Regex("\\bARU\\b", RegexOption.IGNORE_CASE).replace(t, "আরু")
        }
        t = t.replace("%", " শতাংশ ")
            .replace("&", " এবং ")
            .replace("...", "। ")
            .replace("…", "। ")
        // keep valid emotion tags like [softly]; drop every other bracket
        t = EMOTION_TAG_REGEX.replace(t) { m ->
            val name = m.groupValues[1].trim().lowercase()
            if (name in VoiceTags.allowed) "\u0001$name\u0002" else " "
        }
        t = t.replace(Regex("[*_`#~>|\\[\\]{}()<>]"), " ")
        t = t.replace("\u0001", "[").replace("\u0002", "]")
        return t.replace(Regex("\\s+"), " ").trim()
    }

    private fun splitIntoParts(text: String): List<String> {
        val pieces = text
            .split(Regex("(?<=[।!?])\\s+|(?<=[\\u0980-\\u09FF]\\.)\\s+"))
            .filter { it.isNotBlank() }
        if (pieces.size < 2 || pieces[0].length < 12) return listOf(text)
        return listOf(pieces[0], pieces.drop(1).joinToString(" "))
    }

    private suspend fun playElevenParts(
        parts: List<String>,
        voiceId: String,
        isActive: () -> Boolean
    ) {
        coroutineScope {
            val second: Deferred<ByteArray?>? = if (parts.size > 1) {
                async(Dispatchers.IO) {
                    try {
                        readElevenPcm(parts[1], voiceId)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "Second speech part failed: ${e.message}")
                        null
                    }
                }
            } else {
                null
            }
            var track: AudioTrack? = null
            var firstConn: HttpURLConnection? = null
            try {
                firstConn = openElevenStream(parts[0], voiceId)
                val newTrack = createPcmTrack()
                track = newTrack
                audioTrack = newTrack
                var totalBytes = pumpPcm(firstConn, newTrack, isActive)
                val secondBytes = second?.await()
                if (secondBytes != null && isActive()) {
                    totalBytes += writePcm(newTrack, secondBytes, isActive)
                }
                val totalFrames = totalBytes / 2
                var guard = 0
                while (isActive() && newTrack.playbackHeadPosition.toLong() < totalFrames && guard < 900) {
                    Thread.sleep(50)
                    guard++
                }
            } finally {
                firstConn?.disconnect()
                runCatching { track?.stop() }
                runCatching { track?.release() }
                if (audioTrack === track) audioTrack = null
            }
        }
    }

    private fun openElevenStream(text: String, voiceId: String): HttpURLConnection {
        val url = URL(
            "https://api.elevenlabs.io/v1/text-to-speech/$voiceId/stream?output_format=pcm_24000"
        )
        val body = JSONObject().apply {
            put("text", text)
            put("model_id", ELEVEN_MODEL_ID)
            put("voice_settings", JSONObject().apply { put("stability", 0.5) })
        }
        val conn = url.openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 10_000
            conn.readTimeout = 30_000
            conn.doOutput = true
            conn.setRequestProperty("xi-api-key", elevenApiKey)
            conn.setRequestProperty("Content-Type", "application/json")
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code != 200) {
                val err = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                throw IllegalStateException("ElevenLabs HTTP $code: $err")
            }
            return conn
        } catch (e: Exception) {
            conn.disconnect()
            throw e
        }
    }

    private fun readElevenPcm(text: String, voiceId: String): ByteArray {
        val conn = openElevenStream(text, voiceId)
        try {
            val bytes = conn.inputStream.use { it.readBytes() }
            return if (bytes.size % 2 == 1) bytes.copyOf(bytes.size - 1) else bytes
        } finally {
            conn.disconnect()
        }
    }

    private fun createPcmTrack(): AudioTrack {
        val sampleRate = 24000
        val minBuffer = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        return AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(maxOf(minBuffer * 4, 48_000))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
    }

    private fun pumpPcm(conn: HttpURLConnection, track: AudioTrack, isActive: () -> Boolean): Long {
        val readBuffer = ByteArray(4096)
        var pending = 0
        var hasPending = false
        var total = 0L
        conn.inputStream.use { input ->
            while (isActive()) {
                val n = input.read(readBuffer)
                if (n < 0) break
                if (n == 0) continue
                val chunk: ByteArray
                val len: Int
                if (hasPending) {
                    chunk = ByteArray(n + 1)
                    chunk[0] = pending.toByte()
                    System.arraycopy(readBuffer, 0, chunk, 1, n)
                    len = n + 1
                    hasPending = false
                } else {
                    chunk = readBuffer
                    len = n
                }
                val writeLen = len - (len % 2)
                if (len % 2 == 1) {
                    pending = chunk[len - 1].toInt()
                    hasPending = true
                }
                if (writeLen > 0) {
                    if (!elevenAudioStarted) {
                        track.play()
                        elevenAudioStarted = true
                    }
                    val written = track.write(chunk, 0, writeLen)
                    if (written < 0) break
                    total += written
                }
            }
        }
        return total
    }

    private fun writePcm(track: AudioTrack, bytes: ByteArray, isActive: () -> Boolean): Long {
        if (!elevenAudioStarted) {
            track.play()
            elevenAudioStarted = true
        }
        var offset = 0
        var total = 0L
        while (offset < bytes.size && isActive()) {
            val len = minOf(4096, bytes.size - offset)
            val written = track.write(bytes, offset, len)
            if (written < 0) break
            offset += written
            total += written
        }
        return total
    }

    fun stopSpeaking() {
        elevenJob?.cancel()
        elevenJob = null
        runCatching { audioTrack?.pause() }
        runCatching { audioTrack?.flush() }
        runCatching { audioTrack?.release() }
        audioTrack = null
        runCatching { textToSpeech?.stop() }
        _isSpeaking.value = false
    }

    fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    fun isContinuousEnabled(): Boolean = continuousEnabled

    /**
     * Continuous Listening: keeps SpeechRecognizer restarting so the user can just speak
     * (Bengali or English) without saying "Hey Jarvis" first. Every accepted command is
     * delivered to [onFinalResult], then listening starts again automatically.
     * No-op (with a visible error) when permission or the recogniser is unavailable.
     */
    fun startContinuousListening(
        language: AppLanguage,
        onFinalResult: (String) -> Unit
    ) {
        if (!hasMicPermission()) {
            _voiceError.value = "Microphone permission is required for continuous listening."
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            _voiceError.value = "Speech recognition service is not available on this device."
            return
        }
        continuousEnabled = true
        continuousLanguage = language
        continuousCallback = onFinalResult
        _voiceError.value = null
        stopSpeaking()
        destroyRecognizerOnly()
        startOneShotLocked(language, onFinalResult, continuous = true)
    }

    /** Stops continuous mode (and any one-shot session) and cancels pending restarts. */
    fun stopContinuousListening() {
        continuousEnabled = false
        continuousCallback = null
        cancelContinuousRestart()
        stopListening()
    }

    private fun cancelContinuousRestart() {
        continuousRestartRunnable?.let { mainHandler.removeCallbacks(it) }
        continuousRestartRunnable = null
    }

    private fun scheduleContinuousRestart(delayMs: Long) {
        if (!continuousEnabled || inContinuousRestart) return
        cancelContinuousRestart()
        val cb = continuousCallback ?: return
        val runnable = Runnable {
            continuousRestartRunnable = null
            if (!continuousEnabled) return@Runnable
            if (_isSpeaking.value) {
                // TTS is talking — wait briefly then retry so we never capture our own voice.
                scheduleContinuousRestart(600)
                return@Runnable
            }
            inContinuousRestart = true
            try {
                destroyRecognizerOnly()
                startOneShotLocked(continuousLanguage, cb, continuous = true)
            } finally {
                inContinuousRestart = false
            }
        }
        continuousRestartRunnable = runnable
        mainHandler.postDelayed(runnable, delayMs)
    }

    private fun destroyRecognizerOnly() {
        runCatching {
            speechRecognizer?.stopListening()
            speechRecognizer?.destroy()
        }
        speechRecognizer = null
    }

    fun startListening(
        language: AppLanguage,
        onFinalResult: (String) -> Unit
    ) {
        // One-shot (mic button / wake-word / agent confirm). Continuous mode takes over
        // restarts only when it is enabled; the transcript handling is identical.
        _voiceError.value = null
        if (!hasMicPermission()) {
            _voiceError.value = "Microphone permission is required."
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            _voiceError.value = "Speech recognition service is not available on this device."
            return
        }
        stopSpeaking()
        destroyRecognizerOnly()
        startOneShotLocked(language, onFinalResult, continuous = continuousEnabled)
    }

    private fun startOneShotLocked(
        language: AppLanguage,
        onFinalResult: (String) -> Unit,
        continuous: Boolean
    ) {
        try {
            val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
            speechRecognizer = recognizer
            // Capture the recogniser instance so callbacks from a destroyed
            // recogniser (after a restart) cannot deliver stale results.
            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    if (speechRecognizer !== recognizer) return
                    _isListening.value = true
                    _partialTranscript.value = ""
                }

                override fun onBeginningOfSpeech() {}

                override fun onRmsChanged(rmsdB: Float) {
                    if (speechRecognizer !== recognizer) return
                    // SpeechRecognizer typically reports roughly -2f..10f dB
                    val normalized = ((rmsdB + 2f) / 12f).coerceIn(0.05f, 1f)
                    _rmsLevel.value = normalized
                }

                override fun onBufferReceived(buffer: ByteArray?) {}

                override fun onEndOfSpeech() {
                    if (speechRecognizer !== recognizer) return
                    _isListening.value = false
                    _rmsLevel.value = 0f
                    if (continuous) scheduleContinuousRestart(350)
                }

                override fun onError(error: Int) {
                    if (speechRecognizer !== recognizer) return
                    _isListening.value = false
                    _rmsLevel.value = 0f
                    _partialTranscript.value = ""
                    val isFatalPermission =
                        error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS
                    if (!isFatalPermission) {
                        _voiceError.value = mapSpeechError(error)
                    } else {
                        _voiceError.value = mapSpeechError(error)
                        continuousEnabled = false
                    }
                    if (continuous && !isFatalPermission) {
                        val delay = when (error) {
                            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> 1800L
                            SpeechRecognizer.ERROR_NETWORK,
                            SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
                            SpeechRecognizer.ERROR_SERVER -> 3000L
                            SpeechRecognizer.ERROR_NO_MATCH,
                            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> 400L
                            else -> 800L
                        }
                        scheduleContinuousRestart(delay)
                    }
                }

                override fun onResults(results: Bundle?) {
                    if (speechRecognizer !== recognizer) return
                    _isListening.value = false
                    _rmsLevel.value = 0f
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val best = matches?.firstOrNull()?.trim().orEmpty()
                    _partialTranscript.value = ""
                    if (best.isNotEmpty()) {
                        // Strip an optional "Hey Jarvis" prefix so both
                        // "Hey Jarvis, open camera" and "open camera" work,
                        // in English and Bengali alike.
                        val clean = com.example.agent.WakeWordText.stripWakePrefix(best)
                        val deliver = clean.ifBlank { best }
                        if (continuous) {
                            // Deliver first, then resume listening. Small delay lets
                            // the UI/TTS start so we do not capture our own reply.
                            onFinalResult(deliver)
                            if (continuousEnabled) scheduleContinuousRestart(1200)
                        } else {
                            onFinalResult(deliver)
                        }
                    } else if (continuous) {
                        scheduleContinuousRestart(400)
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    if (speechRecognizer !== recognizer) return
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                        .orEmpty()
                    if (partial.isNotEmpty()) {
                        _partialTranscript.value = partial
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) {}
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, language.sttLocaleTag)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, language.sttLocaleTag)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            _isListening.value = true
            recognizer.startListening(intent)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start SpeechRecognizer", e)
            _isListening.value = false
            _voiceError.value = e.localizedMessage ?: "Microphone capture failed."
            if (continuous) scheduleContinuousRestart(2000)
        }
    }

    fun stopListening() {
        // Manual stop (mic button) also cancels any pending continuous restart.
        // stopContinuousListening() is the explicit continuous-mode off switch.
        cancelContinuousRestart()
        destroyRecognizerOnly()
        _isListening.value = false
        _rmsLevel.value = 0f
    }

    fun clearError() {
        _voiceError.value = null
    }

    fun release() {
        stopListening()
        stopSpeaking()
        ioScope.coroutineContext[Job]?.cancel()
        runCatching {
            textToSpeech?.stop()
            textToSpeech?.shutdown()
        }
        textToSpeech = null
        isTtsReady = false
    }

    private fun mapSpeechError(code: Int): String = when (code) {
        SpeechRecognizer.ERROR_AUDIO -> "Audio recording error."
        SpeechRecognizer.ERROR_CLIENT -> "Speech client interrupted."
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is required."
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
            "Network unavailable for speech recognition."
        SpeechRecognizer.ERROR_NO_MATCH -> "Didn't catch that. Please try speaking again."
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Speech recognizer is busy."
        SpeechRecognizer.ERROR_SERVER -> "Speech server unavailable."
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "No speech detected."
        else -> "Speech recognition error ($code)."
    }
}
