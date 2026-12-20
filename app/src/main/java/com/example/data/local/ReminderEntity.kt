package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "reminders",
    indices = [
        Index(value = ["userId", "dueAtMillis"]),
        Index(value = ["userId", "remoteId"], unique = true)
    ]
)
data class ReminderEntity(
    @PrimaryKey(autoGenerate = true) val localId: Long = 0L,
    val remoteId: String? = null,
    val userId: String,
    val task: String,
    val dueAtMillis: Long,
    val isActive: Boolean = true,
    val createdAtMillis: Long = System.currentTimeMillis()
)
