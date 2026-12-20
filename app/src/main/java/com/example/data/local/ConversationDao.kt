package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface ConversationDao {

    @Query(
        """
        SELECT * FROM conversation_messages
        WHERE userId = :userId
        ORDER BY createdAtMillis ASC, localId ASC
        """
    )
    fun observeHistory(userId: String): Flow<List<ConversationMessageEntity>>

    @Query(
        """
        SELECT * FROM conversation_messages
        WHERE userId = :userId
        ORDER BY createdAtMillis DESC, localId DESC
        LIMIT :limit
        """
    )
    suspend fun getRecentHistoryDescending(userId: String, limit: Int): List<ConversationMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(message: ConversationMessageEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMessages(messages: List<ConversationMessageEntity>)

    @Query("DELETE FROM conversation_messages WHERE userId = :userId AND remoteId IS NOT NULL")
    suspend fun deleteSyncedMessages(userId: String)

    @Query(
        """
        DELETE FROM conversation_messages
        WHERE userId = :userId AND remoteId IS NULL AND text = :text AND fromAura = :fromAura
        """
    )
    suspend fun deletePendingMatch(userId: String, text: String, fromAura: Boolean)

    @Query("DELETE FROM conversation_messages WHERE userId = :userId")
    suspend fun clearHistory(userId: String)

    @Transaction
    suspend fun reconcileCloudSnapshot(userId: String, syncedMessages: List<ConversationMessageEntity>) {
        deleteSyncedMessages(userId)
        if (syncedMessages.isNotEmpty()) {
            syncedMessages.forEach { msg ->
                deletePendingMatch(userId = userId, text = msg.text, fromAura = msg.fromAura)
            }
            upsertMessages(syncedMessages)
        }
    }
}
