package com.example.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.data.local.AuraPreferences
import com.example.ui.theme.AuraAvatarOption
import com.example.ui.theme.AuraTheme
import com.example.ui.theme.AuraThemeOption
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SettingsAndThemesSheetTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `exposes speech rate and pitch parameters and handles test preview and reset`() {
        var ttsEnabled by mutableStateOf(true)
        var rate by mutableFloatStateOf(1.35f)
        var pitch by mutableFloatStateOf(0.85f)
        var previewedRate: Float? = null
        var previewedPitch: Float? = null
        var resetCalled = false

        composeRule.setContent {
            AuraTheme {
                TtsVoiceSettingsCard(
                    ttsEnabled = ttsEnabled,
                    speechRate = rate,
                    speechPitch = pitch,
                    onToggleTts = { ttsEnabled = !ttsEnabled },
                    onSpeechRateChange = { rate = it },
                    onSpeechPitchChange = { pitch = it },
                    onPreviewVoice = { r, p ->
                        previewedRate = r
                        previewedPitch = p
                    },
                    onResetVoiceDefaults = {
                        resetCalled = true
                        rate = AuraViewModel.DEFAULT_SPEECH_RATE
                        pitch = AuraViewModel.DEFAULT_SPEECH_PITCH
                    }
                )
            }
        }

        composeRule.onNodeWithTag("tts_settings_card").assertIsDisplayed()
        composeRule.onNodeWithTag("speech_rate_slider").assertIsDisplayed()
        composeRule.onNodeWithTag("speech_pitch_slider").assertIsDisplayed()
        composeRule.onNodeWithTag("speech_rate_value").assertTextEquals("1.35x")
        composeRule.onNodeWithTag("speech_pitch_value").assertTextEquals("0.85")

        composeRule.onNodeWithTag("test_tts_voice_button").performClick()
        assertEquals(1.35f, previewedRate!!, 0.001f)
        assertEquals(0.85f, previewedPitch!!, 0.001f)

        composeRule.onNodeWithTag("reset_tts_defaults_button").assertIsEnabled().performClick()
        assertTrue(resetCalled)
        composeRule.onNodeWithTag("speech_rate_value").assertTextEquals("1.02x")
        composeRule.onNodeWithTag("speech_pitch_value").assertTextEquals("1.08")
        composeRule.onNodeWithTag("reset_tts_defaults_button").assertIsNotEnabled()

        composeRule.onNodeWithTag("settings_tts_switch").performClick()
        assertEquals(false, ttsEnabled)
        composeRule.onNodeWithText("Auto-speech muted — tap Test Voice to preview").assertIsDisplayed()
        composeRule.onNodeWithTag("speech_rate_slider").assertIsDisplayed()
        composeRule.onNodeWithTag("speech_pitch_slider").assertIsDisplayed()
    }

    @Test
    fun `theme and avatar selector toggles color palettes and companion characters`() {
        var selectedTheme by mutableStateOf(AuraThemeOption.COSMIC_OBSIDIAN)
        var selectedAvatar by mutableStateOf(AuraAvatarOption.ORB)

        composeRule.setContent {
            AuraTheme(themeOption = selectedTheme) {
                ThemeAndAvatarSelectorSection(
                    selectedTheme = selectedTheme,
                    selectedAvatar = selectedAvatar,
                    onSelectTheme = { selectedTheme = it },
                    onSelectAvatar = { selectedAvatar = it }
                )
            }
        }

        composeRule.onNodeWithTag("avatar_selector_section").assertIsDisplayed()
        composeRule.onNodeWithTag("theme_selector_section").assertIsDisplayed()
        composeRule.onNodeWithText("Midnight").assertIsDisplayed()
        composeRule.onNodeWithText("Emerald").assertIsDisplayed()
        composeRule.onNodeWithText("Sunset").assertIsDisplayed()
        composeRule.onNodeWithText("Male").assertIsDisplayed()
        composeRule.onNodeWithText("Female").assertIsDisplayed()

        composeRule.onNodeWithTag("avatar_pill_male").performClick()
        assertEquals(AuraAvatarOption.MALE, selectedAvatar)
        composeRule.onNodeWithTag("avatar_selected_male", useUnmergedTree = true).assertIsDisplayed()

        composeRule.onNodeWithTag("avatar_pill_female").performClick()
        assertEquals(AuraAvatarOption.FEMALE, selectedAvatar)
        composeRule.onNodeWithTag("avatar_selected_female", useUnmergedTree = true).assertIsDisplayed()

        composeRule.onNodeWithTag("theme_pill_aurora_emerald").performClick()
        assertEquals(AuraThemeOption.AURORA_EMERALD, selectedTheme)
        composeRule.onNodeWithTag("theme_selected_aurora_emerald", useUnmergedTree = true).assertIsDisplayed()

        composeRule.onNodeWithTag("theme_pill_sunset_ember").performClick()
        assertEquals(AuraThemeOption.SUNSET_EMBER, selectedTheme)
        composeRule.onNodeWithTag("theme_selected_sunset_ember", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun `settings sheet renders TTS settings controls`() {
        composeRule.setContent {
            AuraTheme {
                SettingsAndThemesSheet(
                    preferences = AuraPreferences(
                        ttsEnabled = true,
                        speechRate = 1.25f,
                        speechPitch = 1.15f
                    ),
                    userEmail = "kes@example.com",
                    onSelectTheme = {},
                    onUserNameChange = {},
                    onToggleTts = {},
                    onSpeechRateChange = {},
                    onSpeechPitchChange = {},
                    onToggleOfflineMode = {},
                    onClearChat = {},
                    onSignOut = {},
                    onDismiss = {}
                )
            }
        }

        composeRule.onNodeWithText("Personalize Aura").assertIsDisplayed()
        composeRule.onNodeWithTag("speech_rate_value").assertTextEquals("1.25x")
        composeRule.onNodeWithTag("speech_pitch_value").assertTextEquals("1.15")
    }
}
