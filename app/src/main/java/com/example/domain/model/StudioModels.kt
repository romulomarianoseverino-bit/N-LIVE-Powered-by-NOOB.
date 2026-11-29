package com.example.domain.model

enum class StreamFormat(
    val label: String,
    val shortLabel: String,
    val aspectRatioText: String,
    val width: Int,
    val height: Int
) {
    HORIZONTAL_16_9(
        label = "Live Horizontal",
        shortLabel = "16:9",
        aspectRatioText = "16:9 Tradicional",
        width = 1280,
        height = 720
    ),
    VERTICAL_9_16(
        label = "Live Vertical",
        shortLabel = "9:16",
        aspectRatioText = "9:16 Estilo Shorts",
        width = 720,
        height = 1280
    )
}

enum class StreamLifecycleState(val label: String) {
    IDLE("Pronta"),
    PREPARING("Preparando"),
    TESTING("Em Teste"),
    LIVE("AO VIVO"),
    ENDED("Encerrada"),
    ERROR("Erro")
}

enum class AudioControlMode(val label: String, val description: String) {
    AUTOMATIC("Automático", "A IA detecta sua fala e reduz a música suavemente"),
    ASSISTED("Assistido", "A IA recomenda ajustes e você aprova ou assume"),
    MANUAL("Manual", "Você controla microfone e música diretamente")
}

enum class FilterSensitivity(val label: String, val threshold: Float) {
    LOW("Baixa", 0.78f),
    BALANCED("Equilibrada", 0.55f),
    STRICT("Rigorosa", 0.35f)
}

enum class AiExecutionMode(val label: String) {
    ADAPTIVE_LOCAL("Adaptativa Local (AICore + Kotlin)"),
    LIGHTWEIGHT_KOTLIN("Leve Universal (Kotlin Puro)")
}

enum class MessageClassification(val label: String) {
    QUESTION("Pergunta"),
    IMPORTANT("Importante"),
    EVENT("Evento"),
    REACTION("Reação / Destaque"),
    NORMAL("Normal"),
    SPAM("Spam"),
    BLOCKED_SAFETY("Bloqueada (Segurança)")
}

enum class ModerationStatus(val label: String) {
    APPROVED("Aprovada"),
    HELD_BY_LOCAL_FILTER("Retida pelo Filtro Local"),
    HELD_UNVERIFIED("Aguardando Verificação"),
    HELD_BY_YOUTUBE("Retida pelo YouTube")
}

enum class MomentTriggerReason(val label: String) {
    CHAT_SPIKE("Pico no Chat"),
    VOICE_PEAK("Pico Vocal"),
    REACTION_BURST("Reação / Vitória"),
    MANUAL_MARK("Marcação Manual")
}

enum class PublicationStatus(val label: String) {
    PREPARED("Preparado (Local)"),
    EXPORTED_LOCAL("Salvo no Aparelho"),
    QUEUED_AUTH("Aguardando OAuth/Rede"),
    SCHEDULED_YOUTUBE("Agendado no YouTube"),
    PUBLISHED_YOUTUBE("Publicado no YouTube"),
    ERROR("Falha no Envio")
}

enum class ThermalLevel(val label: String) {
    NORMAL("Normal"),
    MODERATE("Aquecimento Leve"),
    SEVERE("Alerta Térmico"),
    CRITICAL("Crítico — Reduzir Carga")
}

data class HardwareTelemetry(
    val batteryPercent: Int = 100,
    val isCharging: Boolean = false,
    val batteryTempCelsius: Float = 30.0f,
    val thermalLevel: ThermalLevel = ThermalLevel.NORMAL,
    val availableRamMb: Long = 0L,
    val totalRamMb: Long = 0L,
    val networkLabel: String = "Verificando...",
    val isNetworkConnected: Boolean = false,
    val deviceModel: String = android.os.Build.MODEL ?: "Android",
    val manufacturer: String = android.os.Build.MANUFACTURER ?: "Android"
)

data class YouTubeAccountState(
    val isConnected: Boolean = false,
    val channelId: String = "",
    val channelTitle: String = "",
    val clientIdConfigured: Boolean = false,
    val statusMessage: String = "Modo local ativo — conecte sua conta YouTube via OAuth 2.0 nas configurações"
)

data class QuotaUsageState(
    val usedUnitsToday: Int = 0,
    val dailyLimitUnits: Int = 10_000,
    val uploadsToday: Int = 0,
    val utcDateKey: String = ""
) {
    val remainingUnits: Int get() = (dailyLimitUnits - usedUnitsToday).coerceAtLeast(0)
}

data class AiAnalysisResult(
    val classification: MessageClassification,
    val moderationStatus: ModerationStatus,
    val relevanceScore: Float,
    val safetyRiskScore: Float,
    val reason: String,
    val extractedTopics: List<String> = emptyList()
)
