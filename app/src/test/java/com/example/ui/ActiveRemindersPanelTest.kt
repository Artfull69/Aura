package com.example.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.data.remote.CloudReminder
import com.example.ui.theme.AuraTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ActiveRemindersPanelTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `lists active reminders and triggers snooze, dismiss, and manage actions`() {
        val sampleReminders = listOf(
            CloudReminder(id = "r1", userId = "u1", task = "Stretch & hydrate", dueAtMillis = 1_800_000_000_000L),
            CloudReminder(id = "r2", userId = "u1", task = "Review build checklist", dueAtMillis = 1_800_000_600_000L)
        )
        var snoozedId: String? = null
        var dismissedId: String? = null
        var manageOpened = false

        composeRule.setContent {
            AuraTheme {
                ActiveRemindersPanel(
                    reminders = sampleReminders,
                    onSnoozeReminder = { snoozedId = it.id },
                    onDismissReminder = { dismissedId = it },
                    onManageReminders = { manageOpened = true }
                )
            }
        }

        composeRule.onNodeWithTag("active_reminders_panel").assertIsDisplayed()
        composeRule.onNodeWithText("Stretch & hydrate").assertIsDisplayed()
        composeRule.onNodeWithText("Review build checklist").assertIsDisplayed()

        composeRule.onNodeWithTag("snooze_reminder_button_r1").performClick()
        assertEquals("r1", snoozedId)

        composeRule.onNodeWithTag("delete_reminder_button_r2").performClick()
        assertEquals("r2", dismissedId)

        composeRule.onNodeWithTag("manage_active_reminders_button").performClick()
        assertTrue(manageOpened)
    }
}
