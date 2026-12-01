package com.example.engine

import com.example.domain.model.FilterSensitivity
import com.example.domain.model.ModerationStatus
import java.text.Normalizer
import java.util.ArrayDeque

data class SafetyCheckResult(
    val status: ModerationStatus,
    val riskScore: Float,
    val isSpam: Boolean,
    val reason: String
)

/**
 * Multi-signal local safety and anti-spam filter.
 * Runs 100% on-device before any message can be forwarded to TTS voice readout.
 */
class LocalSafetyFilter {

    private val recentMessageFingerprints = ArrayDeque<Pair<String, Long>>()

    private val highRiskTerms = setOf(
        "porra", "caralho", "puta", "fdp", "arrombado", "desgraca", "desgracado",
        "vsf", "tnc", "cuzao", "corno", "viado", "bicha", "macaco", "nazi",
        "suicidio", "se mata", "morre", "estupro", "pedofil", "porn", "xxx",
        "gore", "pix gratis", "ganhe dinheiro facil", "clique no link",
        "whatsapp me", "hackear", "roubar conta", "nudes", "onlyfans",
        "fuck", "bitch", "asshole", "whore", "slut", "nigger", "faggot", "kys"
    )

    private val suspiciousDomains = listOf(
        "bit.ly", "tinyurl.com", "t.me/", "wa.me/", "discord.gg/",
        "shorturl", "cutt.ly", "rb.gy", "grabify", "iplogger", "192.168."
    )

    private val borderTerms = setOf(
        "merda", "bosta", "lixo", "otario", "idiota", "burro", "imbecil",
        "palhaco", "trouxa", "droga", "cringe", "fake", "scam", "golpe"
    )

    @Synchronized
    fun evaluate(
        authorName: String,
        rawText: String,
        youtubeModerationState: String? = null,
        sensitivity: FilterSensitivity = FilterSensitivity.BALANCED,
        preAnalysisEnabled: Boolean = true,
        blockUnverified: Boolean = true,
        respectYouTubeHold: Boolean = true,
        nowMs: Long = System.currentTimeMillis()
    ): SafetyCheckResult {
        // 1. Respect YouTube's official moderation status first — never bypass platform holds.
        if (respectYouTubeHold && !youtubeModerationState.isNullOrBlank()) {
            val ytState = youtubeModerationState.lowercase()
            if (ytState == "heldforreview" || ytState == "likelyspam" || ytState == "rejected") {
                return SafetyCheckResult(
                    status = ModerationStatus.HELD_BY_YOUTUBE,
                    riskScore = 1.0f,
                    isSpam = ytState == "likelyspam",
                    reason = "Retida pela moderação oficial do YouTube ($youtubeModerationState)"
                )
            }
        }

        if (!preAnalysisEnabled) {
            return SafetyCheckResult(
                status = ModerationStatus.APPROVED,
                riskScore = 0.0f,
                isSpam = false,
                reason = "Pré-análise desativada"
            )
        }

        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) {
            return SafetyCheckResult(
                status = ModerationStatus.HELD_BY_LOCAL_FILTER,
                riskScore = 0.9f,
                isSpam = true,
                reason = "Mensagem vazia"
            )
        }

        val normalized = normalizeText(trimmed)
        var risk = 0.0f
        var isSpam = false
        val reasons = mutableListOf<String>()

        // 2. High-risk / abusive / scam terms (with leetspeak normalization)
        val matchedHigh = highRiskTerms.firstOrNull { term ->
            containsWholeOrSubword(normalized, term)
        }
        if (matchedHigh != null) {
            risk += 0.85f
            reasons.add("Linguagem inadequada ou risco de segurança")
        }

        // 3. Borderline insults / mild hostility
        val matchedBorder = borderTerms.firstOrNull { term ->
            containsWholeOrSubword(normalized, term)
        }
        if (matchedBorder != null) {
            risk += 0.42f
            reasons.add("Tom potencialmente ofensivo")
        }

