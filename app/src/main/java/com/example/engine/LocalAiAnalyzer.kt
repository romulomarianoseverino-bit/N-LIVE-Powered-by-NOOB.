package com.example.engine

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import com.example.data.local.ChatMessageEntity
import com.example.domain.model.AiAnalysisResult
import com.example.domain.model.AiExecutionMode
import com.example.domain.model.MessageClassification
import com.example.domain.model.ModerationStatus
import com.example.domain.model.MomentTriggerReason
import com.example.domain.model.StreamFormat
import java.util.ArrayDeque

data class AiCapabilityReport(
    val activeEngineLabel: String,
    val supportsAiCoreTier: Boolean,
    val totalRamGb: Float,
    val adaptiveNote: String
)

data class GeneratedMetadataSuggestion(
    val title: String,
    val description: String,
    val hashtags: String
)

/**
 * Zero-cost on-device AI analyzer that adapts to device hardware.
 * Provides message classification, topic extraction, highlight detection, and metadata suggestions.
 */
class LocalAiAnalyzer(private val safetyFilter: LocalSafetyFilter = LocalSafetyFilter()) {

    private val approvedTimestamps = ArrayDeque<Long>()
    private val topicCounts = LinkedHashMap<String, Int>()

    private val questionStarters = listOf(
        "como", "qual", "quais", "quando", "onde", "porque", "por que",
        "quem", "quanto", "quantos", "pode", "consegue", "vai ", "tem como",
        "qual o", "qual a", "o que", "me explica", "how", "what", "when", "why", "where"
    )

    private val reactionKeywords = listOf(
        "gg", "boa", "venceu", "ganhou", "mitou", "insano", "caraca",
        "meu deus", "epico", "épico", "clipe", "clipa", "lindo", "parabens",
        "parabéns", "sensacional", "incrivel", "incrível", "clutch", "top"
    )

    private val stopWords = setOf(
        "para", "com", "uma", "umas", "uns", "que", "nao", "não", "sim", "por",
        "mais", "muito", "isso", "esse", "esta", "está", "aqui", "ali", "como",
        "voce", "você", "vcs", "tudo", "bem", "ola", "olá", "salve", "live",
        "the", "and", "for", "you", "this", "that", "from", "with"
    )

    fun probeDeviceCapability(context: Context, preferredMode: AiExecutionMode): AiCapabilityReport {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(memInfo)
        val totalRamGb = (memInfo.totalMem / (1024f * 1024f * 1024f))
        val isFlagshipAiCoreCandidate = Build.VERSION.SDK_INT >= 34 && totalRamGb >= 7.5f

        val engineLabel = when {
            preferredMode == AiExecutionMode.LIGHTWEIGHT_KOTLIN ->
                "Motor Leve Kotlin Puro (< 2 ms/msg)"
            isFlagshipAiCoreCandidate ->
                "Adaptativa: Kotlin NLP + Pronto para AICore"
            else ->
                "Adaptativa: Motor NLP Leve (Otimizado para ${"%.1f".format(totalRamGb)} GB RAM)"
        }
        val note = if (isFlagshipAiCoreCandidate) {
            "Aparelho com perfil compatível; mantendo execução local sem custo e baixa latência."
        } else {
            "Execução leve ativada automaticamente para preservar bateria, RAM e temperatura."
        }
        return AiCapabilityReport(
            activeEngineLabel = engineLabel,
            supportsAiCoreTier = isFlagshipAiCoreCandidate,
            totalRamGb = totalRamGb,
            adaptiveNote = note
        )
    }

    fun analyzeMessage(
        authorName: String,
        text: String,
        isOwner: Boolean = false,
        isModerator: Boolean = false,
        isSponsor: Boolean = false,
        youtubeModerationState: String? = null,
        sensitivity: com.example.domain.model.FilterSensitivity,
        preAnalysisEnabled: Boolean,
        blockUnverified: Boolean,
        respectYouTubeHold: Boolean
    ): AiAnalysisResult {
        val safety = safetyFilter.evaluate(
            authorName = authorName,
            rawText = text,
            youtubeModerationState = youtubeModerationState,
            sensitivity = sensitivity,
            preAnalysisEnabled = preAnalysisEnabled,
            blockUnverified = blockUnverified,
            respectYouTubeHold = respectYouTubeHold
        )

        if (safety.status != ModerationStatus.APPROVED) {
            val blockedClass = if (safety.isSpam) MessageClassification.SPAM else MessageClassification.BLOCKED_SAFETY
            return AiAnalysisResult(
                classification = blockedClass,
                moderationStatus = safety.status,
                relevanceScore = 0.05f,
                safetyRiskScore = safety.riskScore,
                reason = safety.reason
            )
        }

        val lower = text.lowercase().trim()
        val isQuestion = lower.contains("?") ||
            questionStarters.any { lower.startsWith(it) || lower.contains(" $it") }
        val isReaction = reactionKeywords.any { lower.contains(it) } ||
            lower.count { it == '!' } >= 2

        val classification = when {
            isOwner || isModerator -> MessageClassification.EVENT
            isSponsor && isQuestion -> MessageClassification.QUESTION
            isSponsor -> MessageClassification.IMPORTANT
            isQuestion -> MessageClassification.QUESTION
            isReaction -> MessageClassification.REACTION
            lower.length >= 36 -> MessageClassification.IMPORTANT
            else -> MessageClassification.NORMAL
        }

        var relevance = 0.35f
        if (isQuestion) relevance += 0.38f
        if (isReaction) relevance += 0.22f
        if (isSponsor) relevance += 0.25f
        if (isModerator || isOwner) relevance += 0.20f
        if (lower.length in 14..140) relevance += 0.10f

        val topics = extractKeywords(lower)
        synchronized(topicCounts) {
            topics.forEach { token ->
                topicCounts[token] = (topicCounts[token] ?: 0) + 1
            }
            if (topicCounts.size > 120) {
                val oldestKey = topicCounts.keys.firstOrNull()
                if (oldestKey != null) topicCounts.remove(oldestKey)
            }
        }

        return AiAnalysisResult(
            classification = classification,
            moderationStatus = ModerationStatus.APPROVED,
            relevanceScore = relevance.coerceIn(0f, 1f),
            safetyRiskScore = safety.riskScore,
            reason = "Aprovada (${classification.label})",
            extractedTopics = topics
        )
    }

