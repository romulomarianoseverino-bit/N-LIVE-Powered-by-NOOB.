package com.example.ui.screens

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.media.projection.MediaProjectionManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.StayCurrentLandscape
import androidx.compose.material.icons.filled.StayCurrentPortrait
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.domain.model.StreamFormat
import com.example.domain.model.StreamLifecycleState
import com.example.ui.components.LiveCameraPreviewBox
import com.example.ui.components.StudioBannerHeader
import com.example.ui.components.TelemetryStripCard
import com.example.ui.components.VuMeterBar
import com.example.ui.theme.BroadcastCrimson
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.TelemetryCyan
import com.example.ui.viewmodel.StudioViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BroadcastScreen(
    viewModel: StudioViewModel,
    hasCameraMicPermissions: Boolean,
    onRequestPermissions: () -> Unit,
    isLive: Boolean,
    isPreparing: Boolean,
    selectedFormat: StreamFormat,
    telemetry: com.example.domain.model.HardwareTelemetry,
    quota: com.example.domain.model.QuotaUsageState,
    accountState: com.example.domain.model.YouTubeAccountState,
    audioState: com.example.engine.AudioEngineState,
    transportState: com.example.media.LiveStreamTransportState,
    liveViewersCount: Int?,
    modifier: Modifier = Modifier
) {
    var title by rememberSaveable { mutableStateOf("Live Interativa com Chat") }
    var description by rememberSaveable { mutableStateOf("Transmissão ao vivo gerenciada diretamente no celular pelo N Live.") }
    var selectedCategory by rememberSaveable { mutableStateOf("20" to "Jogos") }
    var selectedPrivacy by rememberSaveable { mutableStateOf("unlisted" to "Não listado") }
    var thumbnailUri by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingScreenRecording by rememberSaveable { mutableStateOf(false) }

    var categoryExpanded by remember { mutableStateOf(false) }
    var privacyExpanded by remember { mutableStateOf(false) }

    val categories = listOf(
        "20" to "Jogos",
        "24" to "Entretenimento",
        "22" to "Pessoas e Blogs",
        "28" to "Ciência e Tecnologia",
        "10" to "Música",
        "27" to "Educação"
    )
    val privacies = listOf(
        "public" to "Público",
        "unlisted" to "Não listado",
        "private" to "Privado"
    )

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) thumbnailUri = uri.toString()
    }

    val context = LocalContext.current
    var bubbleLogoUri by rememberSaveable {
        mutableStateOf(context.getSharedPreferences("n_live_floating_controls", Context.MODE_PRIVATE)
            .getString("bubble_logo_uri", null))
    }
    val bubbleLogoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            bubbleLogoUri = uri.toString()
            context.getSharedPreferences("n_live_floating_controls", Context.MODE_PRIVATE)
                .edit().putString("bubble_logo_uri", uri.toString()).apply()
        }
    }
    var hasOverlayPermission by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    val overlayPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { hasOverlayPermission = Settings.canDrawOverlays(context) }
    val screenCaptureLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val captureData = result.data
        if (result.resultCode == Activity.RESULT_OK && captureData != null) {
            if (pendingScreenRecording) {
                viewModel.startScreenRecording(result.resultCode, captureData)
            } else {
                viewModel.startOrPrepareBroadcast(
                    title = title, description = description, categoryId = selectedCategory.first,
                    privacyStatus = selectedPrivacy.first, thumbnailUri = thumbnailUri,
                    screenCaptureResultCode = result.resultCode, screenCaptureData = captureData
                )
            }
        }
        pendingScreenRecording = false
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        StudioBannerHeader(
            title = "Central de Transmissão",
            subtitle = if (accountState.isConnected) {
                "Canal: ${accountState.channelTitle}"
            } else {
                "Modo estúdio local ativo • Conecte OAuth nas Configurações para transmitir no YouTube"
            },
            badgeText = when {
                isLive -> StreamLifecycleState.LIVE.label
                isPreparing -> "CONECTANDO"
                else -> selectedFormat.shortLabel
            },
            badgeColor = if (isLive) BroadcastCrimson else TelemetryCyan
        )

        TelemetryStripCard(telemetry = telemetry, quota = quota)

        // Format Selection (1. Live Horizontal 16:9 | 2. Live Vertical 9:16 Shorts)
        Text(
            text = "1. Escolha o Formato da Transmissão",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            FormatOptionCard(
                format = StreamFormat.HORIZONTAL_16_9,
                selected = selectedFormat == StreamFormat.HORIZONTAL_16_9,
                enabled = !isLive && !isPreparing,
                onClick = { viewModel.selectFormat(StreamFormat.HORIZONTAL_16_9) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("format_horizontal_card")
            )
            FormatOptionCard(
                format = StreamFormat.VERTICAL_9_16,
                selected = selectedFormat == StreamFormat.VERTICAL_9_16,
                enabled = !isLive && !isPreparing,
                onClick = { viewModel.selectFormat(StreamFormat.VERTICAL_9_16) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("format_vertical_card")
            )
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Captura de tela do celular",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Você pode transmitir a tela inteira ao vivo ou gravá-la e salvar o vídeo no aparelho, sem iniciar uma live. O Android solicitará autorização antes de cada captura. O áudio interno depende das permissões do aplicativo capturado.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = if (isLive) "Compartilhamento de tela ativo" else "A captura só começa depois da sua autorização.",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isLive) SignalEmerald else TelemetryCyan
                )
            }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Controles flutuantes", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Ative a permissão para exibir uma bolinha móvel sobre outros aplicativos. Durante a captura, ela permite pausar, retomar e encerrar a gravação; durante a live, também permite começar uma gravação local.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(
                    onClick = {
                        if (!Settings.canDrawOverlays(context)) {
                            val permissionIntent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
                            overlayPermissionLauncher.launch(permissionIntent)
                        }
                    },
                    enabled = !hasOverlayPermission,
                    modifier = Modifier.fillMaxWidth().testTag("enable_floating_controls_button")
                ) {
                    Text(if (hasOverlayPermission) "Bolinha flutuante autorizada" else "Ativar bolinha flutuante")
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    AsyncImage(
                        model = bubbleLogoUri,
                        contentDescription = "Prévia da logo da bolinha flutuante",
                        modifier = Modifier.size(54.dp).clip(RoundedCornerShape(50)),
                        contentScale = ContentScale.Crop
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (bubbleLogoUri.isNullOrBlank()) "Logo padrão do N LIVE" else "Logo personalizada selecionada",
                            style = MaterialTheme.typography.labelMedium
                        )
                        Text(
                            text = "Escolha a imagem do seu canal para aparecer na bolinha.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            bubbleLogoPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        modifier = Modifier.weight(1f).testTag("pick_floating_bubble_logo")
                    ) {
                        Icon(Icons.Default.Image, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(if (bubbleLogoUri == null) "Escolher logo" else "Trocar logo")
                    }
                    OutlinedButton(
                        onClick = {
                            bubbleLogoUri = null
                            context.getSharedPreferences("n_live_floating_controls", Context.MODE_PRIVATE)
                                .edit().remove("bubble_logo_uri").apply()
                        },
                        enabled = bubbleLogoUri != null,
                        modifier = Modifier.weight(1f).testTag("reset_floating_bubble_logo")
                    ) {
                        Text("Restaurar N")
                    }
                }
            }
        }

        // Live Transport & Audio Quick Status
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = transportState.connectionMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    if (liveViewersCount != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Visibility,
                                contentDescription = "Espectadores simultâneos",
                                tint = SignalEmerald,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "$liveViewersCount",
                                style = MaterialTheme.typography.labelMedium,
                                color = SignalEmerald
                            )
                        }
                    } else if (transportState.currentBitrateBps > 0L) {
                        Text(
                            text = "${transportState.currentBitrateBps / 1000} kbps",
                            style = MaterialTheme.typography.labelMedium,
                            color = TelemetryCyan
                        )
                    }
                }

                VuMeterBar(
                    label = "Microfone",
                    level = audioState.micLevelNormalized,
                    gainPercent = (audioState.micGain * 100).toInt(),
                    activeBadge = if (audioState.isSpeechDetected) "FALA DETECTADA" else null
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (isPreparing) {
                        OutlinedButton(
                            onClick = {},
                            enabled = false,
                            modifier = Modifier.weight(1f).minimumInteractiveComponentSize()
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Conectando ao YouTube...")
                        }
                    } else if (!isLive) {
                        Button(
                            onClick = {
                                if (!hasCameraMicPermissions) {
                                    onRequestPermissions()
                                } else if (!hasOverlayPermission) {
                                    val permissionIntent = Intent(
                                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                        Uri.parse("package:${context.packageName}")
                                    )
                                    overlayPermissionLauncher.launch(permissionIntent)
                                } else {
                                    pendingScreenRecording = false
                                    val projectionManager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                                    screenCaptureLauncher.launch(projectionManager.createScreenCaptureIntent())
                                }
                            },
                            enabled = !transportState.isRecordingLocal,
                            colors = ButtonDefaults.buttonColors(containerColor = BroadcastCrimson),
                            modifier = Modifier.weight(1f).minimumInteractiveComponentSize().testTag("start_live_button")
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Iniciar Live")
                        }
                        OutlinedButton(
                            onClick = {
                                if (transportState.isRecordingLocal || transportState.isScreenRecordingArmed) {
                                    viewModel.stopScreenRecording()
                                } else if (!hasCameraMicPermissions) {
                                    onRequestPermissions()
                                } else if (!hasOverlayPermission) {
                                    val permissionIntent = Intent(
                                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                        Uri.parse("package:${context.packageName}")
                                    )
                                    overlayPermissionLauncher.launch(permissionIntent)
                                } else {
                                    pendingScreenRecording = true
                                    val projectionManager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                                    screenCaptureLauncher.launch(projectionManager.createScreenCaptureIntent())
                                }
                            },
                            enabled = !isPreparing,
                            modifier = Modifier.weight(1f).minimumInteractiveComponentSize().testTag("screen_record_button")
                        ) {
                            Icon(if (transportState.isRecordingLocal || transportState.isScreenRecordingArmed) Icons.Default.Stop else Icons.Default.FiberManualRecord,
                                contentDescription = null, tint = if (transportState.isRecordingLocal || transportState.isScreenRecordingArmed) MaterialTheme.colorScheme.error else BroadcastCrimson)
                            Spacer(Modifier.width(6.dp))
                            Text(when {
                                transportState.isRecordingLocal -> "Parar gravação"
                                transportState.isScreenRecordingArmed -> "Cancelar preparação"
                                else -> "Gravar tela"
                            })
                        }
                    } else {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        if (transportState.isLivePaused) viewModel.resumeLive()
                                        else viewModel.pauseLive()
                                    },
                                    enabled = transportState.isPauseSupported,
                                    modifier = Modifier
                                        .weight(1f)
                                        .minimumInteractiveComponentSize()
                                        .testTag("pause_live_button")
                                ) {
                                    Icon(
                                        if (transportState.isLivePaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                        contentDescription = null
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (transportState.isLivePaused) "Retomar" else "Pausar")
                                }
                                Button(
                                    onClick = { viewModel.endActiveBroadcast() },
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                                    modifier = Modifier
                                        .weight(1f)
                                        .minimumInteractiveComponentSize()
                                        .testTag("stop_live_button")
                                ) {
                                    Icon(Icons.Default.Stop, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Encerrar Live")
                                }
                            }
                            OutlinedButton(
                                onClick = { viewModel.markCurrentMoment("Momento ao vivo (${selectedFormat.shortLabel})") },
                                modifier = Modifier.fillMaxWidth().testTag("mark_moment_button")
                            ) {
                                Icon(Icons.Default.BookmarkAdd, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Marcar Momento")
                            }
                        }
                    }
                }
            }
        }

        // Metadata Configuration + AI Suggestion + Cover Photo Picker
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "2. Configurar Transmissão",
                        style = MaterialTheme.typography.titleMedium
                    )
                    OutlinedButton(
                        onClick = {
                            val suggestion = viewModel.generateBroadcastSuggestion(title, selectedCategory.second)
                            title = suggestion.title
                            description = "${suggestion.description}\n\n${suggestion.hashtags}"
                        },
                        modifier = Modifier.testTag("ai_suggest_broadcast_button")
                    ) {
                        Icon(
                            Icons.Default.AutoAwesome,
                            contentDescription = null,
                            tint = TelemetryCyan,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Sugerir com IA")
                    }
                }

                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Título da Transmissão") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("broadcast_title_input")
                )

                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Descrição e Tags") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ExposedDropdownMenuBox(
                        expanded = categoryExpanded,
                        onExpandedChange = { categoryExpanded = !categoryExpanded },
                        modifier = Modifier.weight(1f)
                    ) {
                        OutlinedTextField(
                            value = selectedCategory.second,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Categoria") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = categoryExpanded) },
                            modifier = Modifier
                                .menuAnchor()
                                .fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = categoryExpanded,
                            onDismissRequest = { categoryExpanded = false }
                        ) {
                            categories.forEach { item ->
                                DropdownMenuItem(
                                    text = { Text(item.second) },
                                    onClick = {
                                        selectedCategory = item
                                        categoryExpanded = false
                                    }
                                )
                            }
                        }
                    }

                    ExposedDropdownMenuBox(
                        expanded = privacyExpanded,
                        onExpandedChange = { privacyExpanded = !privacyExpanded },
                        modifier = Modifier.weight(1f)
                    ) {
                        OutlinedTextField(
                            value = selectedPrivacy.second,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Privacidade") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = privacyExpanded) },
                            modifier = Modifier
                                .menuAnchor()
                                .fillMaxWidth()
                        )
                        ExposedDropdownMenu(
                            expanded = privacyExpanded,
                            onDismissRequest = { privacyExpanded = false }
                        ) {
                            privacies.forEach { item ->
                                DropdownMenuItem(
                                    text = { Text(item.second) },
                                    onClick = {
                                        selectedPrivacy = item
                                        privacyExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }

                // Cover / Thumbnail Picker via Zero-Permission Photo Picker
                if (selectedFormat == StreamFormat.HORIZONTAL_16_9) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        OutlinedButton(
                            onClick = {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            modifier = Modifier.testTag("pick_thumbnail_button")
                        ) {
                            Icon(Icons.Default.Image, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text(if (thumbnailUri == null) "Selecionar Capa (Photo Picker)" else "Trocar Capa")
                        }
                        if (thumbnailUri != null) {
                            AsyncImage(
                                model = thumbnailUri,
                                contentDescription = "Capa selecionada",
                                modifier = Modifier
                                    .size(width = 80.dp, height = 45.dp)
                                    .clip(RoundedCornerShape(8.dp)),
                                contentScale = ContentScale.Crop
                            )
                        }
                    }
                } else {
                    Text(
                        text = "Nota Shorts (9:16): Lives verticais entram no feed Shorts do YouTube usando o quadro inicial da transmissão conforme regras da plataforma.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TelemetryCyan
                    )
                }

                if (transportState.isRecordingLocal && transportState.localRecordingPath != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.FiberManualRecord,
                            contentDescription = null,
                            tint = BroadcastCrimson,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Gravação local ativa para o Estúdio de Cortes",
                            style = MaterialTheme.typography.labelSmall,
                            color = SignalEmerald
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun FormatOptionCard(
    format: StreamFormat,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = if (format == StreamFormat.HORIZONTAL_16_9) BroadcastCrimson else TelemetryCyan
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.minimumInteractiveComponentSize(),
        shape = RoundedCornerShape(16.dp),
        color = if (selected) accent.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) accent else MaterialTheme.colorScheme.outline
        )
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (format == StreamFormat.HORIZONTAL_16_9) {
                        Icons.Default.StayCurrentLandscape
                    } else {
                        Icons.Default.StayCurrentPortrait
                    },
                    contentDescription = format.label,
                    tint = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = format.label,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = format.aspectRatioText,
                style = MaterialTheme.typography.bodyMedium,
                color = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
