package com.example.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.HeadsetMic
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.HeadsetMic
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.remote.CloudChatMessage
import com.example.reminders.ReminderParser
import java.text.DateFormat
import java.util.Date

@Composable
fun AuraScreen(
    viewModel: AuraViewModel,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }
    val listState = rememberLazyListState()

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.startVoiceRecognition()
        }
    }

    val handsFreePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.toggleHandsFreeMode()
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ -> }

    LaunchedEffect(state.snackbarMessage) {
        val msg = state.snackbarMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeSnackbar()
        }
    }

    LaunchedEffect(state.messages.size, state.aiStatus) {
        val total = state.messages.size +
            if (state.aiStatus is AiStatus.Streaming || state.aiStatus is AiStatus.Thinking) 1 else 0
        if (total > 0 && state.dailySummaryState is DailySummaryUiState.Hidden) {
            listState.animateScrollToItem(total - 1)
        }
    }

    LaunchedEffect(state.dailySummaryState) {
        if (state.dailySummaryState !is DailySummaryUiState.Hidden) {
            listState.animateScrollToItem(0)
        }
    }

    fun handleSend(overrideText: String? = null) {
        val pending = overrideText ?: state.inputText
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ReminderParser.tryParse(pending) != null
        ) {
            val notifGranted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!notifGranted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        viewModel.sendMessage(overrideText)
    }

    fun handleMicClick() {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            viewModel.startVoiceRecognition()
        } else {
            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    fun handleHandsFreeClick() {
        if (state.isHandsFree) {
            viewModel.toggleHandsFreeMode()
            return
        }
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            viewModel.toggleHandsFreeMode()
        } else {
            handsFreePermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    val primaryGlow = MaterialTheme.colorScheme.primary
    val secondaryGlow = MaterialTheme.colorScheme.secondary
    val bgColor = MaterialTheme.colorScheme.background

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(bgColor)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(primaryGlow.copy(alpha = 0.16f), Color.Transparent),
                    center = Offset(size.width * 0.85f, size.height * 0.12f),
                    radius = size.width * 0.7f
                )
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(secondaryGlow.copy(alpha = 0.13f), Color.Transparent),
                    center = Offset(size.width * 0.12f, size.height * 0.78f),
                    radius = size.width * 0.65f
                )
            )
        }

        Scaffold(
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                AuraTopBar(
                    aiStatus = state.aiStatus,
                    isListening = state.isListening,
                    isSpeaking = state.isSpeaking,
                    isHandsFree = state.isHandsFree,
                    isSyncing = state.isSyncing,
                    ttsEnabled = state.preferences.ttsEnabled,
                    reminderCount = state.reminders.size,
                    avatarResId = state.preferences.avatarOption.drawableResId,
                    onToggleHandsFree = ::handleHandsFreeClick,
                    onStopSpeaking = viewModel::stopSpeaking,
                    onToggleTts = viewModel::toggleTts,
                    onOpenReminders = { viewModel.openSheet(ActiveSheet.REMINDERS) },
                    onOpenSettings = { viewModel.openSheet(ActiveSheet.SETTINGS) }
                )
            },
            bottomBar = {
                AuraComposerBar(
                    inputText = state.inputText,
                    isListening = state.isListening,
                    isGenerating = state.aiStatus is AiStatus.Thinking || state.aiStatus is AiStatus.Streaming,
                    onInputChange = viewModel::onInputChanged,
                    onMicClick = ::handleMicClick,
                    onSendClick = { handleSend() }
                )
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                AnimatedVisibility(visible = state.dailySummaryState is DailySummaryUiState.Hidden) {
                    DailySummaryTriggerBanner(
                        onClick = viewModel::generateDailySummary,
                        modifier = Modifier
                            .widthIn(max = 720.dp)
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }

                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .widthIn(max = 720.dp)
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    if (state.dailySummaryState !is DailySummaryUiState.Hidden) {
                        item(key = "daily_summary_card") {
                            DailySummaryCard(
                                summaryState = state.dailySummaryState,
                                onRefresh = viewModel::generateDailySummary,
                                onSpeak = viewModel::speakDailySummary,
                                onDismiss = viewModel::dismissDailySummary
                            )
                        }
                    }

                    if (state.firestoreError != null) {
                        item(key = "firestore_error_banner") {
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer,
                                shape = RoundedCornerShape(16.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("firestore_error_banner")
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.ErrorOutline,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                    Text(
                                        text = state.firestoreError!!,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(onClick = viewModel::dismissFirestoreError) {
                                        Text("Dismiss")
                                    }
                                }
                            }
                        }
                    }

                    if (state.reminders.isNotEmpty()) {
                        item(key = "active_reminders_panel") {
                            ActiveRemindersPanel(
                                reminders = state.reminders,
                                onSnoozeReminder = { reminder -> viewModel.snoozeReminder(reminder) },
                                onDismissReminder = viewModel::deleteReminder,
                                onManageReminders = { viewModel.openSheet(ActiveSheet.REMINDERS) }
                            )
                        }
                    }

                    if (state.messages.isEmpty() && !state.isSyncing) {
                        item(key = "welcome_hero") {
                            AuraWelcomeHero(
                                userName = state.preferences.userName,
                                avatarResId = state.preferences.avatarOption.drawableResId,
                                onPromptClick = { prompt -> handleSend(prompt) }
                            )
                        }
                    }

                    items(
                        items = state.messages,
                        key = { msg -> msg.id.ifEmpty { "${msg.createdAt?.seconds ?: 0}_${msg.text.hashCode()}" } }
                    ) { msg ->
                        ChatBubbleRow(
                            message = msg,
                            avatarResId = state.preferences.avatarOption.drawableResId,
                            onSpeakClick = { viewModel.speakMessage(msg.text) }
                        )
                    }

                    when (val status = state.aiStatus) {
                        is AiStatus.Thinking -> {
                            item(key = "thinking_bubble") {
                                AuraStreamingBubble(
                                    text = null,
                                    avatarResId = state.preferences.avatarOption.drawableResId
                                )
                            }
                        }

                        is AiStatus.Streaming -> {
                            item(key = "streaming_bubble") {
                                AuraStreamingBubble(
                                    text = status.partialText,
                                    avatarResId = state.preferences.avatarOption.drawableResId
                                )
                            }
                        }

                        is AiStatus.Error -> {
                            item(key = "error_card") {
                                AuraErrorCard(
                                    message = status.message,
                                    onRetry = viewModel::retryLastFailedPrompt,
                                    onUseOffline = viewModel::replyOfflineForFailedPrompt,
                                    onDismiss = viewModel::dismissError
                                )
                            }
                        }

                        else -> Unit
                    }
                }
            }
        }
    }

    when (state.activeSheet) {
        ActiveSheet.REMINDERS -> {
            RemindersSheet(
                reminders = state.reminders,
                onAddReminder = { task, mins ->
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        val notifGranted = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.POST_NOTIFICATIONS
                        ) == PackageManager.PERMISSION_GRANTED
                        if (!notifGranted) {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                    viewModel.addManualReminder(task, mins)
                },
                onSnoozeReminder = { reminder -> viewModel.snoozeReminder(reminder) },
                onDeleteReminder = viewModel::deleteReminder,
                onDismiss = viewModel::closeSheet
            )
        }

        ActiveSheet.SETTINGS -> {
            SettingsAndThemesSheet(
                preferences = state.preferences,
                userEmail = state.userEmail,
                onSelectTheme = viewModel::setTheme,
                onSelectAvatar = viewModel::setAvatar,
                onUserNameChange = viewModel::setUserName,
                onToggleTts = viewModel::toggleTts,
                onSpeechRateChange = viewModel::setSpeechRate,
                onSpeechPitchChange = viewModel::setSpeechPitch,
                onPreviewVoice = viewModel::previewVoice,
                onResetVoiceDefaults = viewModel::resetVoiceDefaults,
                onToggleOfflineMode = viewModel::setForceOfflineMode,
                onClearChat = viewModel::clearChat,
                onSignOut = {
                    viewModel.prepareSignOut()
                    onSignOut()
                },
                onDismiss = viewModel::closeSheet
            )
        }

        ActiveSheet.NONE -> Unit
    }
}

