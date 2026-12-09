package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ai.configureAppCheck
import com.example.device.WakeWordService
import com.example.ui.JarvisApp
import com.example.viewmodel.JarvisViewModel
import com.example.viewmodel.JarvisViewModelFactory

class MainActivity : ComponentActivity() {

    private var viewModelRef: JarvisViewModel? = null

    override fun onResume() {
        super.onResume()
        WakeWordService.appInForeground = true
        // ViewModel owns the setting/permission logic; it decides whether the
        // foreground continuous session and/or the background service should run.
        // (If the ViewModel is not created yet, onCreate's LaunchedEffect covers it.)
        viewModelRef?.onAppForeground()
        if (viewModelRef == null) startWakeServiceIfAllowed()
    }

    override fun onPause() {
        WakeWordService.appInForeground = false
        viewModelRef?.onAppBackground()
        super.onPause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleWakeIntent(intent)
    }

    private fun handleWakeIntent(intent: Intent?) {
        val command = intent?.getStringExtra(WakeWordService.EXTRA_COMMAND)?.trim().orEmpty()
        val wake = intent?.getBooleanExtra(WakeWordService.EXTRA_WAKE, false) == true ||
            command.isNotEmpty()
        if (command.isNotEmpty()) {
            intent?.removeExtra(WakeWordService.EXTRA_COMMAND)
            WakeWordService.appInForeground = true
            // Continuous background command: deliver straight to the chat/AI path,
            // exactly like a mic-button utterance. No second recogniser is started here
            // (ViewModel's continuous session resumes via onAppForeground/settings sync).
            viewModelRef?.onContinuousCommand(command)
        } else if (wake) {
            intent?.removeExtra(WakeWordService.EXTRA_WAKE)
            WakeWordService.appInForeground = true
            viewModelRef?.onAppForeground()
            viewModelRef?.startWakeListening()
        }
    }

    private fun startWakeServiceIfAllowed() {
        val mic = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
        if (mic == PackageManager.PERMISSION_GRANTED) {
            runCatching { WakeWordService.start(this) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Configure Firebase App Check with launch intent before any UI or ViewModel creation.
        configureAppCheck(this, intent)

        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )

        setContent {
            val jarvisViewModel: JarvisViewModel = viewModel(
                factory = JarvisViewModelFactory(applicationContext)
            )
            viewModelRef = jarvisViewModel
            LaunchedEffect(Unit) { handleWakeIntent(intent) }
            JarvisApp(viewModel = jarvisViewModel)
        }
    }
}
