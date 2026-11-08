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
import androidx.activity.SystemBarStyle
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.example.noisemask.data.AudioSettingsRepository
import com.example.noisemask.service.AudioService
import com.example.noisemask.service.NotificationHelper
import com.example.noisemask.theme.NoiseMaskTheme
import com.example.noisemask.ui.DeterministicUi
import com.example.noisemask.ui.FaderView
import com.example.noisemask.ui.LocalDeterministicUi
import com.example.noisemask.ui.OledDisplayView
import com.example.noisemask.ui.PlayButton
import com.example.noisemask.ui.StopButton
import com.example.noisemask.ui.PresetButtonRow
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Main entrance activity.
 */
class MainActivity : ComponentActivity() {

    private lateinit var settingsRepository: AudioSettingsRepository
    private var audioService: AudioService? = null
    private var isBound = false
    private val isServiceBound = mutableStateOf(false)

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val binder = service as AudioService.LocalBinder
            audioService = binder.getService()
            isBound = true
            isServiceBound.value = true

            lifecycleScope.launch {
                val savedSettings = settingsRepository.audioSettingsFlow.first()
                audioService?.applyPreset(savedSettings.activePreset, saveToState = false)
                for (i in 0 until 7) {
                    audioService?.updateFader(i, savedSettings.faderGains[i])
                }
                audioService?.setPlaybackActive(savedSettings.isPlaying)
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            audioService = null
            isBound = false
            isServiceBound.value = false
        }
    }

    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The console is always drawn on a near-black background, so the system bars need light
        // icons regardless of the system light/dark setting.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        settingsRepository = AudioSettingsRepository(this)
        val serviceIntent = Intent(this, AudioService::class.java)
        startService(serviceIntent)
        bindService(serviceIntent, serviceConnection, Context.BIND_AUTO_CREATE)
        checkNotificationPermission()
        val deterministicUi = DeterministicUi.isRequested(intent, applicationInfo)

        setContent {
            CompositionLocalProvider(LocalDeterministicUi provides deterministicUi) {
            NoiseMaskTheme {
                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    containerColor = Color(0xFF0A0A0B)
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
    }

    private fun checkNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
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

@Composable
fun MixerConsoleScreen(
    service: AudioService,
    repository: AudioSettingsRepository
) {
    val coroutineScope = rememberCoroutineScope()
    var persistenceJob by remember { mutableStateOf<Job?>(null) }

    val isPlaying by service.isPlaying.collectAsState()
    val activePresetIndex by service.activePreset.collectAsState()
    val faderGains by service.faderGains.collectAsState()
    val audioLevel by service.audioLevel.collectAsState()

    val activePresetName = remember(activePresetIndex) {
        if (activePresetIndex in 0..4) arrayOf("White", "Pink", "Brown", "Blue", "Grey")[activePresetIndex] else "Custom"
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .fillMaxHeight()
            .widthIn(max = 380.dp)
            .padding(16.dp)
            .shadow(12.dp, shape = RoundedCornerShape(16.dp), clip = false)
            .clip(RoundedCornerShape(16.dp))
            .background(Brush.verticalGradient(listOf(Color(0xFFE5E5EA), Color(0xFFC7C7CC), Color(0xFFAEAEB2))))
            .border(1.5.dp, Color(0xFFFFFFFF).copy(alpha = 0.4f), RoundedCornerShape(16.dp))
            .padding(16.dp)
    ) {
        OledDisplayView(isPlaying, activePresetName, audioLevel, modifier = Modifier.shadow(4.dp, RoundedCornerShape(8.dp)).clip(RoundedCornerShape(8.dp)).border(2.dp, Color(0xFF3A3A3C), RoundedCornerShape(8.dp)))

        Spacer(modifier = Modifier.height(16.dp))

        com.example.noisemask.ui.SpectrumDisplayView(
            filters = service.audioGraph.filters,
            faderGains = faderGains,
            modifier = Modifier.height(100.dp).fillMaxWidth().shadow(4.dp, RoundedCornerShape(8.dp)).clip(RoundedCornerShape(8.dp)).background(Color.Black).border(2.dp, Color(0xFF3A3A3C), RoundedCornerShape(8.dp)).padding(4.dp)
        )

        Spacer(modifier = Modifier.height(16.dp))

        PresetButtonRow(activePresetIndex = activePresetIndex, onPresetSelected = { index ->
            service.applyPreset(index)
            coroutineScope.launch {
                repository.saveActivePreset(index)
                repository.saveFaderGains(service.faderGains.value)
            }
        })

        Spacer(modifier = Modifier.weight(1f))

        Row(horizontalArrangement = Arrangement.SpaceEvenly, modifier = Modifier.fillMaxWidth()) {
            val faderLabels = listOf("60Hz", "150Hz", "400Hz", "1kHz", "2.5kHz", "6kHz", "14kHz")
            for (i in 0 until 7) {
                var localGain by remember(faderGains[i]) { mutableStateOf(faderGains[i]) }
                
                FaderView(
                    label = faderLabels[i],
                    modifier = Modifier.testTag("fader_$i"),
                    value = localGain,
                    onValueChange = { newValue ->
                        localGain = newValue
                        service.updateFader(i, newValue)
                        persistenceJob?.cancel()
                        persistenceJob = coroutineScope.launch {
                            delay(200L)
                            repository.saveFaderGains(service.faderGains.value)
                            repository.saveActivePreset(service.activePreset.value)
                        }
                    }
                )
            }
        }

        Spacer(modifier = Modifier.weight(1.0f))

        Row(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp, start = 16.dp, end = 16.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            StopButton(isPlaying = isPlaying, modifier = Modifier.testTag("transport_stop"), onClick = { service.setPlaybackActive(false); coroutineScope.launch { repository.savePlaybackState(false) } })
            PlayButton(isPlaying = isPlaying, modifier = Modifier.testTag("transport_play"), onClick = { service.setPlaybackActive(true); coroutineScope.launch { repository.savePlaybackState(true) } })
        }
    }
}