@Composable
internal fun DailySummaryTriggerBanner(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.88f),
        shape = RoundedCornerShape(999.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.34f)),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .testTag("daily_summary_trigger_button")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.Insights,
                contentDescription = stringResource(R.string.cd_daily_summary),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = stringResource(R.string.daily_summary_title),
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "Recap today's chats & reminders",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = Icons.Outlined.AutoAwesome,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
private fun AuraTopBar(
    aiStatus: AiStatus,
    isListening: Boolean,
    isSpeaking: Boolean,
    isHandsFree: Boolean,
    isSyncing: Boolean,
    ttsEnabled: Boolean,
    reminderCount: Int,
    avatarResId: Int,
    onToggleHandsFree: () -> Unit,
    onStopSpeaking: () -> Unit,
    onToggleTts: () -> Unit,
    onOpenReminders: () -> Unit,
    onOpenSettings: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
        tonalElevation = 2.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
        ) {
            Image(
                painter = painterResource(id = R.drawable.img_aura_backdrop_1795434129893),
                contentDescription = stringResource(R.string.cd_header_backdrop),
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .matchParentSize()
                    .alpha(0.18f)
            )
            Row(
                modifier = Modifier
                    .widthIn(max = 760.dp)
                    .align(Alignment.Center)
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    painter = painterResource(id = avatarResId),
                    contentDescription = stringResource(R.string.cd_aura_avatar),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .border(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.7f), CircleShape)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Aura",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    val statusLabel = when {
                        isListening && isHandsFree -> "Listening (Hands-Free)…"
                        isListening -> "Listening…"
                        isSpeaking -> "Speaking…"
                        isHandsFree -> "Hands-Free Active"
                        isSyncing -> "Syncing cloud…"
                        aiStatus is AiStatus.Thinking -> "Thinking…"
                        aiStatus is AiStatus.Streaming -> "Replying…"
                        aiStatus is AiStatus.Offline -> "Offline Companion"
                        aiStatus is AiStatus.Error -> "Signal issue"
                        else -> "Gemini AI • Cloud Synced"
                    }
                    val statusColor = when {
                        isListening || isHandsFree -> MaterialTheme.colorScheme.secondary
                        isSpeaking -> MaterialTheme.colorScheme.primary
                        aiStatus is AiStatus.Error -> MaterialTheme.colorScheme.error
                        aiStatus is AiStatus.Offline -> MaterialTheme.colorScheme.tertiary
                        else -> MaterialTheme.colorScheme.primary
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(statusColor)
                        )
                        Text(
                            text = statusLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (isSpeaking) {
                    IconButton(
                        onClick = onStopSpeaking,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("stop_speaking_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Stop,
                            contentDescription = stringResource(R.string.cd_stop_speaking),
                            tint = MaterialTheme.colorScheme.secondary
                        )
                    }
                }

                IconButton(
                    onClick = onToggleHandsFree,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("hands_free_toggle_button")
                ) {
                    Icon(
                        imageVector = if (isHandsFree) {
                            Icons.Filled.HeadsetMic
                        } else {
                            Icons.Outlined.HeadsetMic
                        },
                        contentDescription = stringResource(R.string.cd_toggle_hands_free),
                        tint = if (isHandsFree) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }

                IconButton(
                    onClick = onToggleTts,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("tts_toggle_button")
                ) {
                    Icon(
                        imageVector = if (ttsEnabled) {
                            Icons.AutoMirrored.Outlined.VolumeUp
                        } else {
                            Icons.AutoMirrored.Outlined.VolumeOff
                        },
                        contentDescription = stringResource(R.string.cd_toggle_tts),
                        tint = if (ttsEnabled) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }

                IconButton(
                    onClick = onOpenReminders,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("reminders_button")
                ) {
                    BadgedBox(
                        badge = {
                            if (reminderCount > 0) {
                                Badge(
                                    containerColor = MaterialTheme.colorScheme.secondary,
                                    contentColor = MaterialTheme.colorScheme.onSecondary
                                ) {
                                    Text(reminderCount.toString())
                                }
                            }
                        }
                    ) {
                        Icon(
                            imageVector = if (reminderCount > 0) {
                                Icons.Filled.Notifications
                            } else {
                                Icons.Outlined.Notifications
                            },
                            contentDescription = stringResource(R.string.cd_open_reminders),
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("settings_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Tune,
                        contentDescription = stringResource(R.string.cd_open_settings),
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AuraWelcomeHero(
    userName: String,
    avatarResId: Int,
    onPromptClick: (String) -> Unit
) {
    val starters = listOf(
        "Motivate me today",
        "Remind me in 10 minutes to stretch",
        "Let's talk cars",
        "Teach me something cool"
    )

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.85f),
        shape = RoundedCornerShape(24.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(128.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_aura_backdrop_1795434129893),
                    contentDescription = stringResource(R.string.cd_header_backdrop),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.Transparent,
                                    MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.95f)
                                )
                            )
                        )
                )
                Image(
                    painter = painterResource(id = avatarResId),
                    contentDescription = stringResource(R.string.cd_aura_avatar),
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 20.dp, bottom = 8.dp)
                        .size(64.dp)
                        .clip(CircleShape)
                        .border(2.dp, MaterialTheme.colorScheme.primary, CircleShape)
                )
            }

            Column(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Hey $userName, I'm Aura ✨",
                    style = MaterialTheme.typography.headlineSmall
                )
                Text(
                    text = "Ask anything, speak hands-free with the mic, or set smart reminders naturally like \"Remind me in 15 minutes to call Alex\".",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 4.dp, bottom = 6.dp)
                ) {
                    starters.forEachIndexed { index, prompt ->
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable { onPromptClick(prompt) }
                                .testTag("starter_chip_$index")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.AutoAwesome,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = prompt,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatBubbleRow(
    message: CloudChatMessage,
    avatarResId: Int,
    onSpeakClick: () -> Unit
) {
    val isAura = message.fromAura
    val timeText = remember(message.createdAt) {
        val date = message.createdAt?.toDate() ?: Date()
        DateFormat.getTimeInstance(DateFormat.SHORT).format(date)
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isAura) Arrangement.Start else Arrangement.End,
        verticalAlignment = Alignment.Bottom
    ) {
        if (isAura) {
            Image(
                painter = painterResource(id = avatarResId),
                contentDescription = stringResource(R.string.cd_aura_avatar),
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
            )
            Spacer(modifier = Modifier.width(8.dp))
        }

        Surface(
            color = if (isAura) {
                MaterialTheme.colorScheme.surfaceContainerHigh
            } else {
                MaterialTheme.colorScheme.primaryContainer
            },
            shape = RoundedCornerShape(
                topStart = 20.dp,
                topEnd = 20.dp,
                bottomStart = if (isAura) 6.dp else 20.dp,
                bottomEnd = if (isAura) 20.dp else 6.dp
            ),
            border = if (isAura) {
                BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            } else {
                null
            },
            modifier = Modifier
                .widthIn(max = 520.dp)
                .clip(RoundedCornerShape(20.dp))
                .then(
                    if (isAura) {
                        Modifier.clickable(onClick = onSpeakClick)
                    } else {
                        Modifier
                    }
                )
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 15.dp, vertical = 11.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = message.text,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (isAura) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    }
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = timeText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (message.offlineFallback) {
                        Text(
                            text = "• Offline",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                    if (isAura) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.VolumeUp,
                            contentDescription = stringResource(R.string.cd_speak_message),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AuraStreamingBubble(
    text: String?,
    avatarResId: Int
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Start,
        verticalAlignment = Alignment.Bottom
    ) {
        Image(
            painter = painterResource(id = avatarResId),
            contentDescription = stringResource(R.string.cd_aura_avatar),
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = RoundedCornerShape(
                topStart = 20.dp,
                topEnd = 20.dp,
                bottomStart = 6.dp,
                bottomEnd = 20.dp
            ),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
            modifier = Modifier.widthIn(max = 520.dp)
        ) {
            if (text.isNullOrBlank()) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "Aura is thinking…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 15.dp, vertical = 11.dp)
                )
            }
        }
    }
}

@Composable
private fun AuraErrorCard(
    message: String,
    onRetry: () -> Unit,
    onUseOffline: () -> Unit,
    onDismiss: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("ai_error_card")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.ErrorOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onErrorContainer
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.weight(1f)
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onRetry,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.testTag("retry_ai_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Retry")
                }
                OutlinedButton(
                    onClick = onUseOffline,
                    modifier = Modifier.testTag("offline_fallback_button")
                ) {
                    Text("Offline Reply")
                }
                Spacer(modifier = Modifier.weight(1f))
                TextButton(onClick = onDismiss) {
                    Text("Dismiss")
                }
            }
        }
    }
}

