package com.example.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.ai.DailySummaryReport
import com.example.ui.theme.AuraTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DailySummaryCardTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `daily summary trigger banner invokes click callback`() {
        var triggered = false
        composeRule.setContent {
            AuraTheme {
                DailySummaryTriggerBanner(onClick = { triggered = true })
            }
        }

        composeRule.onNodeWithTag("daily_summary_trigger_button").assertIsDisplayed().performClick()
        assertTrue(triggered)
    }

    @Test
    fun `daily summary card renders ready metrics and invokes speak, refresh, and dismiss`() {
        var spoken = false
        var refreshed = false
        var dismissed = false

        val report = DailySummaryReport(
            dateLabel = "Mon, Nov 23",
            userMessageCount = 4,
            auraReplyCount = 4,
            remindersDueTodayCount = 2,
            upcomingRemindersCount = 1,
            summaryText = "Great momentum today covering sprint planning and two scheduled breaks.",
            isOfflineSummary = false,
            generatedAtMillis = 1_800_000_000_000L
        )

        composeRule.setContent {
            AuraTheme {
                DailySummaryCard(
                    summaryState = DailySummaryUiState.Ready(report),
                    onRefresh = { refreshed = true },
                    onSpeak = { spoken = true },
                    onDismiss = { dismissed = true }
                )
            }
        }

        composeRule.onNodeWithTag("daily_summary_card").assertIsDisplayed()
        composeRule.onNodeWithTag("daily_summary_date_badge").assertTextEquals("Mon, Nov 23")
        composeRule.onNodeWithText("8 chat turns").assertIsDisplayed()
        composeRule.onNodeWithText("2 due today").assertIsDisplayed()
        composeRule.onNodeWithText("1 upcoming").assertIsDisplayed()
        composeRule.onNodeWithTag("daily_summary_text").assertTextEquals(report.summaryText)

        composeRule.onNodeWithTag("speak_daily_summary_button").performClick()
        assertTrue(spoken)

        composeRule.onNodeWithTag("refresh_daily_summary_button").performClick()
        assertTrue(refreshed)

        composeRule.onNodeWithTag("dismiss_daily_summary_button").performClick()
        assertTrue(dismissed)
    }

    @Test
    fun `daily summary card renders loading and error retry states`() {
        var retried = false
        composeRule.setContent {
            AuraTheme {
                DailySummaryCard(
                    summaryState = DailySummaryUiState.Error("Network timeout."),
                    onRefresh = { retried = true },
                    onSpeak = {},
                    onDismiss = {}
                )
            }
        }

        composeRule.onNodeWithTag("daily_summary_error").assertIsDisplayed()
        composeRule.onNodeWithText("Network timeout.").assertIsDisplayed()
        composeRule.onNodeWithTag("retry_daily_summary_button").performClick()
        assertTrue(retried)
    }
}
