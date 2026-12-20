package com.example.ai

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.example.data.remote.CloudChatMessage
import com.example.data.remote.CloudReminder
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onEach
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class DailyEventSnapshot(
    val dateLabel: String,
    val startOfDayMillis: Long,
    val endOfDayMillis: Long,
    val todaysMessages: List<CloudChatMessage>,
    val todaysReminders: List<CloudReminder>,
    val upcomingReminders: List<CloudReminder>,
    val userMessageCount: Int,
    val auraReplyCount: Int
)

data class DailySummaryReport(
    val dateLabel: String,
    val userMessageCount: Int,
    val auraReplyCount: Int,
    val remindersDueTodayCount: Int,
    val upcomingRemindersCount: Int,
    val summaryText: String,
    val isOfflineSummary: Boolean,
    val generatedAtMillis: Long
)

/**
 * Manages Aura's AI chat sessions, companion system instructions, streaming text responses,
 * connectivity checks, and offline companion fallback.
 *
 * Uses Firebase AI Logic (`Firebase.ai`, the current Firebase SDK successor to `FirebaseVertexAI`)
 * via [VertexAiCompanionRepository].
 */
class AuraAiRepository(
    private val context: Context,
    private val vertexAiRepo: VertexAiCompanionRepository = VertexAiCompanionRepository()
) {

    private data class ManagedChatSession(
        val systemInstruction: String,
        val chatSession: CompanionChatSession,
        val trackedTurns: MutableList<VertexAiChatTurn>
    )

    private val sessionLock = Any()
    @Volatile
    private var activeSession: ManagedChatSession? = null

    /**
     * Builds the system instruction text sent to the Gemini model for the current user context.
     */
    fun buildSystemInstruction(
        userName: String,
        activeReminderCount: Int = 0,
        extraGuidance: String? = null
    ): String {
        return vertexAiRepo.buildSystemInstructionText(
            CompanionPersonaConfig(
                userName = userName,
                activeReminderCount = activeReminderCount,
                extraGuidance = extraGuidance
            )
        )
    }

    /**
     * Returns whether an active Firebase AI chat session is currently cached.
     */
    fun hasActiveChatSession(): Boolean = activeSession != null

    /**
     * Explicitly starts or refreshes the managed AI chat session for the given user context
     * and recent conversation history.
     */
    fun startOrRefreshChatSession(
        userName: String,
        recentHistory: List<CloudChatMessage> = emptyList(),
        activeReminderCount: Int = 0,
        extraGuidance: String? = null
    ): CompanionChatSession {
        val persona = CompanionPersonaConfig(
            userName = userName,
            activeReminderCount = activeReminderCount,
            extraGuidance = extraGuidance
        )
        val instruction = vertexAiRepo.buildSystemInstructionText(persona)
        val turns = toChatTurns(recentHistory)

        synchronized(sessionLock) {
            val existing = activeSession
            if (existing != null &&
                existing.systemInstruction == instruction &&
                turnsMatchSession(existing.trackedTurns, turns)
            ) {
                return existing.chatSession
            }

            val created = vertexAiRepo.openChatSession(
                history = turns,
                persona = persona
            )
            activeSession = ManagedChatSession(
                systemInstruction = instruction,
                chatSession = created,
                trackedTurns = turns.toMutableList()
            )
            return created
        }
    }

    /**
     * Clears the cached in-memory chat session (e.g., on chat reset or sign-out).
     */
    fun clearChatSession() {
        synchronized(sessionLock) {
            activeSession = null
        }
    }

    /**
     * Streams Aura's text response inside the managed chat session, keeping conversation history
     * and system instructions synchronized across turns.
     */
    fun streamReply(
        userName: String,
        recentHistory: List<CloudChatMessage>,
        userMessage: String,
        activeReminderCount: Int = 0,
        extraGuidance: String? = null
    ): Flow<String> = flow {
        val cleanMessage = userMessage.trim()
        require(cleanMessage.isNotEmpty()) { "Message cannot be blank." }

        val session = startOrRefreshChatSession(
            userName = userName,
            recentHistory = recentHistory,
            activeReminderCount = activeReminderCount,
            extraGuidance = extraGuidance
        )

        var lastAccumulated = ""
        vertexAiRepo.streamSessionMessage(session, cleanMessage)
            .onEach { accumulated ->
                lastAccumulated = accumulated
            }
            .onCompletion { error ->
                synchronized(sessionLock) {
                    val current = activeSession
                    if (current != null && current.chatSession === session) {
                        if (error == null && lastAccumulated.isNotBlank()) {
                            current.trackedTurns.add(VertexAiChatTurn(isModel = false, text = cleanMessage))
                            current.trackedTurns.add(VertexAiChatTurn(isModel = true, text = lastAccumulated.trim()))
                            while (current.trackedTurns.size > VertexAiCompanionRepository.MAX_HISTORY_TURNS) {
                                current.trackedTurns.removeAt(0)
                            }
                        } else if (error != null) {
                            // Discard potentially half-mutated SDK chat state on failure/cancellation
                            activeSession = null
                        }
                    }
                }
            }
            .collect { accumulated ->
                emit(accumulated)
            }
    }

    /**
     * Streams a standalone single-turn text response with companion system instructions.
     */
    fun streamPrompt(
        userName: String,
        prompt: String,
        activeReminderCount: Int = 0,
        extraGuidance: String? = null
    ): Flow<String> {
        return vertexAiRepo.streamText(
            prompt = prompt,
            persona = CompanionPersonaConfig(
                userName = userName,
                activeReminderCount = activeReminderCount,
                extraGuidance = extraGuidance
            )
        )
    }

    /**
     * Sends a unary (non-streaming) message inside the managed chat session.
     */
    suspend fun generateReply(
        userName: String,
        recentHistory: List<CloudChatMessage>,
        userMessage: String,
        activeReminderCount: Int = 0,
        extraGuidance: String? = null
    ): Result<String> {
        val cleanMessage = userMessage.trim()
        if (cleanMessage.isEmpty()) {
            return Result.failure(IllegalArgumentException("Message cannot be blank."))
        }

        val session = startOrRefreshChatSession(
            userName = userName,
            recentHistory = recentHistory,
            activeReminderCount = activeReminderCount,
            extraGuidance = extraGuidance
        )

        val result = vertexAiRepo.sendSessionMessage(session, cleanMessage)
        synchronized(sessionLock) {
            val current = activeSession
            if (current != null && current.chatSession === session) {
                result.onSuccess { reply ->
                    current.trackedTurns.add(VertexAiChatTurn(isModel = false, text = cleanMessage))
                    current.trackedTurns.add(VertexAiChatTurn(isModel = true, text = reply))
                    while (current.trackedTurns.size > VertexAiCompanionRepository.MAX_HISTORY_TURNS) {
                        current.trackedTurns.removeAt(0)
                    }
                }.onFailure {
                    activeSession = null
                }
            }
        }
        return result
    }

    /**
     * Performs a standalone single-turn unary text-to-text generation with system instructions.
     */
    suspend fun generateSinglePrompt(
        userName: String,
        prompt: String,
        extraGuidance: String? = null
    ): Result<String> {
        return vertexAiRepo.generateText(
            prompt = prompt,
            persona = CompanionPersonaConfig(
                userName = userName,
                extraGuidance = extraGuidance
            )
        )
    }

    /**
     * Aggregates all user interactions (chat messages) and scheduled events (reminders)
     * belonging to the local calendar day of [nowMillis].
     */
    fun aggregateDailyEvents(
        messages: List<CloudChatMessage>,
        reminders: List<CloudReminder>,
        nowMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): DailyEventSnapshot {
        val startCal = Calendar.getInstance(timeZone).apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val startOfDayMillis = startCal.timeInMillis
        val endOfDayMillis = startCal.apply {
            set(Calendar.HOUR_OF_DAY, 23)
            set(Calendar.MINUTE, 59)
            set(Calendar.SECOND, 59)
            set(Calendar.MILLISECOND, 999)
        }.timeInMillis

        val dateFormat = SimpleDateFormat("EEE, MMM d", Locale.getDefault()).apply {
            this.timeZone = timeZone
        }
        val dateLabel = dateFormat.format(Date(nowMillis))

        val todaysMessages = messages.filter { msg ->
            if (msg.errorFlag || msg.text.isBlank()) return@filter false
            val createdMs = msg.createdAt?.toDate()?.time
            createdMs == null || createdMs in startOfDayMillis..endOfDayMillis
        }

        val sortedReminders = reminders
            .filter { it.task.isNotBlank() && it.dueAtMillis > 0L }
            .sortedBy { it.dueAtMillis }

        val todaysReminders = sortedReminders.filter { it.dueAtMillis in startOfDayMillis..endOfDayMillis }
        val upcomingReminders = sortedReminders.filter { it.dueAtMillis > endOfDayMillis }

        return DailyEventSnapshot(
            dateLabel = dateLabel,
            startOfDayMillis = startOfDayMillis,
            endOfDayMillis = endOfDayMillis,
            todaysMessages = todaysMessages,
            todaysReminders = todaysReminders,
            upcomingReminders = upcomingReminders,
            userMessageCount = todaysMessages.count { !it.fromAura },
            auraReplyCount = todaysMessages.count { it.fromAura }
        )
    }

    /**
     * Aggregates the day's conversation interactions and reminder events and generates a
     * cohesive Daily Summary via Firebase AI Logic (or local summary when offline mode is active).
     */
    suspend fun generateDailySummary(
        userName: String,
        messages: List<CloudChatMessage>,
        reminders: List<CloudReminder>,
        forceOfflineMode: Boolean = false,
        nowMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): Result<DailySummaryReport> {
        val snapshot = aggregateDailyEvents(
            messages = messages,
            reminders = reminders,
            nowMillis = nowMillis,
            timeZone = timeZone
        )

        if (forceOfflineMode || !isNetworkAvailable()) {
            return Result.success(
                DailySummaryReport(
                    dateLabel = snapshot.dateLabel,
                    userMessageCount = snapshot.userMessageCount,
                    auraReplyCount = snapshot.auraReplyCount,
                    remindersDueTodayCount = snapshot.todaysReminders.size,
                    upcomingRemindersCount = snapshot.upcomingReminders.size,
                    summaryText = buildOfflineDailySummary(userName, snapshot, timeZone),
                    isOfflineSummary = true,
                    generatedAtMillis = nowMillis
                )
            )
        }

        val prompt = buildDailySummaryPrompt(userName, snapshot, timeZone)
        val persona = CompanionPersonaConfig(
            userName = userName,
            activeReminderCount = snapshot.todaysReminders.size + snapshot.upcomingReminders.size,
            extraGuidance = "Generate a crisp, motivating Daily Summary with short sections or bullet lines (no markdown tables or code blocks)."
        )

        return vertexAiRepo.generateText(prompt = prompt, persona = persona)
            .map { generated ->
                DailySummaryReport(
                    dateLabel = snapshot.dateLabel,
                    userMessageCount = snapshot.userMessageCount,
                    auraReplyCount = snapshot.auraReplyCount,
                    remindersDueTodayCount = snapshot.todaysReminders.size,
                    upcomingRemindersCount = snapshot.upcomingReminders.size,
                    summaryText = generated,
                    isOfflineSummary = false,
                    generatedAtMillis = nowMillis
                )
            }
    }

    internal fun buildDailySummaryPrompt(
        userName: String,
        snapshot: DailyEventSnapshot,
        timeZone: TimeZone = TimeZone.getDefault()
    ): String {
        val timeFmt = DateFormat.getTimeInstance(DateFormat.SHORT).apply {
            this.timeZone = timeZone
        }
        val safeUser = userName.trim().ifEmpty { "friend" }

        return buildString {
            appendLine("Create a concise, warm Daily Summary for $safeUser for ${snapshot.dateLabel}.")
            appendLine()
            appendLine("Today's activity metrics:")
            appendLine("- User messages today: ${snapshot.userMessageCount}")
            appendLine("- Aura replies today: ${snapshot.auraReplyCount}")
            appendLine("- Reminders scheduled for today: ${snapshot.todaysReminders.size}")
            appendLine("- Future upcoming reminders: ${snapshot.upcomingReminders.size}")
            appendLine()
            appendLine("Today's conversation highlights (chronological):")
            if (snapshot.todaysMessages.isEmpty()) {
                appendLine("(No chat messages logged yet today.)")
            } else {
                snapshot.todaysMessages.takeLast(20).forEach { msg ->
                    val speaker = if (msg.fromAura) "Aura" else safeUser
                    val snippet = msg.text.replace('\n', ' ').trim().take(240)
                    appendLine("- $speaker: $snippet")
                }
            }
            appendLine()
            appendLine("Today's scheduled reminders:")
            if (snapshot.todaysReminders.isEmpty()) {
                appendLine("(None remaining for today.)")
            } else {
                snapshot.todaysReminders.take(10).forEach { rem ->
                    appendLine("- ${timeFmt.format(Date(rem.dueAtMillis))}: ${rem.task.trim()}")
                }
            }
            if (snapshot.upcomingReminders.isNotEmpty()) {
                appendLine()
                appendLine("Next upcoming reminders:")
                snapshot.upcomingReminders.take(5).forEach { rem ->
                    appendLine("- ${rem.task.trim()}")
                }
            }
            appendLine()
            append("Summarize in 3 short parts: (1) Key themes from today's chats, (2) Today's reminders & priorities, and (3) One energizing next step.")
        }
    }

    private fun buildOfflineDailySummary(
        userName: String,
        snapshot: DailyEventSnapshot,
        timeZone: TimeZone
    ): String {
        val timeFmt = DateFormat.getTimeInstance(DateFormat.SHORT).apply {
            this.timeZone = timeZone
        }
        val safeUser = userName.trim().ifEmpty { "Kes" }
        val totalInteractions = snapshot.userMessageCount + snapshot.auraReplyCount

        return buildString {
            append("Here's your ${snapshot.dateLabel} snapshot, $safeUser. ")
            if (totalInteractions == 0) {
                append("No chats have been logged yet today. ")
            } else {
                append("You shared ${snapshot.userMessageCount} prompt(s) across $totalInteractions total messages today. ")
                val lastUserMsg = snapshot.todaysMessages.lastOrNull { !it.fromAura }?.text?.trim()?.take(90)
                if (!lastUserMsg.isNullOrEmpty()) {
                    append("Most recent focus: \"$lastUserMsg\". ")
                }
            }
            if (snapshot.todaysReminders.isEmpty()) {
                append("No reminders are due today")
                if (snapshot.upcomingReminders.isNotEmpty()) {
                    append(" (${snapshot.upcomingReminders.size} upcoming later).")
                } else {
                    append(".")
                }
            } else {
                val listed = snapshot.todaysReminders.take(3).joinToString(", ") { rem ->
                    "${rem.task.trim()} at ${timeFmt.format(Date(rem.dueAtMillis))}"
                }
                append("On your schedule today: $listed.")
            }
        }
    }

    fun isNetworkAvailable(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    fun generateOfflineReply(userName: String, text: String): String {
        val lower = text.lowercase()
        return when {
            "learn" in lower ->
                "Okay let's learn, $userName! What topic? Cars, money, business, or something random?"
            "remind" in lower ->
                "Tell me the time too — like \"Remind me in 15 minutes to check my email\" or \"Remind me at 18:30 to stretch\"."
            "motivat" in lower ->
                "Listen $userName, you started building momentum for a reason. Don't stop now. One step today, big win tomorrow."
            "car" in lower ->
                "Car talk? You know I love that. Which car are we sorting today?"
            "hello" in lower || "hi" in lower || "hey" in lower ->
                "Hey $userName! I'm in Offline Companion mode right now, so I'm running locally — still ready to set reminders or chat."
            else ->
                "I hear you, $userName — tell me more! (Offline Companion mode is active; switch it off in Settings whenever you're back online for full Gemini AI replies.)"
        }
    }

    private fun toChatTurns(recentHistory: List<CloudChatMessage>): List<VertexAiChatTurn> =
        recentHistory
            .filter { !it.errorFlag && it.text.isNotBlank() }
            .takeLast(VertexAiCompanionRepository.MAX_HISTORY_TURNS)
            .map { msg -> VertexAiChatTurn(isModel = msg.fromAura, text = msg.text.trim()) }

    private fun turnsMatchSession(
        tracked: List<VertexAiChatTurn>,
        incoming: List<VertexAiChatTurn>
    ): Boolean {
        if (tracked.size != incoming.size) return false
        return tracked.indices.all { idx ->
            tracked[idx].isModel == incoming[idx].isModel &&
                tracked[idx].text == incoming[idx].text
        }
    }
}
