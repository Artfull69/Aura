package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ui.theme.AuraAvatarOption
import com.example.ui.theme.AuraThemeOption
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.auraDataStore: DataStore<Preferences> by preferencesDataStore(name = "aura_prefs")

data class AuraPreferences(
    val themeOption: AuraThemeOption = AuraThemeOption.COSMIC_OBSIDIAN,
    val avatarOption: AuraAvatarOption = AuraAvatarOption.ORB,
    val ttsEnabled: Boolean = true,
    val speechRate: Float = 1.02f,
    val speechPitch: Float = 1.08f,
    val userName: String = "Kes",
    val forceOfflineMode: Boolean = false
)

class UserPreferencesRepository(private val context: Context) {

    private object Keys {
        val THEME = stringPreferencesKey("aura_theme")
        val AVATAR = stringPreferencesKey("aura_avatar")
        val TTS_ENABLED = booleanPreferencesKey("aura_tts_enabled")
        val SPEECH_RATE = floatPreferencesKey("aura_speech_rate")
        val SPEECH_PITCH = floatPreferencesKey("aura_speech_pitch")
        val USER_NAME = stringPreferencesKey("aura_user_name")
        val FORCE_OFFLINE = booleanPreferencesKey("aura_force_offline")
    }

    val preferences: Flow<AuraPreferences> = context.auraDataStore.data.map { prefs ->
        val themeName = prefs[Keys.THEME] ?: AuraThemeOption.COSMIC_OBSIDIAN.name
        val theme = runCatching { AuraThemeOption.valueOf(themeName) }
            .getOrDefault(AuraThemeOption.COSMIC_OBSIDIAN)

        val avatarName = prefs[Keys.AVATAR] ?: AuraAvatarOption.ORB.name
        val avatar = runCatching { AuraAvatarOption.valueOf(avatarName) }
            .getOrDefault(AuraAvatarOption.ORB)

        AuraPreferences(
            themeOption = theme,
            avatarOption = avatar,
            ttsEnabled = prefs[Keys.TTS_ENABLED] ?: true,
            speechRate = prefs[Keys.SPEECH_RATE] ?: 1.02f,
            speechPitch = prefs[Keys.SPEECH_PITCH] ?: 1.08f,
            userName = prefs[Keys.USER_NAME]?.takeIf { it.isNotBlank() } ?: "Kes",
            forceOfflineMode = prefs[Keys.FORCE_OFFLINE] ?: false
        )
    }

    suspend fun setTheme(theme: AuraThemeOption) {
        context.auraDataStore.edit { it[Keys.THEME] = theme.name }
    }

    suspend fun setAvatar(avatar: AuraAvatarOption) {
        context.auraDataStore.edit { it[Keys.AVATAR] = avatar.name }
    }

    suspend fun setTtsEnabled(enabled: Boolean) {
        context.auraDataStore.edit { it[Keys.TTS_ENABLED] = enabled }
    }

    suspend fun setSpeechRate(rate: Float) {
        context.auraDataStore.edit { it[Keys.SPEECH_RATE] = rate.coerceIn(0.6f, 1.6f) }
    }

    suspend fun setSpeechPitch(pitch: Float) {
        context.auraDataStore.edit { it[Keys.SPEECH_PITCH] = pitch.coerceIn(0.6f, 1.5f) }
    }

    suspend fun setUserName(name: String) {
        context.auraDataStore.edit {
            it[Keys.USER_NAME] = name.trim().ifEmpty { "Kes" }
        }
    }

    suspend fun setForceOfflineMode(offline: Boolean) {
        context.auraDataStore.edit { it[Keys.FORCE_OFFLINE] = offline }
    }
}
