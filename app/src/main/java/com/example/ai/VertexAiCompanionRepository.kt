package com.example.ai

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.withTimeout
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "VertexAiCompanionRepo"

/**
 * Configuration describing the AI companion's identity and contextual system instructions.
 */
data class CompanionPersonaConfig(
    val companionName: String = "Aura",
    val userName: String = "friend",
    val activeReminderCount: Int = 0,
    val focusDomains: List<String> = DEFAULT_FOCUS_DOMAINS,
    val extraGuidance: String? = null
) {
    companion object {
        val DEFAULT_FOCUS_DOMAINS = listOf(
            "learning",
            "cars",
            "business ideas",
            "daily focus",
            "life organization"
        )
    }
}

/**
 * Domain-level conversation turn used to seed multi-turn Firebase AI chat sessions.
 */
data class VertexAiChatTurn(
    val isModel: Boolean,
    val text: String
)

/**
 * Represents an active multi-turn AI chat session created with specific system instructions.
 */
interface CompanionChatSession {
    val systemInstruction: String
    suspend fun sendMessage(message: String): String?
    fun sendMessageStream(message: String): Flow<String>
}

/**
 * Abstracts calls to the Firebase AI / Vertex AI SDK for testability while keeping
 * [Firebase.ai] lazily evaluated in production.
 */
interface CompanionAiGateway {
    fun createChatSession(
        modelName: String,
        systemInstruction: String,
        history: List<VertexAiChatTurn>,
        temperature: Float,
        topP: Float,
        maxOutputTokens: Int
    ): CompanionChatSession

    suspend fun generateContent(
        modelName: String,
        systemInstruction: String,
        prompt: String,
        temperature: Float,
        topP: Float,
        maxOutputTokens: Int
    ): String?

    suspend fun sendChatMessage(
        modelName: String,
        systemInstruction: String,
        history: List<VertexAiChatTurn>,
        message: String,
        temperature: Float,
        topP: Float,
        maxOutputTokens: Int
    ): String?

    fun streamContent(
        modelName: String,
        systemInstruction: String,
        prompt: String,
        temperature: Float,
        topP: Float,
        maxOutputTokens: Int
    ): Flow<String>

    fun streamChatMessage(
        modelName: String,
        systemInstruction: String,
        history: List<VertexAiChatTurn>,
        message: String,
        temperature: Float,
        topP: Float,
        maxOutputTokens: Int
    ): Flow<String>
}

/**
 * Default [CompanionAiGateway] backed by Firebase AI Logic (`Firebase.ai`).
 * Models are instantiated lazily on demand and cached per configuration key so
 * `Firebase.ai` is never accessed at object construction time.
 */
class FirebaseAiLogicGateway : CompanionAiGateway {

    private data class ModelKey(
        val modelName: String,
        val systemInstruction: String,
        val temperature: Float,
        val topP: Float,
        val maxOutputTokens: Int
    )

    private val modelCache = ConcurrentHashMap<ModelKey, GenerativeModel>()

    private fun getOrCreateModel(key: ModelKey): GenerativeModel {
        return modelCache.getOrPut(key) {
            val config = generationConfig {
                temperature = key.temperature
                topP = key.topP
                maxOutputTokens = key.maxOutputTokens
            }
            Firebase.ai.generativeModel(
                modelName = key.modelName,
                generationConfig = config,
                systemInstruction = content { text(key.systemInstruction) }
            )
        }
    }

    private fun List<VertexAiChatTurn>.toSdkHistory(): List<Content> =
        filter { it.text.isNotBlank() }
            .map { turn ->
                content(if (turn.isModel) "model" else "user") {
                    text(turn.text)
                }
            }

