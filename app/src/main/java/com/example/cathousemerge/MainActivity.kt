package com.example.cathousemerge

import android.os.Bundle
import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.cathousemerge.audio.LocalGameAudio
import com.example.cathousemerge.game.GameEffect
import com.example.cathousemerge.ui.CatHouseApp

class MainActivity : ComponentActivity() {
    private val gameViewModel: GameViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Draw edge-to-edge; each page keeps its content inside safeDrawingPadding while full-bleed
        // layers (dialogue, summary) extend under the status bar and flip its icon colour themselves.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
        )
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        setContent {
            val model = gameViewModel
            val ui by model.ui.collectAsStateWithLifecycle()
            val content = ui.content
            val state = ui.game
            SideEffect { model.audio.setVolumes(ui.settings.musicVolume, ui.settings.soundVolume) }
            // Sounds come from GameAudio; this collector only pairs the bigger moments with a haptic tick.
            LaunchedEffect(model, ui.settings.haptics) {
                model.effects.collect { effect ->
                    if (ui.settings.haptics && effect != GameEffect.SPAWN) {
                        val feedback = if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.CLOCK_TICK
                        window.decorView.performHapticFeedback(feedback)
                    }
                }
            }
            if (content != null && state != null) {
                CompositionLocalProvider(LocalGameAudio provides model.audio) {
                    CatHouseApp(
                        content = content,
                        state = state,
                        settings = ui.settings,
                        message = ui.message,
                        messageId = ui.messageId,
                        messageEffect = ui.messageEffect,
                        onAction = model::dispatch,
                        onSettings = model::changeSettings,
                        onReset = model::reset,
                        onMessageShown = model::clearMessage,
                        discovery = ui.discovery,
                        discoveryId = ui.discoveryId,
                        onDiscoveryShown = model::clearDiscovery,
                        onScreenView = model::trackScreen,
                        onDialogueFinish = model::trackDialogueFinish,
                        telemetrySummaryProvider = model::telemetrySummary,
                        telemetryFilePath = model.telemetryFilePath(),
                        onExportTelemetry = model::exportTelemetry,
                        onClearTelemetry = model::clearTelemetry,
                    )
                }
            } else {
                MaterialTheme {
                    Column(
                        Modifier.fillMaxSize().padding(32.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        if (ui.error == null) CircularProgressIndicator()
                        Text(ui.error ?: "正在打开猫屋…", Modifier.padding(top = 16.dp))
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        gameViewModel.audio.setForeground(true)
        gameViewModel.onSessionStart()
    }

    override fun onResume() {
        super.onResume()
        gameViewModel.refreshEnergy()
    }

    override fun onPause() {
        gameViewModel.markPaused()
        gameViewModel.flushSave()
        super.onPause()
    }

    override fun onStop() {
        gameViewModel.onSessionEnd()
        gameViewModel.audio.setForeground(false)
        super.onStop()
    }
}
