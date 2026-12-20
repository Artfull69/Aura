package com.example.ai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class VertexAiCompanionRepositoryTest {

    private class FakeAiGateway(
        var unaryResponse: String? = "Here is a crisp plan for today!",
        var chatResponse: String? = "Let's focus on one priority first.",
        var streamChunks: List<String> = listOf("Hey ", "Kes, ", "you've got this!"),
        var delayMillis: Long = 0L,
        var exceptionToThrow: Throwable? = null
    ) : CompanionAiGateway {

        var lastModelName: String? = null
        var lastSystemInstruction: String? = null
        var lastPrompt: String? = null
        var lastHistory: List<VertexAiChatTurn> = emptyList()

        override fun createChatSession(
            modelName: String,
            systemInstruction: String,
            history: List<VertexAiChatTurn>,
            temperature: Float,
            topP: Float,
            maxOutputTokens: Int
        ): CompanionChatSession {
            lastModelName = modelName
            lastSystemInstruction = systemInstruction
            lastHistory = history
            return object : CompanionChatSession {
                override val systemInstruction: String = systemInstruction

                override suspend fun sendMessage(message: String): String? {
                    lastPrompt = message
                    if (delayMillis > 0L) delay(delayMillis)
                    exceptionToThrow?.let { throw it }
                    return chatResponse
                }

                override fun sendMessageStream(message: String): Flow<String> {
                    lastPrompt = message
                    return flow {
                        if (delayMillis > 0L) delay(delayMillis)
                        exceptionToThrow?.let { throw it }
                        streamChunks.forEach { emit(it) }
                    }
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
            lastModelName = modelName
            lastSystemInstruction = systemInstruction
            lastPrompt = prompt
            if (delayMillis > 0L) delay(delayMillis)
            exceptionToThrow?.let { throw it }
            return unaryResponse
        }

        override suspend fun sendChatMessage(
            modelName: String,
            systemInstruction: String,
            history: List<VertexAiChatTurn>,
            message: String,
            temperature: Float,
            topP: Float,
            maxOutputTokens: Int
        ): String? {
            lastModelName = modelName
            lastSystemInstruction = systemInstruction
            lastHistory = history
            lastPrompt = message
            if (delayMillis > 0L) delay(delayMillis)
            exceptionToThrow?.let { throw it }
            return chatResponse
        }

        override fun streamContent(
            modelName: String,
            systemInstruction: String,
            prompt: String,
            temperature: Float,
            topP: Float,
            maxOutputTokens: Int
        ): Flow<String> {
            lastModelName = modelName
            lastSystemInstruction = systemInstruction
            lastPrompt = prompt
            return flow {
                if (delayMillis > 0L) delay(delayMillis)
                exceptionToThrow?.let { throw it }
                streamChunks.forEach { emit(it) }
            }
        }

        override fun streamChatMessage(
            modelName: String,
            systemInstruction: String,
            history: List<VertexAiChatTurn>,
            message: String,
            temperature: Float,
            topP: Float,
            maxOutputTokens: Int
        ): Flow<String> {
            lastModelName = modelName
            lastSystemInstruction = systemInstruction
            lastHistory = history
            lastPrompt = message
            return flow {
                if (delayMillis > 0L) delay(delayMillis)
                exceptionToThrow?.let { throw it }
                streamChunks.forEach { emit(it) }
            }
        }
    }

    @Test
    fun `buildSystemInstructionText includes persona, user name, reminders, and guidance`() {
        val repo = VertexAiCompanionRepository(gateway = FakeAiGateway())
        val instruction = repo.buildSystemInstructionText(
            CompanionPersonaConfig(
                companionName = "Aura",
                userName = "Kes",
                activeReminderCount = 3,
                focusDomains = listOf("motorsport", "product strategy"),
                extraGuidance = "Keep answers under three sentences."
            )
        )

        assertTrue(instruction.contains("You are Aura"))
        assertTrue(instruction.contains("Kes"))
        assertTrue(instruction.contains("motorsport, product strategy"))
        assertTrue(instruction.contains("3 active reminder(s)"))
        assertTrue(instruction.contains("Keep answers under three sentences."))
    }

    @Test
    fun `generateText executes unary text-to-text generation with system instructions`() = runTest {
        val gateway = FakeAiGateway(unaryResponse = "  Start with your hardest task first.  ")
        val repo = VertexAiCompanionRepository(gateway = gateway)

        val result = repo.generateText(
            prompt = "  Give me a quick focus tip  ",
            persona = CompanionPersonaConfig(userName = "Kes")
        )

        assertTrue(result.isSuccess)
        assertEquals("Start with your hardest task first.", result.getOrNull())
        assertEquals(VertexAiCompanionRepository.DEFAULT_MODEL_NAME, gateway.lastModelName)
        assertEquals("Give me a quick focus tip", gateway.lastPrompt)
        assertTrue(gateway.lastSystemInstruction.orEmpty().contains("Kes"))
    }

    @Test
    fun `generateChatReply filters blanks and caps recent history turns`() = runTest {
        val gateway = FakeAiGateway(chatResponse = "Ready when you are.")
        val repo = VertexAiCompanionRepository(gateway = gateway)
        val longHistory = (1..20).map { i ->
            VertexAiChatTurn(isModel = i % 2 == 0, text = if (i == 19) "   " else "Turn $i")
        }

        val result = repo.generateChatReply(
            userMessage = "What next?",
            history = longHistory,
            persona = CompanionPersonaConfig(userName = "Kes")
        )

        assertTrue(result.isSuccess)
        assertEquals("Ready when you are.", result.getOrNull())
        assertEquals(VertexAiCompanionRepository.MAX_HISTORY_TURNS, gateway.lastHistory.size)
        assertTrue(gateway.lastHistory.none { it.text.isBlank() })
    }

    @Test
    fun `streamChatReply emits accumulated partial chunks`() = runTest {
        val gateway = FakeAiGateway(streamChunks = listOf("Hey ", "Kes, ", "let's roll!"))
        val repo = VertexAiCompanionRepository(gateway = gateway)

        val emissions = repo.streamChatReply(
            userMessage = "Motivate me",
            persona = CompanionPersonaConfig(userName = "Kes")
        ).toList()

        assertEquals(
            listOf("Hey ", "Hey Kes, ", "Hey Kes, let's roll!"),
            emissions
        )
    }

    @Test
    fun `generateText rejects blank prompts and propagates CancellationException`() = runTest {
        val gateway = FakeAiGateway()
        val repo = VertexAiCompanionRepository(gateway = gateway)

        val blankResult = repo.generateText("   ")
        assertTrue(blankResult.isFailure)

        gateway.exceptionToThrow = CancellationException("Parent cancelled")
        var rethrown = false
        try {
            repo.generateText("Hello")
        } catch (_: CancellationException) {
            rethrown = true
        }
        assertTrue(rethrown)
    }
}
