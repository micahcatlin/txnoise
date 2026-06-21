package com.example.noisemask

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.example.noisemask.data.AudioSettingsRepository
import com.example.noisemask.service.AudioService
import com.example.noisemask.service.NotificationHelper
import com.example.noisemask.theme.NoiseMaskTheme
import com.example.noisemask.ui.FaderView
import com.example.noisemask.ui.OledDisplayView
import com.example.noisemask.ui.PlayButton
import com.example.noisemask.ui.StopButton
import com.example.noisemask.ui.PresetButtonRow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Main entrance activity. Binds to the background AudioService, restores persistent user configuration,
 * requests necessary permissions, and renders the high-end Teenage Engineering TX-6 themed dashboard.
 */
class MainActivity : ComponentActivity() {

    private lateinit var settingsRepository: AudioSettingsRepository
    private var audioService: AudioService? = null
    private var isBound = false

    // State flows from Service collected as Compose State
    private val isServiceBound = mutableStateOf(false)

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val binder = service as AudioService.LocalBinder
            val boundService = binder.getService()
            audioService = boundService
            isBound = true
            isServiceBound.value = true

            // Restore the saved user configuration from DataStore on startup
            lifecycleScope.launch {
                val savedSettings = settingsRepository.audioSettingsFlow.first()
                
                // 1. Restore preset configuration
                boundService.applyPreset(savedSettings.activePreset, saveToState = false)
                
                // 2. Restore individual fine-tuned gains if user had moved them
                for (i in 0 until 5) {
                    boundService.updateFader(i, savedSettings.faderGains[i])
                }
                
                // 3. Restore play/pause state
                    boundService.setPlaybackActive(savedSettings.isPlaying)
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            audioService = null
            isBound = false
            isServiceBound.value = false
        }
    }

    // Permission launcher for Android 13+ background notifications
    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        settingsRepository = AudioSettingsRepository(this)

        // Start and Bind to Foreground Audio Service
        val serviceIntent = Intent(this, AudioService::class.java)
        startService(serviceIntent)
        bindService(serviceIntent, serviceConnection, Context.BIND_AUTO_CREATE)

        // Notification Permission Check for Android 13 (API 33) and above
        checkNotificationPermission()

        setContent {
            NoiseMaskTheme {
                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    containerColor = Color(0xFF0A0A0B) // Ultra premium dark gray background frame
                ) { innerPadding ->
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        if (isServiceBound.value) {
                            MixerConsoleScreen(
                                service = audioService!!,
                                repository = settingsRepository
                            )
                        }
                    }
                }
            }
        }
    }

    private fun checkNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                requestPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isBound) {
            unbindService(serviceConnection)
            isBound = false
        }
    }
}

/**
 * The physical aluminum TX-6 board UI layout.
 */
@Composable
fun MixerConsoleScreen(
    service: AudioService,
    repository: AudioSettingsRepository
) {
    val coroutineScope = rememberCoroutineScope()

    // 1. Collect all real-time flows from our background service
    val isPlaying by service.isPlaying.collectAsState()
    val activePresetIndex by service.activePreset.collectAsState()
    val faderGains by service.faderGains.collectAsState()
    val audioLevel by service.audioLevel.collectAsState()

    val presetNames = remember { arrayOf("White", "Pink", "Brown", "Blue", "Grey") }
    val activePresetName = remember(activePresetIndex) {
        if (activePresetIndex in presetNames.indices) presetNames[activePresetIndex] else "Custom"
    }

    // 2. Main Premium sandblasted aluminum console layout
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .fillMaxHeight()
            .widthIn(max = 380.dp) // Keeps proportions beautiful on wider tablets
            .padding(16.dp)
            .shadow(12.dp, shape = RoundedCornerShape(16.dp), clip = false)
            .clip(RoundedCornerShape(16.dp))
            .background(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFFE5E5EA), // Light silver
                        Color(0xFFC7C7CC), // Anodized anodized aluminum
                        Color(0xFFAEAEB2)  // Matte darker edge
                    )
                )
            )
            .border(
                width = 1.5.dp,
                color = Color(0xFFFFFFFF).copy(alpha = 0.4f),
                shape = RoundedCornerShape(16.dp)
            )
            .padding(16.dp)
    ) {
        // OLED Screen section (Span full width)
        OledDisplayView(
            isPlaying = isPlaying,
            presetName = activePresetName,
            audioLevel = audioLevel,
            modifier = Modifier
                .shadow(4.dp, RoundedCornerShape(8.dp))
                .clip(RoundedCornerShape(8.dp))
                .border(2.dp, Color(0xFF3A3A3C), RoundedCornerShape(8.dp))
        )

        Spacer(modifier = Modifier.height(16.dp))

        // Preset Button Row
        PresetButtonRow(
            activePresetIndex = activePresetIndex,
            onPresetSelected = { index ->
                service.applyPreset(index)
                // Persist selection
                coroutineScope.launch {
                    repository.saveActivePreset(index)
                    repository.saveFaderGains(service.faderGains.value)
                }
            }
        )

        Spacer(modifier = Modifier.weight(1f))

        // Equalizer Sliders Area
        Row(
            horizontalArrangement = Arrangement.SpaceEvenly,
            modifier = Modifier.fillMaxWidth()
        ) {
            val faderLabels = listOf("60Hz", "230Hz", "910Hz", "4kHz", "14kHz")
            for (i in 0 until 5) {
                FaderView(
                    label = faderLabels[i],
                    value = faderGains[i],
                    onValueChange = { newValue ->
                        service.updateFader(i, newValue)
                        // Persist custom adjustments
                        coroutineScope.launch {
                            repository.saveFaderGains(service.faderGains.value)
                            repository.saveActivePreset(service.activePreset.value)
                        }
                    }
                )
            }
        }

        Spacer(modifier = Modifier.weight(1.0f))

        // Transport Controls Row (TP-7 Style)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp, start = 16.dp, end = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StopButton(
                isPlaying = isPlaying,
                onClick = {
                    service.setPlaybackActive(false)
                    coroutineScope.launch { repository.savePlaybackState(false) }
                }
            )

            PlayButton(
                isPlaying = isPlaying,
                onClick = {
                    service.setPlaybackActive(true)
                    coroutineScope.launch { repository.savePlaybackState(true) }
                }
            )
        }
    }
}