@Composable
private fun AuraComposerBar(
    inputText: String,
    isListening: Boolean,
    isGenerating: Boolean,
    onInputChange: (String) -> Unit,
    onMicClick: () -> Unit,
    onSendClick: () -> Unit
) {
    val pulseTransition = rememberInfiniteTransition(label = "micPulse")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.15f,
        animationSpec = infiniteRepeatable(
            animation = tween(550),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseScale"
    )

    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
        tonalElevation = 4.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(
                modifier = Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledIconButton(
                    onClick = onMicClick,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = if (isListening) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        contentColor = if (isListening) {
                            MaterialTheme.colorScheme.onSecondary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        }
                    ),
                    modifier = Modifier
                        .size(48.dp)
                        .then(if (isListening) Modifier.scale(pulseScale) else Modifier)
                        .testTag("mic_button")
                ) {
                    Icon(
                        imageVector = if (isListening) Icons.Default.Stop else Icons.Default.Mic,
                        contentDescription = stringResource(R.string.cd_voice_input)
                    )
                }

                OutlinedTextField(
                    value = inputText,
                    onValueChange = onInputChange,
                    placeholder = {
                        Text(
                            text = if (isListening) "Listening…" else stringResource(R.string.input_placeholder),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    maxLines = 4,
                    shape = RoundedCornerShape(24.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = {
                        if (inputText.isNotBlank() && !isGenerating) onSendClick()
                    }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("message_input")
                )

                AnimatedVisibility(visible = inputText.isNotBlank() || !isGenerating) {
                    FilledIconButton(
                        onClick = onSendClick,
                        enabled = inputText.isNotBlank() && !isGenerating,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("send_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = stringResource(R.string.cd_send_message)
                        )
                    }
                }
            }
        }
    }
}