    @Synchronized
    fun evaluateChatHighlightTrigger(
        latestResult: AiAnalysisResult,
        nowMs: Long = System.currentTimeMillis()
    ): MomentTriggerReason? {
        if (latestResult.moderationStatus != ModerationStatus.APPROVED) return null
        approvedTimestamps.addLast(nowMs)
        while (approvedTimestamps.isNotEmpty() && nowMs - approvedTimestamps.first() > 12_000L) {
            approvedTimestamps.removeFirst()
        }
        return when {
            approvedTimestamps.size >= 6 -> {
                approvedTimestamps.clear()
                MomentTriggerReason.CHAT_SPIKE
            }
            latestResult.classification == MessageClassification.REACTION && latestResult.relevanceScore >= 0.72f ->
                MomentTriggerReason.REACTION_BURST
            else -> null
        }
    }

    fun getTopRecurringTopics(limit: Int = 5): List<Pair<String, Int>> {
        synchronized(topicCounts) {
            return topicCounts.entries
                .sortedByDescending { it.value }
                .take(limit)
                .map { it.key to it.value }
        }
    }

    fun generateBroadcastMetadata(
        format: StreamFormat,
        currentTitle: String,
        categoryName: String,
        recentMessages: List<ChatMessageEntity>
    ): GeneratedMetadataSuggestion {
        val topics = getTopRecurringTopics(3).map { it.first }
        val topicSummary = if (topics.isNotEmpty()) {
            topics.joinToString(", ")
        } else {
            categoryName.ifBlank { "bate-papo ao vivo" }
        }
        val cleanBase = currentTitle.trim().ifBlank { "Transmissão ao Vivo" }
        return if (format == StreamFormat.VERTICAL_9_16) {
            GeneratedMetadataSuggestion(
                title = if (cleanBase.contains("#Shorts", ignoreCase = true)) cleanBase else "$cleanBase #Shorts",
                description = "Live vertical interativa sobre $topicSummary. Participe no chat ao vivo, envie perguntas e acompanhe os melhores momentos!",
                hashtags = "#Shorts #LiveVertical #AoVivo #${categoryName.replace(" ", "")}"
            )
        } else {
            GeneratedMetadataSuggestion(
                title = "$cleanBase | Ao Vivo com Chat",
                description = "Transmissão horizontal 16:9 focada em $topicSummary. Perguntas do chat respondidas ao vivo e cortes dos destaques.",
                hashtags = "#AoVivo #LiveYouTube #Streaming #${categoryName.replace(" ", "")}"
            )
        }
    }

    fun generateClipMetadata(
        momentTitle: String,
        reason: MomentTriggerReason,
        vertical916: Boolean
    ): GeneratedMetadataSuggestion {
        val topics = getTopRecurringTopics(2).map { it.first }
        val topicTag = topics.firstOrNull()?.replaceFirstChar { it.uppercase() } ?: "AoVivo"
        val prefix = when (reason) {
            MomentTriggerReason.CHAT_SPIKE -> "Chat foi à loucura:"
            MomentTriggerReason.VOICE_PEAK -> "Reação imperdível:"
            MomentTriggerReason.REACTION_BURST -> "Momento épico:"
            MomentTriggerReason.MANUAL_MARK -> "Destaque da live:"
        }
        val rawTitle = "$prefix $momentTitle"
        val finalTitle = if (vertical916) {
            val truncated = rawTitle.take(86).trim()
            if (truncated.contains("#Shorts")) truncated else "$truncated #Shorts"
        } else {
            rawTitle.take(96).trim()
        }
        return GeneratedMetadataSuggestion(
            title = finalTitle,
            description = "Corte extraído diretamente da transmissão (${reason.label}). Assuntos em alta no chat: ${topics.joinToString(", ").ifBlank { "interação ao vivo" }}.",
            hashtags = if (vertical916) "#Shorts #LivePulse #$topicTag #Clipes" else "#LiveHighlights #$topicTag #Clipes"
        )
    }

    private fun extractKeywords(lowerText: String): List<String> {
        return lowerText
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .split(Regex("\\s+"))
            .filter { it.length >= 4 && it !in stopWords }
            .distinct()
            .take(4)
    }
}