    override fun createChatSession(
        modelName: String,
        systemInstruction: String,
        history: List<VertexAiChatTurn>,
        temperature: Float,
        topP: Float,
        maxOutputTokens: Int
    ): CompanionChatSession {
        val model = getOrCreateModel(
            ModelKey(modelName, systemInstruction, temperature, topP, maxOutputTokens)
        )
        val chat = model.startChat(history = history.toSdkHistory())
        return object : CompanionChatSession {
            override val systemInstruction: String = systemInstruction

            override suspend fun sendMessage(message: String): String? {
                return chat.sendMessage(message).text
            }

            override fun sendMessageStream(message: String): Flow<String> {
                return chat.sendMessageStream(message).mapNotNull { chunk -> chunk.text }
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
        val model = getOrCreateModel(
            ModelKey(modelName, systemInstruction, temperature, topP, maxOutputTokens)
        )
        return model.generateContent(prompt).text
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
        val model = getOrCreateModel(
            ModelKey(modelName, systemInstruction, temperature, topP, maxOutputTokens)
        )
        val chat = model.startChat(history = history.toSdkHistory())
        return chat.sendMessage(message).text
    }

    override fun streamContent(
        modelName: String,
        systemInstruction: String,
        prompt: String,
        temperature: Float,
        topP: Float,
        maxOutputTokens: Int
    ): Flow<String> {
        val model = getOrCreateModel(
            ModelKey(modelName, systemInstruction, temperature, topP, maxOutputTokens)
        )
        return model.generateContentStream(prompt).mapNotNull { chunk -> chunk.text }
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
        val model = getOrCreateModel(
            ModelKey(modelName, systemInstruction, temperature, topP, maxOutputTokens)
        )
        val chat = model.startChat(history = history.toSdkHistory())
        return chat.sendMessageStream(message).mapNotNull { chunk -> chunk.text }
    }
}

/**
 * Encapsulates Firebase Vertex AI / Firebase AI Logic SDK calls for the AI companion,
 * handling both unary & streaming text-to-text generation as well as dynamic system instructions.
 */
class VertexAiCompanionRepository(
    private val gateway: CompanionAiGateway = FirebaseAiLogicGateway(),
    private val modelName: String = DEFAULT_MODEL_NAME,
    private val timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS,
    private val temperature: Float = DEFAULT_TEMPERATURE,
    private val topP: Float = DEFAULT_TOP_P,
    private val maxOutputTokens: Int = DEFAULT_MAX_OUTPUT_TOKENS
) {

    /**
     * Builds the plain-text system instruction string defining the AI companion's persona,
     * formatting constraints, and user-specific context.
     */
    fun buildSystemInstructionText(
        persona: CompanionPersonaConfig = CompanionPersonaConfig()
    ): String {
        val safeCompanion = persona.companionName.trim().ifEmpty { "Aura" }
        val safeUser = persona.userName.trim().ifEmpty { "friend" }
        val domains = persona.focusDomains
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .ifEmpty { CompanionPersonaConfig.DEFAULT_FOCUS_DOMAINS }
            .joinToString(", ")

        return buildString {
            appendLine("You are $safeCompanion, a sharp, warm, motivating personal AI companion.")
            appendLine("The user's preferred name is $safeUser. Address them naturally when helpful without overdoing it.")
            appendLine("Keep replies concise, conversational, practical, and genuinely helpful.")
            appendLine("You enjoy helping with $domains.")
            if (persona.activeReminderCount > 0) {
                appendLine("Context: The user currently has ${persona.activeReminderCount} active reminder(s) scheduled.")
            }
            val extra = persona.extraGuidance?.trim()
            if (!extra.isNullOrEmpty()) {
                appendLine("Additional guidance: $extra")
            }
            append("Never output markdown tables or robotic disclaimers.")
        }
    }

    /**
     * Builds a Firebase AI [Content] object representing the companion's system instruction.
     */
    fun buildSystemInstructionContent(
        persona: CompanionPersonaConfig = CompanionPersonaConfig()
    ): Content = content {
        text(buildSystemInstructionText(persona))
    }

    /**
     * Opens a new stateful [CompanionChatSession] configured with the companion's system
     * instructions and optional initial conversation [history].
     */
    fun openChatSession(
        history: List<VertexAiChatTurn> = emptyList(),
        persona: CompanionPersonaConfig = CompanionPersonaConfig()
    ): CompanionChatSession {
        val instruction = buildSystemInstructionText(persona)
        val sanitizedHistory = history
            .filter { it.text.isNotBlank() }
            .takeLast(MAX_HISTORY_TURNS)

        return gateway.createChatSession(
            modelName = modelName,
            systemInstruction = instruction,
            history = sanitizedHistory,
            temperature = temperature,
            topP = topP,
            maxOutputTokens = maxOutputTokens
        )
    }

    /**
     * Sends a unary message inside an already-open [session] with realistic timeout
     * and cooperative cancellation handling.
     */
    suspend fun sendSessionMessage(
        session: CompanionChatSession,
        userMessage: String
    ): Result<String> {
        val cleanMessage = userMessage.trim()
        if (cleanMessage.isEmpty()) {
            return Result.failure(IllegalArgumentException("Message cannot be blank."))
        }
        return executeUnaryCall {
            session.sendMessage(cleanMessage)
        }
    }

    /**
     * Streams text responses inside an already-open [session], emitting accumulated text
     * as chunks arrive.
     */
    fun streamSessionMessage(
        session: CompanionChatSession,
        userMessage: String
    ): Flow<String> = flow {
        val cleanMessage = userMessage.trim()
        require(cleanMessage.isNotEmpty()) { "Message cannot be blank." }

        emitAccumulatedStream {
            session.sendMessageStream(cleanMessage)
        }
    }

    /**
     * Performs single-turn unary text-to-text generation with the configured companion
     * system instructions and coroutine timeout.
     */
    suspend fun generateText(
        prompt: String,
        persona: CompanionPersonaConfig = CompanionPersonaConfig()
    ): Result<String> {
        val cleanPrompt = prompt.trim()
        if (cleanPrompt.isEmpty()) {
            return Result.failure(IllegalArgumentException("Prompt cannot be blank."))
        }

        val instruction = buildSystemInstructionText(persona)
        return executeUnaryCall {
            gateway.generateContent(
                modelName = modelName,
                systemInstruction = instruction,
                prompt = cleanPrompt,
                temperature = temperature,
                topP = topP,
                maxOutputTokens = maxOutputTokens
            )
        }
    }

    /**
     * Performs multi-turn unary text-to-text generation using conversation [history] and
     * companion system instructions.
     */
    suspend fun generateChatReply(
        userMessage: String,
        history: List<VertexAiChatTurn> = emptyList(),
        persona: CompanionPersonaConfig = CompanionPersonaConfig()
    ): Result<String> {
        val cleanMessage = userMessage.trim()
        if (cleanMessage.isEmpty()) {
            return Result.failure(IllegalArgumentException("Message cannot be blank."))
        }

        val instruction = buildSystemInstructionText(persona)
        val sanitizedHistory = history
            .filter { it.text.isNotBlank() }
            .takeLast(MAX_HISTORY_TURNS)

        return executeUnaryCall {
            gateway.sendChatMessage(
                modelName = modelName,
                systemInstruction = instruction,
                history = sanitizedHistory,
                message = cleanMessage,
                temperature = temperature,
                topP = topP,
                maxOutputTokens = maxOutputTokens
            )
        }
    }

    /**
     * Streams single-turn text-to-text generation chunks, emitting the accumulated response text
     * as tokens arrive.
     */
    fun streamText(
        prompt: String,
        persona: CompanionPersonaConfig = CompanionPersonaConfig()
    ): Flow<String> = flow {
        val cleanPrompt = prompt.trim()
        require(cleanPrompt.isNotEmpty()) { "Prompt cannot be blank." }

        val instruction = buildSystemInstructionText(persona)
        emitAccumulatedStream {
            gateway.streamContent(
                modelName = modelName,
                systemInstruction = instruction,
                prompt = cleanPrompt,
                temperature = temperature,
                topP = topP,
                maxOutputTokens = maxOutputTokens
            )
        }
    }

    /**
     * Streams multi-turn text-to-text generation chunks using conversation [history] and
     * companion system instructions, emitting the accumulated response text as tokens arrive.
     */
    fun streamChatReply(
        userMessage: String,
        history: List<VertexAiChatTurn> = emptyList(),
        persona: CompanionPersonaConfig = CompanionPersonaConfig()
    ): Flow<String> = flow {
        val cleanMessage = userMessage.trim()
        require(cleanMessage.isNotEmpty()) { "Message cannot be blank." }

        val instruction = buildSystemInstructionText(persona)
        val sanitizedHistory = history
            .filter { it.text.isNotBlank() }
            .takeLast(MAX_HISTORY_TURNS)

        emitAccumulatedStream {
            gateway.streamChatMessage(
                modelName = modelName,
                systemInstruction = instruction,
                history = sanitizedHistory,
                message = cleanMessage,
                temperature = temperature,
                topP = topP,
                maxOutputTokens = maxOutputTokens
            )
        }
    }

    private suspend inline fun executeUnaryCall(
        crossinline block: suspend () -> String?
    ): Result<String> {
        return try {
            val rawText = withTimeout(timeoutMillis) {
                block()
            }
            val cleaned = rawText?.trim().orEmpty()
            if (cleaned.isEmpty()) {
                Result.failure(IllegalStateException("Model returned an empty response."))
            } else {
                Result.success(cleaned)
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Firebase AI generation timed out after ${timeoutMillis}ms", e)
            Result.failure(e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Firebase AI generation failed", e)
            Result.failure(e)
        }
    }

    private suspend inline fun kotlinx.coroutines.flow.FlowCollector<String>.emitAccumulatedStream(
        crossinline source: () -> Flow<String>
    ) {
        val accumulated = StringBuilder()
        try {
            withTimeout(timeoutMillis) {
                source().collect { part ->
                    if (part.isNotEmpty()) {
                        accumulated.append(part)
                        emit(accumulated.toString())
                    }
                }
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Firebase AI streaming timed out after ${timeoutMillis}ms", e)
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Firebase AI streaming failed", e)
            throw e
        }

        if (accumulated.isBlank()) {
            throw IllegalStateException("Hmm, my signal glitched for a second. Say that again?")
        }
    }

    companion object {
        const val DEFAULT_MODEL_NAME = "gemini-3.8-flash"
        const val DEFAULT_TIMEOUT_MILLIS = 60_000L
        const val DEFAULT_TEMPERATURE = 0.7f
        const val DEFAULT_TOP_P = 0.95f
        const val DEFAULT_MAX_OUTPUT_TOKENS = 1024
        const val MAX_HISTORY_TURNS = 12
    }
}