        // 4. Suspicious links / phishing
        val lowerRaw = trimmed.lowercase()
        val hasUrl = lowerRaw.contains("http://") || lowerRaw.contains("https://") || lowerRaw.contains("www.")
        val hasSuspiciousDomain = suspiciousDomains.any { lowerRaw.contains(it) }
        if (hasSuspiciousDomain) {
            risk += 0.78f
            isSpam = true
            reasons.add("Link externo ou encurtador suspeito")
        } else if (hasUrl) {
            risk += 0.48f
            reasons.add("Link externo não verificado")
        }

        // 5. Flood / Duplicate detection over 25-second sliding window
        while (recentMessageFingerprints.isNotEmpty() &&
            nowMs - recentMessageFingerprints.first().second > 25_000L
        ) {
            recentMessageFingerprints.removeFirst()
        }
        val fingerprint = "${authorName.lowercase()}::$normalized"
        // Similar comments from different viewers are normal chat participation,
        // not spam. Only count repeats from the same author.
        val duplicateCount = recentMessageFingerprints.count { it.first == fingerprint }
        recentMessageFingerprints.addLast(fingerprint to nowMs)
        if (duplicateCount >= 2 && normalized.length >= 4) {
            risk += 0.65f
            isSpam = true
            reasons.add("Repetição / flood de mensagens")
        }

        // 6. Excessive CAPS or symbol spam (avoiding false positives on short exclamations like "GG!")
        val letters = trimmed.filter { it.isLetter() }
        if (letters.length >= 14) {
            val upperRatio = letters.count { it.isUpperCase() }.toFloat() / letters.length
            if (upperRatio > 0.82f) {
                risk += 0.28f
                reasons.add("Excesso de caixa alta")
            }
        }
        if (hasLongCharRepetition(trimmed)) {
            risk += 0.35f
            isSpam = true
            reasons.add("Flood de caracteres repetidos")
        }

        val finalRisk = risk.coerceIn(0f, 1f)
        val blockThreshold = sensitivity.threshold
        val verifyMargin = (blockThreshold - 0.16f).coerceAtLeast(0.22f)

        return when {
            finalRisk >= blockThreshold -> SafetyCheckResult(
                status = ModerationStatus.HELD_BY_LOCAL_FILTER,
                riskScore = finalRisk,
                isSpam = isSpam,
                reason = reasons.joinToString("; ").ifBlank { "Bloqueada pelo filtro local" }
            )
            blockUnverified && finalRisk >= verifyMargin -> SafetyCheckResult(
                status = ModerationStatus.HELD_UNVERIFIED,
                riskScore = finalRisk,
                isSpam = isSpam,
                reason = (reasons.firstOrNull() ?: "Conteúdo ambíguo") + " — requer verificação antes da leitura"
            )
            else -> SafetyCheckResult(
                status = ModerationStatus.APPROVED,
                riskScore = finalRisk,
                isSpam = false,
                reason = "Mensagem segura"
            )
        }
    }

    private fun normalizeText(input: String): String {
        val noDiacritics = Normalizer.normalize(input.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
        val deLeet = buildString(noDiacritics.length) {
            for (ch in noDiacritics) {
                append(
                    when (ch) {
                        '@' -> 'a'
                        '4' -> 'a'
                        '3' -> 'e'
                        '1', '!' -> 'i'
                        '0' -> 'o'
                        '$', '5' -> 's'
                        '7' -> 't'
                        else -> ch
                    }
                )
            }
        }
        // Collapse 3+ repeated letters down to 1 to catch "pooorrraaa"
        return deLeet.replace(Regex("(.)\\1{2,}"), "$1").replace(Regex("\\s+"), " ").trim()
    }

    private fun containsWholeOrSubword(text: String, term: String): Boolean {
        if (term.contains(' ')) return text.contains(term)
        val regex = Regex("(^|\\b)${Regex.escape(term)}(\\b|$)")
        return regex.containsMatchIn(text)
    }

    private fun hasLongCharRepetition(text: String): Boolean {
        var streak = 1
        for (i in 1 until text.length) {
            if (text[i] == text[i - 1] && !text[i].isWhitespace()) {
                streak++
                if (streak >= 7) return true
            } else {
                streak = 1
            }
        }
        return false
    }
}
