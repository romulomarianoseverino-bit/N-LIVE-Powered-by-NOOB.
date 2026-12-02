package com.example.ui.screens

import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import android.os.Build
import android.widget.Toast
import org.json.JSONObject
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.BroadcastSessionEntity
import com.example.data.local.ChatMessageEntity
import com.example.data.local.HighlightMomentEntity
import com.example.data.local.PublicationItemEntity
import com.example.data.local.StudioPreferences
import com.example.data.local.SystemLogEntity
import com.example.data.local.VideoClipEntity
import com.example.domain.model.AiExecutionMode
import com.example.domain.model.FilterSensitivity
import com.example.domain.model.MessageClassification
import com.example.domain.model.PublicationStatus
import com.example.domain.model.QuotaUsageState
import com.example.domain.model.StreamFormat
import com.example.domain.model.YouTubeAccountState
import com.example.engine.AiCapabilityReport
import com.example.ui.components.OriginBadge
import com.example.ui.components.StudioBannerHeader
import com.example.ui.theme.BroadcastCrimson
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.TelemetryCyan
import com.example.ui.viewmodel.StudioViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HubScreen(
    viewModel: StudioViewModel,
    sessions: List<BroadcastSessionEntity>,
    approvedMessages: List<ChatMessageEntity>,
    heldMessages: List<ChatMessageEntity>,
    moments: List<HighlightMomentEntity>,
    clips: List<VideoClipEntity>,
    publications: List<PublicationItemEntity>,
    logs: List<SystemLogEntity>,
    preferences: StudioPreferences,
    quota: QuotaUsageState,
    accountState: YouTubeAccountState,
    aiCapability: AiCapabilityReport,
    modifier: Modifier = Modifier
) {
    var subTab by rememberSaveable { mutableStateOf(0) } // 0 = Estatísticas & Histórico, 1 = Configurações

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        StudioBannerHeader(
            title = if (subTab == 0) "Estatísticas e Histórico" else "Configurações e Segurança",
            subtitle = if (subTab == 0) {
                "Dados reais locais e métricas oficiais do YouTube"
            } else {
                "OAuth 2.0, TTS, filtro anti-spam, IA local, tema e backup"
            },
            badgeText = if (accountState.isConnected) "OAUTH ATIVO" else "MODO LOCAL",
            badgeColor = if (accountState.isConnected) SignalEmerald else StudioAmber
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = subTab == 0,
                onClick = { subTab = 0 },
                label = { Text("Estatísticas & Histórico") },
                leadingIcon = { Icon(Icons.Default.Analytics, contentDescription = null, modifier = Modifier.size(16.dp)) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("subtab_stats")
            )
            FilterChip(
                selected = subTab == 1,
                onClick = { subTab = 1 },
                label = { Text("Configurações") },
                leadingIcon = { Icon(Icons.Default.Settings, contentDescription = null, modifier = Modifier.size(16.dp)) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("subtab_settings")
            )
        }

        if (subTab == 0) {
            StatsAndHistorySubView(
                sessions = sessions,
                approvedMessages = approvedMessages,
                heldMessages = heldMessages,
                moments = moments,
                clips = clips,
                publications = publications,
                accountState = accountState,
                modifier = Modifier.weight(1f)
            )
        } else {
            SettingsAndSecuritySubView(
                viewModel = viewModel,
                preferences = preferences,
                quota = quota,
                accountState = accountState,
                aiCapability = aiCapability,
                logs = logs,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun StatsAndHistorySubView(
    sessions: List<BroadcastSessionEntity>,
    approvedMessages: List<ChatMessageEntity>,
    heldMessages: List<ChatMessageEntity>,
    moments: List<HighlightMomentEntity>,
    clips: List<VideoClipEntity>,
    publications: List<PublicationItemEntity>,
    accountState: YouTubeAccountState,
    modifier: Modifier = Modifier
) {
    val totalDurationSec = sessions.sumOf { it.durationSeconds }
    val eventMessagesCount = approvedMessages.count {
        it.classification == MessageClassification.EVENT.name ||
            it.classification == MessageClassification.IMPORTANT.name ||
            it.classification == MessageClassification.QUESTION.name
    }
    val publishedCount = publications.count {
        it.status == PublicationStatus.PUBLISHED_YOUTUBE.name ||
            it.status == PublicationStatus.SCHEDULED_YOUTUBE.name
    }
    val dateFormatter = remember { SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Honest API Transparency Banner
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            shape = RoundedCornerShape(14.dp)
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top
            ) {
                Icon(Icons.Default.Info, contentDescription = null, tint = TelemetryCyan)
                Text(
                    text = if (accountState.isConnected) {
                        "Métricas abaixo refletem dados reais gravados localmente e espectadores em tempo real via YouTube Data API. Relatórios históricos consolidados da YouTube Analytics API têm latência oficial de 24 a 48h e nunca são simulados."
                    } else {
                        "Sem conta YouTube conectada no momento: exibindo apenas contadores reais registrados localmente neste aparelho. Nenhuma estatística externa é inventada."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // 2-Column Real Metrics Grid
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricBox("Transmissões", "${sessions.size}", Modifier.weight(1f))
            MetricBox("Duração Total", "${totalDurationSec / 60} min", Modifier.weight(1f))
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricBox("Mensagens Aprov.", "${approvedMessages.size}", Modifier.weight(1f))
            MetricBox("Eventos/Perguntas", "$eventMessagesCount", Modifier.weight(1f))
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricBox("Msgs Retidas", "${heldMessages.size}", Modifier.weight(1f))
            MetricBox("Momentos IA", "${moments.size}", Modifier.weight(1f))
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricBox("Cortes Criados", "${clips.size}", Modifier.weight(1f))
            MetricBox("Publicações YT", "$publishedCount", Modifier.weight(1f))
        }

        Text("Histórico de Transmissões", style = MaterialTheme.typography.titleMedium)
        if (sessions.isEmpty()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text(
                    text = "Nenhuma transmissão registrada ainda.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp)
                )
            }
        } else {
            sessions.forEach { s ->
                val format = runCatching { StreamFormat.valueOf(s.format) }.getOrDefault(StreamFormat.HORIZONTAL_16_9)
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OriginBadge(format)
                            Text(
                                text = dateFormatter.format(Date(s.startedAtMs)),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(s.title, style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Estado: ${s.lifecycleState} • Duração: ${s.durationSeconds}s • Chat: ${s.totalMessagesCount} (${s.filteredMessagesCount} retidas) • Pico: ${s.concurrentViewersPeak?.toString() ?: "N/D"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun MetricBox(label: String, value: String, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Text(value, style = MaterialTheme.typography.headlineSmall, color = TelemetryCyan)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsAndSecuritySubView(
    viewModel: StudioViewModel,
    preferences: StudioPreferences,
    quota: QuotaUsageState,
    accountState: YouTubeAccountState,
    aiCapability: AiCapabilityReport,
    logs: List<SystemLogEntity>,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val firebaseUser by viewModel.firebaseUser.collectAsStateWithLifecycle()
    val googleAuthLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            viewModel.handleGoogleAuthorizationIntent(context, result.data)
        } else {
            viewModel.googleAuthorizationCancelled()
        }
    }
    var backupPreviewJson by remember { mutableStateOf<String?>(null) }
    var pendingExportContent by remember { mutableStateOf<String?>(null) }
    val jsonDownloadLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val content = pendingExportContent
        if (uri != null && content != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { it.write(content.toByteArray(Charsets.UTF_8)) }
                    ?: error("Não foi possível abrir o arquivo escolhido.")
            }.onSuccess {
                Toast.makeText(context, "JSON salvo. Escolha Downloads como destino.", Toast.LENGTH_LONG).show()
            }.onFailure {
                Toast.makeText(context, "Falha ao salvar JSON: ${it.localizedMessage}", Toast.LENGTH_LONG).show()
            }
        }
        pendingExportContent = null
    }
    val reportDownloadLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        val content = pendingExportContent
        if (uri != null && content != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { it.write(content.toByteArray(Charsets.UTF_8)) }
                    ?: error("Não foi possível abrir o arquivo escolhido.")
            }.onSuccess {
                Toast.makeText(context, "Relatório salvo. Escolha Downloads como destino.", Toast.LENGTH_LONG).show()
            }.onFailure {
                Toast.makeText(context, "Falha ao salvar relatório: ${it.localizedMessage}", Toast.LENGTH_LONG).show()
            }
        }
        pendingExportContent = null
    }
    var showImplementationReport by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // YouTube OAuth 2.0 & Security Card
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Conta Google do aplicativo", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = firebaseUser?.email?.let { "Autenticado no Firebase: $it" } ?: "Não conectado ao Firebase",
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (firebaseUser != null) SignalEmerald else StudioAmber
                )
                Text(
                    text = "Este login identifica você no N LIVE. Ele não concede acesso ao canal nem permissões do YouTube.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { viewModel.signInWithGoogle(context) },
                        modifier = Modifier.weight(1f).minimumInteractiveComponentSize().testTag("firebase_google_sign_in_button")
                    ) {
                        Text(if (firebaseUser != null) "Trocar conta do aplicativo" else "Entrar com Google")
                    }
                    if (firebaseUser != null) {
                        OutlinedButton(onClick = { viewModel.signOutGoogle(context) }) { Text("Sair") }
                    }
                }
                Text("Autorização independente do YouTube (OAuth 2.0)", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = accountState.statusMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (accountState.isConnected) SignalEmerald else StudioAmber
                )
                Text(
                    text = "Depois do login no aplicativo, autorize separadamente o acesso ao canal do YouTube. A conta pode ser escolhida na tela oficial do Google.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "Tokens de acesso protegidos pelo Android Keystore AES-256-GCM. O Google renova a autorização quando necessário.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "Cota diária estimada (YouTube Data API v3): ${quota.usedUnitsToday} / ${quota.dailyLimitUnits} unidades • Uploads hoje: ${quota.uploadsToday}",
                    style = MaterialTheme.typography.labelSmall,
                    color = TelemetryCyan
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { viewModel.connectYouTubeGoogle(context) { request -> googleAuthLauncher.launch(request) } },
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .testTag("connect_google_youtube_button")
                    ) {
                        Icon(Icons.Default.Key, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(if (accountState.isConnected) "Trocar conta do YouTube" else "Autorizar canal do YouTube")
                    }
                    if (accountState.isConnected) {
                        OutlinedButton(
                            onClick = { viewModel.disconnectYouTube() },
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(Icons.Default.LinkOff, contentDescription = null, tint = BroadcastCrimson)
                        }
                    }
                }
            }
        }

        // Voice & TTS Settings
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Leitura Inteligente por Voz (TTS)", style = MaterialTheme.typography.titleMedium)
                SettingSwitch("Leitura por voz ativada", preferences.ttsEnabled) { v ->
                    viewModel.updatePreferences { it.copy(ttsEnabled = v) }
                }
                SettingSwitch("Informar origem (Horizontal/Vertical)", preferences.ttsReadOriginPrefix) { v ->
                    viewModel.updatePreferences { it.copy(ttsReadOriginPrefix = v) }
                }
                SettingSwitch("Ler apenas perguntas e mensagens relevantes", preferences.ttsOnlyImportantAndQuestions) { v ->
                    viewModel.updatePreferences { it.copy(ttsOnlyImportantAndQuestions = v) }
                }
                SettingSwitch("Notificações de perguntas/eventos", preferences.chatNotificationsEnabled) { v ->
                    viewModel.updatePreferences { it.copy(chatNotificationsEnabled = v) }
                }
                Text("Velocidade da voz: ${"%.2f".format(preferences.ttsRate)}x", style = MaterialTheme.typography.bodyMedium)
                Slider(
                    value = preferences.ttsRate,
                    onValueChange = { r -> viewModel.updatePreferences { it.copy(ttsRate = r) } },
                    valueRange = 0.7f..1.7f
                )
                Text("Volume da voz: ${(preferences.ttsVolume * 100).toInt()}%", style = MaterialTheme.typography.bodyMedium)
                Slider(
                    value = preferences.ttsVolume,
                    onValueChange = { vol -> viewModel.updatePreferences { it.copy(ttsVolume = vol) } },
                    valueRange = 0.1f..1.0f
                )
            }
        }

        // Safety Filter Settings
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Filtro Inteligente e Segurança do Chat", style = MaterialTheme.typography.titleMedium)
                SettingSwitch("Análise prévia antes da leitura", preferences.filterPreAnalysisEnabled) { v ->
                    viewModel.updatePreferences { it.copy(filterPreAnalysisEnabled = v) }
                }
                SettingSwitch("Reter mensagens não verificadas com segurança", preferences.filterBlockUnverified) { v ->
                    viewModel.updatePreferences { it.copy(filterBlockUnverified = v) }
                }
                SettingSwitch("Respeitar retenções oficiais do YouTube", preferences.filterRespectYouTubeHold) { v ->
                    viewModel.updatePreferences { it.copy(filterRespectYouTubeHold = v) }
                }
                Text("Sensibilidade do filtro", style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterSensitivity.entries.forEach { sens ->
                        FilterChip(
                            selected = preferences.filterSensitivity == sens,
                            onClick = { viewModel.updatePreferences { it.copy(filterSensitivity = sens) } },
                            label = { Text(sens.label) }
                        )
                    }
                }
            }
        }

        // Local AI, Appearance, Broadcast & Backup
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("IA Local, Aparência e Transmissão", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "${aiCapability.activeEngineLabel}\n${aiCapability.adaptiveNote}",
                    style = MaterialTheme.typography.labelSmall,
                    color = TelemetryCyan
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AiExecutionMode.entries.forEach { mode ->
                        FilterChip(
                            selected = preferences.aiExecutionMode == mode,
                            onClick = { viewModel.updatePreferences { it.copy(aiExecutionMode = mode) } },
                            label = { Text(mode.label) }
                        )
                    }
                }
                SettingSwitch("Tema Escuro Dark Studio (AMOLED)", preferences.darkTheme) { v ->
                    viewModel.updatePreferences { it.copy(darkTheme = v) }
                }
                SettingSwitch("Detecção automática de momentos", preferences.autoHighlightDetection) { v ->
                    viewModel.updatePreferences { it.copy(autoHighlightDetection = v) }
                }
                SettingSwitch("Gravação local MP4 simultânea para cortes", preferences.localRecordingEnabled) { v ->
                    viewModel.updatePreferences { it.copy(localRecordingEnabled = v) }
                }
                Text("Bitrate padrão RTMP: ${preferences.videoBitrateKbps} kbps", style = MaterialTheme.typography.bodyMedium)
                Slider(
                    value = preferences.videoBitrateKbps.toFloat(),
                    onValueChange = { kbps -> viewModel.updatePreferences { it.copy(videoBitrateKbps = kbps.toInt()) } },
                    valueRange = 1500f..6000f
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            viewModel.exportBackupJson { backup ->
                                val diagnostic = JSONObject(backup).apply {
                                    put("app", "N LIVE")
                                    put("device", JSONObject().apply {
                                        put("manufacturer", Build.MANUFACTURER)
                                        put("model", Build.MODEL)
                                        put("androidVersion", Build.VERSION.RELEASE)
                                        put("sdk", Build.VERSION.SDK_INT)
                                    })
                                    put("recentLogs", org.json.JSONArray().apply {
                                        logs.take(300).forEach { entry ->
                                            put(JSONObject().apply {
                                                put("timestampMs", entry.createdAtMs)
                                                put("level", entry.level)
                                                put("tag", entry.tag)
                                                put("message", entry.message)
                                            })
                                        }
                                    })
                                }
                                pendingExportContent = diagnostic.toString(2)
                                jsonDownloadLauncher.launch("N-LIVE-diagnostico-${System.currentTimeMillis()}.json")
                            }
                        },
                        modifier = Modifier.weight(1f).testTag("download_diagnostic_json")
                    ) {
                        Icon(Icons.Default.Backup, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Baixar JSON")
                    }
                    OutlinedButton(
                        onClick = {
                            val report = buildString {
                                appendLine("RELATÓRIO DE ERROS — N LIVE")
                                appendLine("Gerado em: ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date())}")
                                appendLine("Dispositivo: ${Build.MANUFACTURER} ${Build.MODEL}")
                                appendLine("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
                                appendLine("Eventos locais incluídos: ${logs.size.coerceAtMost(500)}")
                                appendLine()
                                if (logs.isEmpty()) {
                                    appendLine("Nenhum evento local foi registrado pelo aplicativo.")
                                } else {
                                    logs.take(500).forEach { entry ->
                                        appendLine("[${entry.createdAtMs}] [${entry.level}] [${entry.tag}] ${entry.message}")
                                    }
                                }
                                appendLine()
                                appendLine("Observação: contém somente eventos registrados pelo N LIVE; não inclui senhas, tokens OAuth ou chave RTMP.")
                            }
                            pendingExportContent = report
                            reportDownloadLauncher.launch("N-LIVE-relatorio-erros-${System.currentTimeMillis()}.txt")
                        },
                        modifier = Modifier.weight(1f).testTag("download_error_report")
                    ) {
                        Icon(Icons.Default.Assessment, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Baixar relatório")
                    }
                }
            }
        }

        // System Logs Card
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Logs Locais de Funcionamento (${logs.size})", style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = { viewModel.clearLogs() }) { Text("Limpar") }
                }
                if (logs.isEmpty()) {
                    Text(
                        text = "Sem eventos registrados ainda.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    logs.take(8).forEach { log ->
                        Text(
                            text = "[${log.level}/${log.tag}] ${log.message}",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (log.level == "ERROR") BroadcastCrimson else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        OutlinedButton(
            onClick = { showImplementationReport = true },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("open_implementation_report_button")
        ) {
            Text("Relatório Técnico de Implementação")
        }

        Spacer(Modifier.height(16.dp))
    }

    if (backupPreviewJson != null) {
        AlertDialog(
            onDismissRequest = { backupPreviewJson = null },
            title = { Text("Backup Local JSON") },
            text = {
                Text(
                    text = backupPreviewJson.orEmpty(),
                    style = MaterialTheme.typography.labelSmall
                )
            },
            confirmButton = {
                Button(onClick = { backupPreviewJson = null }) { Text("Fechar") }
            }
        )
    }

    if (showImplementationReport) {
        AlertDialog(
            onDismissRequest = { showImplementationReport = false },
            title = { Text("Relatório Técnico de Implementação") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("• APK Único Integrado: Central 16:9/9:16, Chat+TTS, Áudio, Cortes Media3, Publicações, Estatísticas e Configurações.", style = MaterialTheme.typography.bodyMedium)
                    Text("• Custo Zero: Room (SQLite), DataStore, Keystore AES-256-GCM, RootEncoder RTMP, Media3 Transformer, TextToSpeech nativo e IA NLP/DSP Kotlin.", style = MaterialTheme.typography.bodyMedium)
                    Text("• Limitações Externas Transparentes: OAuth YouTube depende de Client ID e canal verificado; YouTube Analytics tem latência 24–48h; captura de áudio interno de apps terceiros bloqueada pelo Android sem MediaProjection; codificação dupla simultânea 16:9+9:16 evitada para preservar estabilidade térmica Samsung.", style = MaterialTheme.typography.bodyMedium)
                    Text("• Validação: Testes unitários e Robolectric cobrindo filtro anti-spam, deduplicação, origem do chat, IA local, cálculo de janelas de corte e persistência Room.", style = MaterialTheme.typography.bodyMedium)
                }
            },
            confirmButton = {
                Button(onClick = { showImplementationReport = false }) { Text("OK") }
            }
        )
    }
}

@Composable
private fun SettingSwitch(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f)
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
