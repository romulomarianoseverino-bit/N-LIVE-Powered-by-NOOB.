package com.example

import com.example.domain.model.FilterSensitivity
import com.example.domain.model.MessageClassification
import com.example.domain.model.ModerationStatus
import com.example.domain.model.MomentTriggerReason
import com.example.domain.model.StreamFormat
import com.example.engine.LocalAiAnalyzer
import com.example.engine.LocalSafetyFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LivePulseEnginesTest {

    @Test
    fun `safety filter approves normal messages without false positives`() {
        val filter = LocalSafetyFilter()
        val res = filter.evaluate(
            authorName = "LucasGamer",
            rawText = "GG! Jogada absurda, qual microfone você usa?"
        )
        assertEquals(ModerationStatus.APPROVED, res.status)
    }

    @Test
    fun `safety filter blocks obfuscated profanity and phishing links`() {
        val filter = LocalSafetyFilter()
        val resProfane = filter.evaluate(
            authorName = "Troll",
            rawText = "vai se fuder p0rr4 c@r@lh0"
        )
        assertEquals(ModerationStatus.HELD_BY_LOCAL_FILTER, resProfane.status)

        val resPhish = filter.evaluate(
            authorName = "Spammer",
            rawText = "Ganhe pix agora acessando https://bit.ly/fake123"
        )
        assertEquals(ModerationStatus.HELD_BY_LOCAL_FILTER, resPhish.status)
        assertTrue(resPhish.isSpam)
    }

    @Test
    fun `safety filter respects official YouTube moderation hold`() {
        val filter = LocalSafetyFilter()
        val res = filter.evaluate(
            authorName = "Viewer",
            rawText = "Oi pessoal!",
            youtubeModerationState = "heldForReview",
            respectYouTubeHold = true
        )
        assertEquals(ModerationStatus.HELD_BY_YOUTUBE, res.status)
    }

    @Test
    fun `safety filter detects repeated flood spam`() {
        val filter = LocalSafetyFilter()
        val baseTime = 1_000_000L
        filter.evaluate("UserA", "compre seguidores baratos", nowMs = baseTime)
        filter.evaluate("UserA", "compre seguidores baratos", nowMs = baseTime + 1000L)
        val third = filter.evaluate("UserA", "compre seguidores baratos", nowMs = baseTime + 2000L)
        assertEquals(ModerationStatus.HELD_BY_LOCAL_FILTER, third.status)
        assertTrue(third.isSpam)
    }

    @Test
    fun `local AI detects questions, chat spike highlights, and format metadata`() {
        val ai = LocalAiAnalyzer()
        val questionAnalysis = ai.analyzeMessage(
            authorName = "Mariana",
            text = "Como você fez esse corte vertical?",
            sensitivity = FilterSensitivity.BALANCED,
            preAnalysisEnabled = true,
            blockUnverified = true,
            respectYouTubeHold = true
        )
        assertEquals(ModerationStatus.APPROVED, questionAnalysis.moderationStatus)
        assertEquals(MessageClassification.QUESTION, questionAnalysis.classification)
        assertTrue(questionAnalysis.relevanceScore >= 0.7f)

        var triggered: MomentTriggerReason? = null
        val t0 = 5_000_000L
        val fanMessages = listOf(
            "Que jogada absurda mano!",
            "Mitou demais nesse lance!",
            "Clipe isso agora!!",
            "Nossa sensacional demais!",
            "Caraca vitória linda!",
            "GG demais time!!"
        )
        fanMessages.forEachIndexed { idx, msg ->
            val r = ai.analyzeMessage(
                authorName = "Fan$idx",
                text = msg,
                sensitivity = FilterSensitivity.BALANCED,
                preAnalysisEnabled = true,
                blockUnverified = true,
                respectYouTubeHold = true
            )
            val t = ai.evaluateChatHighlightTrigger(r, nowMs = t0 + idx * 500L)
            if (t != null) triggered = t
        }
        assertNotNull(triggered)

        val shortsMeta = ai.generateBroadcastMetadata(
            format = StreamFormat.VERTICAL_9_16,
            currentTitle = "Gameplay ao Vivo",
            categoryName = "Jogos",
            recentMessages = emptyList()
        )
        assertTrue(shortsMeta.title.contains("#Shorts"))
    }
}
