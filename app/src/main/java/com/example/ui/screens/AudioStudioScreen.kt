package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.domain.model.AudioControlMode
import com.example.engine.AudioEngineState
import com.example.ui.components.StudioBannerHeader
import com.example.ui.components.VuMeterBar
import com.example.ui.theme.BroadcastCrimson
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.TelemetryCyan
import com.example.ui.viewmodel.StudioViewModel

@Composable
fun AudioStudioScreen(
    viewModel: StudioViewModel,
    audioState: AudioEngineState,
    hasMicPermission: Boolean,
    onRequestMicPermission: () -> Unit,
    modifier: Modifier = Modifier
) {
    val preferences by viewModel.preferences.collectAsState()
    val availableVoices by viewModel.availableTtsVoices.collectAsState()
    var voiceMenuExpanded by remember { mutableStateOf(false) }

    val audioFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.loadLocalMusicTrack(uri)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        StudioBannerHeader(
            title = "Estúdio Inteligente de Áudio",
            subtitle = "Microfone e música independentes com ducking suave por IA local",
            badgeText = audioState.mode.label.uppercase(),
            badgeColor = when (audioState.mode) {
                AudioControlMode.AUTOMATIC -> SignalEmerald
                AudioControlMode.ASSISTED -> StudioAmber
                AudioControlMode.MANUAL -> TelemetryCyan
            }
        )

        // Mode Selector (Automático | Assistido | Manual)
        Text(
            text = "Modo de Controle de Áudio",
            style = MaterialTheme.typography.titleMedium
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AudioControlMode.entries.forEach { mode ->
                val selected = audioState.mode == mode
                Surface(
                    onClick = { viewModel.setAudioMode(mode) },
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .testTag("audio_mode_${mode.name.lowercase()}"),
                    shape = RoundedCornerShape(14.dp),
                    color = if (selected) TelemetryCyan.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surface,
                    border = BorderStroke(
                        width = if (selected) 1.5.dp else 1.dp,
                        color = if (selected) TelemetryCyan else MaterialTheme.colorScheme.outline
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = mode.label,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selected) TelemetryCyan else MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }
        Text(
            text = audioState.mode.description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        // Assisted Recommendation Banner
        if (audioState.mode == AudioControlMode.ASSISTED && !audioState.assistedRecommendation.isNullOrBlank()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = StudioAmber.copy(alpha = 0.14f)),
                border = BorderStroke(1.dp, StudioAmber),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Recomendação da IA: ${audioState.assistedRecommendation}",
                        style = MaterialTheme.typography.titleMedium,
                        color = StudioAmber
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { viewModel.audioEngine.approveAssistedDucking(true) },
                            colors = ButtonDefaults.buttonColors(containerColor = StudioAmber)
                        ) {
                            Icon(Icons.Default.Check, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("Aplicar Ducking")
                        }
                        OutlinedButton(onClick = { viewModel.audioEngine.approveAssistedDucking(false) }) {
                            Icon(Icons.Default.Close, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("Ignorar")
                        }
                    }
                }
            }
        }

        // Microphone Channel Card
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                VuMeterBar(
                    label = "Canal 1 • Microfone",
                    level = audioState.micLevelNormalized,
                    gainPercent = (audioState.micGain * 100).toInt(),
                    activeBadge = if (audioState.isSpeechDetected) "VOZ DETECTADA" else if (audioState.micCaptureActive) "ESCUTANDO" else "PARADO"
                )
                Slider(
                    value = audioState.micGain,
                    onValueChange = { value ->
                        viewModel.audioEngine.setManualMicVolume(value)
                        viewModel.updatePreferences { it.copy(micVolume = value) }
                    },
                    valueRange = 0f..1.2f,
                    modifier = Modifier.testTag("mic_volume_slider")
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = {
                            if (!hasMicPermission) {
                                onRequestMicPermission()
                            } else if (audioState.micCaptureActive) {
                                viewModel.audioEngine.stopMicMonitoring()
                            } else {
                                viewModel.audioEngine.startMicMonitoring()
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (audioState.micCaptureActive) BroadcastCrimson else SignalEmerald
                        ),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("toggle_mic_monitor_button")
                    ) {
                        Icon(
                            imageVector = if (audioState.micCaptureActive) Icons.Default.MicOff else Icons.Default.Mic,
                            contentDescription = null
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(if (audioState.micCaptureActive) "Parar Monitoramento Mic" else "Ativar Microfone + IA VAD")
                    }
                }
            }
        }

        // Music Channel Card
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                VuMeterBar(
                    label = "Canal 2 • Música Local",
                    level = audioState.musicLevelNormalized,
                    gainPercent = (audioState.effectiveMusicGain * 100).toInt(),
                    activeBadge = if (audioState.isDuckingActive) "DUCKING SUAVE" else null
                )
                Text(
                    text = "Faixa: ${audioState.musicTrackName}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Slider(
                    value = audioState.musicTargetGain,
                    onValueChange = { value ->
                        viewModel.audioEngine.setManualMusicVolume(value)
                        viewModel.updatePreferences { it.copy(musicVolume = value) }
                    },
                    valueRange = 0f..1f,
                    modifier = Modifier.testTag("music_volume_slider")
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { audioFilePicker.launch(arrayOf("audio/*")) },
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("pick_music_file_button")
                    ) {
                        Icon(Icons.Default.AudioFile, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Escolher Música")
                    }
                    Button(
                        onClick = { viewModel.audioEngine.toggleMusicPlayback() },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = if (audioState.isMusicPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = "Tocar ou pausar música"
                        )
                    }
                    OutlinedButton(
                        onClick = { viewModel.audioEngine.stopMusicTrack() },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(Icons.Default.Stop, contentDescription = "Parar música")
                    }
                }
            }
        }

        // AI Ducking Calibration
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Calibração do Ducking Automático",
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = "Piso da música ao falar: ${(audioState.duckingFloor * 100).toInt()}%",
                    style = MaterialTheme.typography.bodyMedium
                )
                Slider(
                    value = audioState.duckingFloor,
                    onValueChange = { floor ->
                        viewModel.updatePreferences { it.copy(duckingFloor = floor) }
                    },
                    valueRange = 0.05f..0.75f
                )
                Text(
                    text = "Sensibilidade de detecção de voz (VAD): ${(audioState.vadSensitivity * 100).toInt()}%",
                    style = MaterialTheme.typography.bodyMedium
                )
                Slider(
                    value = audioState.vadSensitivity,
                    onValueChange = { sens ->
                        viewModel.updatePreferences { it.copy(vadSensitivity = sens) }
                    },
                    valueRange = 0.2f..0.95f
                )
            }
        }

        // AI voice personalization: choices come from the Android TTS engine and persist in DataStore.
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Personalização da voz da IA", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Escolha uma voz instalada no aparelho e ajuste a forma como os comentários são lidos.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                androidx.compose.foundation.layout.Box {
                    OutlinedButton(onClick = { voiceMenuExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                        val selected = availableVoices.firstOrNull { it.name == preferences.ttsVoiceName }
                        Text(selected?.let { "${it.name} • ${it.locale.displayName}" } ?: "Voz padrão do aparelho")
                    }
                    DropdownMenu(
                        expanded = voiceMenuExpanded,
                        onDismissRequest = { voiceMenuExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Voz padrão do aparelho") },
                            onClick = {
                                viewModel.updatePreferences { it.copy(ttsVoiceName = "") }
                                voiceMenuExpanded = false
                            }
                        )
                        availableVoices.forEach { voice ->
                            DropdownMenuItem(
                                text = { Text("${voice.name} • ${voice.locale.displayName}") },
                                onClick = {
                                    viewModel.updatePreferences { it.copy(ttsVoiceName = voice.name) }
                                    voiceMenuExpanded = false
                                }
                            )
                        }
                    }
                }
                Text("Velocidade: ${"%.2f".format(preferences.ttsRate)}x", style = MaterialTheme.typography.bodyMedium)
                Slider(
                    value = preferences.ttsRate,
                    onValueChange = { value -> viewModel.updatePreferences { it.copy(ttsRate = value) } },
                    valueRange = 0.6f..2.0f
                )
                Text("Tom: ${"%.2f".format(preferences.ttsPitch)}", style = MaterialTheme.typography.bodyMedium)
                Slider(
                    value = preferences.ttsPitch,
                    onValueChange = { value -> viewModel.updatePreferences { it.copy(ttsPitch = value) } },
                    valueRange = 0.6f..1.6f
                )
                Text("Volume da voz: ${(preferences.ttsVolume * 100).toInt()}%", style = MaterialTheme.typography.bodyMedium)
                Slider(
                    value = preferences.ttsVolume,
                    onValueChange = { value -> viewModel.updatePreferences { it.copy(ttsVolume = value) } },
                    valueRange = 0f..1f
                )
                Button(
                    onClick = { viewModel.previewTtsVoice() },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Ouvir demonstração")
                }
                if (availableVoices.isEmpty()) {
                    Text(
                        "O mecanismo de voz do aparelho ainda não informou vozes disponíveis. Verifique os dados de voz e o idioma nas configurações do Android.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Transparent Android / Samsung Limitation Note
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            shape = RoundedCornerShape(14.dp)
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top
            ) {
                Icon(Icons.Default.Info, contentDescription = null, tint = TelemetryCyan)
                Text(
                    text = "Transparência Android/Samsung: O mixer controla diretamente o microfone (AudioSource.MIC com proteção contra re-roteamento Samsung) e faixas de áudio selecionadas no aparelho. O Android não permite alterar ou capturar silenciosamente o mixer interno de apps externos como Spotify ou YouTube Music.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}
