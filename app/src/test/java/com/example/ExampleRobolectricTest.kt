package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.BroadcastSessionEntity
import com.example.data.local.ChatMessageEntity
import com.example.data.local.StudioDatabase
import com.example.domain.model.ModerationStatus
import com.example.domain.model.StreamFormat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ExampleRobolectricTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `app name matches LivePulse Studio`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("LivePulse Studio", context.getString(R.string.app_name))
    }

    @Test
    fun `room deduplicates chat messages and separates held messages`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, StudioDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val dao = db.studioDao()

        val sessionId = dao.insertSession(
            BroadcastSessionEntity(
                format = StreamFormat.VERTICAL_9_16.name,
                title = "Live Vertical Shorts"
            )
        )

        val approved = ChatMessageEntity(
            id = "yt_msg_001",
            sessionId = sessionId,
            originFormat = StreamFormat.VERTICAL_9_16.name,
            authorName = "Ana",
            text = "Como configuro o áudio?",
            moderationStatus = ModerationStatus.APPROVED.name
        )
        val duplicate = approved.copy(text = "Duplicada ignorada")
        val held = ChatMessageEntity(
            id = "yt_msg_002",
            sessionId = sessionId,
            originFormat = StreamFormat.HORIZONTAL_16_9.name,
            authorName = "BotSpam",
            text = "http://bit.ly/golpe",
            moderationStatus = ModerationStatus.HELD_BY_LOCAL_FILTER.name,
            filterReason = "Link suspeito"
        )

        val firstInsert = dao.insertMessageIfAbsent(approved)
        val dupInsert = dao.insertMessageIfAbsent(duplicate)
        dao.insertMessageIfAbsent(held)

        assertTrue(firstInsert > 0L)
        assertEquals(-1L, dupInsert)

        val approvedList = dao.observeApprovedMessages().first()
        val heldList = dao.observeHeldMessages().first()
        assertEquals(1, approvedList.size)
        assertEquals("Ana", approvedList.first().authorName)
        assertEquals(1, heldList.size)
        assertEquals("BotSpam", heldList.first().authorName)

        db.close()
    }

    @Test
    fun `main navigation tabs and format selector work smoothly`() {
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("format_horizontal_card").assertIsDisplayed()
        composeRule.onNodeWithTag("format_vertical_card").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("nav_tab_$ROUTE_CHAT").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("open_held_messages_button").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_tab_$ROUTE_AUDIO").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("audio_mode_automatic").assertIsDisplayed()
        composeRule.onNodeWithTag("audio_mode_assisted").assertIsDisplayed()
        composeRule.onNodeWithTag("audio_mode_manual").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_tab_$ROUTE_CLIPS").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("subtab_clips").assertIsDisplayed()
        composeRule.onNodeWithTag("subtab_publish").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("prepare_publication_button").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_tab_$ROUTE_HUB").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("subtab_settings").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("open_implementation_report_button")
            .performScrollTo()
            .assertIsDisplayed()
    }
}
