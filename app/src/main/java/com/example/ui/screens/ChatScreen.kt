package com.example.ui.screens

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.local.ChatMessageEntity
import com.example.domain.model.MessageClassification
import com.example.domain.model.ModerationStatus
import com.example.domain.model.StreamFormat
import com.example.ui.components.OriginBadge
import com.example.ui.components.StudioBannerHeader
import com.example.ui.theme.BroadcastCrimson
import com.example.ui.theme.SignalEmerald
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.TelemetryCyan
import com.example.ui.viewmodel.ChatFilterOption
import com.example.ui.viewmodel.StudioViewModel

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    viewModel: StudioViewModel,
    approvedMessages: List<ChatMessageEntity>,
    heldMessages: List<ChatMessageEntity>,
    filterOption: ChatFilterOption,
    topTopics: List<Pair<String, Int>>,
    isTtsSpeaking: Boolean,
    ttsQueueSize: Int,
    selectedFormat: StreamFormat,
    modifier: Modifier = Modifier
) {
    var replyText by remember { mutableStateOf("") }
    var showHeldSheet by remember { mutableStateOf(false) }
    var showLocalAnalyzerCard by remember { mutableStateOf(false) }
    var testAuthor by remember { mutableStateOf("ViewerTeste") }
    var testMessage by remember { mutableStateOf("") }
    var testOrigin by remember { mutableStateOf(selectedFormat) }
    var ttsPaused by remember { mutableStateOf(false) }

    val filteredMessages = remember(approvedMessages, filterOption) {
        when (filterOption) {
            ChatFilterOption.COMBINED -> approvedMessages
            ChatFilterOption.HORIZONTAL_ONLY -> approvedMessages.filter {
                it.originFormat == StreamFormat.HORIZONTAL_16_9.name
            }
            ChatFilterOption.VERTICAL_ONLY -> approvedMessages.filter {
                it.originFormat == StreamFormat.VERTICAL_9_16.name
            }
            ChatFilterOption.QUESTIONS_ONLY -> approvedMessages.filter {
                it.classification == MessageClassification.QUESTION.name
            }
            ChatFilterOption.EVENTS_ONLY -> approvedMessages.filter {
                it.classification == MessageClassification.EVENT.name ||
                    it.classification == MessageClassification.REACTION.name ||
                    it.classification == MessageClassification.IMPORTANT.name
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        StudioBannerHeader(
            title = "Central Inteligente de Chat",
            subtitle = "Origem identificada, filtro de segurança local e leitura por voz",
            badgeText = if (isTtsSpeaking) "TTS LENDO ($ttsQueueSize)" else "FILA TTS: $ttsQueueSize",
            badgeColor = if (isTtsSpeaking) SignalEmerald else TelemetryCyan
        )

        // TTS Controls & Held History Button
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = { ttsPaused = viewModel.ttsManager.togglePause() },
                modifier = Modifier.minimumInteractiveComponentSize()
            ) {
                Icon(
                    imageVector = if (ttsPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                    contentDescription = "Pausar ou retomar voz"
                )
                Spacer(Modifier.width(4.dp))
                Text(if (ttsPaused) "Retomar Voz" else "Pausar Voz")
            }

            IconButton(
                onClick = { viewModel.ttsManager.skipCurrent() },
                modifier = Modifier.minimumInteractiveComponentSize()
            ) {
                Icon(Icons.Default.SkipNext, contentDescription = "Pular mensagem atual")
            }

            OutlinedButton(
                onClick = { viewModel.ttsManager.speakTestSample(selectedFormat) },
                modifier = Modifier.minimumInteractiveComponentSize()
            ) {
                Icon(Icons.Default.RecordVoiceOver, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Testar")
            }

            Spacer(modifier = Modifier.weight(1f))

            BadgedBox(
                badge = {
                    if (heldMessages.isNotEmpty()) {
                        Badge { Text("${heldMessages.size}") }
                    }
                }
            ) {
                OutlinedButton(
                    onClick = { showHeldSheet = true },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("open_held_messages_button")
                ) {
                    Icon(Icons.Default.Shield, contentDescription = "Mensagens retidas", tint = StudioAmber)
                    Spacer(Modifier.width(4.dp))
                    Text("Retidas")
                }
            }
        }

        // Filter Chips (Combined / Horizontal / Vertical / Questions / Events)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            ChatFilterOption.entries.forEach { option ->
                FilterChip(
                    selected = filterOption == option,
                    onClick = { viewModel.setChatFilter(option) },
                    label = { Text(option.label) },
                    modifier = Modifier.testTag("chat_filter_${option.name.lowercase()}")
                )
            }
            AssistChip(
                onClick = { showLocalAnalyzerCard = !showLocalAnalyzerCard },
                label = { Text(if (showLocalAnalyzerCard) "Ocultar Validador" else "Analisar Mensagem") }
            )
        }

        // Top AI Recurring Topics
        if (topTopics.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Assuntos em alta:",
                    style = MaterialTheme.typography.labelSmall,
                    color = TelemetryCyan
                )
                topTopics.take(3).forEach { (topic, count) ->
                    Surface(
                        color = TelemetryCyan.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Text(
                            text = "$topic ($count)",
                            style = MaterialTheme.typography.labelSmall,
                            color = TelemetryCyan,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }
        }

        // Optional On-device Safety & Origin Analyzer Tool (for validating rules without needing active live stream)
        if (showLocalAnalyzerCard) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Validador Local de Filtro, IA e Origem (TTS)",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = testOrigin == StreamFormat.HORIZONTAL_16_9,
                            onClick = { testOrigin = StreamFormat.HORIZONTAL_16_9 },
                            label = { Text("Live Horizontal") }
                        )
                        FilterChip(
                            selected = testOrigin == StreamFormat.VERTICAL_9_16,
                            onClick = { testOrigin = StreamFormat.VERTICAL_9_16 },
                            label = { Text("Live Vertical") }
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = testAuthor,
                            onValueChange = { testAuthor = it },
                            label = { Text("Autor") },
                            singleLine = true,
                            modifier = Modifier.weight(0.38f)
                        )
                        OutlinedTextField(
                            value = testMessage,
                            onValueChange = { testMessage = it },
                            label = { Text("Mensagem para classificar e filtrar") },
                            singleLine = true,
                            modifier = Modifier
                                .weight(0.62f)
                                .testTag("local_test_message_input")
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                if (testMessage.isNotBlank()) {
                                    viewModel.analyzeAndIngestCustomChatMessage(testAuthor, testMessage, testOrigin)
                                    testMessage = ""
                                }
                            },
                            modifier = Modifier.testTag("submit_local_test_message")
                        ) {
                            Text("Processar na IA Local")
                        }
                        OutlinedButton(
                            onClick = {
                                viewModel.analyzeAndIngestCustomChatMessage(
                                    author = testAuthor,
                                    text = testMessage.ifBlank { "Mensagem marcada para revisão" },
                                    originFormat = testOrigin,
                                    youtubeModerationState = "heldForReview"
                                )
                                testMessage = ""
                            }
                        ) {
                            Text("Simular Retida YouTube")
                        }
                    }
                }
            }
        }

        // Chat Message List
        if (filteredMessages.isEmpty()) {
            Card(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Default.Forum,
                        contentDescription = null,
                        tint = TelemetryCyan,
                        modifier = Modifier.size(40.dp)
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "Nenhuma mensagem aprovada nesta visualização",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "As mensagens em tempo real do YouTube aparecerão aqui com identificação de origem (Horizontal 16:9 ou Vertical 9:16), classificação da IA local e leitura por voz.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(filteredMessages, key = { it.id }) { msg ->
                    ChatMessageCard(msg = msg)
                }
            }
        }

        // Reply Bar (YouTube Live Chat Insert)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = replyText,
                onValueChange = { replyText = it },
                placeholder = { Text("Responder no chat oficial do YouTube...") },
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("chat_reply_input")
            )
            IconButton(
                onClick = {
                    if (replyText.isNotBlank()) {
                        viewModel.sendChatReply(replyText)
                        replyText = ""
                    }
                },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("send_chat_reply_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Send,
                    contentDescription = "Enviar mensagem no chat",
                    tint = TelemetryCyan
                )
            }
        }
    }

    if (showHeldSheet) {
        ModalBottomSheet(onDismissRequest = { showHeldSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Histórico Privado de Mensagens Retidas",
                    style = MaterialTheme.typography.titleLarge
                )
                Text(
                    text = "Mensagens bloqueadas pelo filtro local ou retidas pelo YouTube não são lidas por voz automaticamente.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (heldMessages.isEmpty()) {
                    Text(
                        text = "Nenhuma mensagem retida até o momento.",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(vertical = 24.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.height(340.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(heldMessages, key = { it.id }) { held ->
                            val isYtHold = held.moderationStatus == ModerationStatus.HELD_BY_YOUTUBE.name
                            Card(
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(held.authorName, style = MaterialTheme.typography.titleMedium)
                                        Text(
                                            text = if (isYtHold) "RETIDA YOUTUBE" else "FILTRO LOCAL",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = BroadcastCrimson
                                        )
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text(held.text, style = MaterialTheme.typography.bodyLarge)
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = "Motivo: ${held.filterReason}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = StudioAmber
                                    )
                                    if (!isYtHold) {
                                        TextButton(onClick = { viewModel.approveHeldMessage(held) }) {
                                            Icon(Icons.Default.VerifiedUser, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Aprovar e Ler por Voz")
                                        }
                                    } else {
                                        Text(
                                            text = "Bloqueio oficial do YouTube respeitado — não contornável pelo app.",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(top = 4.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun ChatMessageCard(msg: ChatMessageEntity) {
    val format = runCatching { StreamFormat.valueOf(msg.originFormat) }.getOrDefault(StreamFormat.HORIZONTAL_16_9)
    val classification = runCatching { MessageClassification.valueOf(msg.classification) }
        .getOrDefault(MessageClassification.NORMAL)
    val classColor = when (classification) {
        MessageClassification.QUESTION -> TelemetryCyan
        MessageClassification.EVENT, MessageClassification.IMPORTANT -> SignalEmerald
        MessageClassification.REACTION -> StudioAmber
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OriginBadge(format = format)
                    Text(
                        text = msg.authorName,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Surface(
                    color = classColor.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = classification.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = classColor,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
            Text(
                text = msg.text,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (msg.readByTts) {
                Text(
                    text = "Lida por voz (${if (format == StreamFormat.HORIZONTAL_16_9) "origem horizontal" else "origem vertical"})",
                    style = MaterialTheme.typography.labelSmall,
                    color = SignalEmerald
                )
            }
        }
    }
}
