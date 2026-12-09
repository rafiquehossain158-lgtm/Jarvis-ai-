package com.example.device

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.agent.WakeWordText
import com.example.data.prefs.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private const val TAG = "JarvisWakeWord"
private const val CHANNEL_ID = "jarvis_wake_word"
private const val NOTIF_ID = 4201

class WakeWordService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var running = false

    /**
     * Continuous Mode state, re-read from DataStore on every start so this service
     * follows the Settings switch without needing a second service.
     */
    @Volatile private var continuousMode = false
    @Volatile private var sttLocaleTag = "en-US"
    private val settingsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Guard flag: at most one recogniser session exists at any moment. */
    @Volatile private var recognizerActive = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        val notif = buildNotification()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            running = false
            continuousMode = false
            stopSelf()
            return START_NOT_STICKY
        }
        running = true
        refreshModeFromSettings()
        // Foreground now; if permission was revoked meanwhile, stay harmlessly idle.
        if (!hasMicPermission()) {
            scheduleListen(5000)
            return START_STICKY
        }
        scheduleListen(300)
        return START_STICKY
    }

    private fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

    /**
     * Reads `continuousListening` + language from DataStore. DataStore is the single
     * source of truth, so the background service always agrees with the Settings switch.
     */
    private fun refreshModeFromSettings() {
        settingsScope.launch {
            runCatching {
                val s = SettingsRepository(applicationContext).settingsFlow.first()
                val changed = continuousMode != s.continuousListening
                continuousMode = s.continuousListening
                sttLocaleTag = s.language.sttLocaleTag
                if (changed && running) updateNotificationForMode()
            }
        }
    }

    private fun scheduleListen(delayMs: Long) {
        handler.removeCallbacks(listenRunnable)
        if (running) handler.postDelayed(listenRunnable, delayMs)
    }

    private val listenRunnable = Runnable { startRecognizer() }

    private fun startRecognizer() {
        if (!running) return
        if (recognizerActive) return // never run two recognisers at once
        // Foreground UI owns the mic when the app is visible; the service idles there.
        // (ViewModel's foreground continuous session handles listening in that state.)
        if (appInForeground) {
            scheduleListen(1500)
            return
        }
        if (!hasMicPermission()) {
            scheduleListen(5000)
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            Log.w(TAG, "Speech recognition not available")
            scheduleListen(10_000)
            return
        }
        destroyRecognizer()
        try {
            val r = SpeechRecognizer.createSpeechRecognizer(this)
            recognizer = r
            recognizerActive = true
            r.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onEvent(eventType: Int, params: Bundle?) {}

                override fun onError(error: Int) {
                    recognizerActive = false
                    val delay = when (error) {
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> 2500L
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> 15_000L
                        SpeechRecognizer.ERROR_NETWORK,
                        SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
                        SpeechRecognizer.ERROR_SERVER -> 3000L
                        else -> 400L
                    }
                    scheduleListen(delay)
                }

                override fun onResults(results: Bundle?) {
                    recognizerActive = false
                    if (handleBackgroundResults(results)) return
                    scheduleListen(200)
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    if (!continuousMode) checkMatches(partialResults)
                }
            })
            // Bengali / Hindi / English per the user's chosen language (stored locale tag).
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, sttLocaleTag)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, sttLocaleTag)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            }
            r.startListening(intent)
        } catch (e: Exception) {
            recognizerActive = false
            Log.e(TAG, "Recognizer start failed", e)
            scheduleListen(3000)
        }
    }

    /**
     * Background result handling.
     * Continuous Mode ON: every acceptable utterance (Bengali or English, no wake word
     * needed) is forwarded to MainActivity → ViewModel. An optional "Hey Jarvis" prefix
     * is stripped first.
     * Continuous Mode OFF (legacy): only a wake phrase opens the app, exactly as before.
     * Returns true when the result was consumed (app launched), false to keep listening.
     */
    private fun handleBackgroundResults(bundle: Bundle?): Boolean {
        val list = bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: return false
        if (continuousMode) {
            val best = list.firstOrNull()?.trim().orEmpty()
            if (best.isEmpty()) return false
            val clean = WakeWordText.stripWakePrefix(best)
            val command = clean.ifBlank { best }
            if (!WakeWordText.isAcceptableCommand(command)) return false
            forwardCommandToApp(command)
            return true
        }
        return checkMatches(bundle)
    }

    /**
     * Sends a recognised background command to the UI/ViewModel by launching
     * MainActivity with EXTRA_COMMAND. The existing full-screen notification keeps
     * the ACTION_RECOGNIZE_SPEECH restrictions satisfied (visible mic notification).
     */
    private fun forwardCommandToApp(command: String) {
        Log.i(TAG, "Continuous command: $command")
        destroyRecognizer()
        recognizerActive = false
        handler.removeCallbacks(listenRunnable)
        val launch = Intent(this, MainActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            )
            putExtra(EXTRA_COMMAND, command)
            putExtra(EXTRA_WAKE, true)
        }
        runCatching { startActivity(launch) }
        val pi = PendingIntent.getActivity(
            this, 3, launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Jarvis")
            .setContentText(command.take(60))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setFullScreenIntent(pi, true)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID + 2, n)
        scheduleListen(4000)
    }

    private fun checkMatches(bundle: Bundle?): Boolean {
        val list = bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: return false
        val hit = list.any { isWakePhrase(it) }
        if (hit) {
            onWakeWordDetected()
            return true
        }
        return false
    }

    private fun isWakePhrase(text: String): Boolean {
        val t = text.lowercase()
        return WAKE_WORDS.any { t.contains(it) }
    }

    private fun onWakeWordDetected() {
        Log.i(TAG, "Wake word detected")
        recognizerActive = false
        destroyRecognizer()
        handler.removeCallbacks(listenRunnable)
        val launch = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            putExtra(EXTRA_WAKE, true)
        }
        runCatching { startActivity(launch) }
        val pi = PendingIntent.getActivity(
            this, 1, launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Jarvis")
            .setContentText("Tap to talk")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setFullScreenIntent(pi, true)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID + 1, n)
        scheduleListen(4000)
    }

    private fun destroyRecognizer() {
        runCatching { recognizer?.cancel() }
        runCatching { recognizer?.destroy() }
        recognizer = null
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Jarvis wake word", NotificationManager.IMPORTANCE_HIGH)
            )
        }
    }

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this, 2, Intent(this, WakeWordService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        // Visible ongoing notification: required for microphone-type foreground
        // services on Android. Text follows the mode once settings are loaded.
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Jarvis microphone active")
            .setContentText("Say anything — just speak. Tap to open Jarvis.")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(open)
            .addAction(0, "Stop", stop)
            .build()
    }

    private fun updateNotificationForMode() {
        val text = if (continuousMode) {
            "Continuous Listening on — just speak, no Hey Jarvis needed."
        } else {
            "Say \"Hey Jarvis\" to wake me"
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this, 2, Intent(this, WakeWordService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Jarvis microphone active")
            .setContentText(text)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(open)
            .addAction(0, "Stop", stop)
            .build()
        runCatching {
            getSystemService(NotificationManager::class.java).notify(NOTIF_ID, n)
        }
    }

    override fun onDestroy() {
        running = false
        continuousMode = false
        recognizerActive = false
        settingsScope.cancel()
        handler.removeCallbacksAndMessages(null)
        destroyRecognizer()
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.example.device.WAKE_STOP"
        const val EXTRA_WAKE = "jarvis_wake"
        const val EXTRA_COMMAND = "jarvis_command"
        private val WAKE_WORDS = listOf("jarvis", "jarwis", "jarvish", "জার্ভিস", "জারভিস")

        @Volatile
        var appInForeground: Boolean = false

        fun start(context: Context) {
            val i = Intent(context, WakeWordService::class.java)
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(i) else context.startService(i)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, WakeWordService::class.java))
        }
    }
}
