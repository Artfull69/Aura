package com.example.ai

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.test.core.app.ApplicationProvider
import com.example.data.remote.CloudChatMessage
import com.example.data.remote.CloudReminder
import com.google.firebase.Timestamp
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.shadows.ShadowNetworkCapabilities
import java.util.Calendar
import java.util.Date
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
class AuraAiRepositoryTest {

    private class FakeSessionGateway(
        private val streamReplies: ArrayDeque<List<String>> = ArrayDeque(),
        private val unaryReplies: ArrayDeque<String> = ArrayDeque(),
        private val generateResult: () -> String? = { "Single turn reply" }
    ) : CompanionAiGateway {

        var createdSessionCount: Int = 0
        var lastSystemInstruction: String? = null
        var lastSessionHistory: List<VertexAiChatTurn> = emptyList()
        var lastGeneratedPrompt: String? = null

        override fun createChatSession(
            modelName: String,
            systemInstruction: String,
            history: List<VertexAiChatTurn>,
            temperature: Float,
            topP: Float,
            maxOutputTokens: Int
        ): CompanionChatSession {
            createdSessionCount++
            lastSystemInstruction = systemInstruction
            lastSessionHistory = history

            return object : CompanionChatSession {
                override val systemInstruction: String = systemInstruction

                override suspend fun sendMessage(message: String): String? {
                    return if (unaryReplies.isEmpty()) "Default unary reply" else unaryReplies.removeFirst()
                }

                override fun sendMessageStream(message: String): Flow<String> = flow {
                    val chunks = if (streamReplies.isEmpty()) listOf("Default reply") else streamReplies.removeFirst()
                    chunks.forEach { emit(it) }
                }
            }
        }

        override suspend fun generateContent(
            modelName: String,
            systemInstruction: String,
            prompt: String,
            temperature: Float,
            topP: Float,
            maxOutputTokens: Int
        ): String? {
            lastSystemInstruction = systemInstruction
            lastGeneratedPrompt = prompt
            return generateResult()
        }

        override suspend fun sendChatMessage(
            modelName: String,
            systemInstruction: String,
            history: List<VertexAiChatTurn>,
            message: String,
            temperature: Float,
            topP: Float,
            maxOutputTokens: Int
        ): String = "Direct chat reply"

        override fun streamContent(
            modelName: String,
            systemInstruction: String,
            prompt: String,
            temperature: Float,
            topP: Float,
            maxOutputTokens: Int
        ): Flow<String> = flow { emit("Single stream") }

        override fun streamChatMessage(
            modelName: String,
            systemInstruction: String,
            history: List<VertexAiChatTurn>,
            message: String,
            temperature: Float,
            topP: Float,
            maxOutputTokens: Int
        ): Flow<String> = flow { emit("Chat stream") }
    }

    private fun createRepo(gateway: FakeSessionGateway): AuraAiRepository {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        return AuraAiRepository(
            context = context,
            vertexAiRepo = VertexAiCompanionRepository(gateway = gateway)
        )
    }

    @Test
    fun `buildSystemInstruction formats user name, reminders, and extra guidance`() {
        val repo = createRepo(FakeSessionGateway())
        val instruction = repo.buildSystemInstruction(
            userName = "Kes",
            activeReminderCount = 2,
            extraGuidance = "Speak concisely."
        )

        assertTrue(instruction.contains("Aura"))
        assertTrue(instruction.contains("Kes"))
        assertTrue(instruction.contains("2 active reminder(s)"))
        assertTrue(instruction.contains("Speak concisely."))
    }

    @Test
    fun `streamReply manages and reuses active chat session across consecutive turns`() = runTest {
        val gateway = FakeSessionGateway(
            streamReplies = ArrayDeque(
                listOf(
                    listOf("First ", "response!"),
                    listOf("Second ", "response!")
                )
            )
        )
        val repo = createRepo(gateway)
        assertFalse(repo.hasActiveChatSession())

        val turn1Emissions = repo.streamReply(
            userName = "Kes",
            recentHistory = emptyList(),
            userMessage = "Hey Aura"
        ).toList()

        assertEquals(listOf("First ", "First response!"), turn1Emissions)
        assertTrue(repo.hasActiveChatSession())
        assertEquals(1, gateway.createdSessionCount)

        val updatedHistory = listOf(
            CloudChatMessage(id = "1", text = "Hey Aura", fromAura = false),
            CloudChatMessage(id = "2", text = "First response!", fromAura = true)
        )

        val turn2Emissions = repo.streamReply(
            userName = "Kes",
            recentHistory = updatedHistory,
            userMessage = "How should I start my day?"
        ).toList()

        assertEquals(listOf("Second ", "Second response!"), turn2Emissions)
        assertEquals(1, gateway.createdSessionCount)
    }

    @Test
    fun `startOrRefreshChatSession recreates session when system instructions change and clearChatSession resets it`() = runTest {
        val gateway = FakeSessionGateway()
        val repo = createRepo(gateway)

        val session1 = repo.startOrRefreshChatSession(userName = "Kes", activeReminderCount = 0)
        val session1Again = repo.startOrRefreshChatSession(userName = "Kes", activeReminderCount = 0)
        assertSame(session1, session1Again)
        assertEquals(1, gateway.createdSessionCount)

        val session2 = repo.startOrRefreshChatSession(userName = "Kes", activeReminderCount = 4)
        assertNotSame(session1, session2)
        assertEquals(2, gateway.createdSessionCount)
        assertTrue(gateway.lastSystemInstruction.orEmpty().contains("4 active reminder(s)"))

        repo.clearChatSession()
        assertFalse(repo.hasActiveChatSession())
    }

