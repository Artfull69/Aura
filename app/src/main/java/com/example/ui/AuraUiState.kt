package com.example.ui

import com.example.ai.DailySummaryReport
import com.example.data.local.AuraPreferences
import com.example.data.remote.CloudChatMessage
import com.example.data.remote.CloudReminder

sealed interface AiStatus {
    data object Idle : AiStatus
    data object Thinking : AiStatus
    data class Streaming(val partialText: String) : AiStatus
    data object Offline : AiStatus
    data class Error(val message: String, val failedPrompt: String) : AiStatus
}

sealed interface DailySummaryUiState {
    data object Hidden : DailySummaryUiState
    data object Loading : DailySummaryUiState
    data class Ready(val report: DailySummaryReport) : DailySummaryUiState
    data class Error(val message: String) : DailySummaryUiState
}

enum class ActiveSheet {
    NONE,
    REMINDERS,
    SETTINGS
}

data class AuraUiState(
    val messages: List<CloudChatMessage> = emptyList(),
    val reminders: List<CloudReminder> = emptyList(),
    val preferences: AuraPreferences = AuraPreferences(),
    val userEmail: String? = null,
    val inputText: String = "",
    val aiStatus: AiStatus = AiStatus.Idle,
    val dailySummaryState: DailySummaryUiState = DailySummaryUiState.Hidden,
    val isListening: Boolean = false,
    val isSpeaking: Boolean = false,
    val isHandsFree: Boolean = false,
    val isSyncing: Boolean = true,
    val firestoreError: String? = null,
    val activeSheet: ActiveSheet = ActiveSheet.NONE,
    val snackbarMessage: String? = null
)
