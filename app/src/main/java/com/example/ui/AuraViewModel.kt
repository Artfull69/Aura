package com.example.ui

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.AuraAiRepository
import com.example.data.local.AuraPreferences
import com.example.data.local.ConversationHistoryRepository
import com.example.data.local.LocalReminderRepository
import com.example.data.local.UserPreferencesRepository
import com.example.data.remote.AuraFirestoreRepository
import com.example.data.remote.CloudChatMessage
import com.example.data.remote.CloudReminder
import com.example.reminders.ReminderNotificationHelper
import com.example.reminders.ReminderParser
import com.example.ui.theme.AuraAvatarOption
import com.example.ui.theme.AuraThemeOption
import com.example.voice.VoiceService
import com.example.voice.VoiceServiceState
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

private const val TAG = "AuraViewModel"

class AuraViewModel(
    private val appContext: Context,
    private val firestoreRepo: AuraFirestoreRepository,
    private val localHistoryRepo: ConversationHistoryRepository,
    private val localReminderRepo: LocalReminderRepository,
    private val prefsRepo: UserPreferencesRepository,
    private val aiRepo: AuraAiRepository,
    private val voiceService: VoiceService,
    private val currentUserId: String,
    private val userEmail: String?,
    defaultDisplayName: String?
) : ViewModel() {

    private val inputText = MutableStateFlow("")
    private val aiStatus = MutableStateFlow<AiStatus>(AiStatus.Idle)
    private val dailySummaryState = MutableStateFlow<DailySummaryUiState>(DailySummaryUiState.Hidden)
    private val handsFreeMode = MutableStateFlow(false)
    private val activeSheet = MutableStateFlow(ActiveSheet.NONE)
    private val snackbarMessage = MutableStateFlow<String?>(null)
    private val mutationError = MutableStateFlow<String?>(null)

    private var activeGenerationJob: Job? = null
    private var activeSummaryJob: Job? = null
    private val processedDueReminderIds = mutableSetOf<String>()

    private sealed interface StreamState<out T> {
        data object Loading : StreamState<Nothing>
        data class Data<T>(val value: T) : StreamState<T>
        data class Error(val message: String) : StreamState<Nothing>
    }

    private fun <T> Flow<T>.asStreamState(fallbackLabel: String): Flow<StreamState<T>> =
        map<T, StreamState<T>> { StreamState.Data(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val rootError = firestoreError ?: error
                Log.w(TAG, "Stream error ($fallbackLabel)", rootError)
                emit(StreamState.Error(rootError.localizedMessage ?: "Failed to sync $fallbackLabel"))
            }

    private val settingsStream = firestoreRepo.observeUserSettings(currentUserId)
        .asStreamState("settings")

    private val messagesStream = firestoreRepo.observeMessages(currentUserId)
        .asStreamState("messages")

    private val remindersStream = firestoreRepo.observeReminders(currentUserId)
        .asStreamState("reminders")

    private val localHistoryStream = localHistoryRepo.observeConversationHistory(currentUserId)
        .asStreamState("local history")

    private val localRemindersStream = localReminderRepo.observeActiveReminders(currentUserId)
        .asStreamState("local reminders")

    private val effectiveMessagesStream = combine(
        messagesStream,
        localHistoryStream
    ) { cloudState, localState ->
        cloudState to localState
    }

    private val effectiveRemindersStream = combine(
        remindersStream,
        localRemindersStream
    ) { cloudState, localState ->
        cloudState to localState
    }

    private val voiceControlsFlow = combine(
        voiceService.state,
        handsFreeMode
    ) { voiceState, isHandsFree ->
        voiceState to isHandsFree
    }

    private val aiStatePairFlow = combine(
        aiStatus,
        dailySummaryState
    ) { status, summary ->
        status to summary
    }

    private val localControlsFlow = combine(
        inputText,
        aiStatePairFlow,
        voiceControlsFlow,
        activeSheet,
        snackbarMessage,
        mutationError
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val aiPair = values[1] as Pair<AiStatus, DailySummaryUiState>
        @Suppress("UNCHECKED_CAST")
        val voicePair = values[2] as Pair<VoiceServiceState, Boolean>
        LocalControls(
            inputText = values[0] as String,
            status = aiPair.first,
            dailySummaryState = aiPair.second,
            isListening = voicePair.first.isListening,
            isSpeaking = voicePair.first.isSpeaking,
            isHandsFree = voicePair.second,
            activeSheet = values[3] as ActiveSheet,
            snackbarMessage = values[4] as String?,
            mutationError = values[5] as String?
        )
    }

    val uiState: StateFlow<AuraUiState> = combine(
        settingsStream,
        effectiveMessagesStream,
        effectiveRemindersStream,
        prefsRepo.preferences,
        localControlsFlow
    ) { cloudSettingsState, messageStates, reminderStates, localPrefs, controls ->
        val (messagesState, localMessagesState) = messageStates
        val (cloudRemindersState, localRemindersState) = reminderStates
        val cloudSettings = (cloudSettingsState as? StreamState.Data)?.value
        val effectivePrefs = if (cloudSettings != null) {
            AuraPreferences(
                themeOption = cloudSettings.resolvedThemeOption(),
                avatarOption = localPrefs.avatarOption,
                ttsEnabled = cloudSettings.ttsEnabled,
                speechRate = cloudSettings.speechRate.toFloat(),
                speechPitch = cloudSettings.speechPitch.toFloat(),
                userName = cloudSettings.userName.ifBlank { "Kes" },
                forceOfflineMode = cloudSettings.forceOfflineMode
            )
        } else {
            localPrefs
        }

        voiceService.updateVoiceParams(effectivePrefs.speechRate, effectivePrefs.speechPitch)

        val localMessages = (localMessagesState as? StreamState.Data)?.value.orEmpty()
        val cloudMessages = (messagesState as? StreamState.Data)?.value
        val messages = when {
            cloudMessages != null && cloudMessages.isNotEmpty() -> cloudMessages
            localMessages.isNotEmpty() -> localMessages
            else -> cloudMessages.orEmpty()
        }

        val localReminders = (localRemindersState as? StreamState.Data)?.value.orEmpty()
        val cloudReminders = (cloudRemindersState as? StreamState.Data)?.value
        val reminders = when {
            cloudReminders != null && cloudReminders.isNotEmpty() -> cloudReminders
            localReminders.isNotEmpty() -> localReminders
            else -> cloudReminders.orEmpty()
        }

        val streamError = listOfNotNull(
            (cloudSettingsState as? StreamState.Error)?.message,
            (messagesState as? StreamState.Error)?.message?.takeIf { localMessages.isEmpty() },
            (cloudRemindersState as? StreamState.Error)?.message?.takeIf { localReminders.isEmpty() },
            controls.mutationError
        ).firstOrNull()

        val stillSyncing = (cloudSettingsState is StreamState.Loading ||
            (messagesState is StreamState.Loading && localMessagesState is StreamState.Loading) ||
            (cloudRemindersState is StreamState.Loading && localRemindersState is StreamState.Loading)) && localMessages.isEmpty()

        val effectiveStatus = if (effectivePrefs.forceOfflineMode && controls.status is AiStatus.Idle) {
            AiStatus.Offline
        } else {
            controls.status
        }

        AuraUiState(
            messages = messages,
            reminders = reminders,
            preferences = effectivePrefs,
            userEmail = userEmail,
            inputText = controls.inputText,
            aiStatus = effectiveStatus,
            dailySummaryState = controls.dailySummaryState,
            isListening = controls.isListening,
            isSpeaking = controls.isSpeaking,
            isHandsFree = controls.isHandsFree,
            isSyncing = stillSyncing,
            firestoreError = streamError,
            activeSheet = controls.activeSheet,
            snackbarMessage = controls.snackbarMessage
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = AuraUiState(userEmail = userEmail)
    )

    init {
        ReminderNotificationHelper.ensureChannel(appContext)
        initializeCloudProfile(defaultDisplayName)
        resumeSessionFromLocalHistory()
        observeCloudMessagesForLocalCache()
        startReminderTicker()
    }

    private fun resumeSessionFromLocalHistory() {
        viewModelScope.launch {
            val localPrefs = prefsRepo.preferences.first()
            val resumableHistory = localHistoryRepo.getResumableHistory(currentUserId)
            if (resumableHistory.isNotEmpty()) {
                aiRepo.startOrRefreshChatSession(
                    userName = localPrefs.userName,
                    recentHistory = resumableHistory
                )
            }
        }
    }

    private fun observeCloudMessagesForLocalCache() {
        viewModelScope.launch {
            messagesStream.collect { state ->
                if (state is StreamState.Data) {
                    localHistoryRepo.syncFromCloudSnapshot(currentUserId, state.value)
                }
            }
        }
        viewModelScope.launch {
            remindersStream.collect { state ->
                if (state is StreamState.Data) {
                    localReminderRepo.syncFromCloudSnapshot(currentUserId, state.value)
                }
            }
        }
    }

    private fun initializeCloudProfile(defaultDisplayName: String?) {
        viewModelScope.launch {
            val local = prefsRepo.preferences.first()
            val preferredName = if (local.userName == "Kes" && !defaultDisplayName.isNullOrBlank()) {
                defaultDisplayName.substringBefore(" ").take(40)
            } else {
                local.userName
            }
            val result = firestoreRepo.ensureUserSettings(
                currentUserId,
                local.copy(userName = preferredName)
            )
            result.onFailure { err ->
                mutationError.value = err.localizedMessage ?: "Failed to initialize cloud profile."
            }
        }
    }

    private fun startReminderTicker() {
        viewModelScope.launch {
            while (isActive) {
                val now = System.currentTimeMillis()
                val dueItems = uiState.value.reminders.filter {
                    it.id.isNotBlank() && it.dueAtMillis <= now && it.id !in processedDueReminderIds
                }
                if (dueItems.isNotEmpty()) {
                    val prefs = uiState.value.preferences
                    dueItems.forEach { reminder ->
                        processedDueReminderIds.add(reminder.id)
                        localReminderRepo.deleteReminder(currentUserId, reminder.id)
                        if (!reminder.id.startsWith(LocalReminderRepository.LOCAL_ID_PREFIX)) {
                            firestoreRepo.deleteReminder(currentUserId, reminder.id)
                        }
                        ReminderNotificationHelper.cancelAlarm(appContext, reminder.id.hashCode().toLong())
                        val alertMsg = "⏰ Reminder ${prefs.userName}: ${reminder.task}"
                        localHistoryRepo.saveMessage(
                            userId = currentUserId,
                            text = alertMsg,
                            fromAura = true
                        )
                        firestoreRepo.addMessage(
                            userId = currentUserId,
                            text = alertMsg,
                            fromAura = true
                        )
                        if (prefs.ttsEnabled || handsFreeMode.value) {
                            speakAndMaybeResumeHandsFree(alertMsg)
                        }
                        ReminderNotificationHelper.showNotification(
                            appContext,
                            reminder.id.hashCode(),
                            reminder.task
                        )
                    }
                }
                delay(1_000L)
            }
        }
    }

    fun onInputChanged(value: String) {
        inputText.value = value
    }

    fun openSheet(sheet: ActiveSheet) {
        activeSheet.value = sheet
    }

    fun closeSheet() {
        activeSheet.value = ActiveSheet.NONE
    }

    fun consumeSnackbar() {
        snackbarMessage.value = null
    }

    fun dismissFirestoreError() {
        mutationError.value = null
    }

    private fun persistSettings(updated: AuraPreferences) {
        viewModelScope.launch {
            prefsRepo.setTheme(updated.themeOption)
            prefsRepo.setAvatar(updated.avatarOption)
            prefsRepo.setTtsEnabled(updated.ttsEnabled)
            prefsRepo.setSpeechRate(updated.speechRate)
            prefsRepo.setSpeechPitch(updated.speechPitch)
            prefsRepo.setUserName(updated.userName)
            prefsRepo.setForceOfflineMode(updated.forceOfflineMode)

            firestoreRepo.updateUserSettings(
                userId = currentUserId,
                userName = updated.userName,
                themeOption = updated.themeOption,
                ttsEnabled = updated.ttsEnabled,
                speechRate = updated.speechRate,
                speechPitch = updated.speechPitch,
                forceOfflineMode = updated.forceOfflineMode
            ).onFailure { err ->
                mutationError.value = err.localizedMessage ?: "Failed to sync settings."
            }
        }
    }

    fun toggleTts() {
        val current = uiState.value.preferences
        val next = !current.ttsEnabled
        if (!next) {
            voiceService.stopSpeaking()
            if (handsFreeMode.value) {
                handsFreeMode.value = false
                voiceService.stopListening()
            }
        }
        persistSettings(current.copy(ttsEnabled = next))
    }

    fun speakMessage(text: String) {
        voiceService.speak(text)
    }

    fun stopSpeaking() {
        voiceService.stopSpeaking()
    }

    fun toggleHandsFreeMode() {
        val turningOn = !handsFreeMode.value
        if (!turningOn) {
            handsFreeMode.value = false
            voiceService.stopListening()
            voiceService.stopSpeaking()
            snackbarMessage.value = "Hands-free mode off"
            return
        }

        val currentPrefs = uiState.value.preferences
        if (!currentPrefs.ttsEnabled) {
            persistSettings(currentPrefs.copy(ttsEnabled = true))
        }
        handsFreeMode.value = true
        snackbarMessage.value = "Hands-free active — speak to Aura"
        startVoiceRecognitionInternal(isAutoResume = false)
    }

    fun setTheme(option: AuraThemeOption) {
        val current = uiState.value.preferences
        persistSettings(current.copy(themeOption = option))
    }

    fun setAvatar(option: AuraAvatarOption) {
        viewModelScope.launch {
            prefsRepo.setAvatar(option)
        }
    }

    fun setUserName(name: String) {
        val current = uiState.value.preferences
        persistSettings(current.copy(userName = name.trim().take(40).ifEmpty { "Kes" }))
    }

    fun setSpeechRate(rate: Float) {
        val safeRate = rate.coerceIn(0.6f, 1.6f)
        val current = uiState.value.preferences
        voiceService.updateVoiceParams(safeRate, current.speechPitch)
        persistSettings(current.copy(speechRate = safeRate))
    }

    fun setSpeechPitch(pitch: Float) {
        val safePitch = pitch.coerceIn(0.6f, 1.5f)
        val current = uiState.value.preferences
        voiceService.updateVoiceParams(current.speechRate, safePitch)
        persistSettings(current.copy(speechPitch = safePitch))
    }

    fun previewVoice(rate: Float, pitch: Float) {
        val safeRate = rate.coerceIn(0.6f, 1.6f)
        val safePitch = pitch.coerceIn(0.6f, 1.5f)
        voiceService.updateVoiceParams(safeRate, safePitch)
        val name = uiState.value.preferences.userName
        voiceService.speak("Hey $name, this is how my voice sounds right now.")
    }

    fun resetVoiceDefaults() {
        val current = uiState.value.preferences
        voiceService.updateVoiceParams(DEFAULT_SPEECH_RATE, DEFAULT_SPEECH_PITCH)
        persistSettings(
            current.copy(
                speechRate = DEFAULT_SPEECH_RATE,
                speechPitch = DEFAULT_SPEECH_PITCH
            )
        )
    }

    companion object {
        const val DEFAULT_SPEECH_RATE = 1.02f
        const val DEFAULT_SPEECH_PITCH = 1.08f
    }

    fun setForceOfflineMode(offline: Boolean) {
        val current = uiState.value.preferences
        if (!offline && aiStatus.value is AiStatus.Offline) {
            aiStatus.value = AiStatus.Idle
        }
        persistSettings(current.copy(forceOfflineMode = offline))
    }

    fun clearChat() {
        activeGenerationJob?.cancel()
        activeSummaryJob?.cancel()
        dailySummaryState.value = DailySummaryUiState.Hidden
        aiRepo.clearChatSession()
        voiceService.stopSpeaking()
        viewModelScope.launch {
            localHistoryRepo.clearConversationHistory(currentUserId)
            firestoreRepo.clearMessages(currentUserId).onFailure { err ->
                mutationError.value = err.localizedMessage ?: "Failed to clear chat history."
            }
            aiStatus.value = if (uiState.value.preferences.forceOfflineMode) {
                AiStatus.Offline
            } else {
                AiStatus.Idle
            }
        }
    }

    fun generateDailySummary() {
        activeSummaryJob?.cancel()
        activeSummaryJob = viewModelScope.launch {
            dailySummaryState.value = DailySummaryUiState.Loading
            val snapshot = uiState.value
            try {
                val result = aiRepo.generateDailySummary(
                    userName = snapshot.preferences.userName,
                    messages = snapshot.messages,
                    reminders = snapshot.reminders,
                    forceOfflineMode = snapshot.preferences.forceOfflineMode
                )
                result.onSuccess { report ->
                    dailySummaryState.value = DailySummaryUiState.Ready(report)
                }.onFailure { err ->
                    dailySummaryState.value = DailySummaryUiState.Error(
                        err.localizedMessage ?: "Couldn't generate today's summary."
                    )
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Daily summary generation timed out", e)
                dailySummaryState.value = DailySummaryUiState.Error(
                    "Daily summary timed out after 60 seconds. Please try again."
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Daily summary generation failed", e)
                dailySummaryState.value = DailySummaryUiState.Error(
                    e.localizedMessage ?: "Couldn't generate today's summary."
                )
            }
        }
    }

    fun dismissDailySummary() {
        activeSummaryJob?.cancel()
        dailySummaryState.value = DailySummaryUiState.Hidden
    }

    fun speakDailySummary() {
        val ready = dailySummaryState.value as? DailySummaryUiState.Ready ?: return
        voiceService.speak(ready.report.summaryText)
    }

    fun sendMessage(overrideText: String? = null) {
        val rawText = (overrideText ?: inputText.value).trim()
        if (rawText.isEmpty()) return

        if (overrideText == null) {
            inputText.value = ""
        }

        viewModelScope.launch {
            localHistoryRepo.saveMessage(
                userId = currentUserId,
                text = rawText,
                fromAura = false
            )
            val writeRes = firestoreRepo.addMessage(
                userId = currentUserId,
                text = rawText,
                fromAura = false
            )
            writeRes.onFailure { err ->
                mutationError.value = err.localizedMessage ?: "Failed to save message."
            }

            // 1. Check natural-language reminder parsing first
            val parsedReminder = ReminderParser.tryParse(rawText)
            if (parsedReminder != null) {
                val localRowId = localReminderRepo.saveReminder(
                    userId = currentUserId,
                    task = parsedReminder.task,
                    dueAtMillis = parsedReminder.dueAtMillis
                )
                val reminderRes = firestoreRepo.addReminder(
                    userId = currentUserId,
                    task = parsedReminder.task,
                    dueAtMillis = parsedReminder.dueAtMillis
                )
                val alarmKey = reminderRes.getOrNull()?.hashCode()?.toLong() ?: localRowId
                ReminderNotificationHelper.scheduleAlarm(
                    appContext,
                    alarmKey,
                    parsedReminder.task,
                    parsedReminder.dueAtMillis
                )
                val timeStr = DateFormat.getTimeInstance(DateFormat.SHORT)
                    .format(Date(parsedReminder.dueAtMillis))
                val reply = "Locked in 🔒 I'll remind you to \"${parsedReminder.task}\" at $timeStr."
                localHistoryRepo.saveMessage(
                    userId = currentUserId,
                    text = reply,
                    fromAura = true
                )
                firestoreRepo.addMessage(
                    userId = currentUserId,
                    text = reply,
                    fromAura = true
                )
                if (uiState.value.preferences.ttsEnabled || handsFreeMode.value) {
                    speakAndMaybeResumeHandsFree(reply)
                }
                reminderRes.onFailure { err ->
                    mutationError.value = err.localizedMessage ?: "Saved locally; cloud sync pending."
                }
                return@launch
            }

            // 2. Online vs Offline Companion check
            val prefs = uiState.value.preferences
            val onlineAvailable = !prefs.forceOfflineMode && aiRepo.isNetworkAvailable()
            if (!onlineAvailable) {
                respondOffline(prefs, rawText)
                return@launch
            }

            // 3. Stream Gemini AI reply via Firebase AI Logic
            requestGeminiReply(prefs, rawText)
        }
    }

    private suspend fun respondOffline(prefs: AuraPreferences, prompt: String) {
        aiStatus.value = AiStatus.Thinking
        delay(350L)
        val offlineReply = aiRepo.generateOfflineReply(prefs.userName, prompt)
        localHistoryRepo.saveMessage(
            userId = currentUserId,
            text = offlineReply,
            fromAura = true,
            offlineFallback = true
        )
        firestoreRepo.addMessage(
            userId = currentUserId,
            text = offlineReply,
            fromAura = true,
            offlineFallback = true
        ).onFailure { err ->
            mutationError.value = err.localizedMessage ?: "Failed to save offline reply."
        }
        if (prefs.ttsEnabled || handsFreeMode.value) {
            speakAndMaybeResumeHandsFree(offlineReply)
        }
        aiStatus.value = AiStatus.Offline
    }

    private fun requestGeminiReply(prefs: AuraPreferences, prompt: String) {
        activeGenerationJob?.cancel()
        activeGenerationJob = viewModelScope.launch {
            aiStatus.value = AiStatus.Thinking
            val recentHistory = uiState.value.messages.takeLast(14)
                .dropLastWhile { !it.fromAura && it.text == prompt }
            var finalReply = ""

            try {
                aiRepo.streamReply(
                    userName = prefs.userName,
                    recentHistory = recentHistory,
                    userMessage = prompt,
                    activeReminderCount = uiState.value.reminders.size
                ).collect { accumulated ->
                    finalReply = accumulated
                    aiStatus.value = AiStatus.Streaming(accumulated)
                }

                if (finalReply.isNotBlank()) {
                    val cleanedReply = finalReply.trim()
                    localHistoryRepo.saveMessage(
                        userId = currentUserId,
                        text = cleanedReply,
                        fromAura = true
                    )
                    firestoreRepo.addMessage(
                        userId = currentUserId,
                        text = cleanedReply,
                        fromAura = true
                    ).onFailure { err ->
                        mutationError.value = err.localizedMessage ?: "Failed to save Aura's reply."
                    }
                    if (uiState.value.preferences.ttsEnabled || handsFreeMode.value) {
                        speakAndMaybeResumeHandsFree(cleanedReply)
                    }
                    aiStatus.value = AiStatus.Idle
                } else {
                    aiStatus.value = AiStatus.Error(
                        message = "Aura received an empty response. Please try again.",
                        failedPrompt = prompt
                    )
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Gemini AI request timed out", e)
                aiStatus.value = AiStatus.Error(
                    message = "Request timed out after 60 seconds. Check your connection and retry.",
                    failedPrompt = prompt
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Firebase AI generation failed", e)
                aiStatus.value = AiStatus.Error(
                    message = e.localizedMessage ?: "Couldn't reach Gemini AI right now.",
                    failedPrompt = prompt
                )
            }
        }
    }

    fun retryLastFailedPrompt() {
        val currentError = aiStatus.value as? AiStatus.Error ?: return
        requestGeminiReply(uiState.value.preferences, currentError.failedPrompt)
    }

    fun replyOfflineForFailedPrompt() {
        val currentError = aiStatus.value as? AiStatus.Error ?: return
        viewModelScope.launch {
            respondOffline(uiState.value.preferences, currentError.failedPrompt)
        }
    }

    fun dismissError() {
        if (aiStatus.value is AiStatus.Error) {
            aiStatus.value = AiStatus.Idle
        }
    }

    fun addManualReminder(task: String, delayMinutes: Int) {
        val cleanTask = task.trim().take(300).ifEmpty { "Check in with Aura" }
        val safeMinutes = delayMinutes.coerceIn(1, 1440)
        val dueAt = System.currentTimeMillis() + safeMinutes * 60_000L

        viewModelScope.launch {
            val localRowId = localReminderRepo.saveReminder(
                userId = currentUserId,
                task = cleanTask,
                dueAtMillis = dueAt
            )
            val cloudRes = firestoreRepo.addReminder(
                userId = currentUserId,
                task = cleanTask,
                dueAtMillis = dueAt
            )
            val alarmKey = cloudRes.getOrNull()?.hashCode()?.toLong() ?: localRowId
            ReminderNotificationHelper.scheduleAlarm(
                appContext,
                alarmKey,
                cleanTask,
                dueAt
            )
            val timeStr = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(dueAt))
            snackbarMessage.value = "Reminder set for $timeStr"
            cloudRes.onFailure { err ->
                mutationError.value = err.localizedMessage ?: "Saved locally; cloud sync pending."
            }
        }
    }

    fun snoozeReminder(reminder: CloudReminder, extraMinutes: Int = 10) {
        val safeMinutes = extraMinutes.coerceIn(1, 1440)
        val newDueAt = maxOf(System.currentTimeMillis(), reminder.dueAtMillis) + safeMinutes * 60_000L

        viewModelScope.launch {
            ReminderNotificationHelper.cancelAlarm(appContext, reminder.id.hashCode().toLong())
            localReminderRepo.snoozeReminder(currentUserId, reminder.id, newDueAt)

            if (!reminder.id.startsWith(LocalReminderRepository.LOCAL_ID_PREFIX)) {
                localReminderRepo.saveReminder(
                    userId = currentUserId,
                    task = reminder.task,
                    dueAtMillis = newDueAt
                )
                firestoreRepo.addReminder(
                    userId = currentUserId,
                    task = reminder.task,
                    dueAtMillis = newDueAt
                ).onSuccess { newId ->
                    firestoreRepo.deleteReminder(currentUserId, reminder.id)
                    ReminderNotificationHelper.scheduleAlarm(
                        appContext,
                        newId.hashCode().toLong(),
                        reminder.task,
                        newDueAt
                    )
                }.onFailure { err ->
                    mutationError.value = err.localizedMessage ?: "Snoozed locally; cloud sync pending."
                }
            } else {
                ReminderNotificationHelper.scheduleAlarm(
                    appContext,
                    reminder.id.hashCode().toLong(),
                    reminder.task,
                    newDueAt
                )
            }

            val timeStr = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(newDueAt))
            snackbarMessage.value = "Snoozed \"${reminder.task}\" to $timeStr"
        }
    }

    fun deleteReminder(id: String) {
        viewModelScope.launch {
            localReminderRepo.deleteReminder(currentUserId, id)
            if (!id.startsWith(LocalReminderRepository.LOCAL_ID_PREFIX)) {
                firestoreRepo.deleteReminder(currentUserId, id).onFailure { err ->
                    mutationError.value = err.localizedMessage ?: "Failed to delete reminder from cloud."
                }
            }
            ReminderNotificationHelper.cancelAlarm(appContext, id.hashCode().toLong())
        }
    }

    fun startVoiceRecognition() {
        if (voiceService.state.value.isListening) {
            voiceService.stopListening()
            return
        }
        startVoiceRecognitionInternal(isAutoResume = false)
    }

    private fun startVoiceRecognitionInternal(isAutoResume: Boolean) {
        voiceService.startListening(
            onPartialText = { partial ->
                inputText.value = partial
            },
            onFinalResult = { transcript ->
                inputText.value = transcript
                sendMessage(transcript)
            },
            onError = { errorMsg, errorCode ->
                if (handsFreeMode.value) {
                    if (isAutoResume ||
                        errorCode == android.speech.SpeechRecognizer.ERROR_SPEECH_TIMEOUT ||
                        errorCode == android.speech.SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ||
                        errorCode == android.speech.SpeechRecognizer.ERROR_AUDIO
                    ) {
                        handsFreeMode.value = false
                        snackbarMessage.value = if (errorCode == android.speech.SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                            "Hands-free paused — no speech detected."
                        } else {
                            errorMsg
                        }
                    } else {
                        snackbarMessage.value = errorMsg
                    }
                } else {
                    snackbarMessage.value = errorMsg
                }
            }
        )
    }

    private fun speakAndMaybeResumeHandsFree(text: String) {
        voiceService.speak(text) {
            if (handsFreeMode.value &&
                aiStatus.value !is AiStatus.Thinking &&
                aiStatus.value !is AiStatus.Streaming
            ) {
                startVoiceRecognitionInternal(isAutoResume = true)
            }
        }
    }

    fun prepareSignOut() {
        activeGenerationJob?.cancel()
        activeSummaryJob?.cancel()
        dailySummaryState.value = DailySummaryUiState.Hidden
        handsFreeMode.value = false
        aiRepo.clearChatSession()
        voiceService.release()
    }

    override fun onCleared() {
        super.onCleared()
        activeGenerationJob?.cancel()
        activeSummaryJob?.cancel()
        handsFreeMode.value = false
        aiRepo.clearChatSession()
        voiceService.release()
    }

    private data class LocalControls(
        val inputText: String,
        val status: AiStatus,
        val dailySummaryState: DailySummaryUiState,
        val isListening: Boolean,
        val isSpeaking: Boolean,
        val isHandsFree: Boolean,
        val activeSheet: ActiveSheet,
        val snackbarMessage: String?,
        val mutationError: String?
    )
}