    @Test
    fun `generateReply executes unary turn inside active session`() = runTest {
        val gateway = FakeSessionGateway(
            unaryReplies = ArrayDeque(listOf("Focus on one thing first."))
        )
        val repo = createRepo(gateway)

        val res = repo.generateReply(
            userName = "Kes",
            recentHistory = emptyList(),
            userMessage = "Give me advice"
        )

        assertTrue(res.isSuccess)
        assertEquals("Focus on one thing first.", res.getOrNull())
        assertTrue(repo.hasActiveChatSession())
    }

    @Test
    fun `aggregateDailyEvents scopes messages and reminders to current calendar day`() {
        val tz = TimeZone.getTimeZone("UTC")
        val nowMs = Calendar.getInstance(tz).apply {
            set(2026, Calendar.NOVEMBER, 23, 14, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val yesterdayMs = nowMs - 24 * 60 * 60 * 1000L
        val tomorrowMs = nowMs + 24 * 60 * 60 * 1000L
        val laterTodayMs = nowMs + 2 * 60 * 60 * 1000L

        val repo = createRepo(FakeSessionGateway())
        val messages = listOf(
            CloudChatMessage(id = "old", text = "Yesterday's thought", fromAura = false, createdAt = Timestamp(Date(yesterdayMs))),
            CloudChatMessage(id = "t1", text = "Plan my sprint", fromAura = false, createdAt = Timestamp(Date(nowMs - 3_600_000L))),
            CloudChatMessage(id = "t2", text = "Focus on three deliverables.", fromAura = true, createdAt = Timestamp(Date(nowMs - 3_500_000L))),
            CloudChatMessage(id = "pending", text = "Just sent message", fromAura = false, createdAt = null),
            CloudChatMessage(id = "err", text = "Failed turn", fromAura = true, errorFlag = true, createdAt = Timestamp(Date(nowMs)))
        )
        val reminders = listOf(
            CloudReminder(id = "r_old", task = "Past task", dueAtMillis = yesterdayMs),
            CloudReminder(id = "r_today", task = "Call Alex", dueAtMillis = laterTodayMs),
            CloudReminder(id = "r_future", task = "Tomorrow sync", dueAtMillis = tomorrowMs)
        )

        val snapshot = repo.aggregateDailyEvents(
            messages = messages,
            reminders = reminders,
            nowMillis = nowMs,
            timeZone = tz
        )

        assertEquals(2, snapshot.userMessageCount)
        assertEquals(1, snapshot.auraReplyCount)
        assertEquals(3, snapshot.todaysMessages.size)
        assertEquals(listOf("r_today"), snapshot.todaysReminders.map { it.id })
        assertEquals(listOf("r_future"), snapshot.upcomingReminders.map { it.id })
    }

    @Test
    fun `generateDailySummary returns local snapshot when offline mode is enabled`() = runTest {
        val tz = TimeZone.getTimeZone("UTC")
        val nowMs = Calendar.getInstance(tz).apply {
            set(2026, Calendar.NOVEMBER, 23, 14, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        val repo = createRepo(FakeSessionGateway())
        val result = repo.generateDailySummary(
            userName = "Kes",
            messages = listOf(
                CloudChatMessage(id = "1", text = "Ship Aura summary feature", fromAura = false, createdAt = Timestamp(Date(nowMs)))
            ),
            reminders = listOf(
                CloudReminder(id = "r1", task = "Stretch break", dueAtMillis = nowMs + 1_800_000L)
            ),
            forceOfflineMode = true,
            nowMillis = nowMs,
            timeZone = tz
        )

        assertTrue(result.isSuccess)
        val report = result.getOrThrow()
        assertTrue(report.isOfflineSummary)
        assertEquals(1, report.userMessageCount)
        assertEquals(1, report.remindersDueTodayCount)
        assertTrue(report.summaryText.contains("Kes"))
        assertTrue(report.summaryText.contains("Stretch break"))
    }

    @Test
    fun `generateDailySummary calls Gemini AI with aggregated prompt when online`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = ShadowNetworkCapabilities.newInstance()
        Shadows.shadowOf(caps).addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        Shadows.shadowOf(cm).setNetworkCapabilities(cm.activeNetwork, caps)

        val tz = TimeZone.getTimeZone("UTC")
        val nowMs = Calendar.getInstance(tz).apply {
            set(2026, Calendar.NOVEMBER, 23, 14, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        val gateway = FakeSessionGateway(
            generateResult = { "Today you focused on shipping features and have 1 reminder left." }
        )
        val repo = createRepo(gateway)

        val result = repo.generateDailySummary(
            userName = "Kes",
            messages = listOf(
                CloudChatMessage(id = "1", text = "Let's finalize the release", fromAura = false, createdAt = Timestamp(Date(nowMs)))
            ),
            reminders = listOf(
                CloudReminder(id = "r1", task = "Review QA checklist", dueAtMillis = nowMs + 3_600_000L)
            ),
            forceOfflineMode = false,
            nowMillis = nowMs,
            timeZone = tz
        )

        assertTrue(result.isSuccess)
        val report = result.getOrThrow()
        assertFalse(report.isOfflineSummary)
        assertEquals("Today you focused on shipping features and have 1 reminder left.", report.summaryText)
        assertTrue(gateway.lastGeneratedPrompt.orEmpty().contains("Let's finalize the release"))
        assertTrue(gateway.lastGeneratedPrompt.orEmpty().contains("Review QA checklist"))
    }
}
