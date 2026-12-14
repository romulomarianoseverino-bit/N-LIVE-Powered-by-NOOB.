package com.example.ui.screens

import android.net.Uri
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.example.data.local.HighlightMomentEntity
import com.example.data.local.PublicationItemEntity
import com.example.data.local.VideoClipEntity
import com.example.domain.model.PublicationStatus
import com.example.domain.model.StreamFormat
import com.example.media.ClipExportState
import com.example.ui.components.StudioBannerHeader
import com.example.ui.theme.BroadcastCrimson
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.TelemetryCyan
import com.example.ui.viewmodel.StudioViewModel
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

@Composable
fun ClipsAndPublishScreen(
    viewModel: StudioViewModel,
    moments: List<HighlightMomentEntity>,
    clips: List<VideoClipEntity>,
    publications: List<PublicationItemEntity>,
    exportState: ClipExportState,
    modifier: Modifier = Modifier
) {
    var activeSubTab by rememberSaveable { mutableStateOf(0) } // 0 = Estúdio de Cortes, 1 = Publicações

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        StudioBannerHeader(
            title = if (activeSubTab == 0) "Estúdio de Cortes com IA" else "Central de Publicações",
            subtitle = if (activeSubTab == 0) {
                "Selecione um momento, ajuste o trecho, confira e exporte seu Short"
            } else {
                "Calendário, fila organizada e agendamento oficial via YouTube Data API"
            },
            badgeText = if (activeSubTab == 0) "${moments.size} MOMENTOS" else "${publications.size} NA FILA",
            badgeColor = TelemetryCyan
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = activeSubTab == 0,
                onClick = { activeSubTab = 0 },
                label = { Text("Estúdio de Cortes") },
                leadingIcon = { Icon(Icons.Default.ContentCut, contentDescription = null, modifier = Modifier.size(16.dp)) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("subtab_clips")
            )
            FilterChip(
                selected = activeSubTab == 1,
                onClick = { activeSubTab = 1 },
                label = { Text("Central de Publicações") },
                leadingIcon = { Icon(Icons.Default.CalendarMonth, contentDescription = null, modifier = Modifier.size(16.dp)) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("subtab_publish")
            )
        }

        if (activeSubTab == 0) {
            ClipEditorSubView(
                viewModel = viewModel,
                moments = moments,
                clips = clips,
                exportState = exportState,
                modifier = Modifier.weight(1f)
            )
        } else {
            PublicationsSubView(
                viewModel = viewModel,
                publications = publications,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun ClipEditorSubView(
    viewModel: StudioViewModel,
    moments: List<HighlightMomentEntity>,
    clips: List<VideoClipEntity>,
    exportState: ClipExportState,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var selectedSourceUri by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedMomentId by rememberSaveable { mutableStateOf<Long?>(null) }
    var trimRangeSec by remember { mutableStateOf(0f..25f) }
    var convertToVertical916 by rememberSaveable { mutableStateOf(true) }
    var subtitleText by rememberSaveable { mutableStateOf("") }
    var clipTitle by rememberSaveable { mutableStateOf("Corte de Destaque #Shorts") }
    var clipDesc by rememberSaveable { mutableStateOf("Destaque extraído com o N LIVE.") }
    var clipHashtags by rememberSaveable { mutableStateOf("#Shorts #AoVivo #Destaques") }
    var scheduleDelayHours by rememberSaveable { mutableStateOf(0) } // 0 = sem agendamento imediato

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) selectedSourceUri = uri.toString()
    }

    var isPreviewingSelection by remember { mutableStateOf(false) }
    val previewPlayer = remember {
        ExoPlayer.Builder(context).build()
    }
    DisposableEffect(Unit) {
        onDispose { previewPlayer.release() }
    }

    val previewTargetUri = selectedSourceUri?.let { Uri.parse(it) }
        ?: exportState.lastOutputPath?.let { Uri.fromFile(File(it)) }

    LaunchedEffect(isPreviewingSelection, trimRangeSec, previewTargetUri) {
        if (isPreviewingSelection && previewTargetUri != null) {
            previewPlayer.seekTo((trimRangeSec.start * 1000f).toLong())
            previewPlayer.playWhenReady = true
            while (isPreviewingSelection && previewPlayer.currentPosition < (trimRangeSec.endInclusive * 1000f).toLong()) {
                delay(100L)
            }
            previewPlayer.pause()
            previewPlayer.seekTo((trimRangeSec.start * 1000f).toLong())
            isPreviewingSelection = false
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Highlight Moments Detected by AI or User
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Momentos Identificados (${moments.size})", style = MaterialTheme.typography.titleMedium)
            TextButton(onClick = { viewModel.markCurrentMoment("Momento manual do editor") }) {
                Text("+ Marcar Novo")
            }
        }

        if (moments.isEmpty()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text(
                    text = "Nenhum momento registrado ainda. Picos no chat, picos de voz ou marcações manuais durante a live aparecerão aqui com janela de contexto.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(14.dp)
                )
            }
        } else {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 2.dp)
            ) {
                items(moments, key = { it.id }) { moment ->
                    val isSelected = selectedMomentId == moment.id
                    Surface(
                        onClick = {
                            selectedMomentId = moment.id
                            val startSec = ((moment.momentOffsetMs - moment.preContextMs).coerceAtLeast(0L) / 1000f)
                            val endSec = ((moment.momentOffsetMs + moment.postContextMs) / 1000f).coerceAtLeast(startSec + 5f)
                            trimRangeSec = startSec..endSec.coerceAtMost(startSec + 60f)
                            if (!moment.sourceVideoPath.isNullOrBlank()) {
                                selectedSourceUri = Uri.fromFile(File(moment.sourceVideoPath)).toString()
                            }
                            val suggestion = viewModel.generateClipSuggestion(moment, convertToVertical916)
                            clipTitle = suggestion.title
                            clipDesc = suggestion.description
                            clipHashtags = suggestion.hashtags
                        },
                        shape = RoundedCornerShape(14.dp),
                        color = if (isSelected) TelemetryCyan.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, if (isSelected) TelemetryCyan else MaterialTheme.colorScheme.outline)
                    ) {
                        Column(modifier = Modifier.padding(10.dp).width(190.dp)) {
                            Text(
                                text = moment.triggerReason,
                                style = MaterialTheme.typography.labelSmall,
                                color = TelemetryCyan
                            )
                            Text(
                                text = moment.title,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1
                            )
                            Text(
                                text = "Marcação: ${moment.momentOffsetMs / 1000}s (-${moment.preContextMs / 1000}s/+${moment.postContextMs / 1000}s)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // Video Source & Media3 Preview
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Recorte de Shorts", style = MaterialTheme.typography.titleMedium)
                    OutlinedButton(
                        onClick = {
                            videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                        },
                        modifier = Modifier.testTag("pick_clip_source_video")
                    ) {
                        Icon(Icons.Default.VideoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (selectedSourceUri == null) "Escolher Vídeo" else "Trocar Vídeo")
                    }
                }

                if (previewTargetUri != null) {
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    480
                                )
                                player = previewPlayer
                            }
                        },
                        update = { view ->
                            val currentUri = previewPlayer.currentMediaItem?.localConfiguration?.uri
                            if (currentUri != previewTargetUri) {
                                previewPlayer.setMediaItem(MediaItem.fromUri(previewTargetUri))
                                previewPlayer.prepare()
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(190.dp)
                    )
                }

                Text(
                    text = "Recorte temporal: ${trimRangeSec.start.toInt()}s até ${trimRangeSec.endInclusive.toInt()}s (duração ${(trimRangeSec.endInclusive - trimRangeSec.start).toInt()}s)",
                    style = MaterialTheme.typography.labelMedium,
                    color = TelemetryCyan
                )
                RangeSlider(
                    value = trimRangeSec,
                    onValueChange = { range ->
                        if (range.endInclusive - range.start >= 5f) trimRangeSec = range
                    },
                    valueRange = 0f..180f,
                    steps = 35
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = {
                            if (isPreviewingSelection) {
                                isPreviewingSelection = false
                                previewPlayer.pause()
                            } else {
                                isPreviewingSelection = true
                            }
                        },
                        enabled = selectedSourceUri != null && !exportState.isExporting,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (isPreviewingSelection) "Parar prévia" else "Pré-visualizar trecho")
                    }
                    Text(
                        text = "Mín. 5s • Máx. 3 min",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Converter para Vertical 9:16", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Aplica recorte central 9:16 via OpenGL Media3 para Shorts",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = convertToVertical916,
                        onCheckedChange = { convertToVertical916 = it }
                    )
                }

                OutlinedTextField(
                    value = subtitleText,
                    onValueChange = { subtitleText = it },
                    label = { Text("Legenda embutida no vídeo (opcional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = clipTitle,
                    onValueChange = { clipTitle = it },
                    label = { Text("Título do Corte") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = clipDesc,
                    onValueChange = { clipDesc = it },
                    label = { Text("Descrição") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = clipHashtags,
                    onValueChange = { clipHashtags = it },
                    label = { Text("Hashtags sugeridas") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (exportState.isExporting) {
                    LinearProgressIndicator(
                        progress = { exportState.progressPercent / 100f },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Text(
                    text = exportState.statusMessage,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (exportState.lastOutputPath != null) SignalEmerald else MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            val uriStr = selectedSourceUri
                            if (uriStr != null) {
                                val scheduleMs = if (scheduleDelayHours > 0) {
                                    System.currentTimeMillis() + scheduleDelayHours * 3_600_000L
                                } else null
                                viewModel.exportAndSaveClip(
                                    sourceUri = Uri.parse(uriStr),
                                    momentId = selectedMomentId,
                                    sessionId = null,
                                    startMs = (trimRangeSec.start * 1000).toLong(),
                                    endMs = (trimRangeSec.endInclusive * 1000).toLong(),
                                    vertical916 = convertToVertical916,
                                    subtitleText = subtitleText,
                                    title = clipTitle,
                                    description = clipDesc,
                                    hashtags = clipHashtags,
                                    scheduleTimestampMs = scheduleMs
                                )
                            }
                        },
                        enabled = selectedSourceUri != null && !exportState.isExporting,
                        colors = ButtonDefaults.buttonColors(containerColor = BroadcastCrimson),
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("export_clip_button")
                    ) {
                        Icon(Icons.Default.MovieCreation, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Exportar & Salvar MP4")
                    }
                    OutlinedButton(
                        onClick = {
                            val activeMoment = moments.firstOrNull { it.id == selectedMomentId }
                            if (activeMoment != null) {
                                val suggestion = viewModel.generateClipSuggestion(activeMoment, convertToVertical916)
                                clipTitle = suggestion.title
                                clipDesc = suggestion.description
                                clipHashtags = suggestion.hashtags
                            } else {
                                val s = viewModel.generateBroadcastSuggestion(clipTitle, "Destaques")
                                clipTitle = s.title
                                clipDesc = s.description
                                clipHashtags = s.hashtags
                            }
                        },
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = "Gerar título com IA")
                    }
                }
            }
        }

        if (clips.isNotEmpty()) {
            Text("Cortes Produzidos (${clips.size})", style = MaterialTheme.typography.titleMedium)
            clips.forEach { c ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(c.title, style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "${if (c.convertToVertical916) "9:16" else "16:9"} • ${(c.endMs - c.startMs) / 1000}s • ${c.hashtags}",
                                style = MaterialTheme.typography.labelSmall,
                                color = TelemetryCyan
                            )
                        }
                        IconButton(onClick = { viewModel.deleteClip(c.id) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Excluir corte")
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun PublicationsSubView(
    viewModel: StudioViewModel,
    publications: List<PublicationItemEntity>,
    modifier: Modifier = Modifier
) {
    var showPrepareDialog by remember { mutableStateOf(false) }
    val dateFormat = remember { SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()) }

    // Calendar next 7 days summary strip
    val days = remember(publications) {
        val cal = Calendar.getInstance()
        (0..6).map { offset ->
            val d = (cal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, offset) }
            val dayStart = (d.clone() as Calendar).apply {
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0)
            }.timeInMillis
            val dayEnd = dayStart + 86_400_000L
            val count = publications.count { item ->
                val ts = item.scheduledAtMs ?: 0L
                ts in dayStart until dayEnd
            }
            Triple(
                SimpleDateFormat("EEE\ndd", Locale("pt", "BR")).format(d.time),
                count,
                offset == 0
            )
        }
    }

    Column(
        modifier = modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Calendário de Publicações (7 dias)", style = MaterialTheme.typography.titleMedium)
            OutlinedButton(
                onClick = { showPrepareDialog = true },
                modifier = Modifier.testTag("prepare_publication_button")
            ) {
                Text("+ Preparar Post")
            }
        }

        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(days) { (label, count, isToday) ->
                Surface(
                    color = if (count > 0) TelemetryCyan.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, if (isToday) BroadcastCrimson else MaterialTheme.colorScheme.outline)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(label, style = MaterialTheme.typography.labelSmall)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = if (count > 0) "$count agend." else "—",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (count > 0) TelemetryCyan else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        if (publications.isEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(16.dp)
            ) {
                Text(
                    text = "A fila de publicações está vazia. Exporte um corte no Estúdio de Cortes ou prepare uma publicação futura. Itens preparados localmente nunca são exibidos como publicados no YouTube.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(18.dp)
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(publications, key = { it.id }) { pub ->
                    val statusEnum = runCatching { PublicationStatus.valueOf(pub.status) }
                        .getOrDefault(PublicationStatus.PREPARED)
                    val statusColor = when (statusEnum) {
                        PublicationStatus.PUBLISHED_YOUTUBE, PublicationStatus.SCHEDULED_YOUTUBE -> SignalEmerald
                        PublicationStatus.EXPORTED_LOCAL -> TelemetryCyan
                        PublicationStatus.ERROR -> BroadcastCrimson
                        else -> StudioAmber
                    }
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    color = statusColor.copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = statusEnum.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = statusColor,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                                IconButton(onClick = { viewModel.deletePublication(pub.id) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Remover publicação")
                                }
                            }
                            Text(pub.title, style = MaterialTheme.typography.titleMedium)
                            if (pub.scheduledAtMs != null) {
                                Text(
                                    text = "Agendamento previsto: ${dateFormat.format(Date(pub.scheduledAtMs))}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TelemetryCyan
                                )
                            }
                            if (!pub.lastError.isNullOrBlank()) {
                                Text(
                                    text = pub.lastError,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = BroadcastCrimson
                                )
                            }
                            if (statusEnum != PublicationStatus.PUBLISHED_YOUTUBE &&
                                statusEnum != PublicationStatus.SCHEDULED_YOUTUBE
                            ) {
                                Button(
                                    onClick = { viewModel.uploadPublicationToYouTube(pub) },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(Icons.Default.CloudUpload, contentDescription = null)
                                    Spacer(Modifier.width(6.dp))
                                    Text("Enviar / Agendar no YouTube")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showPrepareDialog) {
        var newTitle by remember { mutableStateOf("") }
        var newDesc by remember { mutableStateOf("") }
        var newTags by remember { mutableStateOf("#Shorts #LivePulse") }
        var hoursAhead by remember { mutableStateOf("24") }
        AlertDialog(
            onDismissRequest = { showPrepareDialog = false },
            title = { Text("Preparar Publicação na Fila") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = newTitle,
                        onValueChange = { newTitle = it },
                        label = { Text("Título") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = newDesc,
                        onValueChange = { newDesc = it },
                        label = { Text("Descrição") }
                    )
                    OutlinedTextField(
                        value = newTags,
                        onValueChange = { newTags = it },
                        label = { Text("Hashtags") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = hoursAhead,
                        onValueChange = { hoursAhead = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Agendar daqui a (horas, 0 = imediato)") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val hrs = hoursAhead.toLongOrNull() ?: 0L
                    val scheduled = if (hrs > 0L) System.currentTimeMillis() + hrs * 3_600_000L else null
                    viewModel.preparePublicationOnly(
                        title = newTitle.ifBlank { "Publicação Preparada" },
                        description = newDesc,
                        hashtags = newTags,
                        vertical916 = true,
                        scheduledAtMs = scheduled
                    )
                    showPrepareDialog = false
                }) {
                    Text("Adicionar à Fila")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPrepareDialog = false }) { Text("Cancelar") }
            }
        )
    }
}
