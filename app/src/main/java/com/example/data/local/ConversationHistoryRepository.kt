package com.example.data.local

import android.content.Context
import com.example.data.remote.CloudChatMessage
import com.google.firebase.Timestamp
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.Date

/**
 * Room-backed repository for persisting user conversation history locally on device so
 * chat sessions can be displayed immediately and resumed across app restarts.
 */
class ConversationHistoryRepository(private val dao: ConversationDao) {

    constructor(context: Context) : this(
        AuraLocalDatabase.getInstance(context).conversationDao()
    )

    /**
     * Observes the persisted conversation history for [userId] in chronological order.
     */
    fun observeConversationHistory(userId: String): Flow<List<CloudChatMessage>> =
        dao.observeHistory(userId).map { entities ->
            entities.map { it.toDomainMessage() }
        }

    /**
     * Loads up to [limit] most recent messages in chronological order so an AI chat session
     * can resume seamlessly after closing and reopening the app.
     */
    suspend fun getResumableHistory(userId: String, limit: Int = DEFAULT_RESUME_LIMIT): List<CloudChatMessage> {
        val safeLimit = limit.coerceIn(1, MAX_RESUME_LIMIT)
        return dao.getRecentHistoryDescending(userId, safeLimit)
            .asReversed()
            .map { it.toDomainMessage() }
    }

    /**
     * Persists a single conversation turn to the local Room database.
     */
    suspend fun saveMessage(
        userId: String,
        text: String,
        fromAura: Boolean,
        errorFlag: Boolean = false,
        offlineFallback: Boolean = false,
        remoteId: String? = null,
        sessionId: String = ConversationMessageEntity.DEFAULT_SESSION_ID,
        createdAtMillis: Long = System.currentTimeMillis()
    ): Long {
        val cleanText = text.trim()
        require(cleanText.isNotEmpty()) { "Message text cannot be empty." }

        val entity = ConversationMessageEntity(
            remoteId = remoteId?.takeIf { it.isNotBlank() },
            userId = userId,
            sessionId = sessionId,
            text = cleanText,
            fromAura = fromAura,
            errorFlag = errorFlag,
            offlineFallback = offlineFallback,
            createdAtMillis = createdAtMillis
        )
        return dao.insertMessage(entity)
    }

    /**
     * Reconciles a cloud-synced message list with the local Room cache without discarding
     * pending offline turns.
     */
    suspend fun syncFromCloudSnapshot(
        userId: String,
        cloudMessages: List<CloudChatMessage>
    ) {
        val entities = cloudMessages
            .filter { it.id.isNotBlank() && it.text.isNotBlank() }
            .map { msg ->
                val createdMs = msg.createdAt?.toDate()?.time ?: System.currentTimeMillis()
                ConversationMessageEntity(
                    remoteId = msg.id,
                    userId = userId,
                    text = msg.text.trim(),
                    fromAura = msg.fromAura,
                    errorFlag = msg.errorFlag,
                    offlineFallback = msg.offlineFallback,
                    createdAtMillis = createdMs
                )
            }
        dao.reconcileCloudSnapshot(userId = userId, syncedMessages = entities)
    }

    /**
     * Clears all locally persisted conversation messages for [userId].
     */
    suspend fun clearConversationHistory(userId: String) {
        dao.clearHistory(userId)
    }

    private fun ConversationMessageEntity.toDomainMessage(): CloudChatMessage {
        val stableId = remoteId ?: "local_$localId"
        return CloudChatMessage(
            id = stableId,
            userId = userId,
            text = text,
            fromAura = fromAura,
            errorFlag = errorFlag,
            offlineFallback = offlineFallback,
            createdAt = Timestamp(Date(createdAtMillis))
        )
    }

    companion object {
        const val DEFAULT_RESUME_LIMIT = 12
        const val MAX_RESUME_LIMIT = 50
    }
}
