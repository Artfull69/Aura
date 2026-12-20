package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "conversation_messages",
    indices = [
        Index(value = ["userId", "createdAtMillis"]),
        Index(value = ["userId", "remoteId"], unique = true)
    ]
)
data class ConversationMessageEntity(
    @PrimaryKey(autoGenerate = true) val localId: Long = 0L,
    val remoteId: String? = null,
    val userId: String,
    val sessionId: String = DEFAULT_SESSION_ID,
    val text: String,
    val fromAura: Boolean,
    val errorFlag: Boolean = false,
    val offlineFallback: Boolean = false,
    val createdAtMillis: Long = System.currentTimeMillis()
) {
    companion object {
        const val DEFAULT_SESSION_ID = "primary_companion_session"
    }
}
